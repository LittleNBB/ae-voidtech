package dev.voidcore.phase2d;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Lifecycle;
import dev.voidcore.logic.PaymentPlan;
import dev.voidcore.logic.Payments;
import dev.voidcore.logic.UpgradeCost;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.WritableRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.BooleanAttribute;
import net.neoforged.neoforge.common.PercentageAttribute;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link Payments} 背包入口的最小动态行为测试。
 *
 * <p>只通过测试专用 {@link Player} 子类持有的真实 Minecraft {@link Inventory}，直接调用
 * {@link Payments#payFromInventory}、{@link Payments#planForInventory} 与
 * {@link Payments#canPayFromInventory}，覆盖：跨槽凑齐同一需求后的精确扣减与多余保留、
 * 预检只读、以及多成本任一不足时整单失败且无部分扣款。</p>
 *
 * <p>不覆盖 ME 通道、真实 AE2 网络或 {@code PowerCoreBlockEntity#tryUpgrade}。</p>
 *
 * <p><b>运行前提</b>：{@code Payments} 的编译期签名/字节码引用 AE2 类型，而标准
 * {@code phase2dTest} 运行时不含 AE2。沿用现有 phase2dTest 约定，在 {@code @BeforeAll}
 * 用 {@link MinecraftTestFixtures#isAe2Present()} 守卫：AE2 缺席时整类 assumption 跳过；
 * AE2 运行时存在时真实执行全部断言。</p>
 */
class PaymentsBehaviorTest {

    @BeforeAll
    static void bootstrap() throws Exception {
        assumeTrue(MinecraftTestFixtures.isAe2Present(),
                "Payments references AE2 types at runtime; run with AE2 on test runtime classpath");
        MinecraftTestFixtures.ensureMinecraft();
        ensureNeoForgeFluidTypes();
        ensureNeoForgeAttributes();
    }

    private static void ensureNeoForgeAttributes() throws Exception {
        ResourceKey<Attribute> swimSpeed = ResourceKey.create(Registries.ATTRIBUTE,
                ResourceLocation.fromNamespaceAndPath("neoforge", "swim_speed"));
        ResourceKey<Attribute> nameTagDistance = ResourceKey.create(Registries.ATTRIBUTE,
                ResourceLocation.fromNamespaceAndPath("neoforge", "nametag_distance"));
        ResourceKey<Attribute> creativeFlight = ResourceKey.create(Registries.ATTRIBUTE,
                ResourceLocation.fromNamespaceAndPath("neoforge", "creative_flight"));
        boolean missingSwimSpeed = BuiltInRegistries.ATTRIBUTE.getOptional(swimSpeed).isEmpty();
        boolean missingNameTagDistance = BuiltInRegistries.ATTRIBUTE.getOptional(nameTagDistance).isEmpty();
        boolean missingCreativeFlight = BuiltInRegistries.ATTRIBUTE.getOptional(creativeFlight).isEmpty();
        if (!missingSwimSpeed && !missingNameTagDistance && !missingCreativeFlight) {
            return;
        }
        BuiltInRegistries.ATTRIBUTE.getClass().getMethod("unfreeze").invoke(BuiltInRegistries.ATTRIBUTE);
        WritableRegistry<Attribute> registry = (WritableRegistry<Attribute>) BuiltInRegistries.ATTRIBUTE;
        if (missingSwimSpeed) {
            registry.register(swimSpeed,
                    new PercentageAttribute("neoforge.swim_speed", 1.0D, 0.0D, 1024.0D).setSyncable(true),
                    RegistrationInfo.BUILT_IN);
        }
        if (missingNameTagDistance) {
            registry.register(nameTagDistance,
                    new RangedAttribute("neoforge.name_tag_distance", 64.0D, 0.0D, 64.0D)
                            .setSyncable(true).setSentiment(Attribute.Sentiment.NEUTRAL),
                    RegistrationInfo.BUILT_IN);
        }
        if (missingCreativeFlight) {
            registry.register(creativeFlight,
                    new BooleanAttribute("neoforge.creative_flight", false).setSyncable(true),
                    RegistrationInfo.BUILT_IN);
        }
    }

    private static void ensureNeoForgeFluidTypes() throws Exception {
        if (BuiltInRegistries.REGISTRY.get(NeoForgeRegistries.Keys.FLUID_TYPES.location()) != null) {
            return;
        }
        BuiltInRegistries.REGISTRY.getClass().getMethod("unfreeze").invoke(BuiltInRegistries.REGISTRY);
        MappedRegistry<FluidType> registry = new MappedRegistry<>(
                NeoForgeRegistries.Keys.FLUID_TYPES, Lifecycle.stable(), false);
        ResourceKey<FluidType> empty = ResourceKey.create(
                NeoForgeRegistries.Keys.FLUID_TYPES,
                ResourceLocation.withDefaultNamespace("empty"));
        registry.register(empty, new FluidType(FluidType.Properties.create()), RegistrationInfo.BUILT_IN);
        registry.freeze();
        @SuppressWarnings({"unchecked", "rawtypes"})
        WritableRegistry root = (WritableRegistry) BuiltInRegistries.REGISTRY;
        root.register(NeoForgeRegistries.Keys.FLUID_TYPES, registry, RegistrationInfo.BUILT_IN);
    }

    /** 测试专用 Player：使用真实 Minecraft Inventory，固定为非旁观、非创造。 */
    private static final class InventoryTestPlayer extends Player {
        InventoryTestPlayer(Level level) {
            super(level, BlockPos.ZERO, 0.0F, new GameProfile(
                    UUID.fromString("00000000-0000-0000-0000-000000000152"), "payments-behavior-test"));
            getAbilities().instabuild = false;
        }

        @Override
        public boolean isSpectator() {
            return false;
        }

        @Override
        public boolean isCreative() {
            return false;
        }
    }

    private static InventoryTestPlayer newPlayer() throws Exception {
        return new InventoryTestPlayer(MinecraftTestFixtures.newFakeLevel());
    }

    private static UpgradeCost cost(ItemStack... stacks) {
        return new UpgradeCost(List.of(stacks));
    }

    private static void setSlot(Player player, int slot, Item item, int count) {
        player.getInventory().setItem(slot, new ItemStack(item, count));
    }

    private static int countOf(Inventory inventory, Item item) {
        int total = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static List<ItemStack> snapshot(Inventory inventory) {
        List<ItemStack> copy = new ArrayList<>(inventory.getContainerSize());
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            copy.add(inventory.getItem(slot).copy());
        }
        return copy;
    }

    private static void assertSnapshotEquals(List<ItemStack> expected, Inventory inventory) {
        assertEquals(expected.size(), inventory.getContainerSize());
        for (int slot = 0; slot < expected.size(); slot++) {
            ItemStack before = expected.get(slot);
            ItemStack after = inventory.getItem(slot);
            assertEquals(before.isEmpty(), after.isEmpty(),
                    "slot " + slot + " empty state changed");
            if (!before.isEmpty()) {
                assertTrue(after.is(before.getItem()),
                        "slot " + slot + " item changed: " + before.getItem() + " -> " + after.getItem());
                assertEquals(before.getCount(), after.getCount(),
                        "slot " + slot + " count changed");
            }
        }
    }

    @Test
    @DisplayName("同一需求可由多个背包槽位凑齐：按计划精确扣除并保留多余物品")
    void payFromInventorySpreadsOneNeedAcrossSlotsAndKeepsLeftovers() throws Exception {
        InventoryTestPlayer player = newPlayer();
        Inventory inventory = player.getInventory();
        setSlot(player, 0, Items.STONE, 6);
        setSlot(player, 5, Items.STONE, 7);
        setSlot(player, 12, Items.STONE, 2);
        setSlot(player, 20, Items.DIRT, 9);
        UpgradeCost cost = cost(new ItemStack(Items.STONE, 10));

        PaymentPlan.Result plan = Payments.planForInventory(player, cost);
        assertNotNull(plan);
        assertTrue(plan.complete());
        assertEquals(List.of(new PaymentPlan.Take("minecraft:stone", 10L)), plan.takes(),
                "plan should request exactly 10 stone");

        assertTrue(Payments.payFromInventory(player, cost));

        assertTrue(inventory.getItem(0).isEmpty(), "slot 0 should be fully consumed");
        assertTrue(inventory.getItem(5).is(Items.STONE));
        assertEquals(3, inventory.getItem(5).getCount(), "slot 5 should keep its 3 excess stone");
        assertTrue(inventory.getItem(12).is(Items.STONE));
        assertEquals(2, inventory.getItem(12).getCount(), "slot 12 should not be touched");
        assertTrue(inventory.getItem(20).is(Items.DIRT));
        assertEquals(9, inventory.getItem(20).getCount(), "unrelated item should be preserved");
        assertEquals(5, countOf(inventory, Items.STONE), "15 stone - 10 paid = 5 remaining");
    }

    @Test
    @DisplayName("planForInventory 与 canPayFromInventory 只读：每槽 item/count 前后不变")
    void planAndCanPayFromInventoryAreReadOnly() throws Exception {
        InventoryTestPlayer player = newPlayer();
        Inventory inventory = player.getInventory();
        setSlot(player, 0, Items.STONE, 8);
        setSlot(player, 4, Items.STONE, 4);
        setSlot(player, 9, Items.DIRT, 5);
        setSlot(player, 20, Items.DIRT, 6);
        UpgradeCost cost = cost(new ItemStack(Items.STONE, 10), new ItemStack(Items.DIRT, 8));
        List<ItemStack> before = snapshot(inventory);

        PaymentPlan.Result plan = Payments.planForInventory(player, cost);
        assertNotNull(plan);
        assertTrue(plan.complete());
        assertEquals(List.of(
                new PaymentPlan.Take("minecraft:stone", 10L),
                new PaymentPlan.Take("minecraft:dirt", 8L)), plan.takes());
        assertTrue(Payments.canPayFromInventory(player, cost));
        assertSnapshotEquals(before, inventory);

        UpgradeCost unaffordable = cost(new ItemStack(Items.STONE, 99));
        List<ItemStack> beforeShortfall = snapshot(inventory);
        PaymentPlan.Result shortPlan = Payments.planForInventory(player, unaffordable);
        assertNotNull(shortPlan);
        assertFalse(shortPlan.complete());
        assertFalse(Payments.canPayFromInventory(player, unaffordable));
        assertSnapshotEquals(beforeShortfall, inventory);
    }

    @Test
    @DisplayName("多成本任一不足时整单失败：不扣任何材料，所有槽 item/count 保持原值")
    void payFromInventoryFailsWholeOrderWithoutPartialDeduction() throws Exception {
        InventoryTestPlayer player = newPlayer();
        Inventory inventory = player.getInventory();
        setSlot(player, 0, Items.STONE, 8);
        setSlot(player, 3, Items.STONE, 4);
        setSlot(player, 7, Items.DIRT, 4);
        setSlot(player, 11, Items.DIRT, 2);
        UpgradeCost cost = cost(new ItemStack(Items.STONE, 5), new ItemStack(Items.DIRT, 10));
        List<ItemStack> before = snapshot(inventory);

        PaymentPlan.Result plan = Payments.planForInventory(player, cost);
        assertNotNull(plan);
        assertFalse(plan.complete(), "dirt is short: 6 available < 10 required");
        assertFalse(Payments.canPayFromInventory(player, cost));

        assertFalse(Payments.payFromInventory(player, cost));
        assertSnapshotEquals(before, inventory);
        assertEquals(12, countOf(inventory, Items.STONE), "stone must not be partially deducted");
        assertEquals(6, countOf(inventory, Items.DIRT));

        UpgradeCost shortFirst = cost(new ItemStack(Items.DIRT, 10), new ItemStack(Items.STONE, 5));
        assertFalse(Payments.payFromInventory(player, shortFirst));
        assertSnapshotEquals(before, inventory);
    }
}
