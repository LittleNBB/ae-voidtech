package dev.voidcore.registry;

import dev.voidcore.VoidCore;
import dev.voidcore.block.PowerCoreBlock;
import dev.voidcore.block.VoidMembraneBlock;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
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
     */
    public static final DeferredHolder<Block, Block> VOID_LATTICE =
            REGISTER.register("void_lattice", () -> new Block(
                    structureProps(MapColor.COLOR_LIGHT_GRAY, SoundType.METAL)));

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
}
