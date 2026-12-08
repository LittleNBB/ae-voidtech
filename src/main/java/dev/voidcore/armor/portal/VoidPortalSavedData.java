package dev.voidcore.armor.portal;

import dev.voidcore.VoidCore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 已固定门对的<b>世界存档</b>（SavedData）。
 *
 * <h2>为什么用 SavedData 而不是 PlayerData / Attachment</h2>
 *
 * <p>门对属于<b>世界</b>而不属于玩家：它占着世界里的两个位置，别的玩家要能看到门体，
 * 玩家下线后门在未固定时才该消失。挂在存档级 SavedData 上的好处是：</p>
 * <ul>
 *   <li><b>跨维度唯一</b>：两端必须同维度，但不同玩家可能在主世界/下界各有一对。
 *       存在 overworld 的 data storage 里（与 {@code Raids} 同一个位置），
 *       所有维度的服务端都能读到同一份；</li>
 *   <li><b>只在固定后落盘</b>：未固定门对根本不进这个类（见 {@link VoidPortalService}），
 *       所以存档里不会有「玩家随手开一下就永久留着」的垃圾；</li>
 *   <li><b>不跟着物品走</b>：拆掉胸甲不该让世界里的门消失一半 —— 是否消失由
 *       {@link VoidPortalService} 的所有权检查决定，而不是物品数据决定。</li>
 * </ul>
 *
 * <h2>为什么按玩家分槽（每玩家最多一对）</h2>
 *
 * <p>用 {@code Map<UUID, Pair>} 而不是 {@code List<Pair>}：上限从「调用方记得检查」
 * 变成「数据结构上不可能超过 1」。这就是「每名玩家最多一对」这条规则的实现位置，
 * 而不是散落在命令、网络包、tick 三处各判一次。</p>
 *
 * <h2>写后必须 setDirty</h2>
 *
 * <p>{@code computeIfAbsent} 返回的是<b>活引用</b>，改它之后不调 {@link #setDirty()}
 * 就不会被写盘 —— 这个坑参考实现里踩过（{@code PhaseArmorVaultSavedData} 的注释）。
 * 所以本类的每个写方法结尾都调 {@code setDirty()}。</p>
 */
public final class VoidPortalSavedData extends SavedData {

    /** 存档文件名（{@code <world>/data/voidcore_portal_pairs.dat}）。 */
    public static final String DATA_NAME = "voidcore_portal_pairs";

    private final Map<UUID, VoidPortalPair> byOwner = new HashMap<>();

    public static VoidPortalSavedData create() {
        return new VoidPortalSavedData();
    }

    /** {@link SavedData.Factory}：构造空表 + 从 NBT 反序列化。 */
    public static SavedData.Factory<VoidPortalSavedData> factory() {
        return new SavedData.Factory<>(VoidPortalSavedData::create, VoidPortalSavedData::load);
    }

    /**
     * 从服务端取（必要时创建）。
     *
     * <p>固定用 {@code overworld()}：门对是跨维度的世界事实，
     * 挂在某个玩家当前所在维度的 storage 上会导致「去下界后看不到主世界的门」。</p>
     */
    public static VoidPortalSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
    }

    private static VoidPortalSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        VoidPortalSavedData data = new VoidPortalSavedData();
        ListTag list = tag.getList("pairs", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            VoidPortalPair pair = VoidPortalPair.load(list.getCompound(i), registries);
            if (pair == null) {
                // 坏一条就丢一条：整体抛异常会让整个存档读不出来，那比少一对门严重得多。
                VoidCore.LOGGER.warn("[voidcore] 丢弃一条无法解析的虚空传送门存档（index={}）", i);
                continue;
            }
            data.byOwner.put(pair.owner(), pair);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (VoidPortalPair pair : this.byOwner.values()) {
            list.add(pair.save());
        }
        tag.put("pairs", list);
        return tag;
    }

    // =========================================================================
    // 读写
    // =========================================================================

    /** 该玩家已固定的门对；没有返回 {@code null}。 */
    @Nullable
    public VoidPortalPair get(UUID owner) {
        return owner == null ? null : this.byOwner.get(owner);
    }

    /** 是否有任何玩家固定了门对（渲染端用来决定要不要查表）。 */
    public int size() {
        return this.byOwner.size();
    }

    /** 全部已固定门对的只读快照。 */
    public List<VoidPortalPair> all() {
        return List.copyOf(new ArrayList<>(this.byOwner.values()));
    }

    /**
     * 写入/替换该玩家的门对（天然保证每玩家最多一对），并把对端写盘标记置脏。
     *
     * <p>替换而不是叠加是刻意的：玩家再固定一次新的一对，旧的那对就该消失
     * （否则「最多一对」只在顺序上成立，累计起来还是多对）。</p>
     */
    public void put(VoidPortalPair pair) {
        if (pair == null) {
            return;
        }
        this.byOwner.put(pair.owner(), pair.withFixed(true));
        setDirty();
    }

    /** 删除该玩家的门对，返回被删掉的那一对（没有则 {@code null}）。 */
    @Nullable
    public VoidPortalPair remove(UUID owner) {
        if (owner == null) {
            return null;
        }
        VoidPortalPair removed = this.byOwner.remove(owner);
        if (removed != null) {
            setDirty();
        }
        return removed;
    }

    /** 清空全部（服务器停止时不用，但命令/测试需要）。 */
    public void clear() {
        if (this.byOwner.isEmpty()) {
            return;
        }
        this.byOwner.clear();
        setDirty();
    }
}
