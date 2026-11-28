package dev.voidcore.registry;

import appeng.api.parts.PartModels;
import appeng.items.parts.PartModelsHelper;
import dev.voidcore.VoidCore;
import dev.voidcore.item.VoidCompatCardItem;
import dev.voidcore.item.VoidTerminalPartItem;
import dev.voidcore.parts.VoidTerminalPart;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 物品注册表（PLAN §4.1 #2 / #4 / #7）。
 *
 * <p><b>2026-11 用户裁决：移除 {@code voidcore:void_core_panel}（虚空核心升级面板）。</b>
 * 原注册项 {@code VOID_CORE_PANEL}（{@code VoidCorePanelItem}）已删除，理由：
 * 发电核心改为「空手右键直接开只读状态页」，那件随身面板失去了唯一的用途，
 * 而升级入口将迁往虚空升级终端。存档里玩家背包中的旧实例会变成空气 ——
 * 开发期可接受（用户明确认可）。</p>
 *
 * <p>删除时同步清理的点（漏一处就是编译错或悬空资源）：
 * {@code PowerCoreBlock#useItemOn} 的面板放行分支、{@code PowerCoreBlockEntity}
 * 输入槽 / {@code feed} 的「工具栏物品」判定、创造页条目、配方 JSON、
 * 物品模型 JSON、贴图，以及 4 条 lang。数据组件 {@code voidcore:core_link}
 * （{@code ModDataComponents.CORE_LINK}）<b>保留</b>：它是「面板→核心」绑定的载体，
 * 未来虚空升级终端会复用它，删了会连带改动组件注册与 {@code CoreLink}。</p>
 */
public final class ModItems {

    private ModItems() {
    }

    /**
     * AE2 Part 模型登记 —— <b>必须</b>在 Part 物品注册之前、且仍在 pre-init 阶段完成。
     *
     * <p>三步来源（AE2 分支 {@code 1.21.1} / commit {@code 67d2a9b08}）：</p>
     * <ol>
     *   <li>AE2 自己的 {@code core/definitions/AEParts.java:124}：{@code createPart(...)} 里先
     *       {@code PartModels.registerModels(PartModelsHelper.createModels(partClass))}，
     *       之后才返回 {@code PartItem}。顺序不能反 —— 该集合会在第一次
     *       {@code ModelEvent.RegisterAdditional} 时被 {@code PartModelsInternal.freeze()}
     *       （{@code init/client/InitAdditionalModels.java:41}），冻结后再登记直接抛
     *       {@code IllegalStateException}（{@code api/parts/PartModels.java:59-61}）。</li>
     *   <li>{@code PartModelsHelper.createModels(Class)} 用反射扫<b>本类及其所有父类</b>上标了
     *       {@code @PartModels} 的 static 字段（{@code items/parts/PartModelsHelper.java:109-111}
     *       递归 {@code getSuperclass()}）。所以从 {@code AbstractDisplayPart} 继承来的
     *       {@code MODEL_BASE} / {@code MODEL_STATUS_OFF} / {@code MODEL_STATUS_ON} /
     *       {@code MODEL_STATUS_HAS_CHANNEL} 会被自动收进来，
     *       <b>不需要</b>再手动 {@code registerModels(MODEL_BASE, ...)} 一次。</li>
     *   <li>“在 {@code static { }} 块里调”这个写法由真实 AE2 附属模组验证过：
     *       {@code AE2-Lightning-Tech-Reborn/registry/ModItems.java:295-298}。</li>
     * </ol>
     *
     * <p><b>为什么不用 DeferredRegister 的 lambda</b>：{@code register(...)} 的 supplier 是<b>延迟</b>
     * 求值的，写在里面就会拖到 registry 事件才登记模型 —— 那时可能已经 freeze，
     * 而且 {@code PartModelsHelper} 的反射失败只打日志不抛错，会变成运行期“模型失踪”的哑弹。</p>
     */
    static {
        PartModels.registerModels(PartModelsHelper.createModels(VoidTerminalPart.class));
    }

    public static final DeferredRegister<Item> REGISTER =
            DeferredRegister.create(Registries.ITEM, VoidCore.MODID);

    /** 虚空核心的 BlockItem：物品栏图标走 {@code voidcore:block/void_core} 模型。 */
    public static final DeferredHolder<Item, BlockItem> VOID_CORE = REGISTER.register("void_core",
            () -> new BlockItem(ModBlocks.VOID_CORE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, BlockItem> POWER_CORE = REGISTER.register("power_core",
            () -> new BlockItem(ModBlocks.POWER_CORE.get(), new Item.Properties()));

    /** 兼容卡：装入发电核心的卡槽后输出转 FE。 */
    public static final DeferredHolder<Item, VoidCompatCardItem> VOID_COMPAT_CARD = REGISTER.register("void_compat_card",
            () -> new VoidCompatCardItem(new Item.Properties().stacksTo(1)));

    /**
     * 虚空升级终端（AE2 Part 形态，挂在 ME 线缆上）。
     *
     * <p><b>NeoForge 里 Part 物品和普通物品的注册写法完全一样</b> —— 都是往
     * {@code Registries.ITEM} 里塞一个 {@code Item} 子类。差异<b>不在</b>注册表，
     * 而在两处：① 物品必须 {@code implements IPartItem}（这里由 {@code PartItem} 提供）；
     * ② 它的模型必须走 {@code PartModels.registerModels(...)}（见上方 static 块），
     * 而不是 {@code assets/voidcore/models/item/*.json} 那套 item 模型。<b>不要</b>为它
     * 另外写一个 {@code DeferredRegister} 或自定义 registry key。</p>
     *
     * <p>注册 id {@code void_terminal} 是对外契约（Part 的 NBT 只存物品 id，改 id 会破档）。</p>
     */
    public static final DeferredHolder<Item, VoidTerminalPartItem> VOID_TERMINAL =
            REGISTER.register("void_terminal", () -> new VoidTerminalPartItem(new Item.Properties()));
}
