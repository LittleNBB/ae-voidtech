package dev.voidcore.wand;

import dev.voidcore.block.VoidSlashBlock;
import dev.voidcore.item.VoidWandItem;
import dev.voidcore.registry.ModBlocks;
import dev.voidcore.registry.ModItems;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.ClipContext;
import org.jetbrains.annotations.Nullable;

/**
 * 虚空斩波的服务端管理：蓄力截面、飞行中的波、以及斩波方块的寿命。
 *
 * <h2>三个运行时容器</h2>
 * <ul>
 *   <li>{@code CHARGING} —— 谁在蓄力、扫过了哪些方块；</li>
 *   <li>{@code WAVES} —— 正在飞的波，每 tick 前进一格；</li>
 *   <li>{@code CELLS} —— 每一个活着的斩波方块、它的原状与消散时刻。</li>
 * </ul>
 *
 * <p>全部是纯内存，不落盘：斩波方块寿命 3 tick，服务器重启时它们早该没了。
 * 真正需要存档的只有手杖上的插件计数（数据组件）。</p>
 *
 * <h2>点按与长按</h2>
 *
 * <p>蓄力方块只在按住满 {@link #HOLD_THRESHOLD} tick 之后才生成，所以一次正常的
 * 右键点按（通常 2–4 tick）既不会转化空气，也不会留下任何状态。</p>
 *
 * <h2>消散回到原状</h2>
 *
 * <p>每个斩波方块都记着它<b>盖住之前的方块状态</b>，寿命到了就还原。空气盖住的是空气
 * （无痕），撞到实体方块转化的那一格盖住的是那个方块（还原）。斩波因此不会永久破坏地形，
 * 也就不需要碰 {@code VOID_TERRAIN} 快照。</p>
 */
public final class VoidSlashService {

    /** 按住满这么多 tick 才算长按；不足就是点按，什么都不做。 */
    public static final int HOLD_THRESHOLD = 6;
    /** 斩波方块寿命（tick）。波每 tick 前进一格，所以身后正好拖这么长的尾迹。 */
    public static final int BLOCK_LIFETIME = 3;
    /** 每个距离插件加的射程（格）。 */
    public static final int RANGE_PER_PLUGIN = 4;
    /** 蓄力扫掠的射线长度（格）—— 以玩家为中心半径 2 的球。 */
    private static final double SWEEP_REACH = 2.0D;
    /** 截面在宽度轴上的最小跨度。 */
    private static final int MIN_WIDTH = 2;

    private static final Map<UUID, Charge> CHARGING = new HashMap<>();
    private static final List<Wave> WAVES = new ArrayList<>();
    private static final List<Cell> CELLS = new ArrayList<>();

    private VoidSlashService() {
    }

    /** 这根手杖能不能放斩波：至少要有一个距离插件。 */
    public static boolean canSlash(ItemStack wand) {
        return VoidWandItem.readPlugins(wand).count(VoidWandPlugin.RANGE) > 0;
    }

    /** 开始蓄力（右键按下、且通过了前置校验）。 */
    public static void beginCharge(ServerPlayer player) {
        CHARGING.put(player.getUUID(), new Charge());
    }

    /**
     * 蓄力的每 tick：准星指的空气方块立刻变成斩波方块。
     *
     * @param heldTicks 已经按住了多少 tick（含本 tick）
     */
    public static void tickCharge(ServerPlayer player, ItemStack wand, int heldTicks) {
        if (heldTicks < HOLD_THRESHOLD) {
            return;
        }
        Charge charge = CHARGING.get(player.getUUID());
        if (charge == null || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        BlockPos target = sweepTarget(level, player);
        if (target == null || charge.swept.contains(target)) {
            return;
        }
        // 只对空气起效：准星指到实体方块时什么都不做。
        if (!level.getBlockState(target).isAir()) {
            return;
        }
        if (!place(level, target, damageLevel(wand), freeze(wand), Long.MAX_VALUE, player.getUUID())) {
            return;
        }
        charge.swept.add(target);
        // 每转化一格扣一颗：扫过 N 格就是 N 颗，发射后飞出去的方块不再额外扣。
        if (!player.getAbilities().instabuild) {
            consumeCrystal(player);
        }
    }

    /** 松开右键：按住够久就发射，否则（点按）什么都不做。 */
    public static void release(ServerPlayer player, ItemStack wand, int heldTicks) {
        Charge charge = CHARGING.remove(player.getUUID());
        if (charge == null || heldTicks < HOLD_THRESHOLD || charge.swept.isEmpty()) {
            return;
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        VoidWandPlugins plugins = VoidWandItem.readPlugins(wand);
        int range = RANGE_PER_PLUGIN * plugins.count(VoidWandPlugin.RANGE);
        if (range <= 0) {
            return;
        }
        Direction direction = player.getDirection();
        BlockPos front = player.blockPosition().above();
        List<BlockPos> section = new ArrayList<>(charge.swept.size());
        for (BlockPos pos : charge.swept) {
            section.add(pos.subtract(front));
        }
        section = padWidth(section, direction);

        // 蓄力方块从这一刻开始计时。
        long now = level.getGameTime();
        for (Cell cell : CELLS) {
            if (player.getUUID().equals(cell.owner)) {
                cell.expireAt = now + BLOCK_LIFETIME;
                cell.owner = null;
            }
        }
        WAVES.add(new Wave(level.dimension(), front, direction, section, range,
                damageLevel(wand), freeze(wand)));
    }

    /** 每个服务端 tick 推进全部波、清理到期方块、回收孤儿蓄力。 */
    public static void tickAll(MinecraftServer server) {
        if (server == null) {
            return;
        }
        dropOrphanCharges(server);

        Iterator<Wave> waves = WAVES.iterator();
        while (waves.hasNext()) {
            if (advance(server, waves.next())) {
                waves.remove();
            }
        }

        Iterator<Cell> cells = CELLS.iterator();
        while (cells.hasNext()) {
            Cell cell = cells.next();
            if (cell.expireAt == Long.MAX_VALUE) {
                continue;
            }
            ServerLevel level = server.getLevel(cell.dimension);
            if (level == null) {
                cells.remove();
                continue;
            }
            long now = level.getGameTime();
            if (now < cell.expireAt) {
                updateStage(level, cell, now);
                continue;
            }
            if (level.hasChunkAt(cell.pos)
                    && level.getBlockState(cell.pos).is(ModBlocks.VOID_SLASH.get())) {
                level.setBlock(cell.pos, cell.original, Block.UPDATE_ALL);
            }
            cells.remove();
        }
    }

    /** 蓄力中却已经不在使用手杖（掉线、死亡、换维）的玩家：把蓄力方块清回原状。 */
    private static void dropOrphanCharges(MinecraftServer server) {
        if (CHARGING.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<UUID, Charge>> it = CHARGING.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Charge> entry = it.next();
            ServerPlayer owner = server.getPlayerList().getPlayer(entry.getKey());
            if (owner != null && owner.isAlive() && owner.isUsingItem()) {
                continue;
            }
            for (Cell cell : CELLS) {
                if (entry.getKey().equals(cell.owner)) {
                    cell.expireAt = 0L;
                }
            }
            it.remove();
        }
    }

    /** 波前进一格；返回 {@code true} 表示这道波结束了。 */
    private static boolean advance(MinecraftServer server, Wave wave) {
        ServerLevel level = server.getLevel(wave.dimension);
        if (level == null) {
            return true;
        }
        long now = level.getGameTime();
        wave.front = wave.front.relative(wave.direction);
        boolean blocked = false;
        for (BlockPos offset : wave.section) {
            BlockPos pos = wave.front.offset(offset.getX(), offset.getY(), offset.getZ());
            if (!level.isInWorldBounds(pos) || !level.hasChunkAt(pos)) {
                blocked = true;
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (state.is(ModBlocks.VOID_SLASH.get())) {
                continue;
            }
            // 空气照常铺；实体方块也被转化，但撞上就到此为止。
            if (!state.isAir()) {
                blocked = true;
            }
            place(level, pos, wave.damageLevel, wave.freeze, now + BLOCK_LIFETIME, null);
        }
        wave.remaining--;
        return blocked || wave.remaining <= 0;
    }

    private static void updateStage(ServerLevel level, Cell cell, long now) {
        int stage = (int) Math.clamp(BLOCK_LIFETIME - (cell.expireAt - now), 0, BLOCK_LIFETIME - 1);
        BlockState state = level.getBlockState(cell.pos);
        if (!state.is(ModBlocks.VOID_SLASH.get()) || state.getValue(VoidSlashBlock.STAGE) == stage) {
            return;
        }
        // 只通知客户端：缩小是纯视觉，不该触发邻居更新。
        level.setBlock(cell.pos, state.setValue(VoidSlashBlock.STAGE, stage), Block.UPDATE_CLIENTS);
    }

    private static boolean place(ServerLevel level, BlockPos pos, int damageLevel, boolean freeze,
                                 long expireAt, @Nullable UUID owner) {
        BlockState original = level.getBlockState(pos);
        BlockState placed = ModBlocks.VOID_SLASH.get().defaultBlockState()
                .setValue(VoidSlashBlock.STAGE, 0)
                .setValue(VoidSlashBlock.DAMAGE, damageLevel)
                .setValue(VoidSlashBlock.FREEZE, freeze);
        if (!level.setBlock(pos, placed, Block.UPDATE_ALL)) {
            return false;
        }
        CELLS.add(new Cell(level.dimension(), pos, original, expireAt, owner));
        return true;
    }

    /**
     * 准星指向的那一个空气方块。
     *
     * <p>沿视线从眼睛走到 {@link #SWEEP_REACH}（遇到实体方块就停），
     * 取途经的<b>最后一个</b>空气方块 —— 那就是准星此刻指着的那一格。</p>
     */
    @Nullable
    private static BlockPos sweepTarget(ServerLevel level, Player player) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getViewVector(1.0F).scale(SWEEP_REACH));
        BlockHitResult hit = level.clip(new ClipContext(eye, end,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        Vec3 stop = hit.getType() == HitResult.Type.BLOCK ? hit.getLocation() : end;

        BlockPos found = null;
        int steps = 16;
        for (int i = 1; i <= steps; i++) {
            Vec3 point = eye.lerp(stop, (double) i / steps);
            BlockPos pos = BlockPos.containing(point);
            if (!level.isInWorldBounds(pos) || !level.hasChunkAt(pos)) {
                break;
            }
            if (!level.getBlockState(pos).isAir()) {
                break;
            }
            if (!pos.equals(found)) {
                found = pos;
            }
        }
        return found;
    }

    private static int damageLevel(ItemStack wand) {
        return VoidWandItem.readPlugins(wand).count(VoidWandPlugin.DAMAGE);
    }

    private static boolean freeze(ItemStack wand) {
        return VoidWandItem.readPlugins(wand).count(VoidWandPlugin.FREEZE) > 0;
    }

    private static boolean consumeCrystal(ServerPlayer player) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack slot = inventory.getItem(i);
            if (slot.is(ModItems.VOID_CORE.get())) {
                slot.shrink(1);
                inventory.setChanged();
                return true;
            }
        }
        return false;
    }

    /**
     * 截面在宽度轴上不足 {@link #MIN_WIDTH} 时向正方向补齐。
     *
     * <p>宽度轴 = 与前进方向垂直的那个水平轴。</p>
     */
    private static List<BlockPos> padWidth(List<BlockPos> section, Direction direction) {
        if (section.isEmpty()) {
            return section;
        }
        boolean widthIsX = direction.getAxis() == Direction.Axis.Z;
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        BlockPos widest = section.get(0);
        for (BlockPos offset : section) {
            int value = widthIsX ? offset.getX() : offset.getZ();
            min = Math.min(min, value);
            if (value > max) {
                max = value;
                widest = offset;
            }
        }
        int span = max - min + 1;
        if (span >= MIN_WIDTH) {
            return section;
        }
        List<BlockPos> padded = new ArrayList<>(section);
        for (int i = 1; i <= MIN_WIDTH - span; i++) {
            padded.add(widthIsX
                    ? new BlockPos(max + i, widest.getY(), widest.getZ())
                    : new BlockPos(widest.getX(), widest.getY(), max + i));
        }
        return padded;
    }

    /** 一次蓄力：扫过了哪些方块。 */
    private static final class Charge {
        private final Set<BlockPos> swept = new HashSet<>();
    }

    /** 一道正在飞的波。 */
    private static final class Wave {
        private final ResourceKey<Level> dimension;
        private final Direction direction;
        private final List<BlockPos> section;
        private final int damageLevel;
        private final boolean freeze;
        private BlockPos front;
        private int remaining;

        private Wave(ResourceKey<Level> dimension, BlockPos front, Direction direction,
                     List<BlockPos> section, int remaining, int damageLevel, boolean freeze) {
            this.dimension = dimension;
            this.front = front;
            this.direction = direction;
            this.section = section;
            this.remaining = remaining;
            this.damageLevel = damageLevel;
            this.freeze = freeze;
        }
    }

    /** 一个活着的斩波方块。{@code expireAt == Long.MAX_VALUE} 表示还在蓄力、尚未开始计时。 */
    private static final class Cell {
        private final ResourceKey<Level> dimension;
        private final BlockPos pos;
        private final BlockState original;
        private long expireAt;
        @Nullable
        private UUID owner;

        private Cell(ResourceKey<Level> dimension, BlockPos pos, BlockState original,
                     long expireAt, @Nullable UUID owner) {
            this.dimension = dimension;
            this.pos = pos;
            this.original = original;
            this.expireAt = expireAt;
            this.owner = owner;
        }
    }
}
