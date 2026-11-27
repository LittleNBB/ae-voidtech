package dev.voidcore.registry;

import appeng.api.AECapabilities;
import dev.voidcore.compat.mekanism.MekanismCompat;
import dev.voidcore.logic.SideMode;
import dev.voidcore.logic.UpgradeTree;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

/**
 * 能力注册（PLAN §6.1D / §6.5）。仅在 mod 事件总线上注册一次（{@code VoidCore} 构造函数里挂的）。
 *
 * <p>现有三项：① 让 AE2 的线缆能找到我们的网格节点宿主
 * （{@code AECapabilities.IN_WORLD_GRID_NODE_HOST}，类型是
 * {@code BlockCapability<IInWorldGridNodeHost, Void>}）；② 输入槽的 {@code Capabilities.ItemHandler.BLOCK}；
 * ③ M2 的 {@code Capabilities.EnergyStorage.BLOCK}（FE 出口）。</p>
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
        //
        // M2-001-C1（SIDE_CONFIG_DESIGN §2.1 / §3.1）：**只有配置成 INPUT 的面**才暴露。
        //   - side == null（无面查询）→ null：分面语义下没有确定答案，保守不暴露；
        //   - 该面 != INPUT → null（DISABLED 不参与 I/O，FE_OUTPUT 面是能量出口，不该被塞物品）。
        // 这里的判定必须在**每次 provider 调用**时做（不能缓存），因为面配置可在运行期改变；
        // BE#cycleSideMode 会 invalidateCapabilities，让邻居缓存失效后重新走到这里。
        event.registerBlockEntity(
                Capabilities.ItemHandler.BLOCK,
                ModBlockEntities.POWER_CORE.get(),
                (be, side) -> side != null && be.getSideMode(side) == SideMode.INPUT
                        ? be.getInputHandler()
                        : null);

        // M2-001-B（FE_OUTPUT_DESIGN §2.2 / §5.1）：把核心暴露成标准 FE 储能，等对方来抽（AD-2b
        // 「暴露接口，不主动推送」）。方向是单向输出：receiveEnergy 恒 0、canReceive 恒 false。
        //
        // M2-001-C1（SIDE_CONFIG_DESIGN §3.1 / §3.2）：**只有配置成 FE_OUTPUT 的面**才暴露。
        //   - side == null → null（§3.1 明确要求：避免同一块核心被一个「无面」查询同时抽两次）；
        //   - 该面 != FE_OUTPUT → null。
        //
        // 「有没有插入兼容卡」这一层**仍然下沉在 FeEnergyHandler 内部**（§3.2：插卡是总开关，
        // 面配置是细分开关，两者 AND）。刻意**不**在这里再判 hasCompatCard()：
        // 若按插卡与否返回 null，邻居会把 null 缓存下来，直到它自己重新查询才更新 ——
        // 表现就是「插了卡要等一会儿才认」。面配置的变化有 invalidateCapabilities 兜底，
        // 而卡的变化（拔插）由 FeEnergyHandler.canExtract()/extractEnergy() 直接拦住，无需重查。
        //
        // 注意：AE2 自家 ForgeEnergyAdapter 是反过来的（canReceive=true / canExtract=false），
        // 我们是发电方，契约相反，不要照抄它的可达性判断。
        event.registerBlockEntity(
                Capabilities.EnergyStorage.BLOCK,
                ModBlockEntities.POWER_CORE.get(),
                (be, side) -> side != null && be.getSideMode(side) == SideMode.FE_OUTPUT
                        ? be.getFeHandler()
                        : null);

        // M2-001-C2（SIDE_CONFIG_DESIGN §2.4 第 2 层）：流体输入。NeoForge 内置能力，无额外依赖。
        //
        // 三道门禁 AND（与物品同一套，见 §2.1 / §2.4）：
        //   ① side != null（无面查询不暴露，避免被一个「任意面」查询重复计数）；
        //   ② 该面是 INPUT（DISABLED / FE_OUTPUT 都不收物质）；
        //   ③ fluid_input 已解锁（**解锁项是硬门禁**，不是「有没有暴露」的附加条件 ——
        //      未解锁时连槽都不该被邻居看到）。
        //
        // 注意这里**不**判 hasCompatCard()：卡管的是能量出口（AE↔FE），与物质输入无关。
        event.registerBlockEntity(
                Capabilities.FluidHandler.BLOCK,
                ModBlockEntities.POWER_CORE.get(),
                (be, side) -> side != null
                        && be.getSideMode(side) == SideMode.INPUT
                        && be.isUnlocked(UpgradeTree.FLUID_INPUT)
                        ? be.getFluidHandler()
                        : null);

        // M2-001-C2（§2.4 第 3 层）：化学品 / 核废料输入 —— **Mekanism 软依赖**（AD-7）。
        //
        // 能力本身由 Mekanism 提供（mekanism.common.capabilities.Capabilities.CHEMICAL），
        // 属于 compileOnly：运行期可能整个不存在。所以注册被推进 MekanismCompat 门面里，
        // 由它在**运行期**判断 ModList.isLoaded("mekanism")，为真才去触碰 Mekanism 的类。
        //
        // 本方法所在的主代码因此**零 import mekanism.***：上面这行只出现 NeoForge 的
        // RegisterCapabilitiesEvent 与我们自己的 BlockEntityType，方法签名也零 Mekanism 类型。
        // ⛔ 不要把 anything mekanism 的类名写进本文件 —— 那会让没装 Mekanism 的整合包
        //    在 VoidCore 构造期就 NoClassDefFoundError（整个模组加载失败）。
        MekanismCompat.registerChemical(event, ModBlockEntities.POWER_CORE.get());
    }
}
