package dev.voidcore.upgrade.queue.craft;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护 {@code /voidcore queue retry-recovery} 的结果类型：{@link RetryResult}。
 *
 * <h2>它守护的两件事</h2>
 * <ol>
 *   <li><b>四种结果必须可区分</b>：把「没有恢复数据」与「探测后仍然未知」混成一个
 *       「恢复失败」，会让玩家以为「试过了，救不回来」，而其中一种情况根本<b>没有数据可试</b>。
 *       这不是措辞问题 —— 前者正确的下一步是「重启后从存档恢复」，后者是「再等等或走诊断」。</li>
 *   <li><b>分类必须完备且不自相矛盾</b>：{@code total} 必须恰好等于三个分类之和。
 *       依赖调用点纪律是不可靠的：未来任何新增分支只要漏记一个计数器，
 *       命令就会输出「共 3 条，其中 1 + 1 + 0」这种数字，而玩家会据此
 *       判断「还有一单不知道去哪了」。</li>
 * </ol>
 *
 * <h2>为什么它必须是零 MC 依赖的纯逻辑</h2>
 * <p>判定分支（前提不满足 / 无单 / 有单要观测）全在纯 JDK 层，所以能被穷举测试。
 * 需要 MC 类型的那一半（真实 link 的 {@code isDone()} 时机、真实网格上的行为）
 * 进不了 {@code test} 源集，必须实机验证 —— 本类不假装覆盖了那一半。</p>
 */
class RetryResultTest {

    // =====================================================================================
    // NotReady
    // =====================================================================================

    @Nested
    @DisplayName("NotReady：前提不满足时什么都不做")
    class NotReadyCases {

        @Test
        @DisplayName("reason 可读回")
        void reasonReadable() {
            RetryResult.NotReady notReady = new RetryResult.NotReady("ME 网格不可用（离线或未接通）");
            assertEquals("ME 网格不可用（离线或未接通）", notReady.reason(),
                    "原因文本会直接进命令输出，必须是玩家看得懂的中文而不是异常类名");
        }

        @Test
        @DisplayName("reason 为 null 抛 NPE")
        void rejectsNullReason() {
            assertThrows(NullPointerException.class,
                    () -> new RetryResult.NotReady(null),
                    "null 原因会让命令层拼出「无法探测：null」，"
                            + "玩家无从判断是网格问题还是代码问题");
        }
    }

    // =====================================================================================
    // Probed：计数与不变式
    // =====================================================================================

    @Nested
    @DisplayName("Probed：四个计数可读回，负数与和不等一律拒绝")
    class ProbedCounters {

        @Test
        @DisplayName("四个值都能原样读回")
        void allFourCountsReadable() {
            RetryResult.Probed probed = new RetryResult.Probed(7, 2, 3, 2);

            assertEquals(7, probed.total(), "参与观测的活动单总数：命令用它说明「一共查了几张」");
            assertEquals(2, probed.observedTerminal(),
                    "link 报告已终局的条数（仅观察，未推进状态）");
            assertEquals(3, probed.stillUnknown(), "有 link 但仍无结论的条数");
            assertEquals(2, probed.noLinkData(), "没有 link 对象、无从探测的条数");
        }

        @Test
        @DisplayName("★ 不变式：三分类之和必须等于 total")
        void rejectsInconsistentSum() {
            // 7 != 2 + 3 + 1（少算了一条）
            assertThrows(IllegalArgumentException.class,
                    () -> new RetryResult.Probed(7, 2, 3, 1),
                    "少算一条会让命令显示「共 7 条，其中 2 + 3 + 1」——"
                            + "玩家会以为有一单凭空消失了，而实际上只是某个分支忘了 ++。"
                            + "这条不变式把矛盾挡在构造器里，任何未来新增的探测分支都躲不过");

            // 4 != 2 + 3 + 2（多算了一条）
            assertThrows(IllegalArgumentException.class,
                    () -> new RetryResult.Probed(4, 2, 3, 2),
                    "多算同样自相矛盾：玩家会以为观测过的单比实际更多");
        }

        @Test
        @DisplayName("和为 0、total 为 0 是合法的（没有可观测对象）")
        void acceptsAllZero() {
            RetryResult.Probed probed = new RetryResult.Probed(0, 0, 0, 0);
            assertEquals(0, probed.total());
            assertFalse(probed.observedAnyTerminal(), "四个零当然没有观察到终局");
        }

        @Test
        @DisplayName("负数 total 抛 IAE")
        void rejectsNegativeTotal() {
            assertThrows(IllegalArgumentException.class,
                    () -> new RetryResult.Probed(-1, 0, 0, 0),
                    "计数为负只可能是上游算错。让它通过会让「共 -1 张」这种输出进入玩家视野");
        }

        @Test
        @DisplayName("负数 observedTerminal 抛 IAE")
        void rejectsNegativeObservedTerminal() {
            assertThrows(IllegalArgumentException.class,
                    () -> new RetryResult.Probed(0, -1, 1, 0),
                    "observedTerminal 决定 observedAnyTerminal()。负数会让判断静默出错，"
                            + "同时命令输出里出现「观察到 -1 张」的自相矛盾文本");
        }

        @Test
        @DisplayName("负数 stillUnknown 抛 IAE")
        void rejectsNegativeStillUnknown() {
            assertThrows(IllegalArgumentException.class,
                    () -> new RetryResult.Probed(0, 0, -1, 1),
                    "stillUnknown 是「再等等」的判据。负数会让诊断脚本把"
                            + "「没有可等的单」误读成「有单在等」");
        }

        @Test
        @DisplayName("负数 noLinkData 抛 IAE")
        void rejectsNegativeNoLinkData() {
            assertThrows(IllegalArgumentException.class,
                    () -> new RetryResult.Probed(0, 0, 1, -1),
                    "noLinkData 是「需要重启后从 NBT 恢复」的唯一信号。负数会让这条提示不成立，"
                            + "而玩家就失去了唯一正确的下一步指引");
        }
    }

    // =====================================================================================
    // observedAnyTerminal
    // =====================================================================================

    @Nested
    @DisplayName("observedAnyTerminal()：只表示「看到了」，不表示「推进了」")
    class ObservedAnyTerminal {

        @Test
        @DisplayName("observedTerminal > 0 → true")
        void trueWhenObserved() {
            assertTrue(new RetryResult.Probed(3, 1, 2, 0).observedAnyTerminal(),
                    "至少观察到一张终局时，命令要额外提示「这不等于已释放活动槽」");
        }

        @Test
        @DisplayName("observedTerminal == 0 → false（即使其它计数非零）")
        void falseWhenNoneObserved() {
            assertFalse(new RetryResult.Probed(3, 0, 2, 1).observedAnyTerminal(),
                    "两张无结论 + 一张无数据，全都不是「观察到终局」");
            assertFalse(new RetryResult.Probed(0, 0, 0, 0).observedAnyTerminal(),
                    "什么都没参与，当然没观察到");
        }

        @Test
        @DisplayName("★ 名字守则：不存在 madeProgress()（本命令不再声称有进展）")
        void hasNoMadeProgressMethod() {
            // 这条测试用反射钉住方法的缺席。它不是形式主义：
            // 2026-12-02 裁决明确「retry 的职责是探测，不是清理」，
            // 而 madeProgress() 这个名字会让任何未来的调用方
            // 把它当成「队列已经前进了一格」—— 那正是被否决的行为。
            boolean exists;
            try {
                RetryResult.Probed.class.getMethod("madeProgress");
                exists = true;
            } catch (NoSuchMethodException expected) {
                exists = false;
            }
            assertFalse(exists,
                    "madeProgress() 必须不存在。本命令只观测，不推进状态；"
                            + "活动槽只由 AE2 权威回调或人工确认释放。"
                            + "保留这个方法名等于给未来留下一个错误的暗示");
        }
    }

    // =====================================================================================
    // 类型互斥与 sealed
    // =====================================================================================

    @Nested
    @DisplayName("类型：三个结果是互斥的 record，且接口是 sealed")
    class Shape {

        @Test
        @DisplayName("NotReady / NothingToDo / Probed 是三个不同的 record（instanceof 互不通过）")
        void threeDistinctRecords() {
            RetryResult notReady = new RetryResult.NotReady("x");
            RetryResult nothingToDo = new RetryResult.NothingToDo();
            RetryResult probed = new RetryResult.Probed(1, 1, 0, 0);

            assertInstanceOf(RetryResult.NotReady.class, notReady);
            assertInstanceOf(RetryResult.NothingToDo.class, nothingToDo);
            assertInstanceOf(RetryResult.Probed.class, probed);

            assertFalse(notReady instanceof RetryResult.Probed,
                    "命令层用 switch 分支处理，任何「一个对象同时是两种结果」"
                            + "都会让 switch 的模式匹配语义变得不可推理");
            assertFalse(nothingToDo instanceof RetryResult.Probed);
        }

        @Test
        @DisplayName("NothingToDo 与 Probed(0,0,0,0) 不相等（语义不同，不能合并）")
        void nothingToDoDiffersFromAllZeroProbed() {
            assertNotEquals(new RetryResult.NothingToDo(), new RetryResult.Probed(0, 0, 0, 0),
                    "「没有可观测对象」（NothingToDo）与「观测了 0 条」（Probed 全零）"
                            + "在命令层的输出不同：前者是灰色「没有可探测的合成单」，"
                            + "后者会进入详细计数分支");
        }

        @Test
        @DisplayName("sealed 只允许这三个实现")
        void sealedPermitsExactlyThree() {
            Class<?>[] permitted = RetryResult.class.getPermittedSubclasses();
            assertEquals(3, permitted.length,
                    "新增实现会让命令层的 switch 不完备 —— 编译器会报，"
                            + "但如果有人加 default 分支，那条新状态就会被静默吞掉");

            var permittedList = java.util.List.of(permitted);
            assertTrue(permittedList.contains(RetryResult.NotReady.class));
            assertTrue(permittedList.contains(RetryResult.NothingToDo.class));
            assertTrue(permittedList.contains(RetryResult.Probed.class));
        }
    }
}
