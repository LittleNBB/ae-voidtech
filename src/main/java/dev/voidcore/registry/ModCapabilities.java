package dev.voidcore.registry;

import appeng.api.AECapabilities;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

/**
 * 能力注册（PLAN §6.1D / §6.5）。仅在 mod 事件总线上注册一次（{@code VoidCore} 构造函数里挂的）。
 *
 * <p>M1 只注册一样东西：让 AE2 的线缆能找到我们的网格节点宿主
 * （{@code AECapabilities.IN_WORLD_GRID_NODE_HOST}，类型是
 * {@code BlockCapability<IInWorldGridNodeHost, Void>}）。</p>
 *
 * <p><b>为什么必须自己注册</b>（PLAN §6.1D）：AE2 的 {@code appeng.init.InitCapabilityProviders}
 * 只给<strong>它自己的</strong>方块实体类型注册这个能力；{@code PowerCoreBlockEntity} 继承了
 * {@code AENetworkedBlockEntity} 但类型是新的，不注册就永远查不到宿主 → 线缆连不上。
 * 反过来，重复注册同一对 (能力, BE 类型) 会崩在 “capability provider already registered”，
 * 所以这里**只注册我们这一个类型**（PLAN §10.3 U1：若实机报冲突，说明 AE2 已替我们注册，删掉这行即可）。</p>
 */
public final class ModCapabilities {

    private ModCapabilities() {
    }

    public static void register(RegisterCapabilitiesEvent event) {
        // (be, side) -> be：PowerCoreBlockEntity 经 AENetworkedBlockEntity 已实现
        // IGridConnectedBlockEntity（其父接口即 IInWorldGridNodeHost），所以直接返回自身。
        // 侧向（side）不影响网格连接：AE2 自己会按 cable connection type 决定可连面。
        event.registerBlockEntity(
                AECapabilities.IN_WORLD_GRID_NODE_HOST,
                ModBlockEntities.POWER_CORE.get(),
                (be, side) -> be);

        // Slice 1：把核心的输入槽暴露成标准 IItemHandler，管道/漏斗可以往里推燃料。
        // 槽容量 = 吞吐上限，每 tick 开头被吞空，所以“能塞多少”天然就是“每秒能喂多少”的节奏限制。
        // Slice 3 会按面过滤（只有 INPUT 面暴露）；Slice 1 先对所有非空 face 暴露。
        event.registerBlockEntity(
                Capabilities.ItemHandler.BLOCK,
                ModBlockEntities.POWER_CORE.get(),
                (be, side) -> {
                    if (side == null) {
                        return null;   // 无面查询（“任意面”）不暴露，避免和 Slice 3 的分面语义混淆
                    }
                    return be.getInputHandler();
                });

        // 注意：**不要**注册 Capabilities.EnergyStorage.BLOCK / ME_STORAGE：
        // 核心不对外提供 AE 存储（PLAN §6.2：只注入、不存储）；FE 能力是 M2 兼容卡的活（§6.5）。
    }
}
