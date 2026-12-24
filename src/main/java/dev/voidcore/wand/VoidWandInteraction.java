package dev.voidcore.wand;

import dev.voidcore.armor.erosion.VoidErosionService;
import dev.voidcore.block.VoidSpaceBlock;
import dev.voidcore.compat.ae2.VoidArmorWirelessLink;
import dev.voidcore.logic.VoidSlashGesture;
import dev.voidcore.logic.VoidSlashGesture.Aim;
import dev.voidcore.world.VoidTerrain;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * 虚空手杖的服务端交互用例。
 *
 * <p>本类接管原来放在 {@link dev.voidcore.item.VoidWandItem} 里的按压会话：
 * 服务端按玩家持有一次「按下开始」到「松手结束」的会话，记录起手目标、手、物品栈
 * 与首次网络释放意图。{@code VoidWandItem} 只保留物品平台回调并委托到这里，
 * 网络入口把 {@link VoidSlashNetwork.Release} 转成 nullable {@link Aim} 后调用
 * {@link #submit(ServerPlayer, Aim)}。</p>
 *
 * <p><b>会话语义</b>：{@code releaseReceived} 是显式布尔值，不是用
 * {@code aim == null} 兼作哨兵。这样「已经收到一次短按的空 Aim」与
 * 「尚未收到网络释放」是两种不同状态：前者在短按时执行世界编辑，后者在
 * {@code releaseUsing} 时不执行任何动作。</p>
 *
 * <p><b>线程</b>：按压会话只允许服务端主线程访问；{@link Sessions} 用普通
 * {@link HashMap}，不使用并发容器，以免掩盖跨线程访问。</p>
 */
public final class VoidWandInteraction {

    /** 所有服务端玩家共享的会话表；生命周期由 {@link VoidSlashEvents} 驱动清理。 */
    private static final Sessions SESSIONS = new Sessions();

    private VoidWandInteraction() {
    }

    /** 平台 {@code onItemUseFirst} 入口：开始使用并登记可能的方块目标。 */
    public static InteractionResult begin(Player player, InteractionHand hand, @Nullable UseOnContext context) {
        Sessions.BeginResult result = SESSIONS.begin(new PlayerHost(player), hand, context);
        return result == Sessions.BeginResult.CONSUME
                ? InteractionResult.CONSUME
                : InteractionResult.sidedSuccess(player.level().isClientSide());
    }

    /** 平台 {@code use} 入口：没有射程插件时保持原版 pass，否则开始会话。 */
    public static InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!VoidWandComponents.hasRangePlugin(stack)) {
            return InteractionResultHolder.pass(stack);
        }
        return new InteractionResultHolder<>(begin(player, hand, null), stack);
    }

    /** 网络释放入口：DTO 已在网络层转换；空 Aim 也是有效的一次释放事实。 */
    public static void submit(ServerPlayer player, @Nullable Aim aim) {
        SESSIONS.submit(new PlayerHost(player), aim);
    }

    /** 平台 {@code releaseUsing} 入口：结束会话并按记录执行发射或短按编辑。 */
    public static void releaseUsing(ServerPlayer player, ItemStack stack, int timeLeft) {
        SESSIONS.release(new PlayerHost(player), stack, timeLeft);
    }

    /** 平台 {@code onStopUsing} 入口：无论后续是否还有释放包，先结束会话。 */
    public static void stopUsing(ServerPlayer player) {
        SESSIONS.stopUsing(new PlayerHost(player));
    }

    /** 服务器 tick 清理：丢弃玩家已死亡、离线、换世界、换手或换栈的会话。 */
    public static void discardInvalidPresses() {
        SESSIONS.discardInvalid();
    }

    /** 服务器停止：清空全部会话，重复调用无副作用。 */
    public static void clearPresses() {
        SESSIONS.clear();
    }

    /**
     * 纯 JDK 会话引擎。
     *
     * <p>平台差异全部收敛到 {@link Host} 的原始操作中；本类不引用任何 Minecraft
     * 类型，因此 test 源集可以直接用假 Host 覆盖会话隔离、重复释放、换手/换栈、
     * 短按编辑与长按发射等时序。生产适配器是 {@link PlayerHost}。</p>
     */
    public static final class Sessions {

        public static final String NEED_CRYSTAL = "item.voidcore.void_wand.need_crystal";
        public static final String PROTECTED = "item.voidcore.void_wand.protected";

        public Sessions() {
        }

        /** 创建一份独立会话表（生产侧使用外层共享实例；测试可各自隔离）。 */
        public static Sessions create() {
            return new Sessions();
        }

        /** 开始使用的平台结论：已经在使用中时原版语义是 CONSUME。 */
        public enum BeginResult {
            CONSUME,
            STARTED
        }

        /**
         * 发射结果。只有 {@link #MISSING_CRYSTAL} 需要交互层给出缺料提示；
         * {@link #SILENT} 保持原来的无射程、路径被挡等静默终止条件。
         */
        public enum LaunchOutcome {
            LAUNCHED,
            MISSING_CRYSTAL,
            SILENT
        }

        /**
         * 平台原始操作接口。所有位置、方块状态、手与物品栈都只作为不透明 token
         * 传递，由生产适配器解释；引擎用 {@code ==} 保持原有身份校验。
         */
        public interface Host {
            Object playerId();

            boolean isServerPlayer();

            boolean isAlive();

            boolean isRemoved();

            boolean isSpectator();

            boolean isUsingItem();

            Object usedHand();

            Object itemInHand(Object hand);

            Object useItem();

            void startUsingItem(Object hand);

            Object level();

            Object serverLevel();

            boolean isShiftKeyDown();

            Object clickedPos(Object context);

            Object clickedFace(Object context);

            Object immutableBlockPos(Object pos);

            boolean isInWorldBounds(Object level, Object pos);

            boolean hasChunkAt(Object level, Object pos);

            Object blockState(Object level, Object pos);

            Object relative(Object pos, Object face);

            boolean isAir(Object state);

            boolean isVoidState(Object state);

            boolean sameState(Object current, Object expected);

            boolean canInteractWithBlock(Object pos, double distance);

            boolean mayBuild();

            boolean mayUseItemAt(Object pos, Object face, Object itemStack);

            boolean mayInteract(Object pos);

            boolean protectedBlock(Object pos);

            boolean releaseFromField(Object pos);

            boolean restoreTerrain(Object pos, boolean toAir);

            boolean convertTerrain(Object pos);

            boolean hasVoidCrystal();

            void consumeVoidCrystal();

            void message(String translationKey);

            int useDuration(Object itemStack);

            LaunchOutcome launch(Object itemStack, Aim aim);
        }

        /** 短按编辑所需的起手快照；字段均是平台不透明 token。 */
        public record Target(Object pos, Object face, Object state, boolean sneaking) {
        }

        private static final class Press {
            private final Host host;
            private final Object level;
            private final Object hand;
            private final Object wand;
            @Nullable
            private final Target target;
            private boolean releaseReceived;
            @Nullable
            private Aim aim;

            private Press(Host host, Object level, Object hand, Object wand, @Nullable Target target) {
                this.host = host;
                this.level = level;
                this.hand = hand;
                this.wand = wand;
                this.target = target;
            }

            private boolean active(Host current) {
                return current.isAlive() && !current.isRemoved() && !current.isSpectator()
                        && current.level() == this.level
                        && current.isUsingItem()
                        && current.usedHand() == this.hand
                        && current.itemInHand(this.hand) == this.wand
                        && current.useItem() == this.wand;
            }
        }

        private final Map<Object, Press> presses = new HashMap<>();

        /**
         * 开始一次按压。先 startUsingItem，再按服务端玩家登记；目标只在
         * 点击位置处于已加载世界边界内时记录，避免读未加载区块。
         */
        public BeginResult begin(Host host, Object hand, Object context) {
            if (host.isUsingItem()) {
                return BeginResult.CONSUME;
            }
            host.startUsingItem(hand);
            if (host.isServerPlayer() && host.isUsingItem()) {
                Target target = null;
                if (context != null) {
                    Object pos = host.immutableBlockPos(host.clickedPos(context));
                    Object level = host.level();
                    if (host.isInWorldBounds(level, pos) && host.hasChunkAt(level, pos)) {
                        target = new Target(pos, host.clickedFace(context), host.blockState(level, pos),
                                host.isShiftKeyDown());
                    }
                }
                this.presses.put(host.playerId(),
                        new Press(host, host.serverLevel(), hand, host.itemInHand(hand), target));
            }
            return BeginResult.STARTED;
        }

        /**
         * 接收一次释放意图。只有会话仍有效且尚未收到过释放时才写入；
         * 第二次及之后的同会话释放包全部忽略。
         */
        public void submit(Host host, @Nullable Aim aim) {
            Press press = this.presses.get(host.playerId());
            if (press != null && press.active(host) && !press.releaseReceived) {
                press.releaseReceived = true;
                press.aim = aim;
            }
        }

        /** 结束会话；先移除记录，后续 releaseUsing 不再有机会执行动作。 */
        public void stopUsing(Host host) {
            this.presses.remove(host.playerId());
        }

        /**
         * 结束按压并执行一次动作。会话先移除，再按释放事实决定：
         * 非空 Aim 走发射（无效 Aim 静默丢弃）；空 Aim 只允许短按编辑，
         * 且必须确实收到过释放包；未收到释放时会话已被移除但什么也不做。
         */
        public void release(Host host, Object itemStack, int timeLeft) {
            Press press = this.presses.remove(host.playerId());
            if (press == null || !press.active(host) || !press.releaseReceived) {
                return;
            }
            @Nullable
            Aim aim = press.aim;
            if (aim != null) {
                if (aim.valid()) {
                    LaunchOutcome outcome = host.launch(itemStack, aim);
                    if (outcome == LaunchOutcome.MISSING_CRYSTAL) {
                        host.message(NEED_CRYSTAL);
                    }
                }
            } else if (press.target != null
                    && host.useDuration(itemStack) - timeLeft < VoidSlashGesture.HOLD_TICKS) {
                this.edit(host, itemStack, press.target);
            }
        }

        /** 每 tick 丢弃不再有效的会话（死亡、离线、换世界、换手/换栈等）。 */
        public void discardInvalid() {
            this.presses.entrySet().removeIf(entry -> !entry.getValue().active(entry.getValue().host));
        }

        /** 服务器停止时清空全部会话。 */
        public void clear() {
            this.presses.clear();
        }

        /** 仅用于回归测试与诊断的会话数量。 */
        public int pressCount() {
            return this.presses.size();
        }

        /** 仅用于回归测试与诊断的按玩家查询。 */
        public boolean hasPress(Object playerId) {
            return this.presses.containsKey(playerId);
        }

        /**
         * 短按世界交互：校验目标未变化、权限、支付能力与目标格语义后，
         * 按「领域释放 → 普通虚空还原 → 普通方块转化」顺序应用并扣料。
         */
        private void edit(Host host, Object itemStack, Target hit) {
            Object serverLevel = host.serverLevel();
            Object clicked = hit.pos;
            if (!host.canInteractWithBlock(clicked, 1.0)
                    || !host.hasChunkAt(serverLevel, clicked)
                    || !host.mayInteract(clicked)
                    || !host.sameState(host.blockState(serverLevel, clicked), hit.state)) {
                return;
            }

            boolean inField = host.protectedBlock(clicked);
            boolean restoring = inField || host.isVoidState(hit.state);
            boolean sneaking = hit.sneaking;

            Object target = clicked;
            if (!restoring && sneaking) {
                Object adjacent = host.relative(clicked, hit.face);
                if (!host.isInWorldBounds(serverLevel, adjacent)
                        || !host.hasChunkAt(serverLevel, adjacent)
                        || !host.isAir(host.blockState(serverLevel, adjacent))) {
                    host.message(PROTECTED);
                    return;
                }
                target = adjacent;
            }

            if (!host.hasVoidCrystal()) {
                host.message(NEED_CRYSTAL);
                return;
            }

            if (!host.mayBuild() || !host.mayInteract(target)
                    || !host.mayUseItemAt(target, hit.face, itemStack)) {
                host.message(PROTECTED);
                return;
            }

            boolean applied = inField ? host.releaseFromField(target)
                    : restoring ? host.restoreTerrain(target, sneaking)
                    : host.convertTerrain(target);
            if (!applied) {
                host.message(PROTECTED);
                return;
            }

            host.consumeVoidCrystal();
        }
    }

    /** {@link Sessions.Host} 的 Minecraft 平台适配器。 */
    private static final class PlayerHost implements Sessions.Host {
        private final Player player;

        private PlayerHost(Player player) {
            this.player = player;
        }

        private ServerPlayer serverPlayer() {
            return (ServerPlayer) this.player;
        }

        @Override
        public Object playerId() {
            return this.player;
        }

        @Override
        public boolean isServerPlayer() {
            return this.player instanceof ServerPlayer;
        }

        @Override
        public boolean isAlive() {
            return this.player.isAlive();
        }

        @Override
        public boolean isRemoved() {
            return this.player.isRemoved();
        }

        @Override
        public boolean isSpectator() {
            return this.player.isSpectator();
        }

        @Override
        public boolean isUsingItem() {
            return this.player.isUsingItem();
        }

        @Override
        public Object usedHand() {
            return this.player.getUsedItemHand();
        }

        @Override
        public Object itemInHand(Object hand) {
            return this.player.getItemInHand((InteractionHand) hand);
        }

        @Override
        public Object useItem() {
            return this.player.getUseItem();
        }

        @Override
        public void startUsingItem(Object hand) {
            this.player.startUsingItem((InteractionHand) hand);
        }

        @Override
        public Object level() {
            return this.player.level();
        }

        @Override
        public Object serverLevel() {
            return this.serverPlayer().serverLevel();
        }

        @Override
        public boolean isShiftKeyDown() {
            return this.player.isShiftKeyDown();
        }

        @Override
        public Object clickedPos(Object context) {
            return ((UseOnContext) context).getClickedPos();
        }

        @Override
        public Object clickedFace(Object context) {
            return ((UseOnContext) context).getClickedFace();
        }

        @Override
        public Object immutableBlockPos(Object pos) {
            return ((BlockPos) pos).immutable();
        }

        @Override
        public boolean isInWorldBounds(Object level, Object pos) {
            return ((Level) level).isInWorldBounds((BlockPos) pos);
        }

        @Override
        public boolean hasChunkAt(Object level, Object pos) {
            return ((Level) level).hasChunkAt((BlockPos) pos);
        }

        @Override
        public Object blockState(Object level, Object pos) {
            return ((Level) level).getBlockState((BlockPos) pos);
        }

        @Override
        public Object relative(Object pos, Object face) {
            return ((BlockPos) pos).relative((Direction) face);
        }

        @Override
        public boolean isAir(Object state) {
            return ((BlockState) state).isAir();
        }

        @Override
        public boolean isVoidState(Object state) {
            return VoidSpaceBlock.isVoid((BlockState) state);
        }

        @Override
        public boolean sameState(Object current, Object expected) {
            return current == expected;
        }

        @Override
        public boolean canInteractWithBlock(Object pos, double distance) {
            return this.player.canInteractWithBlock((BlockPos) pos, distance);
        }

        @Override
        public boolean mayBuild() {
            return this.player.mayBuild();
        }

        @Override
        public boolean mayUseItemAt(Object pos, Object face, Object itemStack) {
            return this.player.mayUseItemAt((BlockPos) pos, (Direction) face, (ItemStack) itemStack);
        }

        @Override
        public boolean mayInteract(Object pos) {
            return this.serverPlayer().serverLevel().mayInteract(this.player, (BlockPos) pos);
        }

        @Override
        public boolean protectedBlock(Object pos) {
            return VoidErosionService.protectedBlock(this.serverPlayer().serverLevel(), (BlockPos) pos);
        }

        @Override
        public boolean releaseFromField(Object pos) {
            return VoidErosionService.release(this.serverPlayer().serverLevel(), (BlockPos) pos);
        }

        @Override
        public boolean restoreTerrain(Object pos, boolean toAir) {
            return VoidTerrain.restoreForWand(this.serverPlayer().serverLevel(), (BlockPos) pos, toAir);
        }

        @Override
        public boolean convertTerrain(Object pos) {
            return VoidTerrain.convertForWand(this.serverPlayer().serverLevel(), (BlockPos) pos);
        }

        @Override
        public boolean hasVoidCrystal() {
            return VoidArmorWirelessLink.hasVoidCrystal(this.serverPlayer());
        }

        @Override
        public void consumeVoidCrystal() {
            VoidArmorWirelessLink.consumeVoidCrystal(this.serverPlayer());
        }

        @Override
        public void message(String translationKey) {
            this.player.displayClientMessage(
                    Component.translatable(translationKey).withStyle(ChatFormatting.GRAY), true);
        }

        @Override
        public int useDuration(Object itemStack) {
            ItemStack stack = (ItemStack) itemStack;
            return stack.getItem().getUseDuration(stack, this.player);
        }

        @Override
        public Sessions.LaunchOutcome launch(Object itemStack, Aim aim) {
            return VoidSlashService.launch(this.serverPlayer(), (ItemStack) itemStack, aim);
        }
    }
}
