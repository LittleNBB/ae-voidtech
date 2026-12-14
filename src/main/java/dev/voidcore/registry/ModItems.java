package dev.voidcore.registry;

import appeng.api.parts.PartModels;
import appeng.items.parts.PartModelsHelper;
import dev.voidcore.VoidCore;
import dev.voidcore.armor.VoidArmorItem;
import dev.voidcore.armor.VoidArmorModule;
import dev.voidcore.armor.VoidArmorModuleItem;
import dev.voidcore.item.VoidCompatCardItem;
import dev.voidcore.item.VoidTerminalPartItem;
import dev.voidcore.item.VoidWandItem;
import dev.voidcore.parts.VoidTerminalPart;
import dev.voidcore.wand.VoidWandPlugin;
import dev.voidcore.wand.VoidWandPluginItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.ArmorItem;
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

    public static final DeferredHolder<Item, BlockItem> VOID_TNT = REGISTER.register("void_tnt",
            () -> new BlockItem(ModBlocks.VOID_TNT.get(), new Item.Properties()));

    /** 虚空元件工作台方块物品。 */
    public static final DeferredHolder<Item, BlockItem> VOID_COMPONENT_WORKBENCH =
            REGISTER.register("void_component_workbench",
                    () -> new BlockItem(ModBlocks.VOID_COMPONENT_WORKBENCH.get(), new Item.Properties()));

    public static final DeferredHolder<Item, VoidWandItem> VOID_WAND = REGISTER.register("void_wand",
            () -> new VoidWandItem(new Item.Properties().stacksTo(1)));

    /**
     * 虚空结晶（<b>材料物品，不是方块</b>）。
     *
     * <p><b>2026-12-03 用户裁决（物种变更）</b>：原为方块 {@code voidcore:void_core}，
     * 现改为纯材料物品。理由：它是「三层压缩」合成方法的产物，定位是 AE2 里
     * {@code singularity} 那类的中间材料，玩家需要的是能在背包与配方里流转的物品，
     * 而不是能摆在地上的方块。</p>
     *
     * <p><b>命名纠正</b>：本注册项的显示名由「虚空核心」改为「<b>虚空结晶</b>」，
     * 而 {@code power_core} 的显示名由「发电核心」改为「<b>虚空核心</b>」——
     * 这是对早期误命名的纠正（用户原话：「现在代码里的虚空核心应该叫虚空结晶，
     * 种类应该是材料而不是方块。代码里的发电核心应该叫虚空核心。」）。
     * <b>注册 id {@code void_core} 保持不变</b>，只改显示名与物种：
     * 改 id 会让存档里已获得的实例变成空气。</p>
     *
     * <p><b>破坏性变更</b>：方块形态已删除（{@code ModBlocks.VOID_CORE}、
     * {@code VoidCoreBlock}、blockstate、方块模型、方块贴图、镐标签、战利品表一并移除）。
     * 旧存档中<b>已放置</b>的 {@code voidcore:void_core} 方块会消失；
     * 背包里的旧实例因 id 未变，升级后仍是合法物品，只是从 BlockItem 变成了普通 Item。</p>
     *
     * <p><b>模型</b>：{@code assets/voidcore/models/item/void_core.json} 走
     * {@code minecraft:item/generated} + {@code voidcore:item/void_core} 贴图，
     * 该贴图是 16×128 的 8 帧旋转动画（{@code .mcmeta} 里 {@code frametime: 2} +
     * {@code interpolate: true}，对齐 AE2 {@code singularity} 的动画规格）。</p>
     */
    public static final DeferredHolder<Item, Item> VOID_CORE = REGISTER.register("void_core",
            () -> new Item(new Item.Properties()));

    /** 虚空浸染的奇点。 */
    public static final DeferredHolder<Item, Item> VOID_SINGULARITY =
            REGISTER.register("void_singularity", () -> new Item(new Item.Properties()));

    /**
     * 虚空核心（发电机器）。显示名由「发电核心」改为「虚空核心」，注册 id 不变。
     *
     * <p>仍是 {@code BlockItem}：它是承载 BlockEntity 的机器方块，玩家必须能把它摆出来。</p>
     */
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

    // =========================================================================
    // 中央球体结构方块的 BlockItem（阶段 1）
    // =========================================================================
    //
    // 五个都必须有 BlockItem，否则方块拿不到手里、也不能出现在创造页。
    // 显示名走 lang 的 `block.voidcore.<id>` —— BlockItem#getDescriptionId() 直接
    // 委托给方块的 descriptionId（BlockItem.java:186-187），所以**不需要**再写
    // `item.voidcore.<id>` 那一份。

    public static final DeferredHolder<Item, BlockItem> VOID_DOME_PANEL = REGISTER.register("void_dome_panel",
            () -> new BlockItem(ModBlocks.VOID_DOME_PANEL.get(), new Item.Properties()));

    public static final DeferredHolder<Item, BlockItem> VOID_MEMBRANE = REGISTER.register("void_membrane",
            () -> new BlockItem(ModBlocks.VOID_MEMBRANE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, BlockItem> VOID_LATTICE = REGISTER.register("void_lattice",
            () -> new BlockItem(ModBlocks.VOID_LATTICE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, BlockItem> VOID_STABILIZER = REGISTER.register("void_stabilizer",
            () -> new BlockItem(ModBlocks.VOID_STABILIZER.get(), new Item.Properties()));

    public static final DeferredHolder<Item, BlockItem> VOID_CONVERGENCE_NODE =
            REGISTER.register("void_convergence_node",
                    () -> new BlockItem(ModBlocks.VOID_CONVERGENCE_NODE.get(), new Item.Properties()));

    // =========================================================================
    // 物质转换环硬件的 BlockItem
    // =========================================================================
    //
    // 与上方球体那组同样的道理：BlockItem#getDescriptionId() 直接委托方块的
    // descriptionId，所以显示名只写 `block.voidcore.<id>` 一份，
    // **不要**再补 `item.voidcore.<id>`。

    public static final DeferredHolder<Item, BlockItem> MATTER_CONVERSION_CONTROLLER =
            REGISTER.register("matter_conversion_controller",
                    () -> new BlockItem(ModBlocks.MATTER_CONVERSION_CONTROLLER.get(), new Item.Properties()));

    public static final DeferredHolder<Item, BlockItem> MATTER_CONVERSION_RAIL =
            REGISTER.register("matter_conversion_rail",
                    () -> new BlockItem(ModBlocks.MATTER_CONVERSION_RAIL.get(), new Item.Properties()));

    public static final DeferredHolder<Item, BlockItem> MATTER_CONVERSION_COIL =
            REGISTER.register("matter_conversion_coil",
                    () -> new BlockItem(ModBlocks.MATTER_CONVERSION_COIL.get(), new Item.Properties()));

    public static final DeferredHolder<Item, BlockItem> MATTER_CONVERSION_LENS =
            REGISTER.register("matter_conversion_lens",
                    () -> new BlockItem(ModBlocks.MATTER_CONVERSION_LENS.get(), new Item.Properties()));

    public static final DeferredHolder<Item, BlockItem> MATTER_CONVERSION_JUNCTION =
            REGISTER.register("matter_conversion_junction",
                    () -> new BlockItem(ModBlocks.MATTER_CONVERSION_JUNCTION.get(), new Item.Properties()));

    public static final DeferredHolder<Item, BlockItem> MATTER_CONVERSION_ANCHOR =
            REGISTER.register("matter_conversion_anchor",
                    () -> new BlockItem(ModBlocks.MATTER_CONVERSION_ANCHOR.get(), new Item.Properties()));

    /** 物质转换环的装饰填充块（不参与成型判定，见 {@code ModBlocks#MATTER_CONVERSION_INFILL}）。 */
    public static final DeferredHolder<Item, BlockItem> MATTER_CONVERSION_INFILL =
            REGISTER.register("matter_conversion_infill",
                    () -> new BlockItem(ModBlocks.MATTER_CONVERSION_INFILL.get(), new Item.Properties()));

    /** 物质转化端口方块物品（显示名走 {@code block.voidcore.matter_conversion_port}）。 */
    public static final DeferredHolder<Item, BlockItem> MATTER_CONVERSION_PORT =
            REGISTER.register("matter_conversion_port",
                    () -> new BlockItem(ModBlocks.MATTER_CONVERSION_PORT.get(), new Item.Properties()));

    // 虚境编织环自有硬件。与上方同理：显示名只写 `block.voidcore.<id>` 一份。

    public static final DeferredHolder<Item, BlockItem> VOID_WEAVING_FRAME =
            REGISTER.register("void_weaving_frame",
                    () -> new BlockItem(ModBlocks.VOID_WEAVING_FRAME.get(), new Item.Properties()));

    public static final DeferredHolder<Item, BlockItem> VOID_WEAVING_FILAMENT =
            REGISTER.register("void_weaving_filament",
                    () -> new BlockItem(ModBlocks.VOID_WEAVING_FILAMENT.get(), new Item.Properties()));

    public static final DeferredHolder<Item, BlockItem> VOID_WEAVING_COUPLER =
            REGISTER.register("void_weaving_coupler",
                    () -> new BlockItem(ModBlocks.VOID_WEAVING_COUPLER.get(), new Item.Properties()));

    public static final DeferredHolder<Item, BlockItem> VOID_WEAVING_PHASE_ALIGNER =
            REGISTER.register("void_weaving_phase_aligner",
                    () -> new BlockItem(ModBlocks.VOID_WEAVING_PHASE_ALIGNER.get(), new Item.Properties()));

    public static final DeferredHolder<Item, BlockItem> VOID_WEAVING_CONTROLLER =
            REGISTER.register("void_weaving_controller",
                    () -> new BlockItem(ModBlocks.VOID_WEAVING_CONTROLLER.get(), new Item.Properties()));

    // =========================================================================
    // 虚空装甲（四件 + 两种胸甲模块）
    // =========================================================================
    //
    // 材质在 ModArmorMaterials.VOID_ARMOR（独立 Layer voidcore:void_armor，
    // 贴图 textures/models/armor/void_armor_layer_1.png / _layer_2.png，模型用原版）。
    // 防护数值一律 0：免伤来自 VoidArmorEvents 的齐套判定，不来自这些数字。
    //
    // 显示名走 `item.voidcore.<id>`；四件与模块共 6 条，外加套装 tooltip 与模块说明。
    // 模块物品 id 与 VoidArmorModule 枚举的 serializedName **必须一致**
    // （VoidArmorModule#moduleItem 靠 ModItems 反查）。

    public static final DeferredHolder<Item, VoidArmorItem> VOID_ARMOR_HELMET =
            REGISTER.register("void_armor_helmet",
                    () -> new VoidArmorItem(ArmorItem.Type.HELMET, new Item.Properties()));

    public static final DeferredHolder<Item, VoidArmorItem> VOID_ARMOR_CHESTPLATE =
            REGISTER.register("void_armor_chestplate",
                    () -> new VoidArmorItem(ArmorItem.Type.CHESTPLATE, new Item.Properties()));

    public static final DeferredHolder<Item, VoidArmorItem> VOID_ARMOR_LEGGINGS =
            REGISTER.register("void_armor_leggings",
                    () -> new VoidArmorItem(ArmorItem.Type.LEGGINGS, new Item.Properties()));

    public static final DeferredHolder<Item, VoidArmorItem> VOID_ARMOR_BOOTS =
            REGISTER.register("void_armor_boots",
                    () -> new VoidArmorItem(ArmorItem.Type.BOOTS, new Item.Properties()));

    /** 虚空传送模块（只能装进虚空胸甲，每种最多 1 个）。 */
    public static final DeferredHolder<Item, VoidArmorModuleItem> VOID_PORTAL_MODULE =
            REGISTER.register("void_portal_module",
                    () -> new VoidArmorModuleItem(VoidArmorModule.PORTAL, new Item.Properties()));

    /** 虚空相位模块（只能装进虚空胸甲，每种最多 1 个）。 */
    public static final DeferredHolder<Item, VoidArmorModuleItem> VOID_PHASE_MODULE =
            REGISTER.register("void_phase_module",
                    () -> new VoidArmorModuleItem(VoidArmorModule.PHASE, new Item.Properties()));

    /**
     * 虚空侵蚀模块（只能装进<b>虚空头盔</b>，每种最多 1 个）。
     *
     * <p>装上后按 {@code key.voidcore.erosion_pulse}（默认 {@code R}）启动一次球形侵蚀脉冲：
     * 以玩家当前位置为球心、半径 8 格（直径 16 格），按离球心距离从内到外逐层推进，
     * <b>半径每 2 tick 增加 1 格，半径 8 共 16 tick 完成</b>。
     * 脉冲只触发一次，结束后地形保留为虚空。</p>
     *
     * <p>注册 id 与 {@link VoidArmorModule#EROSION} 的 {@code serializedName}
     * <b>必须一致</b>（{@code VoidArmorModule#moduleItem} 靠 {@code ModItems} 反查）。</p>
     */
    public static final DeferredHolder<Item, VoidArmorModuleItem> VOID_EROSION_MODULE =
            REGISTER.register("void_erosion_module",
                    () -> new VoidArmorModuleItem(VoidArmorModule.EROSION, new Item.Properties()));

    /**
     * 虚空汲取模块（只能装进<b>虚空头盔</b>，每种最多 1 个）。
     *
     * <p>装上后，背包里没有虚空结晶时，结晶消耗改从头盔绑定的 ME 无线访问点所在网络抽取。
     * 绑定方式与 AE2 无线终端一致：把头盔放进无线访问点界面的链接槽。</p>
     */
    public static final DeferredHolder<Item, VoidArmorModuleItem> VOID_SIPHON_MODULE =
            REGISTER.register("void_siphon_module",
                    () -> new VoidArmorModuleItem(VoidArmorModule.SIPHON, new Item.Properties()));

    // =========================================================================
    // 虚空手杖插件（在虚空元件工作台里装）
    // =========================================================================

    /** 距离插件：每个 +4 格射程，最多 4 个；0 个不能放斩波。 */
    public static final DeferredHolder<Item, VoidWandPluginItem> VOID_WAND_PLUGIN_RANGE =
            REGISTER.register("void_wand_plugin_range",
                    () -> new VoidWandPluginItem(VoidWandPlugin.RANGE, new Item.Properties()));

    /** 冻结插件：开关式，最多 1 个，让斩波冻结命中的实体。 */
    public static final DeferredHolder<Item, VoidWandPluginItem> VOID_WAND_PLUGIN_FREEZE =
            REGISTER.register("void_wand_plugin_freeze",
                    () -> new VoidWandPluginItem(VoidWandPlugin.FREEZE, new Item.Properties()));

    /** 伤害插件：每级 +4 点/tick，基础 4，封顶 20（4 个封顶）。 */
    public static final DeferredHolder<Item, VoidWandPluginItem> VOID_WAND_PLUGIN_DAMAGE =
            REGISTER.register("void_wand_plugin_damage",
                    () -> new VoidWandPluginItem(VoidWandPlugin.DAMAGE, new Item.Properties()));
}
