package dev.voidcore.phase2d;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 真实 NeoForge {@link ItemStackHandler} 在 {@code deserializeNBT} 期间的回调契约测试。
 *
 * <p>目的：钉住 {@code PowerCoreBlockEntity.loadTag} 对 card/input/quantumSingularity 三个槽
 * 调用真实 {@code deserializeNBT} 时的依赖行为 —— 真实实现只触发 {@code onLoad()}，
 * <b>不</b>逐个触发 {@code onContentsChanged(slot)}；反序列化会按 NBT 的 {@code Size}
 * 重建槽数组、覆盖/清空已有槽位，而不会通过 {@code onContentsChanged} 通知宿主。</p>
 *
 * <p>只使用真实 Minecraft/NeoForge 类型与内存 NBT，不启动 FML、不接触存档文件。</p>
 */
class ItemStackHandlerLoadCallbackBehaviorTest {

    private static HolderLookup.Provider provider;

    @BeforeAll
    static void bootstrap() throws Exception {
        provider = MinecraftTestFixtures.ensureMinecraft();
    }

    /** 记录真实 ItemStackHandler 回调的探针子类。 */
    private static class RecordingHandler extends ItemStackHandler {
        int onLoadCount;
        final List<Integer> changedSlots = new ArrayList<>();

        RecordingHandler(int size) {
            super(size);
        }

        @Override
        protected void onContentsChanged(int slot) {
            changedSlots.add(slot);
        }

        @Override
        protected void onLoad() {
            onLoadCount++;
        }
    }

    @Test
    @DisplayName("deserializeNBT 只触发 onLoad 一次，不触发任何 onContentsChanged，即使写入了真实物品")
    void deserializeTriggersOnLoadOnceAndNeverOnContentsChanged() {
        RecordingHandler handler = new RecordingHandler(1);
        CompoundTag tag = MinecraftTestFixtures.serializedHandler(provider,
                new ItemStack(Items.STONE, 3));

        handler.deserializeNBT(provider, tag);

        assertEquals(1, handler.onLoadCount);
        assertTrue(handler.changedSlots.isEmpty(),
                "deserializeNBT must not call onContentsChanged: " + handler.changedSlots);
        assertEquals(3, handler.getStackInSlot(0).getCount());
        assertTrue(handler.getStackInSlot(0).is(Items.STONE));
    }

    @Test
    @DisplayName("deserializeNBT 覆盖已有槽位内容时静默替换，不触发 onContentsChanged")
    void deserializeSilentlyReplacesExistingSlotContent() {
        RecordingHandler handler = new RecordingHandler(1);
        handler.setStackInSlot(0, new ItemStack(Items.STONE, 5));
        handler.changedSlots.clear();

        CompoundTag tag = MinecraftTestFixtures.serializedHandler(provider,
                new ItemStack(Items.DIRT, 2));
        handler.deserializeNBT(provider, tag);

        assertEquals(1, handler.onLoadCount);
        assertTrue(handler.changedSlots.isEmpty(),
                "replacing slot content during deserialize must stay silent: " + handler.changedSlots);
        assertTrue(handler.getStackInSlot(0).is(Items.DIRT));
        assertEquals(2, handler.getStackInSlot(0).getCount());
    }

    @Test
    @DisplayName("空复合键（缺 Size/Items）会把已有槽位清空且不触发 onContentsChanged")
    void emptyCompoundClearsExistingSlotsWithoutCallback() {
        RecordingHandler handler = new RecordingHandler(1);
        handler.setStackInSlot(0, new ItemStack(Items.STONE, 5));
        handler.changedSlots.clear();

        handler.deserializeNBT(provider, new CompoundTag());

        assertEquals(1, handler.getSlots(), "missing Size keeps the current slot count");
        assertTrue(handler.getStackInSlot(0).isEmpty(), "missing Items leaves every slot empty");
        assertEquals(1, handler.onLoadCount);
        assertTrue(handler.changedSlots.isEmpty(),
                "clearing via deserialize must not notify onContentsChanged: " + handler.changedSlots);
    }

    @Test
    @DisplayName("Size 键按 NBT 重建槽数：变大清空旧槽，变 0 后访问越界抛真实 RuntimeException")
    void sizeKeyRebuildsSlotArrayAndZeroSizeMakesAccessThrow() {
        RecordingHandler handler = new RecordingHandler(1);
        handler.setStackInSlot(0, new ItemStack(Items.STONE, 5));
        handler.changedSlots.clear();

        CompoundTag grow = new CompoundTag();
        grow.putInt("Size", 2);
        handler.deserializeNBT(provider, grow);

        assertEquals(2, handler.getSlots());
        assertTrue(handler.getStackInSlot(0).isEmpty());
        assertTrue(handler.getStackInSlot(1).isEmpty());
        assertEquals(1, handler.onLoadCount);
        assertTrue(handler.changedSlots.isEmpty());

        CompoundTag shrinkToZero = new CompoundTag();
        shrinkToZero.putInt("Size", 0);
        handler.deserializeNBT(provider, shrinkToZero);

        assertEquals(0, handler.getSlots());
        assertEquals(2, handler.onLoadCount);
        assertTrue(handler.changedSlots.isEmpty());
        RuntimeException outOfRange = assertThrows(RuntimeException.class,
                () -> handler.getStackInSlot(0));
        assertTrue(outOfRange.getMessage().contains("not in valid range"),
                "unexpected message: " + outOfRange.getMessage());
    }

    @Test
    @DisplayName("Items 列表缺失但 Size=1 时清空槽位；无效物品 id 被解析丢弃后槽位保持为空")
    void missingItemsOrInvalidItemIdLeavesSlotEmptyAndStillCallsOnLoad() {
        RecordingHandler missingItems = new RecordingHandler(1);
        missingItems.setStackInSlot(0, new ItemStack(Items.STONE, 4));
        missingItems.changedSlots.clear();
        CompoundTag sizeOnly = new CompoundTag();
        sizeOnly.putInt("Size", 1);
        missingItems.deserializeNBT(provider, sizeOnly);
        assertTrue(missingItems.getStackInSlot(0).isEmpty());
        assertEquals(1, missingItems.onLoadCount);
        assertTrue(missingItems.changedSlots.isEmpty());

        RecordingHandler invalidItem = new RecordingHandler(1);
        invalidItem.setStackInSlot(0, new ItemStack(Items.STONE, 4));
        invalidItem.changedSlots.clear();
        CompoundTag badEntry = MinecraftTestFixtures.handlerTag(1,
                MinecraftTestFixtures.rawItemTag(0, "minecraft:not_an_item", 1));
        invalidItem.deserializeNBT(provider, badEntry);

        assertTrue(invalidItem.getStackInSlot(0).isEmpty(),
                "invalid item id must be dropped by ItemStack.parse");
        assertEquals(1, invalidItem.onLoadCount);
        assertTrue(invalidItem.changedSlots.isEmpty(),
                "dropping an invalid item must not call onContentsChanged");
    }

    @Test
    @DisplayName("越界 Slot 的条目被忽略，合法槽位仍被写入")
    void outOfRangeSlotEntryIsIgnoredWhileValidSlotLoads() {
        RecordingHandler handler = new RecordingHandler(1);
        CompoundTag tag = MinecraftTestFixtures.handlerTag(1,
                MinecraftTestFixtures.rawItemTag(0, "minecraft:stone", 2),
                MinecraftTestFixtures.rawItemTag(5, "minecraft:dirt", 7));

        handler.deserializeNBT(provider, tag);

        assertEquals(1, handler.getSlots());
        assertTrue(handler.getStackInSlot(0).is(Items.STONE));
        assertEquals(2, handler.getStackInSlot(0).getCount());
        assertEquals(1, handler.onLoadCount);
        assertTrue(handler.changedSlots.isEmpty());
    }

    @Test
    @DisplayName("重复 deserializeNBT 每次都触发 onLoad，且不产生 onContentsChanged；第二次以新 NBT 为准")
    void repeatedDeserializeCallsOnLoadEachTimeAndLastTagWins() {
        RecordingHandler handler = new RecordingHandler(1);
        CompoundTag first = MinecraftTestFixtures.serializedHandler(provider,
                new ItemStack(Items.STONE, 2));
        CompoundTag second = MinecraftTestFixtures.serializedHandler(provider,
                new ItemStack(Items.DIRT, 4));

        handler.deserializeNBT(provider, first);
        handler.deserializeNBT(provider, second);

        assertEquals(2, handler.onLoadCount);
        assertTrue(handler.changedSlots.isEmpty());
        assertTrue(handler.getStackInSlot(0).is(Items.DIRT));
        assertEquals(4, handler.getStackInSlot(0).getCount());
    }

    @Test
    @DisplayName("serializeNBT → deserializeNBT 往返保留真实物品与数量，且 onLoad 仅在反序列化侧触发")
    void serializeDeserializeRoundTripPreservesStackAndTriggersOnlyOnLoad() {
        RecordingHandler source = new RecordingHandler(1);
        source.setStackInSlot(0, new ItemStack(Items.STONE, 7));
        source.changedSlots.clear();
        CompoundTag saved = source.serializeNBT(provider);

        RecordingHandler target = new RecordingHandler(1);
        target.deserializeNBT(provider, saved);

        assertEquals(0, source.onLoadCount);
        assertEquals(1, target.onLoadCount);
        assertTrue(target.changedSlots.isEmpty());
        assertEquals(7, target.getStackInSlot(0).getCount());
        assertTrue(target.getStackInSlot(0).is(Items.STONE));
    }

    @Test
    @DisplayName("正常修改路径（setStackInSlot/insertItem/extractItem）会触发 onContentsChanged，与 deserialize 路径形成对照")
    void realMutationsDoTriggerOnContentsChangedUnlikeDeserialize() {
        RecordingHandler handler = new RecordingHandler(1);

        handler.setStackInSlot(0, new ItemStack(Items.STONE, 1));
        handler.insertItem(0, new ItemStack(Items.STONE, 2), false);
        handler.extractItem(0, 1, false);

        assertEquals(List.of(0, 0, 0), handler.changedSlots);
        assertEquals(0, handler.onLoadCount);

        handler.changedSlots.clear();
        handler.deserializeNBT(provider, MinecraftTestFixtures.serializedHandler(provider,
                new ItemStack(Items.STONE, 3)));
        assertTrue(handler.changedSlots.isEmpty());
        assertEquals(1, handler.onLoadCount);
    }

    @Test
    @DisplayName("空值边界：null tag 抛 NPE；Items 为空时 null provider 可用，Items 非空时才需要 provider")
    void nullTagAndNullProviderBoundaries() {
        RecordingHandler handler = new RecordingHandler(1);
        assertThrows(NullPointerException.class, () -> handler.deserializeNBT(provider, null));

        RecordingHandler emptyWithNullProvider = new RecordingHandler(1);
        emptyWithNullProvider.deserializeNBT(null, new CompoundTag());
        assertEquals(1, emptyWithNullProvider.onLoadCount);
        assertEquals(1, emptyWithNullProvider.getSlots());

        CompoundTag withItem = MinecraftTestFixtures.serializedHandler(provider,
                new ItemStack(Items.STONE, 1));
        assertThrows(NullPointerException.class,
                () -> new RecordingHandler(1).deserializeNBT(null, withItem));
    }

    @Test
    @DisplayName("deserializeNBT 不调用 isItemValid 谓词，受限槽也能装入任意可解析物品")
    void deserializeBypassesIsItemValidPredicate() {
        RecordingHandler restricted = new RecordingHandler(1) {
            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return stack.is(Items.DIRT);
            }
        };
        assertFalse(restricted.isItemValid(0, new ItemStack(Items.STONE, 1)));

        restricted.deserializeNBT(provider, MinecraftTestFixtures.serializedHandler(provider,
                new ItemStack(Items.STONE, 2)));

        assertTrue(restricted.getStackInSlot(0).is(Items.STONE),
                "deserializeNBT writes directly to stacks without predicate validation");
        assertEquals(2, restricted.getStackInSlot(0).getCount());
        assertEquals(1, restricted.onLoadCount);
        assertTrue(restricted.changedSlots.isEmpty());
    }

    @Test
    @DisplayName("同一 CompoundTag 被两个 handler 加载互不影响，且入参 tag 不被 deserializeNBT 改写")
    void sharedTagIsNotMutatedByDeserialize() {
        CompoundTag tag = MinecraftTestFixtures.handlerTag(1,
                MinecraftTestFixtures.rawItemTag(0, "minecraft:stone", 6));
        CompoundTag snapshot = tag.copy();

        RecordingHandler first = new RecordingHandler(1);
        RecordingHandler second = new RecordingHandler(1);
        first.deserializeNBT(provider, tag);
        second.deserializeNBT(provider, tag);

        assertEquals(snapshot, tag, "deserializeNBT must not mutate the input tag");
        assertNotNull(first.getStackInSlot(0));
        assertTrue(first.getStackInSlot(0).is(Items.STONE));
        assertTrue(second.getStackInSlot(0).is(Items.STONE));
        assertEquals(6, second.getStackInSlot(0).getCount());
        assertSame(Items.STONE, first.getStackInSlot(0).getItem());
        assertEquals(1, first.onLoadCount);
        assertEquals(1, second.onLoadCount);
        assertTrue(first.changedSlots.isEmpty());
        assertTrue(second.changedSlots.isEmpty());
    }

    @Test
    @DisplayName("Items 键类型不是列表时按空列表处理，仍触发 onLoad 并清空旧内容")
    void wrongItemsTagTypeTreatedAsEmptyList() {
        RecordingHandler handler = new RecordingHandler(1);
        handler.setStackInSlot(0, new ItemStack(Items.STONE, 3));
        handler.changedSlots.clear();
        CompoundTag wrongType = new CompoundTag();
        wrongType.putInt("Size", 1);
        wrongType.putString("Items", "not-a-list");

        handler.deserializeNBT(provider, wrongType);

        assertTrue(handler.getStackInSlot(0).isEmpty());
        assertEquals(1, handler.onLoadCount);
        assertTrue(handler.changedSlots.isEmpty());
    }
}
