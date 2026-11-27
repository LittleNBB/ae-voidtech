package dev.voidcore.logic;

import java.util.List;
import net.minecraft.world.item.ItemStack;

/**
 * 一级升级的材料需求（PLAN §5.5）。
 *
 * <p>只用 item + count：{@code ItemStack} 里 {@code getCount()} 是需求量，
 * **禁止**依赖 NBT / 数据组件做判定（便于背包与 ME 网络两种支付通道共用）。</p>
 *
 * <p>为什么单独一个文件：PLAN §8 把两个 record 都写在 {@code logic/Upgrade.java}，
 * 但 Java 一个文件只能有一个 public 顶层类型；若降级为包私有，
 * {@code dev.voidcore.menu} / {@code dev.voidcore.client} 将无法调用 {@link #items()}。
 * 因此拆成独立 public record，API 与 PLAN §5.5 完全一致。</p>
 */
public record UpgradeCost(List<ItemStack> items) {

    public UpgradeCost {
        items = List.copyOf(items);
    }

    /** 空需求（例如 M2 里只靠前置条件解锁的节点）。 */
    public static UpgradeCost free() {
        return new UpgradeCost(List.of());
    }
}
