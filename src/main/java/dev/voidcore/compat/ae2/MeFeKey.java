package dev.voidcore.compat.ae2;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.AEKeyTypes;
import java.util.Set;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * 「把 FE 直接写进 ME 网络」所需的 AE key —— <b>只经 AE2 官方 API 取得，不引用任何
 * Applied Flux 的类</b>（无编译依赖、无反射、无新 maven 坐标）。
 *
 * <h2>为什么可以完全不认识 Applied Flux</h2>
 * <p>Applied Flux 在 AE2 里注册了一个存储频道 {@code appflux:flux}，它的 key 实体是
 * {@code FluxKey}，序列化形如 {@code {type: "FE"}}（其 {@code MapCodec} 只有一个字符串字段
 * {@code type}，取值来自 {@code EnergyType} 的枚举名）。三个事实合起来，我们只要
 * <b>按频道 id 找到那个 {@link AEKeyType}，再用官方 {@link AEKeyType#loadKeyFromTag}
 * 反序列化一个 {@code {type:"FE"}} 的 tag</b>，就拿到了与对方完全等价、{@code equals}
 * 成立的 key：</p>
 * <ol>
 *   <li>key 的身份由 {@code AEKeyType} + 自身字段决定，与「谁 new 的」无关；</li>
 *   <li>{@code loadKeyFromTag} 是该类型的<b>公开</b>入口，内部就是走它自己的 codec；</li>
 *   <li>于是 {@code MEStorage.insert} 拿着这个 key 去问网络库存时，
 *       落到的是 Applied Flux 自己的存储单元 —— 我们全程没有提到它的任何类型。</li>
 * </ol>
 * <p>解码结果还要接受两项校验才算数：{@code key.getType()} 必须是查到的那个频道，
 * 且 {@code key.getId()} 必须是 {@code appflux:fe}。这样即使对方换了 codec、
 * 或同一频道里解出的是 GTEU 等别的能量类型，也不会把 FE 写进错误的位置 ——
 * 一律当作「不支持」安静退化。</p>
 *
 * <h2>为什么必须「延迟到运行期再解析」</h2>
 * <p>{@link AEKeyTypes#get(ResourceLocation)} 在 AE2 尚未初始化时会抛
 * {@code IllegalStateException}（内部注册表还没装好），而模组构造期就会走到本类。
 * 所以解析发生在<b>第一次真正要发 FE 的服务端 tick</b>，并且失败是<b>安静禁用</b>：
 * 没装 Applied Flux（或它改了 id）时，FE 模式退化成原来的「只进本地缓冲」，
 * 绝不因为一个可选集成而让核心报错或丢电。</p>
 *
 * <h2>缓存与失效</h2>
 * <p>解析成功后缓存 key（它无状态、按值比较，跨 tick 复用安全）。缓存必须在
 * <b>服务器停止</b>时清掉：下一次启动是新的注册表实例，旧的 {@link AEKeyType}
 * 引用不该被带来（{@link dev.voidcore.VoidCore} 的 {@code ServerStoppedEvent} 里调
 * {@link #reset()}）。</p>
 */
public final class MeFeKey {

    /** Applied Flux 注册的存储频道 id（{@code FluxKeyType.TYPE.getId()}）。 */
    private static final ResourceLocation FLUX_TYPE_ID =
            ResourceLocation.fromNamespaceAndPath("appflux", "flux");

    /** {@code EnergyType.FE} 的资源 id（{@code FluxKey#getId()} 返回的就是它）。 */
    private static final ResourceLocation FE_KEY_ID =
            ResourceLocation.fromNamespaceAndPath("appflux", "fe");

    /** {@code FluxKey} 的 codec 字段名。 */
    private static final String TAG_TYPE = "type";

    /** {@code EnergyType.FE} 的枚举名 —— 也是 codec 里那个字符串字段的取值。 */
    private static final String ENERGY_FE = "FE";

    /** 解析成功后的缓存（{@code null} = 尚未解析成功）。 */
    @Nullable
    private static AEKey cached;

    /**
     * 是否已经确认「这个环境不支持」。
     *
     * <p>与 {@code cached == null} 分开记：{@code false} 表示「还没试过」，
     * 每次都会重试；{@code true} 表示「试过并且明确不行」，同一个服务器生命周期内
     * 不再重复查表 —— 免得每个核心每 tick 都去撞一次找不到的频道 id。</p>
     */
    private static boolean unsupported;

    private MeFeKey() {
    }

    /** 服务器停止时调用：丢弃缓存，下次启动用新的注册表重新解析。 */
    public static void reset() {
        cached = null;
        unsupported = false;
    }

    /**
     * 取「FE 频道」的 AE key；不支持时返回 {@code null}（调用方应退化为纯本地缓冲）。
     *
     * @param registries 服务端的注册表访问器（由 {@code level.registryAccess()} 提供），
     *                   只用于 {@code loadKeyFromTag} 的 NBT 解码上下文
     */
    @Nullable
    public static AEKey resolve(HolderLookup.Provider registries) {
        AEKey ready = cached;
        if (ready != null) {
            return ready;
        }
        if (unsupported || registries == null) {
            return null;
        }

        Lookup found = lookupType();
        if (found.state() == LookupState.NOT_READY) {
            // AE2 还没初始化：这一次不算「不支持」，下一次 tick 再试。
            return null;
        }
        if (found.state() == LookupState.ABSENT) {
            unsupported = true;
            return null;
        }
        AEKeyType type = found.type();

        CompoundTag tag = new CompoundTag();
        tag.putString(TAG_TYPE, ENERGY_FE);
        AEKey key;
        try {
            // loadKeyFromTag 内部已 catch 解码异常并返回 null，这里再加一层兜底：
            // 它是可选集成的边界，任何意外都不该把核心的 tick 打断。
            key = type.loadKeyFromTag(registries, tag);
        } catch (RuntimeException unexpected) {
            key = null;
        }
        if (key == null) {
            // 频道在、但 key 解不出来（对方改了 codec）：同样按「不支持」处理。
            unsupported = true;
            return null;
        }
        // 解码出来的必须是「我们查到的那个频道」的 key，且确实是 FE 那一个：
        // 频道 id 相同但 codec 被换掉、或解出的是 GTEU 等同频道里的别的能量类型，
        // 都会让 insert 落到错误的地方 —— 一律按不支持处理，安静退化。
        if (key.getType() != type || !FE_KEY_ID.equals(key.getId())) {
            unsupported = true;
            return null;
        }
        cached = key;
        return key;
    }

    /**
     * 一次频道查找的三种结局。
     *
     * <p>必须把「AE2 还没初始化」与「频道确实没注册」分开：前者下一次 tick 会成功，
     * 后者永远失败。混成一个 {@code null} 会让核心在启动初期就把集成永久判死。</p>
     */
    private enum LookupState {
        /** 找到频道。 */
        FOUND,
        /** 注册表可用，但里面没有 {@code appflux:flux}（没装 Applied Flux，或它改了 id）。 */
        ABSENT,
        /** AE2 尚未初始化，注册表还取不到 —— 此刻无法下结论。 */
        NOT_READY
    }

    private record Lookup(LookupState state, @Nullable AEKeyType type) {
        static Lookup found(AEKeyType type) {
            return new Lookup(LookupState.FOUND, type);
        }

        static Lookup absent() {
            return new Lookup(LookupState.ABSENT, null);
        }

        static Lookup notReady() {
            return new Lookup(LookupState.NOT_READY, null);
        }
    }

    /**
     * 按 id 找存储频道。
     *
     * <p>用 {@link AEKeyTypes#getAll()} 逐个比 id 而不是 {@code get(id)}：后者在未注册时
     * 抛异常，而「没装 Applied Flux」是<b>完全正常</b>的整合包状态，不该用异常表达。
     * 集合规模是个位数，这个遍历的代价只在首次解析时付一次。</p>
     */
    private static Lookup lookupType() {
        Set<AEKeyType> types;
        try {
            types = AEKeyTypes.getAll();
        } catch (RuntimeException notInitialized) {
            // "AE2 isn't initialized yet." —— 注册表还没装好，本次不作结论。
            return Lookup.notReady();
        }
        for (AEKeyType type : types) {
            if (FLUX_TYPE_ID.equals(type.getId())) {
                return Lookup.found(type);
            }
        }
        return Lookup.absent();
    }
}
