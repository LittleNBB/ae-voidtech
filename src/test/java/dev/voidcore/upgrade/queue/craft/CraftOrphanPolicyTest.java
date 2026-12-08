package dev.voidcore.upgrade.queue.craft;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护「<b>孤儿单策略</b>」：自动诊断只能<b>隔离</b>，释放活动槽只能由<b>玩家人工确认</b>。
 *
 * <h2>为什么这套策略必须写死，而不是「超时自动放弃」</h2>
 * <p>整条队列是串行的：一项卡住，后面全等。代价是故意选的，因为反过来的失败方式
 * （宁可放行、赌它没在跑）是<b>重复扣料 / 重复合成</b> —— 玩家资产损失，无法事后修复。
 * 所以只要 AE2 没给权威结论，槽位就必须一直占着；「等太久了，大概没了吧」这种
 * 推断<b>永远不许</b>代替结论。</p>
 *
 * <h2>本类钉住的四条边界</h2>
 * <ol>
 *   <li><b>前提不足不许判孤儿</b>：{@code diagnoseOrphans(false)} 必须什么都不做。
 *       网格没连上 / 区块没加载 / 服务没注册时，「恢复不了」的原因根本不在任务本身 ——
 *       此刻判孤儿就是在造一个假告警，还可能诱发玩家做一次高风险确认。</li>
 *   <li><b>只升级 UNKNOWN</b>：{@code SUBMITTED} / {@code CANCEL_REQUESTED} 还在等回调，
 *       被改成孤儿会让一个正常在跑的任务看起来需要人工干预。</li>
 *   <li><b>ORPHANED 不接受任何自动改写</b>：迟到的 AE2 回调、重复的诊断，
 *       都不得替玩家做决定。否则人工裁决形同虚设。</li>
 *   <li><b>人工解除不伪造事实</b>：解除是「我方不再跟踪它」（从表里移除），
 *       <b>不是</b>「AE2 确认取消了」。改成 {@code CANCELED} 会让日志看起来像
 *       AE2 给了权威结论 —— 那是伪造，且会误导未来的对账。</li>
 * </ol>
 *
 * <h2>为什么造数据都走 {@code restore()}</h2>
 * <p>{@code restore()} 会把状态重置成 {@link CraftTicketState#UNKNOWN} ——
 * 那正好是「重启后还没诊断」的真实起点，也正是孤儿诊断唯一的输入形态。
 * 需要造 SUBMITTED / CANCEL_REQUESTED 时再走一次 {@code onStateChanged} 推进。</p>
 *
 * <p>（阶段 2A 时这里还必须解释「{@code register()} 被门禁拦死」；阶段 3 删掉那道
 * 常量之后这条限制已不存在，但「用 restore 造 UNKNOWN 起点」仍然是本文件要测的语义。）</p>
 *
 * <p><b>零 Minecraft 依赖</b>：只碰 {@code java.util.*}、JUnit 与四个待测类。</p>
 */
class CraftOrphanPolicyTest {

    /** 一张普通的落盘单：已提交、未请求取消。 */
    private static CraftTicket persistedRunning(UUID craftId) {
        return CraftTicket.submitted(craftId, "A", "minecraft:iron_ingot", 16L);
    }

    /** 恢复一张单，停在 UNKNOWN（重启后、诊断前的真实起点）。 */
    private static UUID restoreUnknown(CraftTicketRegistry registry) {
        UUID craftId = UUID.randomUUID();
        assertTrue(registry.restore(persistedRunning(craftId)),
                "前提：同一 craftId 首次恢复必须成功");
        return craftId;
    }

    /** 造一张「在跑」的单：UNKNOWN → SUBMITTED。 */
    private static UUID restoreSubmitted(CraftTicketRegistry registry) {
        UUID craftId = restoreUnknown(registry);
        assertTrue(registry.onStateChanged(craftId, CraftTicketState.SUBMITTED),
                "前提：UNKNOWN → SUBMITTED 必须是一次真实推进");
        return craftId;
    }

    /** 造一张已隔离的孤儿单：UNKNOWN → ORPHANED（前提满足）。 */
    private static UUID restoreOrphan(CraftTicketRegistry registry) {
        UUID craftId = restoreUnknown(registry);
        List<CraftTicket> newly = registry.diagnoseOrphans(true);
        assertEquals(1, newly.size(), "前提：诊断应把这唯一一张 UNKNOWN 单标记为孤儿");
        assertEquals(craftId, newly.get(0).craftId());
        return craftId;
    }

    private static CraftTicket findById(CraftTicketRegistry registry, UUID craftId) {
        for (CraftTicket t : registry.allTickets()) {
            if (t.craftId().equals(craftId)) {
                return t;
            }
        }
        return null;
    }

    // =====================================================================================
    // 占槽：只有 AE2 的终局结论才能放行
    // =====================================================================================

    @Nested
    @DisplayName("占槽：UNKNOWN / ORPHANED 都不释放活动槽")
    class SlotHolding {

        @Test
        @DisplayName("UNKNOWN 不自动释放活动槽（恢复之后槽必须看起来是占着的）")
        void unknownHoldsSlot() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreUnknown(registry);

            assertEquals(CraftTicketState.UNKNOWN, findById(registry, craftId).state(),
                    "恢复一律先置不可信状态");
            assertTrue(registry.hasActiveTicket(),
                    "恢复后若让槽，调度器下一轮就会提交第二单，与 AE2 里还在跑的那单并行 —— "
                            + "这正是恢复机制本来要防的重复提交");
            assertNotNull(registry.activeTicket(), "activeTicket() 也必须能返回它，否则上层看到的 activeCraft 是 null");
        }

        @Test
        @DisplayName("ORPHANED 同样不自动释放活动槽（隔离 ≠ 放行）")
        void orphanedHoldsSlot() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreOrphan(registry);

            assertEquals(CraftTicketState.ORPHANED, findById(registry, craftId).state());
            assertTrue(registry.hasActiveTicket(),
                    "孤儿是「隔离」不是「放弃」：它在 AE2 那边可能仍在跑，放行就是双单并行");
            assertTrue(findById(registry, craftId).occupiesSlot(), "occupiesSlot 对 ORPHANED 必须为 true");
        }

        @Test
        @DisplayName("DONE 正确释放活动槽")
        void doneReleasesSlot() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreSubmitted(registry);
            assertTrue(registry.hasActiveTicket(), "前提：提交中确实占槽");

            assertTrue(registry.onStateChanged(craftId, CraftTicketState.DONE),
                    "AE2 给出权威结论必须能推进");
            assertFalse(registry.hasActiveTicket(),
                    "终局必须让槽：否则 activeTicket() 会返回一张已 DONE 的单，"
                            + "调度器会把已结束的任务永远当成在飞，从此不再提交");
            assertNull(registry.activeTicket());
        }

        @Test
        @DisplayName("CANCELED 正确释放活动槽")
        void canceledReleasesSlot() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreSubmitted(registry);

            assertTrue(registry.onStateChanged(craftId, CraftTicketState.CANCELED));
            assertFalse(registry.hasActiveTicket(), "取消也是终局，同样让槽");
            assertNull(registry.activeTicket());
        }

        @Test
        @DisplayName("终局 > cancelRequested：点过取消的单收到 DONE 后 occupiesSlot() 为 false")
        void terminalBeatsCancelRequest() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreUnknown(registry);
            assertTrue(registry.requestCancel(craftId), "前提：取消请求落下");
            assertTrue(registry.hasActiveTicket(),
                    "取消中仍占槽：发出 cancel() 不等于取消已完成，材料还没 dump 回网");

            assertTrue(registry.onStateChanged(craftId, CraftTicketState.DONE),
                    "历史取消请求不得阻止权威终局落地");

            CraftTicket ticket = findById(registry, craftId);
            assertTrue(ticket.cancelRequested(),
                    "cancelRequested 仍为 true —— 它记录的是历史事实，不该被终局清掉");
            assertFalse(ticket.occupiesSlot(),
                    "但 occupiesSlot() 必须先判终局并让槽：否则已完成的单会被永远当成在飞");
            assertFalse(registry.hasActiveTicket());
        }
    }

    // =====================================================================================
    // diagnoseOrphans
    // =====================================================================================

    @Nested
    @DisplayName("diagnoseOrphans()：前提不满足就什么都不做，满足才隔离")
    class OrphanDiagnosis {

        @Test
        @DisplayName("Grid 不可用时不误判 ORPHANED（返回空列表，状态仍是 UNKNOWN）")
        void gridUnavailableDoesNotOrphan() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreUnknown(registry);

            List<CraftTicket> newly = registry.diagnoseOrphans(false);

            assertTrue(newly.isEmpty(),
                    "前提不足时返回的必须是一个空列表 —— 返回「已隔离」会让界面立刻弹出告警");
            assertEquals(CraftTicketState.UNKNOWN, findById(registry, craftId).state(),
                    "网格还没连上时「恢复不了」的原因不在任务本身；判成孤儿等于把"
                            + "「还没轮到」误判成「已经丢了」");
            assertEquals(1, registry.allTickets().size(), "单必须还在表里，不能被顺手删掉");
        }

        @Test
        @DisplayName("诊断前提满足才升级：返回被标记的单，其 state 是 ORPHANED")
        void preconditionsMetOrphans() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreUnknown(registry);

            List<CraftTicket> newly = registry.diagnoseOrphans(true);

            assertEquals(1, newly.size(), "前提满足且存在无结论的单，就该隔离它");
            CraftTicket orphaned = newly.get(0);
            assertEquals(craftId, orphaned.craftId(), "身份不变：不然玩家的确认命令会打空");
            assertEquals(CraftTicketState.ORPHANED, orphaned.state(),
                    "返回值必须已经是隔离后的状态，调用方据此写审计日志");
            assertEquals(CraftTicketState.ORPHANED, findById(registry, craftId).state(),
                    "表里那份也必须是 ORPHANED，不能只改返回值");
        }

        @Test
        @DisplayName("只升级 UNKNOWN：SUBMITTED 的单不被改成 ORPHANED")
        void onlyUnknownIsUpgraded() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID submittedId = restoreSubmitted(registry);

            List<CraftTicket> newly = registry.diagnoseOrphans(true);

            assertTrue(newly.isEmpty(),
                    "在等回调的活单不该被隔离 —— 那会让一个正常在跑的任务看起来需要人工干预");
            assertEquals(CraftTicketState.SUBMITTED, findById(registry, submittedId).state(),
                    "状态必须原地不动");
        }

        @Test
        @DisplayName("无 tick 超时路径：反复诊断后 ORPHANED 仍占槽（永不自动放弃）")
        void orphanNeverAutoReleases() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreOrphan(registry);

            for (int i = 0; i < 100; i++) {
                assertTrue(registry.diagnoseOrphans(true).isEmpty(),
                        "第二次起不应再重复「新标记」：状态已是 ORPHANED，跳过是正确的");
            }

            assertEquals(CraftTicketState.ORPHANED, findById(registry, craftId).state(),
                    "重复诊断不得把孤儿推进到任何别的状态");
            assertTrue(registry.hasActiveTicket(),
                    "永不自动放弃：把「等太久」当成结论，等于在玩家毫不知情时放开槽位，"
                            + "而 AE2 那边可能仍在跑同一单");
            assertEquals(1, registry.allTickets().size(), "单仍在表里，等玩家处理");
        }

        @Test
        @DisplayName("已 DONE 的单不会被诊断改成 ORPHANED")
        void terminalIsNotOrphaned() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreSubmitted(registry);
            assertTrue(registry.onStateChanged(craftId, CraftTicketState.DONE));

            assertTrue(registry.diagnoseOrphans(true).isEmpty(),
                    "已经拿到权威结论的单不是孤儿；把它改成 ORPHANED 会让玩家去"
                            + "「确认」一件已经完成的事");
            assertEquals(CraftTicketState.DONE, findById(registry, craftId).state());
        }
    }

    // =====================================================================================
    // ORPHANED 的不可改写性
    // =====================================================================================

    @Nested
    @DisplayName("ORPHANED 不接受自动改写：AE2 迟到/重复的回调不得替玩家做决定")
    class OrphanIsImmutable {

        @Test
        @DisplayName("onStateChanged(orphanedId, DONE) 返回 false，状态仍是 ORPHANED")
        void onStateChangedRefusesOrphan() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreOrphan(registry);

            assertFalse(registry.onStateChanged(craftId, CraftTicketState.DONE),
                    "允许自动离开孤儿态，人工裁决就形同虚设 —— 而玩家可能已经按"
                            + "「这单丢了」做过处理（补料、重下）");
            assertEquals(CraftTicketState.ORPHANED, findById(registry, craftId).state(),
                    "状态不得被推进");
            assertTrue(registry.hasActiveTicket(), "槽位同样不得因为这个被改写而放开");
        }

        @Test
        @DisplayName("onStateChanged(orphanedId, CANCELED) 同样返回 false")
        void onStateChangedRefusesCanceledForOrphan() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreOrphan(registry);

            assertFalse(registry.onStateChanged(craftId, CraftTicketState.CANCELED),
                    "取消同样是一种自动改写；孤儿只由玩家人工解除");
            assertEquals(CraftTicketState.ORPHANED, findById(registry, craftId).state());
        }

        @Test
        @DisplayName("acceptsAutoTransition 真值表：ORPHANED / DONE / CANCELED 为 false，其余 true")
        void acceptsAutoTransitionTruthTable() {
            assertTrue(CraftTicketState.SUBMITTED.acceptsAutoTransition());
            assertTrue(CraftTicketState.CANCEL_REQUESTED.acceptsAutoTransition());
            assertTrue(CraftTicketState.UNKNOWN.acceptsAutoTransition(),
                    "UNKNOWN 必须可被自动诊断推进，否则孤儿永远不会被发现");
            assertFalse(CraftTicketState.ORPHANED.acceptsAutoTransition(),
                    "ORPHANED 是人工裁决区，自动诊断不得进出");
            assertFalse(CraftTicketState.DONE.acceptsAutoTransition(), "终局不接受任何改写");
            assertFalse(CraftTicketState.CANCELED.acceptsAutoTransition(), "终局不接受任何改写");

            for (CraftTicketState state : CraftTicketState.values()) {
                boolean expected = !state.isTerminal() && state != CraftTicketState.ORPHANED;
                assertTrue(expected == state.acceptsAutoTransition(),
                        state + " 的 acceptsAutoTransition 与「非终局且非孤儿」的定义不一致");
            }
        }
    }

    // =====================================================================================
    // acknowledgeOrphan
    // =====================================================================================

    @Nested
    @DisplayName("acknowledgeOrphan()：只能解除真孤儿，且不伪造「AE2 已取消」")
    class ManualRelease {

        @Test
        @DisplayName("人工解除只对孤儿生效：普通单返回 null 且仍在表里")
        void refusesNonOrphan() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreUnknown(registry);

            assertNull(registry.acknowledgeOrphan(craftId),
                    "对 UNKNOWN 用这个命令等于给了一条绕过两段式取消的后门 —— "
                            + "AE2 那边可能还在跑，玩家却看到「已处理」");
            assertNotNull(findById(registry, craftId), "单必须仍在表里");
            assertTrue(registry.hasActiveTicket(), "槽位也不能被这次失败的调用放开");
        }

        @Test
        @DisplayName("人工解除成功：返回该单，之后不占槽且表里没有它")
        void releasesOrphan() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreOrphan(registry);

            CraftTicket removed = registry.acknowledgeOrphan(craftId);

            assertNotNull(removed, "解除成功必须返回被移除的单，调用方要拿它写审计日志");
            assertEquals(craftId, removed.craftId(), "返回的必须是那一张");
            assertNull(findById(registry, craftId),
                    "必须真的从表里移除：留着它 hasActive 永远为真，队列永久卡死");
            assertFalse(registry.hasActiveTicket(), "移除后活动槽必须让出来，队列才能继续");
            assertNull(registry.activeTicket());
        }

        @Test
        @DisplayName("解除后不伪装成 CANCELED：被移除的单 state 仍是 ORPHANED")
        void releaseDoesNotFakeCanceled() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreOrphan(registry);

            CraftTicket removed = registry.acknowledgeOrphan(craftId);
            assertNotNull(removed);
            assertEquals(CraftTicketState.ORPHANED, removed.state(),
                    "人工解除**不代表** AE2 确认取消。改成 CANCELED 会让未来的日志看起来"
                            + "像 AE2 给了权威结论 —— 那是伪造事实，会误导对账与材料补偿");
            assertFalse(removed.state().isTerminal(),
                    "被移出的单没有 AE2 的终局结论，只是「我方不再跟踪」。"
                            + "把它标成 CANCELED 会让日志看起来像 AE2 确认取消了 —— 那是伪造");
            // 注意：removed 这份快照的 occupiesSlot() 仍为 true（ORPHANED 是活跃态）。
            // 让出槽位的是「它已不在登记表里」这件事，不是单本身的状态变了 ——
            // 这正说明解除操作诚实表达为「移除」，而不是伪装成一次状态推进。
            assertTrue(removed.occupiesSlot(),
                    "单自身的状态没变（仍活跃），所以拿到它的旧快照时 occupiesSlot() 仍为 true；"
                            + "槽位是靠移除释放的，这才是诚实的语义");
            assertFalse(registry.hasActiveTicket(),
                    "但登记表里已经没有它了，所以活动槽确实让出来了");
        }

        @Test
        @DisplayName("解除后不再接受任何回调（表里已无此单）")
        void removedOrphanIgnoresCallbacks() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreOrphan(registry);
            registry.acknowledgeOrphan(craftId);

            assertFalse(registry.onStateChanged(craftId, CraftTicketState.DONE),
                    "已经不再跟踪的单，迟到的回调必须被静默忽略 —— "
                            + "否则会凭空占掉一个活动槽（或反过来推进一张本不该再存在的单）");
            assertTrue(registry.allTickets().isEmpty());
            assertFalse(registry.hasActiveTicket());
        }

        @Test
        @DisplayName("对 null / 不存在的 craftId → null（不抛异常）")
        void nullAndUnknownReturnNull() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            assertNull(registry.acknowledgeOrphan(null),
                    "命令层可能拿到未解析的参数；这里抛 NPE 会变成一个难看的命令报错");
            assertNull(registry.acknowledgeOrphan(UUID.randomUUID()),
                    "不存在的 id 返回 null，让调用方统一按「没有可解除的孤儿」提示");
        }
    }

    // =====================================================================================
    // 已知行为记录
    // =====================================================================================

    @Nested
    @DisplayName("已知行为记录：ORPHANED 的持久化与改写入口（不作设计背书）")
    class RecordedBehaviour {

        @Test
        @DisplayName("落盘的 ORPHANED 单恢复后仍是 ORPHANED：待处理提示不因重启消失")
        void orphanedSurvivesRestore() {
            // 【2026-12-02 修正】原行为是 restore() 把 ORPHANED 也强制成 UNKNOWN，
            // 理由是「结论一律不可信，重启后重判」。但那个理由只对「结论还没到」成立。
            //
            // ORPHANED 是「已经诊断过、且等玩家处理」的状态。降级成 UNKNOWN 会让
            // 待处理提示在每次重启后消失一次（要等下次诊断才回来），而队列仍然卡着——
            // 玩家会看到一个「没有任何提示但就是不动」的队列，比看到「需要你处理」更糟。
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = UUID.randomUUID();
            registry.restore(new CraftTicket(craftId, "A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.ORPHANED, false));

            assertEquals(CraftTicketState.ORPHANED, findById(registry, craftId).state(),
                    "ORPHANED 必须跨重启保留：否则玩家失去待处理提示，而队列依然阻塞");
            assertTrue(registry.hasActiveTicket(), "它仍然占槽（隔离态，不是放弃态）");
            // 重复诊断不会产生重复项，也不会改变它。
            assertTrue(registry.diagnoseOrphans(true).isEmpty(),
                    "已经是 ORPHANED 的单不会被再次升级，诊断是幂等的");
        }

        @Test
        @DisplayName("restore 仍会把非 ORPHANED 的状态强制成 UNKNOWN（盘上终局不可信）")
        void nonOrphanStatesStillResetToUnknown() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = UUID.randomUUID();
            // 盘上写着 SUBMITTED（保存瞬间的快照），但 nexus 不持久化，
            // 恢复后不能相信它还活着 —— 也不能相信它结束了。一律 UNKNOWN。
            registry.restore(new CraftTicket(craftId, "A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.SUBMITTED, false));
            assertEquals(CraftTicketState.UNKNOWN, findById(registry, craftId).state());
            // 盘上写着 DONE 同理：AE2 可能是在区块卸载期间完成的，
            // 那个 DONE 是旧快照，必须由 nexus 重新确认。
            CraftTicketRegistry r2 = new CraftTicketRegistry(1);
            UUID id2 = UUID.randomUUID();
            r2.restore(new CraftTicket(id2, "A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.DONE, false));
            assertEquals(CraftTicketState.UNKNOWN, findById(r2, id2).state(),
                    "盘上的 DONE 不可信，必须重置成 UNKNOWN 由 AE2 重新给结论");
        }

        @Test
        @DisplayName("onStateChanged(.., ORPHANED) 被硬性拒绝：前提检查绕不过去")
        void directOrphanTransitionIsRejected() {
            // 【2026-12-02 修正】原实现允许 UNKNOWN → ORPHANED 直接推进，
            // 于是任何持有 craftId 的调用方都能跳过 diagnoseOrphans 的三条前提检查。
            //
            // 后果不只是「多一个入口」：ORPHANED 的唯一出口是人工确认，
            // 一条错误来源的 ORPHANED 会把队列永久卡在一张其实没事的单上，
            // 而玩家读到的诊断信息（「查过了，查不到结论」）是假的。
            //
            // 现在它抛 IllegalArgumentException —— 这是编程错误，不是可恢复情况。
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreUnknown(registry);

            assertThrows(IllegalArgumentException.class,
                    () -> registry.onStateChanged(craftId, CraftTicketState.ORPHANED),
                    "ORPHANED 只能由 diagnoseOrphans 产生，不能作为回调译名传入");
            assertEquals(CraftTicketState.UNKNOWN, findById(registry, craftId).state(),
                    "拒绝之后状态不变，仍是 UNKNOWN");
            assertTrue(registry.hasActiveTicket(), "无论哪种状态都仍占槽");
        }
    }
}
