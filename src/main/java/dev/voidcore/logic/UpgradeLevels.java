package dev.voidcore.logic;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/**
 * 升级等级表：节点 ID → 等级（SAVE_MIGRATION_CONTRACT §2.1）。
 *
 * <p><b>为什么不继续用 {@code int[]}</b>：旧的 {@code levels[]} 用下标当身份，只能追加在末尾，
 * 插入/重排节点就会把玩家已买的等级错位到别的节点上（{@code UpgradeTree} 为此写了三遍警告）。
 * 改用 {@link ResourceLocation} 当键之后，节点表怎么排序都不影响已存等级，
 * 这是 AD-16 的 DAG 模型能落地的前提。</p>
 *
 * <p><b>本类只做「MC 类型 ↔ 纯数据」的转换</b>：真正的逻辑（迁移顺序表、边界清洗、
 * 增删查）都在 {@link UpgradeLevelData} 里，那一层零 Minecraft 依赖、可以被纯 JUnit 覆盖。
 * 这样拆的理由见 {@link UpgradeLevelData} 的类注释 —— 一句话：**迁移正确性必须能离线验证**。</p>
 *
 * <p><b>线程模型</b>：本类不是线程安全的，也不打算做成线程安全的 —— 它只持有服务端线程里
 * 一个 BE 的等级。需要跨线程传递时用 {@link #copy()}。</p>
 */
public final class UpgradeLevels {

    /** 纯数据层（本类的唯一状态）。 */
    private final UpgradeLevelData data;

    private UpgradeLevels(UpgradeLevelData data) {
        this.data = data;
    }

    /** 空表：新核心的初始状态，也是 {@code UpgradeTree.newLevels()} 的替代品（§3.2）。 */
    public static UpgradeLevels empty() {
        return new UpgradeLevels(UpgradeLevelData.empty());
    }

    // ---- 查询与写入（全部委托给 UpgradeLevelData）------------------------------------------

    /**
     * 该节点的等级；不存在或 {@code null} 返回 0（§2.1）。
     *
     * <p>{@code null} 回 0 而不是抛：读路径是「显示类」路径（GUI 每帧逐节点取等级），
     * 一个未知 id 传进来最坏应该是显示 0 级，而不是让渲染线程炸掉。
     * 写路径相反，见 {@link #setLevel}。</p>
     */
    public int levelOf(ResourceLocation id) {
        return this.data.levelOf(id == null ? null : id.toString());
    }

    /** 是否已解锁（level ≥ 1）。 */
    public boolean isUnlocked(ResourceLocation id) {
        return this.data.isUnlocked(id == null ? null : id.toString());
    }

    /**
     * 设置等级；{@code level <= 0} 时移除该键（§2.1）。
     *
     * <p>{@code null} id 抛 {@link NullPointerException}（与 {@link #levelOf} 相反）：
     * 写路径上的 {@code null} 只可能来自程序错误（节点 id 拼错、{@code idOf} 返回 null 没判）。
     * 静默忽略会让「玩家付了材料但等级没进存档」变成一个查不出来的 bug。</p>
     */
    public void setLevel(ResourceLocation id, int level) {
        Objects.requireNonNull(id, "id");
        this.data.setLevel(id.toString(), level);
    }

    /**
     * 只读视图（§2.1）。
     *
     * <p><b>返回活视图而不是快照</b>：这个方法会被 GUI 每帧逐节点调用，
     * 每次复制都会分配一张新表，属于纯浪费；调用方本来只需要「看一眼」。
     * 代价是不允许在遍历期间 {@link #setLevel}，需要留存的场合请用 {@link #copy()}。</p>
     */
    public Map<ResourceLocation, Integer> asMap() {
        Map<ResourceLocation, Integer> view = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : this.data.asMap().entrySet()) {
            ResourceLocation id = ResourceLocation.tryParse(e.getKey());
            // 非法键在 load 阶段已被挡掉；这里再判一次是为了「手改 NBT 塞了坏键」时不崩。
            if (id != null) {
                view.put(id, e.getValue());
            }
        }
        return java.util.Collections.unmodifiableMap(view);
    }

    /** 独立副本。 */
    public UpgradeLevels copy() {
        return new UpgradeLevels(this.data.copy());
    }

    /** 表是否为空。 */
    public boolean isEmpty() {
        return this.data.isEmpty();
    }

    // ---- 存档（§2.2 / §2.3 / §2.4 / §2.5）----------------------------------------------

    /**
     * 写档：**只写** {@code "upg2"}（§2.5），返回的 tag 里正好一个键。
     *
     * <p>返回「含 {@code upg2} 的父 tag」而不是内层 map，是为了与 {@link #load(CompoundTag)}
     * 对称：{@code load(save())} 能原样往返。调用方把它并进 BE 的 tag 即可。</p>
     */
    public CompoundTag save() {
        CompoundTag inner = new CompoundTag();
        for (Map.Entry<String, Integer> e : this.data.asMap().entrySet()) {
            // 键用完整写法 namespace:path（§2.2）：存档必须自带命名空间，否则会撞车。
            inner.putInt(e.getKey(), e.getValue());
        }
        CompoundTag root = new CompoundTag();
        root.put(UpgradeLevelData.NBT_NEW, inner);
        return root;
    }

    /**
     * 读档，按 §2.3 的三分支：
     * 有 {@code "upg2"} → 读新格式；只有 {@code "upg"} → 按 §2.4 迁移；都没有 → {@link #empty()}。
     *
     * <p>新格式里非法的 id / 非正等级一律跳过：节点可能来自更高版本（玩家降级）、
     * 或存档被手改。跳过而不是抛异常，是因为读档崩掉等于世界打不开。</p>
     */
    public static UpgradeLevels load(CompoundTag tag) {
        if (tag == null) {
            return empty();
        }
        if (tag.contains(UpgradeLevelData.NBT_NEW, Tag.TAG_COMPOUND)) {
            CompoundTag inner = tag.getCompound(UpgradeLevelData.NBT_NEW);
            // 容错：若调用方把 save() 的返回值整个再 put 一层（多套了一次 upg2），
            // 这里下沉一层再读，避免整份等级被静默清零。
            if (inner.contains(UpgradeLevelData.NBT_NEW, Tag.TAG_COMPOUND)) {
                inner = inner.getCompound(UpgradeLevelData.NBT_NEW);
            }
            return fromTag(inner);
        }
        if (tag.contains(UpgradeLevelData.NBT_LEGACY, Tag.TAG_INT_ARRAY)) {
            return new UpgradeLevels(
                    UpgradeLevelData.migrateLegacy(tag.getIntArray(UpgradeLevelData.NBT_LEGACY)));
        }
        return empty();
    }

    /**
     * 从核心物品携带的等级字段恢复。物品只传递 {@code upg2} 内层 tag 与旧 {@code upg} 数组，
     * 这里将它们交给与 BE 存档相同的解码路径，保持新格式优先和旧格式迁移规则一致。
     */
    public static UpgradeLevels loadFromItem(CompoundTag levelsNew, int[] legacyLevels) {
        CompoundTag wrapper = new CompoundTag();
        if (levelsNew != null) {
            wrapper.put(UpgradeLevelData.NBT_NEW, levelsNew);
        }
        if (legacyLevels != null) {
            wrapper.putIntArray(UpgradeLevelData.NBT_LEGACY, legacyLevels);
        }
        return load(wrapper);
    }

    /** 读新格式的内层 tag；非法键/非正等级由 {@link UpgradeLevelData#fromRawMap} 统一过滤。 */
    private static UpgradeLevels fromTag(CompoundTag inner) {
        Map<String, Integer> raw = new LinkedHashMap<>();
        for (String key : inner.getAllKeys()) {
            raw.put(key, inner.getInt(key));
        }
        return new UpgradeLevels(UpgradeLevelData.fromRawMap(raw));
    }

    /** 调试用；顺序稳定（LinkedHashMap），便于日志里对比迁移前后的表。 */
    @Override
    public String toString() {
        return "UpgradeLevels" + this.data.asMap();
    }
}
