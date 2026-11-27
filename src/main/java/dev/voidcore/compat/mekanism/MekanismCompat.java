package dev.voidcore.compat.mekanism;

import dev.voidcore.blockentity.PowerCoreBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

/**
 * Mekanism 软依赖的**唯一门面**（M2-001-C2 / SIDE_CONFIG_DESIGN §2.4 第 3 层 / AD-7）。
 *
 * <p><b>这是主代码 Contact 到的唯一一个 Mekanism 相关类</b>，而它的公开方法签名里
 * <b>没有任何 Mekanism 类型</b>（只有 {@link RegisterCapabilitiesEvent} /
 * {@link BlockEntityType} 这些 NeoForge / MC 类型）。真正的 Mekanism 代码被推到
 * {@link MekanismCapabilityRegistrar} 与 {@link MekanismChemicalHandler} 里。</p>
 *
 * <p><b>为什么必须这样分层</b>：Mekanism 是 {@code compileOnly}，运行期<b>可能不存在</b>。
 * 如果本类在类加载时就解析 Mekanism 类型（例如把 {@code IChemicalHandler} 写进字段、
 * 方法签名或 implements 列表），那么没装 Mekanism 的整合包里，
 * {@code ModCapabilities} 一调到本类就会抛 {@link NoClassDefFoundError} —— 整个模组加载失败。
 * 现在本类的字节码只在 <b>方法体内</b>引用 {@code MekanismCapabilityRegistrar}，
 * 而那个方法体又在 {@link #isAvailable()} 为真之后才执行，JVM 的惰性解析保证
 * 没装 Mekanism 时那两个类<b>永远不会被加载</b>。</p>
 *
 * <p>换来的行为（与 §2.4 的裁决表一致）：</p>
 * <ul>
 *   <li>没装 Mekanism：{@link #isAvailable()} 为 {@code false}，化学品能力永不注册，
 *       化学品升级节点在 GUI 里被过滤掉，其余功能完全正常；</li>
 *   <li>装了 Mekanism：{@code chemical_input} 解锁后，INPUT 面额外暴露
 *       {@code Capabilities.CHEMICAL}，管道可把化学品/核废料灌进核心。</li>
 * </ul>
 */
public final class MekanismCompat {

    /** Mekanism 的 modid（{@code ModList#isLoaded} 的唯一依据，不要拼错大小写之外的任何东西）。 */
    public static final String MOD_ID = "mekanism";

    private MekanismCompat() {
    }

    /**
     * 运行期探测：有没有装 Mekanism。
     *
     * <p>只查 {@link ModList}，不触碰任何 Mekanism 类，所以客户端/服务端都可安全调用
     * （GUI 用它决定要不要显示 {@code chemical_input} 节点）。</p>
     */
    public static boolean isAvailable() {
        ModList modList = ModList.get();
        return modList != null && modList.isLoaded(MOD_ID);
    }

    /**
     * 注册化学品输入能力（只在 {@code ModCapabilities#register} 里调一次）。
     *
     * <p><b>调用约定</b>：调用方**不需要**自己包 {@code if (isLoaded("mekanism"))} ——
     * 判定在这里做，且必须在触碰 {@link MekanismCapabilityRegistrar} 之前做。
     * 一旦这行提前，没装 Mekanism 的整合包会直接崩在类加载阶段。</p>
     *
     * @param event 能力注册事件（NeoForge 的 {@code RegisterCapabilitiesEvent}）
     * @param type  发电核心的方块实体类型
     */
    public static void registerChemical(RegisterCapabilitiesEvent event, BlockEntityType<PowerCoreBlockEntity> type) {
        if (event == null || type == null) {
            return;
        }
        if (!isAvailable()) {
            return;   // ← 必须在这里返回：下一行的类在没装 Mekanism 时不可解析
        }
        // 注意：本行是**方法体内的**引用，JVM 到执行到这里才解析 MekanismCapabilityRegistrar，
        // 从而连带解析 mekanism.* —— 这就是「类隔离」的实现方式，不要把它提到字段/签名上。
        MekanismCapabilityRegistrar.register(event, type);
    }
}
