package dev.voidcore.phase2d;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 真实 {@code PowerCoreBlockEntity.loadTag} 对 card/input/quantumSingularity 三个真实
 * {@code ItemStackHandler} 执行 {@code deserializeNBT} 的行为测试。
 *
 * <p>直接实例化主树真实 {@code PowerCoreBlockEntity}（注册真实 {@code voidcore}/AE2 物品与
 * BE 类型，挂真实 {@code Level} 子类记录回调），覆盖：合法 NBT 恢复、空复合键静默清空、
 * 缺失键保留旧值、重复加载以最后一次为准、非法奇点触发的显式清洗回调、真实改动路径的
 * 回调对照，以及 saveAdditional 往返与待保存状态不变。</p>
 *
 * <p><b>运行前提</b>：真实 {@code PowerCoreBlockEntity} 继承 AE2 的
 * {@code AENetworkedBlockEntity} 并在构造器访问 {@code AEItems}；标准 {@code phase2dTest}
 * 的守卫测试要求 AE2 不在类路径，因此本类在标准任务中由 assumption 跳过，在 TEMP 专用
 * 真实 AE2 运行时任务中执行。</p>
 */
class PowerCoreLoadTagHandlerBehaviorTest {

    private static HolderLookup.Provider provider;
    private MinecraftTestFixtures.FakeLevel level;
    private BlockEntity core;

    @BeforeAll
    static void bootstrap() throws Exception {
        assumeTrue(MinecraftTestFixtures.isAe2Present(),
                "PowerCoreBlockEntity requires AE2 runtime types; run with AE2 on test runtime classpath");
        provider = MinecraftTestFixtures.ensureAe2Environment();
    }

    @BeforeEach
    void newCore() throws Exception {
        level = MinecraftTestFixtures.newFakeLevel();
        core = MinecraftTestFixtures.newPowerCore(level);
    }

    private CompoundTag validTag() {
        CompoundTag tag = new CompoundTag();
        tag.put("card", MinecraftTestFixtures.serializedHandler(provider,
                MinecraftTestFixtures.stack(MinecraftTestFixtures.item(MinecraftTestFixtures.COMPAT_CARD_ID), 1)));
        tag.put("input", MinecraftTestFixtures.serializedHandler(provider,
                MinecraftTestFixtures.stack(net.minecraft.world.item.Items.STONE, 5)));
        tag.put("quantumSingularity", MinecraftTestFixtures.serializedHandler(provider,
                MinecraftTestFixtures.stack(MinecraftTestFixtures.item(MinecraftTestFixtures.AE2_QUANTUM_ID), 1)));
        return tag;
    }

    @Test
    @DisplayName("合法 NBT 加载恢复三个槽位，且不触发任何 BlockEntity 回调事件")
    void validLoadRestoresAllThreeHandlersWithoutCallbackEvents() throws Exception {
        MinecraftTestFixtures.loadTag(core, validTag(), provider);

        assertTrue(level.events.isEmpty(),
                "deserializeNBT only calls onLoad, so no setChanged/invalidate/sendBlockUpdated expected: " + level.events);
        assertTrue(MinecraftTestFixtures.hasCompatCard(core));
        assertEquals(MinecraftTestFixtures.item(MinecraftTestFixtures.COMPAT_CARD_ID),
                MinecraftTestFixtures.cardHandler(core).getStackInSlot(0).getItem());

        ItemStack input = MinecraftTestFixtures.inputView(core).getStackInSlot(0);
        assertTrue(input.is(net.minecraft.world.item.Items.STONE));
        assertEquals(5, input.getCount());

        ItemStack quantum = MinecraftTestFixtures.quantumHandler(core).getStackInSlot(0);
        assertEquals(MinecraftTestFixtures.item(MinecraftTestFixtures.AE2_QUANTUM_ID), quantum.getItem());
        assertEquals("EMPTY", MinecraftTestFixtures.quantumLinkState(core).toString());
    }

    @Test
    @DisplayName("空复合键清空三槽：card/input 静默清空；quantumSingularity 空键仍走显式清洗并触发 setChanged")
    void emptyHandlerCompoundsClearSlotsWithOnlyQuantumCleanupCallback() throws Exception {
        MinecraftTestFixtures.loadTag(core, validTag(), provider);
        level.events.clear();

        CompoundTag empty = new CompoundTag();
        empty.put("card", new CompoundTag());
        empty.put("input", new CompoundTag());
        empty.put("quantumSingularity", new CompoundTag());
        MinecraftTestFixtures.loadTag(core, empty, provider);

        // card/input 的 deserialize 走 onLoad，不触发 onContentsChanged；
        // quantumSingularity 在 deserialize 清空后，loadTag 的无条件清洗再调用
        // setStackInSlot(EMPTY)，因此产生一次 setChanged 回调链（即便槽位本已为空）。
        assertEquals(List.of(
                "blockEntityChanged:BlockPos{x=1, y=2, z=3}",
                "updateNeighbourForOutputSignal:BlockPos{x=1, y=2, z=3}"), level.events,
                "only the explicit quantum cleanup setStackInSlot(EMPTY) should fire callbacks");
        assertTrue(MinecraftTestFixtures.cardHandler(core).getStackInSlot(0).isEmpty());
        assertTrue(MinecraftTestFixtures.inputView(core).getStackInSlot(0).isEmpty());
        assertTrue(MinecraftTestFixtures.quantumHandler(core).getStackInSlot(0).isEmpty());
        assertFalse(MinecraftTestFixtures.hasCompatCard(core));
    }

    @Test
    @DisplayName("缺失 card/input/quantumSingularity 键时保留原槽位，不触发回调")
    void missingKeysPreservePreviouslyLoadedSlots() throws Exception {
        MinecraftTestFixtures.loadTag(core, validTag(), provider);
        level.events.clear();

        MinecraftTestFixtures.loadTag(core, new CompoundTag(), provider);

        assertTrue(level.events.isEmpty(), "missing keys must not cause callbacks: " + level.events);
        assertTrue(MinecraftTestFixtures.hasCompatCard(core));
        assertEquals(5, MinecraftTestFixtures.inputView(core).getStackInSlot(0).getCount());
        assertEquals(MinecraftTestFixtures.item(MinecraftTestFixtures.AE2_QUANTUM_ID),
                MinecraftTestFixtures.quantumHandler(core).getStackInSlot(0).getItem());
    }

    @Test
    @DisplayName("重复加载同一核心以最后一次 NBT 为准，不触发 onContentsChanged 回调")
    void repeatedLoadLastTagWinsWithoutCallbacks() throws Exception {
        MinecraftTestFixtures.loadTag(core, validTag(), provider);
        level.events.clear();

        CompoundTag second = new CompoundTag();
        second.put("input", MinecraftTestFixtures.serializedHandler(provider,
                new ItemStack(net.minecraft.world.item.Items.DIRT, 2)));
        second.put("card", new CompoundTag());
        MinecraftTestFixtures.loadTag(core, second, provider);

        assertTrue(level.events.isEmpty(), "second load must stay silent: " + level.events);
        assertTrue(MinecraftTestFixtures.cardHandler(core).getStackInSlot(0).isEmpty());
        ItemStack input = MinecraftTestFixtures.inputView(core).getStackInSlot(0);
        assertTrue(input.is(net.minecraft.world.item.Items.DIRT));
        assertEquals(2, input.getCount());
        // quantumSingularity key absent in second tag -> preserved from first load
        assertEquals(MinecraftTestFixtures.item(MinecraftTestFixtures.AE2_QUANTUM_ID),
                MinecraftTestFixtures.quantumHandler(core).getStackInSlot(0).getItem());
    }

    @Test
    @DisplayName("非法奇点反序列化后显式清洗调用 setStackInSlot(EMPTY)，触发 setChanged 回调链")
    void invalidQuantumSingularityCleanupTriggersCallbackChain() throws Exception {
        MinecraftTestFixtures.loadTag(core, validTag(), provider);
        level.events.clear();

        CompoundTag invalid = new CompoundTag();
        invalid.put("quantumSingularity", MinecraftTestFixtures.serializedHandler(provider,
                new ItemStack(net.minecraft.world.item.Items.STONE, 1)));
        MinecraftTestFixtures.loadTag(core, invalid, provider);

        assertTrue(MinecraftTestFixtures.quantumHandler(core).getStackInSlot(0).isEmpty());
        assertEquals(List.of(
                "blockEntityChanged:BlockPos{x=1, y=2, z=3}",
                "updateNeighbourForOutputSignal:BlockPos{x=1, y=2, z=3}"), level.events,
                "explicit cleanup setStackInSlot(EMPTY) must fire onQuantumSingularityChanged -> setChanged");
    }

    @Test
    @DisplayName("合法奇点加载不触发奇点槽回调：deserialize 走 onLoad，既有量子连接状态不被 loadTag 触碰")
    void validQuantumLoadDoesNotTriggerSlotChangedCallback() throws Exception {
        MinecraftTestFixtures.setQuantumLinkState(core, dev.voidcore.logic.QuantumLinkState.LINKED);
        MinecraftTestFixtures.loadTag(core, validTag(), provider);

        assertTrue(level.events.isEmpty(), "valid quantum load must not fire slot callbacks: " + level.events);
        assertEquals("LINKED", MinecraftTestFixtures.quantumLinkState(core).toString(),
                "deserializeNBT does not call onQuantumSingularityChanged, so loadTag does not invoke quantumLink.onSlotChanged or clear()");
    }

    @Test
    @DisplayName("真实卡槽改动触发 onCardChanged 完整回调链，与 deserialize 的静默形成对照")
    void cardSlotMutationFiresFullCallbackChain() throws Exception {
        MinecraftTestFixtures.loadTag(core, validTag(), provider);
        level.events.clear();

        MinecraftTestFixtures.cardHandler(core).setStackInSlot(0, ItemStack.EMPTY);

        assertEquals(List.of(
                "blockEntityChanged:BlockPos{x=1, y=2, z=3}",
                "updateNeighbourForOutputSignal:BlockPos{x=1, y=2, z=3}",
                "invalidateCapabilities:BlockPos{x=1, y=2, z=3}",
                "sendBlockUpdated:BlockPos{x=1, y=2, z=3}"), level.events);
        assertFalse(MinecraftTestFixtures.hasCompatCard(core));
    }

    @Test
    @DisplayName("真实输入槽改动触发 setChanged；对外 inputView 仍禁止 extractItem 抽回")
    void inputSlotMutationFiresSetChangedAndInputViewStillBlocksExtraction() throws Exception {
        MinecraftTestFixtures.loadTag(core, validTag(), provider);
        level.events.clear();

        ItemStack extracted = MinecraftTestFixtures.inputView(core).extractItem(0, 1, false);
        assertTrue(extracted.isEmpty(), "external inputView must never allow extraction");
        assertTrue(level.events.isEmpty(), "blocked extraction must not mutate or notify");
        assertEquals(5, MinecraftTestFixtures.inputView(core).getStackInSlot(0).getCount());

        ItemStackHandler rawInput = MinecraftTestFixtures.rawInputHandler(core);
        rawInput.setStackInSlot(0, new ItemStack(net.minecraft.world.item.Items.DIRT, 1));

        assertEquals(List.of(
                "blockEntityChanged:BlockPos{x=1, y=2, z=3}",
                "updateNeighbourForOutputSignal:BlockPos{x=1, y=2, z=3}"), level.events);
        assertTrue(MinecraftTestFixtures.inputView(core).getStackInSlot(0).is(net.minecraft.world.item.Items.DIRT));
    }

    @Test
    @DisplayName("saveAdditional 往返保留三个槽位；空奇点不写出 quantumSingularity 键")
    void saveAdditionalRoundTripPreservesHandlersAndOmitsEmptyQuantumKey() throws Exception {
        MinecraftTestFixtures.loadTag(core, validTag(), provider);
        CompoundTag saved = MinecraftTestFixtures.saveAdditional(core, provider);

        assertTrue(saved.contains("card"));
        assertTrue(saved.contains("input"));
        assertTrue(saved.contains("quantumSingularity"));
        assertEquals(1, saved.getCompound("card").getList("Items", 10).size());
        assertEquals(5, saved.getCompound("input").getList("Items", 10).getCompound(0).getInt("count"));
        assertEquals("ae2:quantum_entangled_singularity",
                saved.getCompound("quantumSingularity").getList("Items", 10).getCompound(0).getString("id"));

        BlockEntity reloaded = MinecraftTestFixtures.newPowerCore(MinecraftTestFixtures.newFakeLevel());
        MinecraftTestFixtures.loadTag(reloaded, saved, provider);
        assertTrue(MinecraftTestFixtures.hasCompatCard(reloaded));
        assertEquals(5, MinecraftTestFixtures.inputView(reloaded).getStackInSlot(0).getCount());
        assertEquals(MinecraftTestFixtures.item(MinecraftTestFixtures.AE2_QUANTUM_ID),
                MinecraftTestFixtures.quantumHandler(reloaded).getStackInSlot(0).getItem());

        // 清空奇点后存档不再产生该键
        CompoundTag cleared = new CompoundTag();
        cleared.put("quantumSingularity", new CompoundTag());
        MinecraftTestFixtures.loadTag(reloaded, cleared, provider);
        CompoundTag savedAgain = MinecraftTestFixtures.saveAdditional(reloaded, provider);
        assertFalse(savedAgain.contains("quantumSingularity"),
                "empty quantum slot must not serialize its key");
    }

    @Test
    @DisplayName("input 加载不受时代门禁 isItemValid 拦截；空值 NBT 与缺失键语义区分明确")
    void inputLoadBypassesEraGateWhileMissingKeysKeepState() throws Exception {
        // 当前测试 JVM 无升级树快照，matterEraRank()=UNKNOWN(0) -> itemSlotOpen=false，
        // 但 deserializeNBT 不调用 isItemValid，因此已存档物品仍能读回。
        MinecraftTestFixtures.loadTag(core, validTag(), provider);
        assertTrue(MinecraftTestFixtures.inputView(core).getStackInSlot(0).is(net.minecraft.world.item.Items.STONE));
        assertTrue(MinecraftTestFixtures.inputView(core).getStackInSlot(0).getCount() == 5);

        // 缺失 input 键：保留当前内容
        MinecraftTestFixtures.loadTag(core, new CompoundTag(), provider);
        assertEquals(5, MinecraftTestFixtures.inputView(core).getStackInSlot(0).getCount());
    }
}
