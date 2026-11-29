package dev.voidcore.logic;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 升级等级表的**纯数据层**：只有「ID 字符串 → 等级」的映射，零 Minecraft 依赖。
 *
 * <p><b>为什么把这一层单独拆出来</b>：{@link UpgradeLevels} 的 NBT 编解码要用
 * {@code CompoundTag} / {@code ResourceLocation}，而测试环境加载这些类需要
 * NeoForge 的测试运行时（会连带启动 FML、要求 AE2 硬依赖、还有类加载器隔离问题）。
 * 把纯逻辑抽到这里之后，**存档迁移的正确性可以只用 JDK + JUnit 验证** ——
 * 而迁移正确性恰恰是这次改动最需要锁死的部分。</p>
 *
 * <p>分工：</p>
 * <ul>
 *   <li>本类：ID 字符串 ↔ 等级，迁移顺序表，边界清洗（负值/0/非法键）</li>
 *   <li>{@link UpgradeLevels}：把本类的 {@code Map<String,Integer>} 与
 *       {@code CompoundTag} 互转，并持有 {@code ResourceLocation} 键的视图</li>
 * </ul>
 *
 * <p><b>ID 用字符串而不是 ResourceLocation</b>：这是本类能脱离 MC 的关键。
 * 字符串的合法性检查放宽到「非空且含 ':'」，因为严格的 {@code ResourceLocation.tryParse}
 * 规则属于 MC 侧；非法 ID 在 {@link UpgradeLevels#load} 里会被真正的解析器挡掉。</p>
 */
public final class UpgradeLevelData {

    /**
     * 旧 {@code int[]} 的下标 → 节点 id，**顺序即迁移语义**。
     *
     * <p><b>这是历史事实，不是当前节点表</b>：它记录的是「旧存档写档那一刻的节点顺序」。
     * 一旦 {@code UpgradeTree} 按 DAG 重排，从它推导就会把老档迁错。
     * 因此这里写死字符串字面量，**不引用 {@code UpgradeTree}**（引用它就把本类拽回 MC 依赖了）。
     * 数组字面量的下标就是旧下标，刻意不做任何排序/查找。</p>
     *
     * <p>与 {@code docs/design/SAVE_MIGRATION_CONTRACT.md} §2.4 的映射表逐条对应。
     * 新增节点**不得**改动本数组 —— 旧存档里没有它们。</p>
     */
    public static final String[] LEGACY_ORDER = {
            "voidcore:bandwidth",        // 0
            "voidcore:contact",          // 1
            "voidcore:output",           // 2
            "voidcore:idle",             // 3
            "voidcore:module",           // 4
            "voidcore:ae_extract",       // 5
            "voidcore:fluid_input",      // 6
            "voidcore:chemical_input",   // 7
            "voidcore:nuclear_input"     // 8
    };

    /** 旧格式的键（{@code int[]}）。 */
    public static final String NBT_LEGACY = "upg";

    /** 新格式的键（ID 字符串 → int）。 */
    public static final String NBT_NEW = "upg2";

    /** 表：ID 字符串 → 等级。{@link LinkedHashMap} 保证写出顺序稳定，便于存档 diff。 */
    private final Map<String, Integer> levels;

    private UpgradeLevelData(Map<String, Integer> levels) {
        this.levels = levels;
    }

    /** 空表。 */
    public static UpgradeLevelData empty() {
        return new UpgradeLevelData(new LinkedHashMap<>());
    }

    /**
     * 从「ID → 等级」的原始映射建表，**过滤掉非法项**。
     *
     * <p>过滤规则（对应契约 §2.3 的容错要求）：</p>
     * <ul>
     *   <li>{@code null} 键 → 丢弃</li>
     *   <li>空字符串 / 不含 {@code ':'} → 丢弃（不是合法的命名空间写法）</li>
     *   <li>等级 {@code <= 0} → 丢弃（表的不变式是「只含 ≥ 1」）</li>
     * </ul>
     */
    public static UpgradeLevelData fromRawMap(Map<String, Integer> raw) {
        UpgradeLevelData result = empty();
        if (raw == null) {
            return result;
        }
        for (Map.Entry<String, Integer> e : raw.entrySet()) {
            String id = e.getKey();
            Integer level = e.getValue();
            if (id == null || id.isEmpty() || id.indexOf(':') < 0) {
                continue;
            }
            if (level == null || level <= 0) {
                continue;
            }
            result.levels.put(id, level);
        }
        return result;
    }

    /**
     * 旧 {@code int[]} → 新表（契约 §2.4）。
     *
     * <p><b>顺序怎么保证</b>：只按 {@link #LEGACY_ORDER} 的下标循环 ——
     * 旧数组的语义就是「下标 = 节点」，所以下标 i 的等级只能落到 {@code LEGACY_ORDER[i]}。
     * 这里没有按 id 查表、没有排序、没有集合迭代。</p>
     *
     * <p>越界：{@code i < min(raw.length, 9)}。短数组缺的项视为 0，长数组多出的部分忽略。
     * 负等级（损坏存档）丢弃，免得流进公式。</p>
     */
    public static UpgradeLevelData migrateLegacy(int[] raw) {
        UpgradeLevelData result = empty();
        if (raw == null) {
            return result;
        }
        int limit = Math.min(raw.length, LEGACY_ORDER.length);
        for (int i = 0; i < limit; i++) {
            if (raw[i] > 0) {
                result.levels.put(LEGACY_ORDER[i], raw[i]);
            }
        }
        return result;
    }

    /** 该 ID 的等级；不存在返回 0。{@code null} 也返回 0（读路径容错）。 */
    public int levelOf(String id) {
        if (id == null) {
            return 0;
        }
        Integer level = this.levels.get(id);
        return level == null ? 0 : level;
    }

    /** 是否已解锁（等级 ≥ 1）。 */
    public boolean isUnlocked(String id) {
        return levelOf(id) >= 1;
    }

    /**
     * 设置等级；{@code <= 0} 时移除。
     *
     * <p>{@code null} 或空 id 抛 {@link IllegalArgumentException}：写路径上的空 id
     * 只可能是程序错误，静默忽略会让「付了材料但等级没进存档」变成查不出的 bug。</p>
     */
    public void setLevel(String id, int level) {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("node id must not be null or empty");
        }
        if (level <= 0) {
            this.levels.remove(id);
        } else {
            this.levels.put(id, level);
        }
    }

    /** 只读视图（活视图，遍历期间不要改）。 */
    public Map<String, Integer> asMap() {
        return java.util.Collections.unmodifiableMap(this.levels);
    }

    /** 独立副本。 */
    public UpgradeLevelData copy() {
        return new UpgradeLevelData(new LinkedHashMap<>(this.levels));
    }

    /** 表是否为空（没有任何已解锁节点）。 */
    public boolean isEmpty() {
        return this.levels.isEmpty();
    }

    /** 已解锁节点数。 */
    public int size() {
        return this.levels.size();
    }

    @Override
    public String toString() {
        return "UpgradeLevelData" + this.levels;
    }
}
