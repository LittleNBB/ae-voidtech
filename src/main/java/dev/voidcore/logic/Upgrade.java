package dev.voidcore.logic;

import java.util.List;

/**
 * 一条升级线的静态定义（PLAN §5.5，字段名是定稿契约，C 环不得改）。
 *
 * @param id       "bandwidth" | "contact" | "output" | "idle" | "module"
 * @param maxLevel 最大等级
 * @param costs    {@code costs.get(level)} = 从 {@code level} 升到 {@code level + 1} 所需材料；{@code size() == maxLevel}
 */
public record Upgrade(String id, int maxLevel, List<UpgradeCost> costs) {

    /** 名称 lang key（升级列表标题），例如 {@code voidcore.upgrade.bandwidth}。 */
    public String nameKey() {
        return "voidcore.upgrade." + id;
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
