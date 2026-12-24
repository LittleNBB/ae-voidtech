package dev.voidcore.event;

import dev.voidcore.VoidCore;
import dev.voidcore.registry.ModItems;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * <b>虚空结晶的唯一合成方式</b>（PLAN §5.1 / S2）。
 *
 * <p><b>命名说明</b>：本流程的产物是 {@code voidcore:void_core}，显示名「<b>虚空结晶</b>」
 * —— 它是<b>材料物品</b>，不是方块（2026-12-03 用户裁决，见 {@link ModItems#VOID_CORE}）。
 * 类名 {@code GenesisHandler} 与文案键 {@code voidcore.msg.genesis.*} 保持不变
 * （改名会牵动注册、文案与存档，收益只是措辞一致），但<b>阅读代码时不要按「仪式」去理解需求</b>。
 * 「诞生仪式」是早期与 AI 交流时产生的错误命名，它不是某种仪式系统，
 * 就是「虚空结晶怎么合成」这件事本身。</p>
 *
 * <p>机制照搬 Flux Networks 的「通量粉尘」伪合成（{@code sonar.fluxnetworks.register.EventHandler}
 * 的 {@code onPlayerInteract(LeftClickBlock)}）：<strong>三层压缩</strong>——
 * 基岩在下（{@code pos.below(2)}）、六种材料实体在中间格（{@code pos.below()}）、
 * 黑曜石悬在正上方（{@code pos}）；玩家<strong>左键黑曜石</strong>触发。</p>
 *
 * <p><b>材料完整性守卫</b>：六种必需材料在 {@link Materials} 首次使用时一次性解析；
 * 任一必需项解析失败时，{@link #onLeftClickBlock} 在入口直接返回（解析阶段已记录一次
 * 清晰日志，逐次点击不重复刷屏），不扫描掉落、不移除黑曜石、不消耗材料、不产出结晶，
 * 也不取消左键挖掘事件。</p>
 *
 * <p>判定顺序（全部在服务端；逐条失败即返回）：</p>
 * <ol>
 *   <li>六种必需材料全部解析成功（不足六种 → 记录日志后静默放行）；</li>
 *   <li>左键的方块是 {@code minecraft:obsidian}（→ 否则静默放行，让原版挖掘继续）；</li>
 *   <li>黑曜石下方第二格是 {@code minecraft:bedrock}（三层结构不成立 → 静默放行）；</li>
 *   <li>中间格 {@code pos.below()} 内 6 种掉落物各 ≥1（缺料 → 只提示、不取消、不消耗）；</li>
 *   <li>全满足 → 移除黑曜石，每种材料扣 1，在原来位置弹出 {@code voidcore:void_core}
 *       掉落物（无拾取延迟、向上弹 0.2），再播音效/粒子/广播。</li>
 * </ol>
 *
 * <p>没有照搬 Flux 的 512 上限与「概率变圆石」：那是为廉价红石设计的平衡；本合成固定消耗
 * 6 种贵重材料，成功应当确定。</p>
 */
@EventBusSubscriber(modid = VoidCore.MODID)
public final class GenesisHandler {

    /** 成功提示的广播半径（PLAN §5.1「给 3 格内的玩家发消息」）。 */
    private static final double MESSAGE_RADIUS = 3.0D;

    /** 同玩家冷却（tick），只用于防连点重复判定。 */
    private static final long COOLDOWN_TICKS = 5L;

    /** 冷却表最大容量，超过就整体清空（防止玩家长时间在线攒内存）。 */
    private static final int MAX_TRACKED_PLAYERS = 512;

    /** 创生合成所需材料种数：六种各至少 1 个，缺一不可。 */
    private static final int REQUIRED_MATERIAL_COUNT = 6;

    private static final GenesisAttemptCache LAST_ATTEMPTS =
            new GenesisAttemptCache(COOLDOWN_TICKS, MAX_TRACKED_PLAYERS);

    private GenesisHandler() {
    }

    /**
     * 入口完整性判定：解析后的必需材料表必须恰好包含六种材料。
     *
     * <p>AE2 是硬依赖，正常注册表下六项均存在；若因物品缺失、id 变更或注册表异常导致
     * {@link Materials} 过滤掉任意一项，本方法返回 {@code false}，由
     * {@link #onLeftClickBlock} 在任何结构判定、冷却、掉落扫描与结算副作用之前直接返回。</p>
     */
    static boolean hasAllRequiredMaterials(List<Item> items) {
        return items.size() == REQUIRED_MATERIAL_COUNT;
    }

    /**
     * 合成材料的懒解析容器。
     *
     * <p>为什么不在静态字段里直接查 {@link BuiltInRegistries#ITEM}：{@code @EventBusSubscriber}
     * 的类扫描发生在注册表冻结之前，类初始化里查表会拿到空气（AE2 的物品还没注册）。
     * 嵌套类的静态字段直到第一次被读取才初始化——那时已在世界运行期。</p>
     */
    private static final class Materials {
        private static final List<Item> ITEMS = create();

        private static List<Item> create() {
            List<String> ids = List.of(
                    "ae2:charged_certus_quartz_crystal",
                    "ae2:fluix_crystal",
                    "minecraft:copper_ingot",
                    "minecraft:iron_ingot",
                    "minecraft:flint",
                    "minecraft:diamond");
            List<Item> candidates = List.of(
                    lookup("ae2:charged_certus_quartz_crystal"),
                    lookup("ae2:fluix_crystal"),
                    Items.COPPER_INGOT,
                    Items.IRON_INGOT,
                    Items.FLINT,
                    Items.DIAMOND);
            List<Item> items = new ArrayList<>(REQUIRED_MATERIAL_COUNT);
            List<String> missing = new ArrayList<>();
            for (int i = 0; i < candidates.size(); i++) {
                Item item = candidates.get(i);
                if (item != Items.AIR) {
                    items.add(item);
                } else {
                    missing.add(ids.get(i));
                }
            }
            // 只在首次解析时记录一次清晰日志；入口守卫逐次点击静默返回，避免刷屏。
            if (!hasAllRequiredMaterials(items)) {
                VoidCore.LOGGER.warn("Genesis ritual disabled: only {} of {} required materials "
                        + "resolvable (missing: {}) — left-clicking obsidian will be ignored",
                        items.size(), REQUIRED_MATERIAL_COUNT, missing);
            }
            return List.copyOf(items);
        }

        private static Item lookup(String id) {
            ResourceLocation rl = ResourceLocation.tryParse(id);
            Item item = rl == null ? null : BuiltInRegistries.ITEM.get(rl);
            if (item == null || item == Items.AIR) {
                VoidCore.LOGGER.warn("Unknown genesis material '{}'", id);
                return Items.AIR;
            }
            return item;
        }
    }

    /** 服务器停止时清空尝试缓存，避免同一个 JVM 的下一个服务器/世界沿用旧 gameTime。 */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        LAST_ATTEMPTS.clear();
    }

    @SubscribeEvent(receiveCanceled = true)
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        // 只在服务端判定：客户端一行状态都不改。
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }

        Player player = event.getEntity();
        if (player.isSpectator()) {
            return;
        }

        // ---- 入口完整性守卫：六种必需材料任一解析失败时整套合成停用 ----
        // 解析结果与清晰日志由 Materials.create 一次性给出；这里只静默返回，
        // 保证黑曜石、已有掉落材料、事件取消状态和产物数量都不被触碰。
        if (!hasAllRequiredMaterials(Materials.ITEMS)) {
            return;
        }

        BlockPos pos = event.getPos();
        BlockState crusher = level.getBlockState(pos);

        // ---- 结构判定：三层压缩（基岩 → 中间材料格 → 黑曜石），照 Flux Networks ----
        if (!crusher.is(Blocks.OBSIDIAN)) {
            return;
        }
        if (!level.getBlockState(pos.below(2)).is(Blocks.BEDROCK)) {
            return;
        }

        // ---- 同玩家冷却：连点只判定一次 ----
        long now = level.getGameTime();
        UUID who = player.getUUID();
        if (!LAST_ATTEMPTS.tryBegin(who, now)) {
            return;
        }

        // ---- 材料判定：只扫黑曜石正下方那一格（Flux 的 ItemEntity 收集范围）----
        List<ItemEntity> drops = collectDrops(level, pos.below());
        Map<Item, ItemEntity> picked = new LinkedHashMap<>();
        List<Item> missing = new ArrayList<>();
        for (Item item : Materials.ITEMS) {
            ItemEntity entity = firstDrop(drops, item);
            if (entity == null) {
                missing.add(item);
            } else {
                picked.put(item, entity);
            }
        }

        if (!missing.isEmpty()) {
            // 缺料：只提示，不消耗、不取消——玩家仍可正常挖掉自己的黑曜石。
            player.displayClientMessage(Component.translatable("voidcore.msg.genesis.missing"), false);
            return;
        }

        // ---- 结算：先移除黑曜石（被保护则中止，材料一个都不扣），再扣料并弹出虚空结晶 ----
        if (!level.removeBlock(pos, false)) {
            VoidCore.LOGGER.warn("Genesis ritual aborted: removeBlock({}) was rejected (protected?)", pos);
            return;
        }

        for (ItemEntity entity : picked.values()) {
            consumeOne(entity);
        }

        ItemStack result = new ItemStack(ModItems.VOID_CORE.get());
        ItemEntity output = new ItemEntity(level,
                pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, result);
        output.setNoPickUpDelay();
        output.setDeltaMovement(0.0D, 0.2D, 0.0D);
        level.addFreshEntity(output);

        // 音效（音量 0.6）+ 粒子（20 个 REVERSE_PORTAL）。
        level.playSound(null, pos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.6F, 1.0F);
        level.sendParticles(ParticleTypes.REVERSE_PORTAL,
                pos.getX() + 0.5D, pos.getY() + 0.9D, pos.getZ() + 0.5D,
                20, 0.35D, 0.35D, 0.35D, 0.02D);

        // 3 格内的玩家都收到提示（合成是公共的，旁边看的人也该有反馈）。
        Component okMessage = Component.translatable("voidcore.msg.genesis.ok");
        for (Player nearby : level.getEntitiesOfClass(Player.class, new AABB(pos).inflate(MESSAGE_RADIUS))) {
            nearby.displayClientMessage(okMessage, false);
        }

        // 取消左键挖掘，避免原版把黑曜石打碎。
        event.setCanceled(true);
    }

    /**
     * 黑曜石正下方那一格内的掉落物，按「最早生成」排序（只消耗最早的那个，保证确定性）。
     *
     * <p>{@code new AABB(BlockPos)} 是 1×1×1 的方块空间——材料实体必须落在
     * {@code pos.below()} 这一格里，和 Flux Networks 的收集范围一致。</p>
     */
    private static List<ItemEntity> collectDrops(Level level, BlockPos middle) {
        AABB box = new AABB(middle);
        List<ItemEntity> entities = level.getEntitiesOfClass(ItemEntity.class, box, entity ->
                entity.isAlive() && !entity.getItem().isEmpty() && entity.getItem().getCount() >= 1);
        // 生成顺序 ≈ entity id 升序（同 tick 内也是确定顺序）。
        entities.sort(Comparator.comparingInt(ItemEntity::getId));
        return entities;
    }

    /** 取该物品最早生成的那个掉落物；没有则 {@code null}。{@code drops} 已按 id 升序。 */
    private static ItemEntity firstDrop(List<ItemEntity> drops, Item item) {
        for (ItemEntity entity : drops) {
            if (entity.getItem().is(item)) {
                return entity;
            }
        }
        return null;
    }

    /**
     * 消耗 1 个：数量 >1 时原地减少，等于 1 时整个实体消失。
     *
     * <p>用 {@code setItem(copy)} 而不是 {@code ItemEntity#shrink(int)} 之外的未核实 API：
     * {@code setItem} 会同步物品渲染与 {@code ItemEntity#getItem()} 的返回，语义最稳。</p>
     */
    private static void consumeOne(ItemEntity entity) {
        ItemStack stack = entity.getItem();
        if (stack.getCount() > 1) {
            ItemStack copy = stack.copy();
            copy.shrink(1);
            entity.setItem(copy);
        } else {
            entity.discard();
        }
    }
}
