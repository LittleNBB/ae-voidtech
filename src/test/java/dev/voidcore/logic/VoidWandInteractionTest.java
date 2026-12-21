package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voidcore.logic.VoidSlashGesture.Aim;
import dev.voidcore.wand.VoidWandInteraction.Sessions;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link Sessions} 服务端按压会话的纯 JDK 行为回归。
 *
 * <p>本测试不涉及 Minecraft 类型：假 {@link Sessions.Host} 提供玩家/世界/物品栈
 * 的不透明 token，并记录世界动作与提示。覆盖玩家隔离、首次释放、换手换栈、
 * 死亡/离线/换世界清理、短按编辑与长按发射、保护区/目标变化、领域释放与
 * 普通还原、扣料与缺料反馈。</p>
 */
class VoidWandInteractionTest {

    private static final int USE_DURATION = 72000;
    private static final int SHORT_PRESS_REMAINING = USE_DURATION - 1;
    private static final int LONG_PRESS_REMAINING = USE_DURATION - 6;

    @Test
    @DisplayName("两个玩家的会话互不影响，释放只作用于自己的会话")
    void sessionsAreIsolatedPerPlayer() {
        Sessions sessions = new Sessions();
        FakeHost first = new FakeHost();
        FakeHost second = new FakeHost();

        sessions.begin(first, first.hand, null);
        sessions.begin(second, second.hand, null);
        sessions.submit(first, new Aim(10, 0, 0));
        sessions.release(first, first.wand, USE_DURATION);

        assertEquals(1, first.launches.size());
        assertEquals(0, second.launches.size());
        assertEquals(1, sessions.pressCount(), "第一个玩家释放后第二个玩家的会话仍在");

        sessions.submit(second, new Aim(20, 0, 0));
        sessions.release(second, second.wand, USE_DURATION);
        assertEquals(1, second.launches.size());
        assertEquals(20, second.launches.get(0).yaw(), 1.0e-6);
    }

    @Test
    @DisplayName("同一会话只有第一次有效释放被接收，重复释放包不会覆盖")
    void firstReleaseIsAcceptedOnlyOnce() {
        Sessions sessions = new Sessions();
        FakeHost host = new FakeHost();

        sessions.begin(host, host.hand, null);
        sessions.submit(host, new Aim(5, 0, 0));
        sessions.submit(host, new Aim(80, 0, 0));
        sessions.release(host, host.wand, USE_DURATION);

        assertEquals(1, host.launches.size());
        assertEquals(5, host.launches.get(0).yaw(), 1.0e-6);

        sessions.release(host, host.wand, USE_DURATION);
        assertEquals(1, host.launches.size(), "会话已移除后不得再次执行");
    }

    @Test
    @DisplayName("换手或换物品栈后会话失效，tick 清理会移除")
    void handOrStackSwapInvalidatesPress() {
        Sessions handSwap = new Sessions();
        FakeHost handHost = new FakeHost();
        handSwap.begin(handHost, handHost.hand, null);
        handHost.usedHand = new Object();
        handSwap.submit(handHost, new Aim(0, 0, 0));
        handSwap.release(handHost, handHost.wand, USE_DURATION);
        assertTrue(handHost.launches.isEmpty());
        assertEquals(0, handSwap.pressCount());

        Sessions stackSwap = new Sessions();
        FakeHost stackHost = new FakeHost();
        stackSwap.begin(stackHost, stackHost.hand, null);
        stackHost.wand = new Object();
        stackSwap.submit(stackHost, new Aim(0, 0, 0));
        stackSwap.release(stackHost, stackHost.wand, USE_DURATION);
        assertTrue(stackHost.launches.isEmpty());
        assertEquals(0, stackSwap.pressCount());
    }

    @Test
    @DisplayName("死亡、移除、旁观和换世界都会让 tick 清理移除会话")
    void lifecycleInvalidationDiscardsPress() {
        assertDiscarded(host -> host.alive = false);
        assertDiscarded(host -> host.removed = true);
        assertDiscarded(host -> host.spectator = true);
        assertDiscarded(host -> host.level = new Object());
    }

    @Test
    @DisplayName("短按空 Aim 执行编辑，长按空 Aim 不编辑；未收到释放时同样不编辑")
    void shortPressEditsWhileLongPressAndMissingReleaseDoNot() {
        Sessions shortSessions = new Sessions();
        FakeHost shortHost = new FakeHost();
        shortSessions.begin(shortHost, shortHost.hand, new Object());
        shortSessions.submit(shortHost, null);
        shortSessions.release(shortHost, shortHost.wand, SHORT_PRESS_REMAINING);
        assertEquals(List.of("convert"), shortHost.worldActions);
        assertEquals(List.of("consume"), shortHost.crystalActions);

        Sessions longSessions = new Sessions();
        FakeHost longHost = new FakeHost();
        longSessions.begin(longHost, longHost.hand, new Object());
        longSessions.submit(longHost, null);
        longSessions.release(longHost, longHost.wand, LONG_PRESS_REMAINING);
        assertTrue(longHost.worldActions.isEmpty());
        assertTrue(longHost.crystalActions.isEmpty());

        Sessions missingSessions = new Sessions();
        FakeHost missingHost = new FakeHost();
        missingSessions.begin(missingHost, missingHost.hand, new Object());
        missingSessions.release(missingHost, missingHost.wand, SHORT_PRESS_REMAINING);
        assertTrue(missingHost.worldActions.isEmpty());
        assertTrue(missingHost.crystalActions.isEmpty());
    }

    @Test
    @DisplayName("有效 Aim 的快速划动不依赖按住时长直接发射")
    void validSwipeLaunchesRegardlessOfHold() {
        Sessions sessions = new Sessions();
        FakeHost host = new FakeHost();
        sessions.begin(host, host.hand, null);
        sessions.submit(host, new Aim(30, -10, 45));
        sessions.release(host, host.wand, USE_DURATION);
        assertEquals(1, host.launches.size());
        assertEquals(30, host.launches.get(0).yaw(), 1.0e-6);
    }

    @Test
    @DisplayName("无效 Aim 静默丢弃，不发射也不提示")
    void invalidAimIsSilent() {
        Sessions sessions = new Sessions();
        FakeHost host = new FakeHost();
        sessions.begin(host, host.hand, null);
        sessions.submit(host, new Aim(Float.NaN, 0, 0));
        sessions.release(host, host.wand, USE_DURATION);
        assertTrue(host.launches.isEmpty());
        assertTrue(host.messages.isEmpty());
    }

    @Test
    @DisplayName("目标方块已变化或权限校验失败时静默不执行")
    void targetChangeAndPermissionGuardsAreSilent() {
        Sessions changed = new Sessions();
        FakeHost changedHost = new FakeHost();
        changed.begin(changedHost, changedHost.hand, new Object());
        changedHost.state = new Object();
        changed.submit(changedHost, null);
        changed.release(changedHost, changedHost.wand, SHORT_PRESS_REMAINING);
        assertTrue(changedHost.worldActions.isEmpty());

        Sessions denied = new Sessions();
        FakeHost deniedHost = new FakeHost();
        denied.begin(deniedHost, deniedHost.hand, new Object());
        deniedHost.mayInteract = false;
        denied.submit(deniedHost, null);
        denied.release(deniedHost, deniedHost.wand, SHORT_PRESS_REMAINING);
        assertTrue(deniedHost.worldActions.isEmpty());
        assertTrue(deniedHost.messages.isEmpty(), "原实现在 mayInteract 守卫处静默返回");
    }

    @Test
    @DisplayName("潜行目标外侧被占或权限不足时给出保护区提示")
    void blockedSneakTargetAndPermissionFailureReportProtected() {
        Sessions occupied = new Sessions();
        FakeHost occupiedHost = new FakeHost();
        occupiedHost.sneaking = true;
        occupiedHost.adjacentOccupied = true;
        occupied.begin(occupiedHost, occupiedHost.hand, new Object());
        occupied.submit(occupiedHost, null);
        occupied.release(occupiedHost, occupiedHost.wand, SHORT_PRESS_REMAINING);
        assertEquals(List.of(Sessions.PROTECTED), occupiedHost.messages);
        assertTrue(occupiedHost.worldActions.isEmpty());

        Sessions denied = new Sessions();
        FakeHost deniedHost = new FakeHost();
        denied.begin(deniedHost, deniedHost.hand, new Object());
        deniedHost.mayBuild = false;
        denied.submit(deniedHost, null);
        denied.release(deniedHost, deniedHost.wand, SHORT_PRESS_REMAINING);
        assertEquals(List.of(Sessions.PROTECTED), deniedHost.messages);
        assertTrue(deniedHost.worldActions.isEmpty());
    }

    @Test
    @DisplayName("领域内走 release，普通虚空走 restore，普通方块走 convert")
    void editChoosesTheExistingWorldPath() {
        Sessions field = new Sessions();
        FakeHost fieldHost = new FakeHost();
        field.begin(fieldHost, fieldHost.hand, new Object());
        fieldHost.inField = true;
        field.submit(fieldHost, null);
        field.release(fieldHost, fieldHost.wand, SHORT_PRESS_REMAINING);
        assertEquals(List.of("release"), fieldHost.worldActions);
        assertEquals(List.of("consume"), fieldHost.crystalActions);

        Sessions restore = new Sessions();
        FakeHost restoreHost = new FakeHost();
        restore.begin(restoreHost, restoreHost.hand, new Object());
        restoreHost.voidState = true;
        restore.submit(restoreHost, null);
        restore.release(restoreHost, restoreHost.wand, SHORT_PRESS_REMAINING);
        assertEquals(List.of("restore:false"), restoreHost.worldActions);

        Sessions convert = new Sessions();
        FakeHost convertHost = new FakeHost();
        convert.begin(convertHost, convertHost.hand, new Object());
        convert.submit(convertHost, null);
        convert.release(convertHost, convertHost.wand, SHORT_PRESS_REMAINING);
        assertEquals(List.of("convert"), convertHost.worldActions);
    }

    @Test
    @DisplayName("缺料反馈先于世界修改，且不会扣料")
    void missingCrystalFeedbackBlocksEditAndLaunch() {
        Sessions edit = new Sessions();
        FakeHost editHost = new FakeHost();
        edit.begin(editHost, editHost.hand, new Object());
        editHost.hasCrystal = false;
        edit.submit(editHost, null);
        edit.release(editHost, editHost.wand, SHORT_PRESS_REMAINING);
        assertEquals(List.of(Sessions.NEED_CRYSTAL), editHost.messages);
        assertTrue(editHost.worldActions.isEmpty());
        assertTrue(editHost.crystalActions.isEmpty());

        Sessions launch = new Sessions();
        FakeHost launchHost = new FakeHost();
        launch.begin(launchHost, launchHost.hand, null);
        launchHost.launchOutcome = Sessions.LaunchOutcome.MISSING_CRYSTAL;
        launch.submit(launchHost, new Aim(0, 0, 0));
        launch.release(launchHost, launchHost.wand, USE_DURATION);
        assertEquals(List.of(Sessions.NEED_CRYSTAL), launchHost.messages);
    }

    @Test
    @DisplayName("世界应用失败不扣料；成功才扣一颗")
    void onlySuccessfulWorldEditConsumesCrystal() {
        Sessions failed = new Sessions();
        FakeHost failedHost = new FakeHost();
        failed.begin(failedHost, failedHost.hand, new Object());
        failedHost.convertResult = false;
        failed.submit(failedHost, null);
        failed.release(failedHost, failedHost.wand, SHORT_PRESS_REMAINING);
        assertEquals(List.of(Sessions.PROTECTED), failedHost.messages);
        assertTrue(failedHost.crystalActions.isEmpty());

        Sessions success = new Sessions();
        FakeHost successHost = new FakeHost();
        success.begin(successHost, successHost.hand, new Object());
        success.submit(successHost, null);
        success.release(successHost, successHost.wand, SHORT_PRESS_REMAINING);
        assertEquals(List.of("consume"), successHost.crystalActions);
    }

    @Test
    @DisplayName("停止使用会移除会话，之后到达的释放包无效")
    void stopUsingRemovesSession() {
        Sessions sessions = new Sessions();
        FakeHost host = new FakeHost();
        sessions.begin(host, host.hand, null);
        sessions.stopUsing(host);
        sessions.submit(host, new Aim(0, 0, 0));
        sessions.release(host, host.wand, USE_DURATION);
        assertTrue(host.launches.isEmpty());
        assertEquals(0, sessions.pressCount());
    }

    @Test
    @DisplayName("已经开始使用时不重新登记会话")
    void beginWhileAlreadyUsingConsumes() {
        Sessions sessions = new Sessions();
        FakeHost host = new FakeHost();
        host.using = true;
        assertEquals(Sessions.BeginResult.CONSUME, sessions.begin(host, host.hand, null));
        assertEquals(0, sessions.pressCount());
    }

    private static void assertDiscarded(java.util.function.Consumer<FakeHost> invalidation) {
        Sessions sessions = new Sessions();
        FakeHost host = new FakeHost();
        sessions.begin(host, host.hand, null);
        invalidation.accept(host);
        sessions.discardInvalid();
        assertEquals(0, sessions.pressCount());
        assertFalse(sessions.hasPress(host.id));
    }

    private static final class FakeHost implements Sessions.Host {
        private final Object id = new Object();
        private boolean server = true;
        private boolean alive = true;
        private boolean removed;
        private boolean spectator;
        private boolean using;
        private boolean sneaking;
        private Object hand = new Object();
        private Object usedHand = this.hand;
        private Object wand = new Object();
        private Object useItem = this.wand;
        private Object level = new Object();
        private Object serverLevel = this.level;
        private Object clickedPos = new Object();
        private Object adjacentPos = new Object();
        private Object state = new Object();
        private Object adjacentState = new Object();
        private boolean inBounds = true;
        private boolean chunkLoaded = true;
        private boolean canInteract = true;
        private boolean mayBuild = true;
        private boolean mayUseItem = true;
        private boolean mayInteract = true;
        private boolean inField;
        private boolean voidState;
        private boolean hasCrystal = true;
        private boolean releaseResult = true;
        private boolean restoreResult = true;
        private boolean convertResult = true;
        private boolean adjacentOccupied;
        private Sessions.LaunchOutcome launchOutcome = Sessions.LaunchOutcome.LAUNCHED;
        private final List<Aim> launches = new ArrayList<>();
        private final List<String> messages = new ArrayList<>();
        private final List<String> worldActions = new ArrayList<>();
        private final List<String> crystalActions = new ArrayList<>();

        @Override
        public Object playerId() {
            return this.id;
        }

        @Override
        public boolean isServerPlayer() {
            return this.server;
        }

        @Override
        public boolean isAlive() {
            return this.alive;
        }

        @Override
        public boolean isRemoved() {
            return this.removed;
        }

        @Override
        public boolean isSpectator() {
            return this.spectator;
        }

        @Override
        public boolean isUsingItem() {
            return this.using;
        }

        @Override
        public Object usedHand() {
            return this.usedHand;
        }

        @Override
        public Object itemInHand(Object hand) {
            return this.wand;
        }

        @Override
        public Object useItem() {
            return this.useItem;
        }

        @Override
        public void startUsingItem(Object hand) {
            this.usedHand = hand;
            this.using = true;
        }

        @Override
        public Object level() {
            return this.level;
        }

        @Override
        public Object serverLevel() {
            return this.serverLevel;
        }

        @Override
        public boolean isShiftKeyDown() {
            return this.sneaking;
        }

        @Override
        public Object clickedPos(Object context) {
            return this.clickedPos;
        }

        @Override
        public Object clickedFace(Object context) {
            return "face";
        }

        @Override
        public Object immutableBlockPos(Object pos) {
            return pos;
        }

        @Override
        public boolean isInWorldBounds(Object level, Object pos) {
            return this.inBounds;
        }

        @Override
        public boolean hasChunkAt(Object level, Object pos) {
            return this.chunkLoaded;
        }

        @Override
        public Object blockState(Object level, Object pos) {
            return pos == this.clickedPos ? this.state : this.adjacentState;
        }

        @Override
        public Object relative(Object pos, Object face) {
            return this.adjacentPos;
        }

        @Override
        public boolean isAir(Object state) {
            return !this.adjacentOccupied;
        }

        @Override
        public boolean isVoidState(Object state) {
            return this.voidState;
        }

        @Override
        public boolean sameState(Object current, Object expected) {
            return current == expected;
        }

        @Override
        public boolean canInteractWithBlock(Object pos, double distance) {
            return this.canInteract;
        }

        @Override
        public boolean mayBuild() {
            return this.mayBuild;
        }

        @Override
        public boolean mayUseItemAt(Object pos, Object face, Object itemStack) {
            return this.mayUseItem;
        }

        @Override
        public boolean mayInteract(Object pos) {
            return this.mayInteract;
        }

        @Override
        public boolean protectedBlock(Object pos) {
            return this.inField;
        }

        @Override
        public boolean releaseFromField(Object pos) {
            this.worldActions.add("release");
            return this.releaseResult;
        }

        @Override
        public boolean restoreTerrain(Object pos, boolean toAir) {
            this.worldActions.add("restore:" + toAir);
            return this.restoreResult;
        }

        @Override
        public boolean convertTerrain(Object pos) {
            this.worldActions.add("convert");
            return this.convertResult;
        }

        @Override
        public boolean hasVoidCrystal() {
            return this.hasCrystal;
        }

        @Override
        public void consumeVoidCrystal() {
            this.crystalActions.add("consume");
        }

        @Override
        public void message(String translationKey) {
            this.messages.add(translationKey);
        }

        @Override
        public int useDuration(Object itemStack) {
            return USE_DURATION;
        }

        @Override
        public Sessions.LaunchOutcome launch(Object itemStack, Aim aim) {
            this.launches.add(aim);
            return this.launchOutcome;
        }
    }
}
