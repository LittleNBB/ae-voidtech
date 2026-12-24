package dev.voidcore.armor.erosion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voidcore.logic.VoidErosionFieldState;
import dev.voidcore.logic.VoidSphereGeometry;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.HoneycombItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.DirectionalPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.PinkPetalsBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.SeaPickleBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.TurtleEggBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 真实 Minecraft 类型的放置限制核心行为回归。
 *
 * <p>覆盖：统一状态谓词（含雪/蜡烛/海泡菜/海龟蛋/粉红花簇叠放、半砖合双、流体、
 * 同 Block 属性与 MOVING_PISTON/PISTON_HEAD）、BlockItem 多格占位、VoidErosionPulse
 * 点/闭区间盒范围、VoidErosionService 同维度活动生命周期查询（含跨维度、多领域、
 * 盒逐点一致性）。不创建真实世界/ServerLevel；Service 查询通过同实现的包内
 * {@code ResourceKey<Level>} 重载执行，生产公开 {@code ServerLevel} 入口保持同源。
 * {@code LevelPlacementGuardMixin} 的实际世界钩子、{@code getChunkNow} 旧状态读取及
 * 物品/活塞/Spatial 最终入口不在此测试内执行，由后续唯一构建/运行窗口取证。</p>
 *
 * <p>产品状态：所有者 e2005 已确认自然转化与生物静止目标为 CONFIRMED；本类的状态谓词
 * 测试只证明当前合同候选谓词的逻辑行为。同 Block 属性、空气清除、液体与燃烧及生物实际
 * 调用链的缺口仍待架构 142 精确修订，不能把本类结果外推为完整自然/生物静止已实现。</p>
 */
class VoidErosionPlacementGuardTest {

    @BeforeAll
    static void bootstrapVanillaRegistry() {
        ensureEmptyFmlModLists();
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach
    void clearActivePulses() throws Exception {
        activePulses().clear();
    }

    @Test
    @DisplayName("相同状态、空气清除、空气放置与不同 Block 非空气遵循统一谓词")
    void identicalAirAndDifferentBlockTransitionsFollowContract() {
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();

        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(stone, stone));
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(stone, air));
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(Blocks.WATER.defaultBlockState(), air));
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(air, stone));
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(stone, Blocks.DIRT.defaultBlockState()));
    }

    @Test
    @DisplayName("同族液体恢复/液位变化放行，引入新流体或不同流体族拒绝")
    void fluidRulesAllowRecoveryAndSameFamilyButRejectNewOrDifferentFluid() {
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState drySlab = Blocks.OAK_SLAB.defaultBlockState();
        BlockState waterSlab = drySlab.setValue(SlabBlock.WATERLOGGED, true);
        BlockState water = Blocks.WATER.defaultBlockState();
        BlockState lava = Blocks.LAVA.defaultBlockState();

        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(waterSlab, water));
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(waterSlab, lava));
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(drySlab, water));
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(stone, water));
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(water, stone));
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(waterSlab, drySlab));
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(
                water.setValue(LiquidBlock.LEVEL, 0), water.setValue(LiquidBlock.LEVEL, 3)));
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(stone, waterSlab));
    }

    @Test
    @DisplayName("蜜脾蜡化与水瓶转泥候选在共享谓词中按不同 Block 非空气拒绝")
    void waxAndMudCandidatesUseSharedStatePredicate() {
        BlockState copper = Blocks.COPPER_BLOCK.defaultBlockState();
        BlockState waxed = HoneycombItem.getWaxed(copper).orElseThrow();
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(copper, waxed));
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(
                Blocks.DIRT.defaultBlockState(), Blocks.MUD.defaultBlockState()));
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(waxed, waxed));
    }

    @Test
    @DisplayName("六类已核实叠放与半砖合双拒绝增长，不误伤减少或其他属性")
    void verifiedStackIncreasesAndSlabMergeAreBlocked() {
        BlockState snow1 = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 1);
        BlockState snow2 = snow1.setValue(SnowLayerBlock.LAYERS, 2);
        BlockState snow8 = snow1.setValue(SnowLayerBlock.LAYERS, 8);
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(snow1, snow2));
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(snow1, snow8));
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(snow2, snow1));
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(snow1, snow1));

        BlockState candle1 = Blocks.CANDLE.defaultBlockState()
                .setValue(CandleBlock.CANDLES, 1).setValue(CandleBlock.LIT, false);
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(candle1,
                candle1.setValue(CandleBlock.CANDLES, 2)));
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(candle1,
                candle1.setValue(CandleBlock.CANDLES, 2).setValue(CandleBlock.LIT, true)));
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(candle1,
                candle1.setValue(CandleBlock.LIT, true)));
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(candle1.setValue(CandleBlock.CANDLES, 2), candle1));

        BlockState pickle1 = Blocks.SEA_PICKLE.defaultBlockState().setValue(SeaPickleBlock.PICKLES, 1);
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(pickle1,
                pickle1.setValue(SeaPickleBlock.PICKLES, 2)));
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(
                pickle1.setValue(SeaPickleBlock.PICKLES, 2), pickle1));

        BlockState egg1 = Blocks.TURTLE_EGG.defaultBlockState()
                .setValue(TurtleEggBlock.EGGS, 1).setValue(TurtleEggBlock.HATCH, 0);
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(egg1,
                egg1.setValue(TurtleEggBlock.EGGS, 2)));
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(egg1,
                egg1.setValue(TurtleEggBlock.HATCH, 1)));

        BlockState petals1 = Blocks.PINK_PETALS.defaultBlockState()
                .setValue(PinkPetalsBlock.AMOUNT, 1).setValue(PinkPetalsBlock.FACING, Direction.NORTH);
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(petals1,
                petals1.setValue(PinkPetalsBlock.AMOUNT, 2)));
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(petals1,
                petals1.setValue(PinkPetalsBlock.AMOUNT, 4)));
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(petals1,
                petals1.setValue(PinkPetalsBlock.FACING, Direction.EAST)));

        BlockState bottom = Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        BlockState top = bottom.setValue(SlabBlock.TYPE, SlabType.TOP);
        BlockState doubled = bottom.setValue(SlabBlock.TYPE, SlabType.DOUBLE);
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(bottom, doubled));
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(top, doubled));
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(doubled, bottom));
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(bottom, top));
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(
                bottom.setValue(SlabBlock.WATERLOGGED, true), doubled));
    }

    @Test
    @DisplayName("同 Block 普通属性沿原版，MOVING_PISTON/PISTON_HEAD 也走同一谓词")
    void sameBlockPropertiesAndMovingPistonStatesFollowContract() {
        BlockState doorClosed = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.OPEN, false);
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(doorClosed,
                doorClosed.setValue(DoorBlock.OPEN, true)));
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(
                doorClosed.setValue(DoorBlock.POWERED, false),
                doorClosed.setValue(DoorBlock.POWERED, true)));

        BlockState lampOff = Blocks.REDSTONE_LAMP.defaultBlockState().setValue(RedstoneLampBlock.LIT, false);
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(lampOff,
                lampOff.setValue(RedstoneLampBlock.LIT, true)));

        BlockState wheat0 = Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 0);
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(wheat0,
                wheat0.setValue(CropBlock.AGE, 7)));

        BlockState moving = Blocks.MOVING_PISTON.defaultBlockState();
        BlockState head = Blocks.PISTON_HEAD.defaultBlockState();
        assertFalse(VoidErosionPlacementGuard.isBlockedTransition(moving, moving));
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(Blocks.STONE.defaultBlockState(), moving));
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(Blocks.STONE.defaultBlockState(), head));
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(Blocks.AIR.defaultBlockState(), moving));
        assertTrue(VoidErosionPlacementGuard.isBlockedTransition(moving, head));
    }

    @Test
    @DisplayName("BlockItem 目标包含点击格、双高 above 与床朝向 head，普通方块只点击格")
    void placementTargetsCoverClickedDoubleHighAndBedHead() throws Exception {
        Level level = newFakeLevel();
        BlockPos clicked = new BlockPos(10, 64, -5);
        BlockPlaceContext context = placeContext(level, clicked, Items.STONE);
        assertEquals(clicked, context.getClickedPos(), "测试上下文应把命中格上表面解析为目标点击格");

        assertEquals(List.of(clicked), VoidErosionPlacementGuard.placementTargets(
                (BlockItem) Items.STONE, context));
        assertEquals(List.of(clicked, clicked.above()), VoidErosionPlacementGuard.placementTargets(
                (BlockItem) Items.OAK_DOOR, context));
        assertEquals(List.of(clicked, clicked.above()), VoidErosionPlacementGuard.placementTargets(
                (BlockItem) Items.SUNFLOWER, context));
        assertEquals(List.of(clicked, clicked.relative(Direction.NORTH)),
                VoidErosionPlacementGuard.placementTargets((BlockItem) Items.RED_BED, context));
        assertEquals(List.of(clicked, clicked.relative(Direction.EAST)),
                VoidErosionPlacementGuard.placementTargets(clicked, Items.RED_BED, Direction.EAST));
        assertEquals(List.of(clicked), VoidErosionPlacementGuard.placementTargets(
                clicked, Items.STONE, Direction.EAST));

        DirectionalPlaceContext directional = new DirectionalPlaceContext(
                level, clicked, Direction.WEST, new ItemStack(Items.OAK_DOOR), Direction.UP);
        assertEquals(clicked, directional.getClickedPos());
        assertEquals(List.of(clicked, clicked.above()), VoidErosionPlacementGuard.placementTargets(
                (BlockItem) Items.OAK_DOOR, directional));

        DirectionalPlaceContext bedDirectional = new DirectionalPlaceContext(
                level, clicked, Direction.EAST, new ItemStack(Items.RED_BED), Direction.UP);
        assertEquals(List.of(clicked, clicked.relative(Direction.EAST)),
                VoidErosionPlacementGuard.placementTargets((BlockItem) Items.RED_BED, bedDirectional));

        BlockPlaceContext planeContext = new PlaneDirectionalContextFixture(
                level, clicked, Direction.SOUTH, new ItemStack(Items.RED_BED), Direction.UP);
        assertEquals(clicked, planeContext.getClickedPos());
        assertEquals(List.of(clicked, clicked.relative(Direction.SOUTH)),
                VoidErosionPlacementGuard.placementTargets((BlockItem) Items.RED_BED, planeContext));
    }

    @Test
    @DisplayName("点范围使用完整球严格边界并安全处理远坐标与长差值")
    void withinRangeUsesStrictSphereBoundaryAndHandlesFarCoordinates() {
        VoidSphereGeometry geometry = VoidSphereGeometry.ofLevel(1);
        BlockPos center = new BlockPos(100, 64, -200);
        VoidErosionPulse pulse = new VoidErosionPulse(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                Level.OVERWORLD, center, geometry, 0L);

        assertEquals(17, geometry.parameterRadius());
        assertTrue(pulse.withinRange(center));
        assertTrue(pulse.withinRange(center.offset(16, 0, 0)));
        assertFalse(pulse.withinRange(center.offset(17, 0, 0)));
        assertTrue(pulse.withinRange(center.offset(16, 5, 0)));
        assertFalse(pulse.withinRange(center.offset(16, 6, 0)));
        assertTrue(pulse.withinRange(center.offset(10, 10, 8)));
        assertFalse(pulse.withinRange(center.offset(10, 10, 10)));
        assertFalse(pulse.withinRange(new BlockPos(Integer.MAX_VALUE, center.getY(), center.getZ())));
        assertFalse(pulse.withinRange(new BlockPos(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE)));

        VoidErosionPulse edge = new VoidErosionPulse(
                UUID.fromString("00000000-0000-0000-0000-000000000002"),
                Level.OVERWORLD, new BlockPos(Integer.MIN_VALUE, 0, Integer.MIN_VALUE), geometry, 0L);
        assertFalse(edge.withinRange(new BlockPos(Integer.MAX_VALUE, 0, Integer.MAX_VALUE)));
        assertTrue(edge.withinRange(new BlockPos(Integer.MIN_VALUE + 16, 0, Integer.MIN_VALUE)));
        assertFalse(edge.withinRange(new BlockPos(Integer.MIN_VALUE + 17, 0, Integer.MIN_VALUE)));
    }

    @Test
    @DisplayName("闭区间盒取最近整数点，与盒内逐点结果一致并覆盖边界相切")
    void boxRangeMatchesPointQueriesAndHandlesClosestIntegerPoint() {
        VoidSphereGeometry geometry = VoidSphereGeometry.ofLevel(1);
        BlockPos center = BlockPos.ZERO;
        VoidErosionPulse pulse = new VoidErosionPulse(
                UUID.fromString("00000000-0000-0000-0000-000000000003"),
                Level.OVERWORLD, center, geometry, 0L);

        int[] samples = {-18, -17, -16, -8, -1, 0, 1, 8, 16, 17, 18};
        for (int dx : samples) {
            for (int dy : samples) {
                for (int dz : samples) {
                    BlockPos point = center.offset(dx, dy, dz);
                    assertTrue(pulse.withinRange(point) == pulse.withinRange(point, point),
                            "单点盒应等于点查询: " + point);
                }
            }
        }

        int[] boxCoords = {-2, 0, 16, 17};
        for (int minX : boxCoords) {
            for (int maxX : boxCoords) {
                for (int minY : boxCoords) {
                    for (int maxY : boxCoords) {
                        for (int minZ : boxCoords) {
                            for (int maxZ : boxCoords) {
                                BlockPos min = new BlockPos(minX, minY, minZ);
                                BlockPos max = new BlockPos(maxX, maxY, maxZ);
                                assertTrue(anyPointWithin(pulse, min, max) == pulse.withinRange(min, max),
                                        "盒查询应与盒内逐点一致: " + min + ".." + max);
                            }
                        }
                    }
                }
            }
        }

        assertTrue(pulse.withinRange(new BlockPos(-100, -100, -100), new BlockPos(100, 100, 100)));
        assertTrue(pulse.withinRange(new BlockPos(-1, -1, -1), new BlockPos(1, 1, 1)));
        assertFalse(pulse.withinRange(new BlockPos(100, 100, 100), new BlockPos(200, 200, 200)));
        assertTrue(pulse.withinRange(new BlockPos(16, 0, 0), new BlockPos(16, 0, 0)));
        assertFalse(pulse.withinRange(new BlockPos(17, 0, 0), new BlockPos(17, 0, 0)));
        assertTrue(pulse.withinRange(new BlockPos(16, 0, 0), new BlockPos(100, 0, 0)));
        assertFalse(pulse.withinRange(new BlockPos(17, 0, 0), new BlockPos(100, 0, 0)));
        assertFalse(pulse.withinRange(new BlockPos(17, 0, 0), new BlockPos(16, 0, 0)));
        assertTrue(pulse.withinRange(
                new BlockPos(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE),
                new BlockPos(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE)));
    }

    @Test
    @DisplayName("活动服务按同维度完整球提供全生命周期范围，FINISHED 与移出 ACTIVE 解除")
    void serviceQueriesActiveFullSphereAcrossLifecycleAndDimensions() throws Exception {
        List<VoidErosionPulse> active = activePulses();
        VoidSphereGeometry geometry = VoidSphereGeometry.ofLevel(1);
        BlockPos center = new BlockPos(0, 64, 0);
        VoidErosionPulse pulse = new VoidErosionPulse(
                UUID.fromString("00000000-0000-0000-0000-000000000004"),
                Level.OVERWORLD, center, geometry, 0L);
        active.add(pulse);

        assertEquals(VoidErosionFieldState.Stage.EXPANDING, pulse.stage());
        assertEquals(0, pulse.state().activeLayers(), "扩张初始尚无层数仍按完整球限制");
        assertTrue(VoidErosionService.blocksPlacement(Level.OVERWORLD, center));
        assertTrue(VoidErosionService.blocksPlacement(Level.OVERWORLD, center.offset(16, 0, 0)));
        assertFalse(VoidErosionService.blocksPlacement(Level.OVERWORLD, center.offset(17, 0, 0)));
        assertFalse(VoidErosionService.blocksPlacement(Level.NETHER, center));

        int guard = 0;
        while (pulse.stage() == VoidErosionFieldState.Stage.EXPANDING && guard++ < 1000) {
            int budget = pulse.state().expandBudget();
            assertTrue(budget > 0, "扩张阶段应始终授予预算");
            pulse.state().advanceExpand(budget);
        }
        assertEquals(VoidErosionFieldState.Stage.MAINTAINING, pulse.stage());
        assertTrue(pulse.state().release(0, 0, 0), "维持期释放中心格");
        assertFalse(pulse.state().convertedAt(0, 0, 0));
        assertTrue(VoidErosionService.blocksPlacement(Level.OVERWORLD, center),
                "已释放格仍受完整球范围限制");

        assertTrue(pulse.requestRetract(20L, VoidErosionPulse.RetractCause.PLAYER));
        assertEquals(VoidErosionFieldState.Stage.RETRACTING, pulse.stage());
        assertTrue(VoidErosionService.blocksPlacement(Level.OVERWORLD, center.offset(16, 0, 0)));
        int retractBudget = pulse.state().retractBudget();
        assertTrue(retractBudget > 0);
        pulse.state().advanceRetract(retractBudget);
        assertTrue(VoidErosionService.blocksPlacement(Level.OVERWORLD, center.offset(16, 0, 0)),
                "收回外层阶段边界格仍受限制");

        pulse.state().forceFinish();
        assertEquals(VoidErosionFieldState.Stage.FINISHED, pulse.stage());
        assertFalse(VoidErosionService.blocksPlacement(Level.OVERWORLD, center));
        assertFalse(VoidErosionService.blocksPlacement(Level.OVERWORLD, center.offset(16, 0, 0)));

        BlockPos netherCenter = new BlockPos(500, 64, 500);
        VoidErosionPulse removed = new VoidErosionPulse(
                UUID.fromString("00000000-0000-0000-0000-000000000005"),
                Level.NETHER, netherCenter, geometry, 0L);
        active.add(removed);
        assertTrue(VoidErosionService.blocksPlacement(Level.NETHER, netherCenter));
        active.remove(removed);
        assertFalse(VoidErosionService.blocksPlacement(Level.NETHER, netherCenter),
                "从 ACTIVE 移除后即使未 FINISHED 也解除");
    }

    @Test
    @DisplayName("多领域与盒查询跨维度一致，盒结果等于盒内任一点命中")
    void serviceMultiPulseAndBoxQueriesMatchPointQueries() throws Exception {
        List<VoidErosionPulse> active = activePulses();
        VoidSphereGeometry geometry = VoidSphereGeometry.ofLevel(1);
        BlockPos centerA = new BlockPos(0, 64, 0);
        BlockPos centerB = new BlockPos(100, 64, 0);
        BlockPos centerNether = new BlockPos(300, 64, 300);
        active.add(new VoidErosionPulse(
                UUID.fromString("00000000-0000-0000-0000-000000000006"),
                Level.OVERWORLD, centerA, geometry, 0L));
        active.add(new VoidErosionPulse(
                UUID.fromString("00000000-0000-0000-0000-000000000007"),
                Level.OVERWORLD, centerB, geometry, 0L));
        active.add(new VoidErosionPulse(
                UUID.fromString("00000000-0000-0000-0000-000000000008"),
                Level.NETHER, centerNether, geometry, 0L));

        assertTrue(VoidErosionService.blocksPlacement(Level.OVERWORLD, centerA));
        assertTrue(VoidErosionService.blocksPlacement(Level.OVERWORLD, centerB));
        assertFalse(VoidErosionService.blocksPlacement(Level.OVERWORLD, new BlockPos(50, 64, 0)));
        assertTrue(VoidErosionService.blocksPlacement(Level.NETHER, centerNether));
        assertFalse(VoidErosionService.blocksPlacement(Level.OVERWORLD, centerNether));

        assertTrue(VoidErosionService.blocksPlacement(Level.OVERWORLD,
                new BlockPos(-2, 62, -2), new BlockPos(2, 66, 2)));
        assertTrue(VoidErosionService.blocksPlacement(Level.OVERWORLD,
                new BlockPos(98, 62, -2), new BlockPos(102, 66, 2)));
        assertFalse(VoidErosionService.blocksPlacement(Level.OVERWORLD,
                new BlockPos(40, 62, -2), new BlockPos(60, 66, 2)));
        assertTrue(VoidErosionService.blocksPlacement(Level.OVERWORLD,
                new BlockPos(-2, 64, 0), new BlockPos(102, 64, 0)));
        assertFalse(VoidErosionService.blocksPlacement(Level.OVERWORLD,
                new BlockPos(17, 0, 0), new BlockPos(16, 0, 0)), "空盒不命中");

        assertServiceBoxMatchesPointQueries(Level.OVERWORLD,
                new BlockPos(-2, 62, -2), new BlockPos(2, 66, 2));
        assertServiceBoxMatchesPointQueries(Level.OVERWORLD,
                new BlockPos(14, 62, -2), new BlockPos(18, 66, 2));
        assertServiceBoxMatchesPointQueries(Level.OVERWORLD,
                new BlockPos(96, 62, -2), new BlockPos(104, 66, 2));
        assertServiceBoxMatchesPointQueries(Level.OVERWORLD,
                new BlockPos(40, 62, -2), new BlockPos(60, 66, 2));
        assertServiceBoxMatchesPointQueries(Level.NETHER,
                new BlockPos(298, 62, 298), new BlockPos(302, 66, 302));
    }

    private static boolean anyPointWithin(VoidErosionPulse pulse, BlockPos min, BlockPos max) {
        for (int x = min.getX(); x <= max.getX(); x++) {
            for (int y = min.getY(); y <= max.getY(); y++) {
                for (int z = min.getZ(); z <= max.getZ(); z++) {
                    if (pulse.withinRange(new BlockPos(x, y, z))) return true;
                }
            }
        }
        return false;
    }

    private static void assertServiceBoxMatchesPointQueries(ResourceKey<Level> dimension,
                                                            BlockPos min, BlockPos max) {
        boolean expected = false;
        for (int x = min.getX(); x <= max.getX() && !expected; x++) {
            for (int y = min.getY(); y <= max.getY() && !expected; y++) {
                for (int z = min.getZ(); z <= max.getZ(); z++) {
                    if (VoidErosionService.blocksPlacement(dimension, new BlockPos(x, y, z))) {
                        expected = true;
                        break;
                    }
                }
            }
        }
        assertTrue(expected == VoidErosionService.blocksPlacement(dimension, min, max),
                "服务盒查询应等于盒内任一点命中: " + min + ".." + max);
    }

    @SuppressWarnings("unchecked")
    private static List<VoidErosionPulse> activePulses() throws Exception {
        Field active = VoidErosionService.class.getDeclaredField("ACTIVE");
        active.setAccessible(true);
        return (List<VoidErosionPulse>) active.get(null);
    }

    private static BlockPlaceContext placeContext(Level level, BlockPos clicked, Item item) {
        BlockPos hit = clicked.below();
        BlockHitResult hitResult = new BlockHitResult(
                new Vec3(hit.getX() + 0.5D, hit.getY() + 0.5D, hit.getZ() + 0.5D),
                Direction.UP, hit, false);
        return new BlockPlaceContext(level, null, InteractionHand.MAIN_HAND,
                new ItemStack(item), hitResult);
    }

    /** AE2 PlaneDirectionalContext 的最小等价语义替身（仅验证 getClickedPos/getHorizontalDirection 契约）。 */
    private static final class PlaneDirectionalContextFixture extends BlockPlaceContext {
        private final BlockPos clicked;
        private final Direction horizontalDirection;

        private PlaneDirectionalContextFixture(Level level, BlockPos pos, Direction lookDirection,
                                               ItemStack stack, Direction facing) {
            super(level, null, InteractionHand.MAIN_HAND, stack,
                    new BlockHitResult(new Vec3(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D),
                            facing, pos, false));
            this.clicked = pos.immutable();
            this.horizontalDirection = lookDirection.getAxis() == Direction.Axis.Y ? Direction.NORTH : lookDirection;
        }

        @Override
        public BlockPos getClickedPos() {
            return clicked;
        }

        @Override
        public Direction getHorizontalDirection() {
            return horizontalDirection;
        }
    }

    private static Level newFakeLevel() throws Exception {
        Class<?> fixtures = Class.forName("dev.voidcore.phase2d.MinecraftTestFixtures");
        Method newFakeLevel = fixtures.getDeclaredMethod("newFakeLevel");
        newFakeLevel.setAccessible(true);
        return (Level) newFakeLevel.invoke(null);
    }

    private static void ensureEmptyFmlModLists() {
        try {
            Class<?> loadingModList = Class.forName("net.neoforged.fml.loading.LoadingModList");
            loadingModList.getMethod("of", List.class, List.class, List.class, List.class, Map.class)
                    .invoke(null, List.of(), List.of(), List.of(), List.of(), Map.of());
            Class<?> modListClass = Class.forName("net.neoforged.fml.ModList");
            Object modList = modListClass.getMethod("of", List.class, List.class)
                    .invoke(null, List.of(), List.of());
            Field indexedMods = modListClass.getDeclaredField("indexedMods");
            indexedMods.setAccessible(true);
            indexedMods.set(modList, Map.of());
        } catch (ClassNotFoundException absentFml) {
            // 无 FML 类的运行时：vanilla Bootstrap 仍会注册 Blocks/Items。
        } catch (ReflectiveOperationException unexpected) {
            throw new IllegalStateException("phase2d 测试夹具初始化失败", unexpected);
        }
    }
}
