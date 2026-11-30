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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护「<b>本轮生命周期的恢复已完成</b>」这个标记（{@link CraftTicketRegistry#isRecoveryCompleted()}）
 * 的载体契约：<b>它一开始必须是假、只在真实恢复之后置真、并且必须在生命周期重建时复位</b>。
 *
 * <h2>它守护的是什么</h2>
 * <p>孤儿诊断有三条前提：网格可用、服务已注册、恢复流程已执行。前两条由 MC 侧在
 * 调用 {@code diagnoseOrphans} 的那一刻现场判断；第三条没有可观测的载体，
 * 只能靠「某个字段」记录。本类钉住的就是这个字段的三件事：
 * <b>初值为假</b>、<b>只在恢复后置真</b>、<b>生命周期重建即复位</b>。</p>
 *
 * <h2>为什么「初值必须是假」是这里最重要的一条</h2>
 * <p>这个标记的唯一用途是让孤儿诊断成立。若它在构造函数里就是真
 * （或者在 {@code create()} 刚跑完就置真），第三条前提就变成<b>恒真</b> ——
 * 三条安全门被削成两条。后果不是「少一层保险」而是：区块刚加载、网格还没连上、
 * AE2 还没来得及重新认得那些 link 的时刻，一张只是「还没轮到」的单会被判成孤儿，
 * 玩家收到一条假告警，还可能据此去做一次高风险的人工确认（那会真的放开活动槽，
 * 而 AE2 那边可能仍在跑同一单）。</p>
 *
 * <h2>为什么「必须能复位」同样重要</h2>
 * <p>它不是永久事实，而是「<b>这一轮</b>生命周期里恢复过」。网格重建 / chunk 卸载 /
 * 服务重新注册之后，AE2 会重新走一遍 {@code addNode → getRequestedJobs}，
 * 旧结论不再有意义。忘一次复位，诊断就会在一个其实还没恢复的核上通过前提检查。</p>
 *
 * <h2>为什么还要钉「标记与 tickets 相互独立」</h2>
 * <p>恢复标记不是「有单」的另一种说法。把两者耦合成同一个字段，
 * 就会出现「清空单表 = 恢复标记也变假」或「置真标记 = 表里凭空多一张单」这类
 * 隐蔽副作用 —— 前者会让正常读完档的核永远无法诊断孤儿，后者更直接是数据污染。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：只碰 {@code java.util.*}、JUnit 与两个待测类。
 * 需要 MC 类型的那一半（{@code CoreAccessService} 的五重校验、命令解析、
 * OP 权限、真实网格上的 retry）无法在此验证，必须实机。</p>
 */
class RecoveryLifecycleTest {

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

    private static CraftTicket findById(CraftTicketRegistry registry, UUID craftId) {
        for (CraftTicket t : registry.allTickets()) {
            if (t.craftId().equals(craftId)) {
                return t;
            }
        }
        return null;
    }

    // =====================================================================================
    // 初值
    // =====================================================================================

    @Nested
    @DisplayName("初值：没跑过恢复就是假（否则第三条前提恒真）")
    class InitialState {

        @Test
        @DisplayName("★ 新建注册表 → isRecoveryCompleted() 为 false")
        void startsFalse() {
            assertFalse(new CraftTicketRegistry(1).isRecoveryCompleted(),
                    "初值必须是假。若它一开始就是真，孤儿诊断的第三条前提「恢复已执行」"
                            + "就变成恒真 —— 三条安全门被削成两条，"
                            + "而「还没轮到」的单会在网格刚加载、link 还没重挂时被误判成孤儿");
        }

        @Test
        @DisplayName("新建注册表上调用 invalidateRecovery() 仍是 false（复位是幂等的）")
        void invalidateOnFreshIsNoop() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            registry.invalidateRecovery();
            assertFalse(registry.isRecoveryCompleted(),
                    "复位一个本来就是假的标记不应产生任何变化。"
                            + "如果它把标记翻成真（或抛异常），那么「每次网格重建都无条件复位」"
                            + "这条调用约定就再也压不进去了");
        }
    }

    // =====================================================================================
    // mark / invalidate
    // =====================================================================================

    @Nested
    @DisplayName("markRecoveryCompleted() / invalidateRecovery()：置真、复位、可重复")
    class MarkAndInvalidate {

        @Test
        @DisplayName("markRecoveryCompleted() 之后为 true")
        void markTurnsTrue() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            registry.markRecoveryCompleted();
            assertTrue(registry.isRecoveryCompleted(),
                    "真实恢复跑完之后必须能置真，否则孤儿诊断永远不成立，"
                            + "一张真的丢了的单会永久停在 UNKNOWN、玩家看不到任何待处理提示");
        }

        @Test
        @DisplayName("★ 幂等：连续 mark 两次仍为 true，且没有副作用")
        void markIsIdempotent() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            registry.markRecoveryCompleted();
            registry.markRecoveryCompleted();

            assertTrue(registry.isRecoveryCompleted(),
                    "重复 mark 必须仍是 true。幂等是必要的：恢复流程可能在一次生命周期里"
                            + "被触发多次（例如网格重连后又一次 restoreFromTag），"
                            + "第二次调用不能把状态搅坏");
            assertTrue(registry.allTickets().isEmpty(), "mark 不是「造单」，这一步不该凭空产生任何单");
            assertFalse(registry.hasActiveTicket(), "也不该凭空占掉活动槽");
            assertTrue(registry.selfCheck().isEmpty(), "重复 mark 之后内部仍须自洽");
        }

        @Test
        @DisplayName("★ invalidateRecovery() 之后为 false（生命周期重建必须复位）")
        void invalidateTurnsFalse() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            registry.markRecoveryCompleted();
            assertTrue(registry.isRecoveryCompleted(), "前提：先置真");

            registry.invalidateRecovery();
            assertFalse(registry.isRecoveryCompleted(),
                    "网格重建 / chunk 卸载 / 服务重新注册之后必须复位："
                            + "那些时刻之后 AE2 要重新走 addNode → getRequestedJobs，"
                            + "旧的「已完成」结论不再有意义。忘一次复位，"
                            + "诊断就会在一个其实还没恢复的核上通过前提检查");
        }

        @Test
        @DisplayName("先 mark → invalidate → 再 mark：能重新变真（可重复使用）")
        void canBeRemarked() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);

            registry.markRecoveryCompleted();
            assertTrue(registry.isRecoveryCompleted(), "第一轮：恢复完成");

            registry.invalidateRecovery();
            assertFalse(registry.isRecoveryCompleted(), "生命周期重建：复位");

            registry.markRecoveryCompleted();
            assertTrue(registry.isRecoveryCompleted(),
                    "第二轮生命周期里真的又恢复了一次，必须能重新置真 —— "
                            + "若复位是一次性的（例如用了不可逆的标志位），"
                            + "这颗核心此后再也不可能诊断孤儿");
        }
    }

    // =====================================================================================
    // clear
    // =====================================================================================

    @Nested
    @DisplayName("clear()：世界卸载之后这一轮就结束了")
    class ClearBehaviour {

        @Test
        @DisplayName("★ clear() 把恢复标记一起复位为 false")
        void clearResetsRecoveryFlag() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            registry.markRecoveryCompleted();
            assertTrue(registry.isRecoveryCompleted(), "前提：清空前标记为真");

            registry.clear();

            assertFalse(registry.isRecoveryCompleted(),
                    "世界卸载之后这一轮生命周期就结束了。若标记跨轮存活，"
                            + "下一个世界/下一次服务注册后的核会在「还没恢复」的时刻"
                            + "通过孤儿诊断前提 —— 而这正是「标记只在同一轮内有效」要防的事");
        }

        @Test
        @DisplayName("clear() 之后标记为 false 且 allTickets() 为空")
        void clearEmptiesBoth() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            restoreUnknown(registry);
            registry.markRecoveryCompleted();
            assertFalse(registry.allTickets().isEmpty(), "前提：清空前确实有单");

            registry.clear();

            assertFalse(registry.isRecoveryCompleted(), "恢复标记必须复位");
            assertTrue(registry.allTickets().isEmpty(), "单表必须清空");
            assertFalse(registry.hasActiveTicket(), "活动槽必须让出来");
            assertNull(registry.activeTicket(), "不该再查到活动单");
            assertTrue(registry.selfCheck().isEmpty(), "清空后自检必须干净");
        }
    }

    // =====================================================================================
    // 与 tickets 的独立性
    // =====================================================================================

    @Nested
    @DisplayName("与 tickets 相互独立：标记不是「有单」的另一种说法")
    class IndependentOfTickets {

        @Test
        @DisplayName("★ mark 之后 allTickets() 仍为空（置真不造单）")
        void markDoesNotCreateTickets() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            registry.markRecoveryCompleted();

            assertTrue(registry.isRecoveryCompleted(), "标记确实置真了");
            assertTrue(registry.allTickets().isEmpty(),
                    "没有可恢复的落盘数据时，恢复流程「跑完了但一张单都没恢复」是完全正常的。"
                            + "若置真顺手造出一张单，那会是凭空占掉活动槽的数据污染");
            assertFalse(registry.hasActiveTicket(),
                    "尤其不能凭空把活动槽占上：那会让调度器永远不提交下一单");
        }

        @Test
        @DisplayName("★ 有单时 mark 不改变任何单（状态、数量、占槽都不动）")
        void markDoesNotTouchTickets() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreUnknown(registry);
            assertEquals(CraftTicketState.UNKNOWN, findById(registry, craftId).state(),
                    "前提：恢复后停在 UNKNOWN");

            registry.markRecoveryCompleted();

            CraftTicket after = findById(registry, craftId);
            assertNotNull(after, "单必须还在表里");
            assertEquals(1, registry.allTickets().size(), "数量不得变化");
            assertEquals(CraftTicketState.UNKNOWN, after.state(),
                    "mark 是「记录一个事实」，不是「推进状态」。"
                            + "顺手把 UNKNOWN 推进成别的状态会绕过诊断的三条前提");
            assertTrue(registry.hasActiveTicket(),
                    "占槽情况也不得变化：UNKNOWN 本来就占槽");
        }
    }

    // =====================================================================================
    // 与孤儿诊断 / 人工解除的交互
    // =====================================================================================

    @Nested
    @DisplayName("与 diagnoseOrphans / acknowledgeOrphan 的交互")
    class OrphanInteractions {

        @Test
        @DisplayName("★ 恢复标记为假时，diagnoseOrphans(true) 仍能升级 UNKNOWN 单")
        void diagnoseIgnoresTheFlag() {
            // 【实际行为，测试如实断言】
            //
            // diagnoseOrphans 只接收一个 boolean 参数 preconditionsMet，
            // 它内部**不读** recoveryCompleted。也就是说：三条前提的「与」运算
            // 必须由调用方完成，registry 只提供第三条的载体（isRecoveryCompleted）。
            //
            // 生产调用点是 PowerCoreBlockEntity#tickOrphanDiagnosis（每 20 tick），
            // 它把 gridOk && serviceOk && recoveryOk 三者「与」完之后才传进来。
            // 所以「标记为假 + 直接传 true 仍能升级单」在这里是如实记录的库层契约：
            // registry 不自己再查一遍标记，避免出现两个真相来源 ——
            // 而 MC 侧那两条前提它根本查不到。
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreUnknown(registry);
            assertFalse(registry.isRecoveryCompleted(), "前提：恢复标记为假");

            List<CraftTicket> newly = registry.diagnoseOrphans(true);

            assertEquals(1, newly.size(),
                    "registry 只按传入的 preconditionsMet 行事。"
                            + "这条断言钉住「前提的组合在调用方」，避免有人把"
                            + "「registry 会自己读标记」写进文档或代码而制造两个真相");
            assertEquals(CraftTicketState.ORPHANED, findById(registry, craftId).state(),
                    "传入 true 就必须真的隔离它 —— 不能让一个被忽略的内部检查"
                            + "让诊断静默失效（那会让玩家永远等不到待处理提示）");
        }

        @Test
        @DisplayName("★ 恢复标记为真时，diagnoseOrphans(true) 同样升级（标记不阻止诊断）")
        void diagnoseWorksAfterMark() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreUnknown(registry);
            registry.markRecoveryCompleted();

            List<CraftTicket> newly = registry.diagnoseOrphans(true);

            assertEquals(1, newly.size(),
                    "这正是标记的真实用途所指向的场景：恢复已执行 + 其余两条满足 → 可以诊断。"
                            + "若标记置真反而挡住诊断，那它就彻底失去了存在意义");
            assertEquals(CraftTicketState.ORPHANED, findById(registry, craftId).state());
        }

        @Test
        @DisplayName("diagnoseOrphans(false) 无论恢复标记如何都返回空、且不改状态")
        void falsePreconditionNeverOrphans() {
            // 两种标记取值都必须什么都不做：这条守的是「前提不足不判孤儿」。
            CraftTicketRegistry withoutMark = new CraftTicketRegistry(1);
            UUID id1 = restoreUnknown(withoutMark);
            assertTrue(withoutMark.diagnoseOrphans(false).isEmpty(),
                    "网格不可用 / 服务未注册时，「恢复不了」的原因根本不在任务本身 —— "
                            + "此刻判孤儿就是在造假告警");
            assertEquals(CraftTicketState.UNKNOWN, findById(withoutMark, id1).state());

            CraftTicketRegistry withMark = new CraftTicketRegistry(1);
            UUID id2 = restoreUnknown(withMark);
            withMark.markRecoveryCompleted();
            assertTrue(withMark.diagnoseOrphans(false).isEmpty(),
                    "恢复标记为真也不行：另外两条前提仍可能不满足，"
                            + "一条前提为真不能替另外两条做决定");
            assertEquals(CraftTicketState.UNKNOWN, findById(withMark, id2).state());
            assertTrue(withMark.hasActiveTicket(),
                    "槽位必须继续占着 —— 误判孤儿会诱发一次高风险的人工确认");
        }

        @Test
        @DisplayName("★ 标记不影响 acknowledgeOrphan：mark 之后对 ORPHANED 单仍能成功解除")
        void markDoesNotBlockAcknowledge() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            UUID craftId = restoreUnknown(registry);
            assertEquals(1, registry.diagnoseOrphans(true).size(),
                    "前提：先把这张单诊断成孤儿");
            assertEquals(CraftTicketState.ORPHANED, findById(registry, craftId).state(),
                    "前提：状态确实是 ORPHANED");

            registry.markRecoveryCompleted();

            CraftTicket removed = registry.acknowledgeOrphan(craftId);
            assertNotNull(removed,
                    "人工解除是孤儿的唯一出口，它不该被「本轮恢复是否完成」影响。"
                            + "若标记能挡住它，玩家在一颗刚刚恢复过的核上将无法处理任何孤儿");
            assertEquals(craftId, removed.craftId(), "返回的必须是那一张，调用方要拿它写审计日志");
            assertNull(findById(registry, craftId), "必须真的从表里移除");
            assertFalse(registry.hasActiveTicket(), "移除后活动槽必须让出来，队列才能继续");
            assertTrue(registry.isRecoveryCompleted(),
                    "解除孤儿不改变恢复标记：它是生命周期事实，不是单状态");
        }
    }
}
