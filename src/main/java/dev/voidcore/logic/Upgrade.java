package dev.voidcore.logic;

import java.util.List;

/**
 * 一条升级线的静态定义（PLAN §5.5，字段名是定稿契约，C 环不得改）。
 *
 * @param id       "bandwidth" | "contact" | "output" | "idle" | "module"
 * @param maxLevel 最大等级
 * @param costs    {@code costs.get(level)} = 从 {@code level} 升到 {@code level + 1} 所需材料；{@code size() == maxLevel}
 * @param enabled  是否参与购买与效果计算（数据驱动迁移新增）
 * @param displayNameKey 显示名 lang key（数据驱动迁移新增）；{@code null} 时回落到 {@link #nameKey()}
 *
 * <p><b>M2-020（第 5 步迁移）</b>：{@code enabled} 与 {@code displayNameKey} 是数据驱动改造加的。
 * 迁移前「哪些节点不可购买」由 {@code UpgradeTree.isLocked} 里的硬编码 id 判断
 * （{@code IDLE} / {@code MODULE}）；现在这个信息来自数据包的 {@code enabled} 字段，
 * 所以必须能带到 {@code Upgrade} 上，否则业务层还得去认识那两个 id。</p>
 */
public record Upgrade(String id, int maxLevel, List<UpgradeCost> costs,
                      boolean enabled, String displayNameKey) {

    /**
     * 兼容构造器：旧调用方（无 enabled / 无自定义显示名）仍可用三元签名。
     *
     * <p>默认 {@code enabled = true}，因为迁移前除了 {@code idle} / {@code module}
     * 之外都是可购买的；那两个节点在数据包里会被标成 {@code enabled = false}。</p>
     */
    public Upgrade(String id, int maxLevel, List<UpgradeCost> costs) {
        this(id, maxLevel, costs, true, null);
    }

    /** 数据驱动层构造入口。 */
    public static Upgrade of(String id, int maxLevel, List<UpgradeCost> costs,
                             boolean enabled, String displayNameKey) {
        return new Upgrade(id, maxLevel, costs, enabled, displayNameKey);
    }

    /**
     * 名称 lang key（升级列表标题），例如 {@code voidcore.upgrade.bandwidth}。
     *
     * <p>数据包提供了 {@code displayNameKey} 时优先用它 —— 那条路径允许数据包作者
     * 自己决定文案 key，不必受「{@code voidcore.upgrade.<id>}」这个约定约束。</p>
     */
    public String nameKey() {
        return displayNameKey != null && !displayNameKey.isEmpty()
                ? displayNameKey
                : "voidcore.upgrade." + id;
    }

    /** 某一级的原理文本 lang key（level 从 1 起），例如 {@code voidcore.upgrade.bandwidth.1}。 */
    public String principleKey(int level) {
        return "voidcore.upgrade." + id + "." + level;
    }

    /**
     * 从 {@code currentLevel} 升到下一级的材料；已满级或数据不完整时返回 {@code null}。
     *
     * <p>调用方（{@code PowerCoreBlockEntity#tryUpgrade} / GUI）据此判「已满级」。</p>
     */
    public UpgradeCost nextCost(int currentLevel) {
        if (currentLevel < 0 || currentLevel >= maxLevel || currentLevel >= costs.size()) {
            return null; // 满级：由 PowerCoreBlockEntity#tryUpgrade 发 voidcore.msg.upgrade.max（S5 已接）
        }
        return costs.get(currentLevel);
    }
}
