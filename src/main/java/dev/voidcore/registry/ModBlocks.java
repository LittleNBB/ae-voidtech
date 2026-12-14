package dev.voidcore.registry;

import dev.voidcore.VoidCore;
import dev.voidcore.block.MatterConversionControllerBlock;
import dev.voidcore.block.MatterConversionDirectionalBlock;
import dev.voidcore.block.PowerCoreBlock;
import dev.voidcore.block.VoidComponentWorkbenchBlock;
import dev.voidcore.block.VoidMembraneBlock;
import dev.voidcore.block.VoidSlashBlock;
import dev.voidcore.block.VoidSpaceBlock;
import dev.voidcore.block.StandableVoidSpaceBlock;
import dev.voidcore.block.VoidTntBlock;
import dev.voidcore.block.VoidWeavingControllerBlock;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 方块注册表（PLAN §4.1 #1 / #3）。
 *
 * <p><b>2026-12-03 用户裁决</b>：原 {@code void_core}（虚空核心方块）<b>已删除</b>，
 * 它改为材料物品，登记在 {@link ModItems#VOID_CORE}（显示名「虚空结晶」）。
 * 连带删除：{@code block/VoidCoreBlock.java}、
 * {@code assets/voidcore/blockstates/void_core.json}、
 * {@code assets/voidcore/models/block/void_core.json}、
 * {@code assets/voidcore/textures/block/void_core.png}、
 * {@code data/voidcore/loot_table/blocks/void_core.json}，
 * 以及 {@code data/minecraft/tags/block/mineable/pickaxe.json} 里对它的引用。
 * 旧存档中<b>已放置</b>的该方块会消失（开发期可接受，用户明确认可）。</p>
 */
public final class ModBlocks {

    private ModBlocks() {
    }

    public static final DeferredRegister<Block> REGISTER =
            DeferredRegister.create(Registries.BLOCK, VoidCore.MODID);

    public static final DeferredHolder<Block, VoidSpaceBlock> VOID_SPACE = REGISTER.register("void_space",
            () -> new VoidSpaceBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .noCollission()
                    .noOcclusion()
                    .forceSolidOn()
                    .strength(-1.0F, 3600000.0F)
                    .pushReaction(PushReaction.BLOCK)
                    .sound(SoundType.EMPTY)
                    .noLootTable()
                    .noTerrainParticles()));

    /**
     * 「可站立」的虚空方块：外观与 {@link #VOID_SPACE} 完全一致，但保留满格碰撞箱。
     *
     * <p>侵蚀领域展开时所有方块都变成虚空，只有<b>地表那一层</b>用本变体 ——
     * 否则一开领域人就直直掉进自己挖的洞里（见 {@link StandableVoidSpaceBlock} 类注释）。</p>
     *
     * <p><b>与 {@code VOID_SPACE} 唯一的属性差别是没有 {@code noCollission()}</b>：
     * 父类的 {@code getCollisionShape} 在 {@code hasCollision == false} 时直接返回空形状，
     * 子类的覆写会被完全跳过，站不住。</p>
     *
     * <p>仍保留 {@code noOcclusion()}：它不能挡住相邻面的渲染，否则球内的雾面会被
     * 地面那一层吃掉，从里面看不到扩张。</p>
     */
    public static final DeferredHolder<Block, StandableVoidSpaceBlock> VOID_SPACE_STANDABLE =
            REGISTER.register("void_space_standable",
                    () -> new StandableVoidSpaceBlock(BlockBehaviour.Properties.of()
                            .mapColor(MapColor.COLOR_BLACK)
                            .noOcclusion()
                            .forceSolidOn()
                            .strength(-1.0F, 3600000.0F)
                            .pushReaction(PushReaction.BLOCK)
                            .sound(SoundType.EMPTY)
                            .noLootTable()
                            .noTerrainParticles()));

    public static final DeferredHolder<Block, VoidTntBlock> VOID_TNT = REGISTER.register("void_tnt",
            () -> new VoidTntBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLUE)
                    .strength(0.5F)
                    .sound(SoundType.METAL)));

    /**
     * 虚空核心（发电机器）：承载 BlockEntity，接 ME 网格。显示名由「发电核心」改为「虚空核心」。
     *
     * <p><b>已完成（不再是 TODO）</b>：{@link PowerCoreBlock} 自 S3 起已经是
     * {@code AEBaseEntityBlock<PowerCoreBlockEntity>}（{@code block/PowerCoreBlock.java:55}），
     * 且 {@code setBlockEntity(...)} 已在 {@code VoidCore} 的 {@code FMLCommonSetupEvent}
     * 里调用（不调用 → {@code newBlockEntity} 里 NPE，见 PLAN §6.1B）。
     * 早先那条「本环用原版基类保证可编译」的说明描述的是 S3 之前的状态，已过时。</p>
     */
    public static final DeferredHolder<Block, PowerCoreBlock> POWER_CORE = REGISTER.register("power_core",
            () -> new PowerCoreBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(50.0F, 1200.0F)
                    .sound(SoundType.STONE)));

    // =========================================================================
    // 中央球体结构方块（阶段 1：只注册，不实现多方块逻辑）
    // =========================================================================
    //
    // 这五个是**纯结构组件**：无 BlockEntity、无配方、无运行逻辑。球体的成型判定、
    // 界面与一键搭建/拆卸属于后续阶段，本轮一行都不涉及。
    //
    // 获取方式（用户裁决）：暂时只从创造模式物品栏获得，配方以后再设计。

    /**
     * 结构方块硬度 —— <b>用户裁决 50</b>。
     *
     * <p>与 {@link #POWER_CORE} 同值，属黑曜石级：钻石镐单块约 20 秒以上。
     * 五个方块共用这两个常量，将来调整只需改一处。</p>
     */
    private static final float STRUCT_DESTROY = 50.0F;

    /** 结构方块抗爆 —— <b>用户裁决 1200</b>，与 {@link #POWER_CORE} 同值。 */
    private static final float STRUCT_RESIST = 1200.0F;

    /**
     * 不透明结构方块的通用属性。
     *
     * <p><b>必须配 {@code requiresCorrectToolForDrops()}</b>（用户裁决：必须镐才掉落）。
     * 注意这条属性<b>只</b>声明「要正确工具」，真正的「哪种工具算正确」来自
     * {@code mineable/pickaxe} 方块标签 —— 两者缺一，方块就永远不掉落
     * （镐的 {@code correct_for_drops} 判定走标签，见
     * {@code net/minecraft/world/item/component/Tool.java:50}）。</p>
     */
    private static BlockBehaviour.Properties structureProps(MapColor mapColor, SoundType sound) {
        return BlockBehaviour.Properties.of()
                .mapColor(mapColor)
                .strength(STRUCT_DESTROY, STRUCT_RESIST)
                .sound(sound)
                .requiresCorrectToolForDrops();
    }

    /**
     * 虚空界膜专用属性：在不透明版基础上补透明方块的遮挡与窒息语义。
     *
     * <p>三条 {@code StatePredicate} 全部返回 {@code false}，语义与
     * {@code Blocks.GLASS} 完全一致：</p>
     * <ul>
     *   <li>{@code noOcclusion()} —— 不吃相邻面阴影（否则膜面会出现脏边）；</li>
     *   <li>{@code isSuffocating(false)} —— 站在膜里不会窒息；</li>
     *   <li>{@code isViewBlocking(false)} —— 不挡视线判定。</li>
     * </ul>
     */
    private static BlockBehaviour.Properties membraneProps() {
        return structureProps(MapColor.COLOR_LIGHT_GRAY, SoundType.GLASS)
                .noOcclusion()
                .isSuffocating((state, level, pos) -> false)
                .isViewBlocking((state, level, pos) -> false);
    }

    /**
     * 虚空穹片：构成中央球体的主要外部轮廓，多片拼接成球面。
     *
     * <p>视觉定位为雾白、冷灰、银白的片状弧面结构。<b>当前模型是整块 cube 占位</b>，
     * 弧面与分段属于阶段 2 的 Blockbench 建模工作。</p>
     */
    public static final DeferredHolder<Block, Block> VOID_DOME_PANEL =
            REGISTER.register("void_dome_panel", () -> new Block(
                    structureProps(MapColor.COLOR_LIGHT_GRAY, SoundType.GLASS)));

    /**
     * 虚空界膜：球体的半透明界面组件，与穹片配合形成球体表面。
     *
     * <p>用 {@link VoidMembraneBlock}（继承 {@code TransparentBlock}）而不是普通 {@code Block}，
     * 见该类的 javadoc。半透明渲染层由模型 JSON 的 {@code render_type} 决定，不在 Java 里配。</p>
     */
    public static final DeferredHolder<Block, VoidMembraneBlock> VOID_MEMBRANE =
            REGISTER.register("void_membrane", () -> new VoidMembraneBlock(membraneProps()));

    /**
     * 虚空晶格：球体表面的不规则缠绕线状结构。
     *
     * <p><b>严禁</b>理解为规则经纬线、等距环带或标准对称网格 —— 那是被明确排除的设计。
     * 具体曲线走向与方向变体后续通过 Blockbench 设计；本轮只注册一个普通方块，
     * <b>不</b>加连接逻辑、自动延伸或动态曲线生成系统。</p>
     *
     * <h2>发光方案（2026-12 用户最终裁决：对标菌光体）</h2>
     *
     * <p>用户实机对比后指定以原版<b>菌光体</b>为亮度基准，并附截图证明菌光体
     * <b>会照亮周围环境</b>。因此本方块同时使用两条属性，缺一不可：</p>
     *
     * <ol>
     *   <li><b>{@code lightLevel(15)}</b> —— 真正<b>照亮周围环境</b>的那条。
     *       原版菌光体就是这么写的：{@code Blocks.java:6287-6290}
     *       {@code SHROOMLIGHT = new Block(properties().lightLevel(state -> 15))}。
     *       它让方块向 {@code LightLayer.BLOCK} 注入光照等级 15，
     *       相邻方块的 {@code getBrightness(BLOCK, pos)} 因此升高，肉眼可见地被照亮。</li>
     *   <li><b>{@code emissiveRendering(...)}</b> —— 让<b>方块自己的贴图</b>在光照计算中被
     *       视为满亮度（{@code LevelRenderer.getLightColor} 直接返回 {@code 15728880}，
     *       见 {@code LevelRenderer.java:3563-3576}）。菌光体没有显式写这条，
     *       但它的贴图本身平均明度已达 HLS 61%，靠 {@code lightLevel} 已足够亮；
     *       本方块贴图同为 8 色团块（HLS 59%），加这条可确保暗处不塌陷。</li>
     * </ol>
     *
     * <p><b>两者的区别（必须分清，不要混淆宣传）</b>：</p>
     * <ul>
     *   <li>{@code lightLevel} = 照亮<b>世界</b>，有实际游戏效果（怪物生成、作物生长、视觉照明）；</li>
     *   <li>{@code emissiveRendering} = 只改<b>自身贴图</b>的受光计算，<b>不影响任何其他方块</b>。</li>
     * </ul>
     *
     * <p><b>方向面明暗仍然存在</b>：{@code ModelBlockRenderer} 对面仍施加固定明暗系数
     * （顶 1.0 / 南北 0.8 / 东西 0.6 / 底 0.5，见 {@code ModelBlockRenderer.java:461-687}），
     * 这不是 bug —— 它保留了立方体的体积感与晶体切面观感。</p>
     *
     * <p><b>待实机验证</b>：{@code lightLevel} 是否真的按预期照亮周围（而非仅贴图自亮），
     * 必须进游戏对照菌光体确认，不能只凭代码断言。</p>
     */
    public static final DeferredHolder<Block, Block> VOID_LATTICE =
            REGISTER.register("void_lattice", () -> new Block(
                    structureProps(MapColor.COLOR_ORANGE, SoundType.SHROOMLIGHT)
                            .lightLevel(state -> 15)
                            .emissiveRendering((state, level, pos) -> true)));

    /**
     * 虚空稳定器：固定、支撑球体上的部分晶格结构的机械感锚定件。
     *
     * <p>与普通穹片和晶格刻意做出视觉区分（金属音、METAL 色）。
     * <b>不</b>附带独立发电、能量增益或任何未经确认的功能。</p>
     */
    public static final DeferredHolder<Block, Block> VOID_STABILIZER =
            REGISTER.register("void_stabilizer", () -> new Block(
                    structureProps(MapColor.METAL, SoundType.METAL)));

    /**
     * 虚空汇流节点：位于晶格交汇与汇聚位置的多曲线连接点。
     *
     * <p><b>配色裁决（用户 2026-12）：不用紫色，取偏蓝的冷色调</b> ——
     * 对应 {@code MapColor.COLOR_LIGHT_BLUE} 与 12 号规范 §3.3「能量 / 电力」色板。</p>
     *
     * <p>它是中央球体的结构组件，<b>不是</b>外围模块的接口，也不实现独立能量传输逻辑。</p>
     */
    public static final DeferredHolder<Block, Block> VOID_CONVERGENCE_NODE =
            REGISTER.register("void_convergence_node", () -> new Block(
                    structureProps(MapColor.COLOR_LIGHT_BLUE, SoundType.METAL)));

    // 物质转换环

    public static final DeferredHolder<Block, MatterConversionControllerBlock> MATTER_CONVERSION_CONTROLLER =
            REGISTER.register("matter_conversion_controller", () -> new MatterConversionControllerBlock(
                    ringHardwareProps(MapColor.COLOR_BLACK)));

    public static final DeferredHolder<Block, RotatedPillarBlock> MATTER_CONVERSION_RAIL =
            REGISTER.register("matter_conversion_rail", () -> new RotatedPillarBlock(
                    ringHardwareProps(MapColor.METAL)));

    public static final DeferredHolder<Block, RotatedPillarBlock> MATTER_CONVERSION_COIL =
            REGISTER.register("matter_conversion_coil", () -> new RotatedPillarBlock(
                    ringHardwareProps(MapColor.COLOR_GRAY)));

    public static final DeferredHolder<Block, MatterConversionDirectionalBlock> MATTER_CONVERSION_LENS =
            REGISTER.register("matter_conversion_lens", () -> new MatterConversionDirectionalBlock(
                    BlockBehaviour.Properties.of()
                            .mapColor(MapColor.COLOR_BLUE)
                            .strength(2.0F, 10.0F)
                            .sound(SoundType.GLASS)
                            .noOcclusion()
                            .isSuffocating((state, level, pos) -> false)
                            .isViewBlocking((state, level, pos) -> false)
                            .lightLevel(state -> 3)
                            .requiresCorrectToolForDrops()));

    public static final DeferredHolder<Block, Block> MATTER_CONVERSION_JUNCTION =
            REGISTER.register("matter_conversion_junction", () -> new Block(
                    ringHardwareProps(MapColor.COLOR_GRAY)));

    public static final DeferredHolder<Block, Block> MATTER_CONVERSION_ANCHOR =
            REGISTER.register("matter_conversion_anchor", () -> new Block(
                    ringHardwareProps(MapColor.COLOR_BLACK)));

    /**
     * 物质转换环的装饰填充块：用来在视觉上填掉导轨之间的长缺口。
     *
     * <p><b>它不参与成型判定</b>：{@code StructureBlueprint} 把这类方块登记为
     * 「可选装饰格位」——缺了环照样成立，玩家在那一格放任何方块都算已完成且不会被覆盖。
     * 因此本方块<b>不能</b>被加进 {@code MATTER_CONVERSION_RING} 的必需类型表，
     * 否则旧存档里没有这 854 格的环会在升级后突然「不成立」。</p>
     *
     * <p>属性沿用 {@link #ringHardwareProps}：它是同一个环上的方块，手感不该有第二种。</p>
     */
    public static final DeferredHolder<Block, Block> MATTER_CONVERSION_INFILL =
            REGISTER.register("matter_conversion_infill", () -> new Block(
                    ringHardwareProps(MapColor.COLOR_GRAY)));

    /**
     * 物质转化端口：安装在成型环衬板位上的普通方块，用来把外部物质接入转换环。
     *
     * <p>它没有独立方块实体、不接网络节点、不经管道、没有库存与界面。判定「端口是否有效」
     * 靠 {@code StructureBlueprint} 的可选装饰格位（衬板位）里是否出现了本方块 ——
     * 端口的加入不改变环的成型条件（衬板位本就是可选装饰，缺了环照样成立）。</p>
     */
    public static final DeferredHolder<Block, Block> MATTER_CONVERSION_PORT =
            REGISTER.register("matter_conversion_port", () -> new Block(
                    ringHardwareProps(MapColor.COLOR_GRAY)));

    // 虚境编织环（第二个环）自有硬件

    /**
     * 虚境编织环的框架：环的骨架方块，无朝向属性。
     *
     * <p>属性与物质转换环硬件完全一致（{@link #ringHardwareProps}）：同一个环系统里的
     * 方块不该有第二种硬度/抗爆/音效，否则玩家搭完两个环会发现拆起来手感不同。
     * 配色取 {@code MapColor.METAL}（金属灰），与转换环的黑/灰硬件在同一张地图上可区分。</p>
     */
    public static final DeferredHolder<Block, Block> VOID_WEAVING_FRAME =
            REGISTER.register("void_weaving_frame", () -> new Block(
                    ringHardwareProps(MapColor.METAL)));

    /**
     * 虚境编织环的丝线：带 {@code AXIS} 的柱状方块，编织环的斜向纹理由它构成。
     *
     * <p>必须是 {@link RotatedPillarBlock} 而不是普通 {@link Block}：模板里这批格位
     * 带 {@code axis} 属性（{@code y} / {@code z} 两种），判定要校验轴向 ——
     * 换成普通方块就没有 {@code AXIS}，蓝图里那些状态直接解析不了。</p>
     */
    public static final DeferredHolder<Block, RotatedPillarBlock> VOID_WEAVING_FILAMENT =
            REGISTER.register("void_weaving_filament", () -> new RotatedPillarBlock(
                    ringHardwareProps(MapColor.METAL)));

    /** 安装在双环交会处的编织耦合器。 */
    public static final DeferredHolder<Block, MatterConversionDirectionalBlock> VOID_WEAVING_COUPLER =
            REGISTER.register("void_weaving_coupler", () -> new MatterConversionDirectionalBlock(
                    ringHardwareProps(MapColor.COLOR_GRAY)));

    /** 沿编织环布置的相位校准器。 */
    public static final DeferredHolder<Block, MatterConversionDirectionalBlock> VOID_WEAVING_PHASE_ALIGNER =
            REGISTER.register("void_weaving_phase_aligner", () -> new MatterConversionDirectionalBlock(
                    ringHardwareProps(MapColor.COLOR_LIGHT_BLUE)));

    /** 编织环的就地状态查询入口。 */
    public static final DeferredHolder<Block, VoidWeavingControllerBlock> VOID_WEAVING_CONTROLLER =
            REGISTER.register("void_weaving_controller", () -> new VoidWeavingControllerBlock(
                    ringHardwareProps(MapColor.COLOR_BLACK)));

    /** 虚空元件工作台：本模组物品、装备、工具的唯一配置入口。 */
    public static final DeferredHolder<Block, VoidComponentWorkbenchBlock> VOID_COMPONENT_WORKBENCH =
            REGISTER.register("void_component_workbench", () -> new VoidComponentWorkbenchBlock(
                    BlockBehaviour.Properties.of()
                            .mapColor(MapColor.COLOR_PURPLE)
                            .strength(5.0F, 30.0F)
                            .sound(SoundType.METAL)
                            .requiresCorrectToolForDrops()));

    public static final DeferredHolder<Block, VoidSlashBlock> VOID_SLASH = REGISTER.register("void_slash",
            () -> new VoidSlashBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .noCollission()
                    .noOcclusion()
                    .forceSolidOn()
                    .strength(-1.0F, 3600000.0F)
                    .pushReaction(PushReaction.BLOCK)
                    .sound(SoundType.EMPTY)
                    .noLootTable()
                    .noTerrainParticles()));

    private static BlockBehaviour.Properties ringHardwareProps(MapColor mapColor) {
        return BlockBehaviour.Properties.of()
                .mapColor(mapColor)
                .strength(5.0F, 30.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
                .requiresCorrectToolForDrops();
    }
}
