package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntPredicate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 相位模块规则的回归（{@link VoidPhaseRules}）—— 纯 JDK，不需要 MC / AE2。
 *
 * <p>覆盖三件容易出错的事：激活/退出必须严格互反（否则状态机会来回抖），
 * 脱困候选的顺序（顺序就是玩家体感）、以及重试退避必须单调且封顶。</p>
 */
class VoidPhaseRulesTest {

    @Nested
    @DisplayName("相位激活与退出")
    class Engage {

        @Test
        @DisplayName("齐套 + 装模块 + 非旁观 + 存活 → 激活")
        void fullSetEngages() {
            assertTrue(VoidPhaseRules.shouldEngage(true, true, false, true));
        }

        @Test
        @DisplayName("缺任意一个前提都不激活")
        void missingAnyPrerequisiteDisengages() {
            // 不齐套
            assertFalse(VoidPhaseRules.shouldEngage(false, true, false, true));
            // 没装模块
            assertFalse(VoidPhaseRules.shouldEngage(true, false, false, true));
            // 旁观者不参与
            assertFalse(VoidPhaseRules.shouldEngage(true, true, true, true));
            // 死亡由原版重生接管
            assertFalse(VoidPhaseRules.shouldEngage(true, true, false, false));
        }

        @Test
        @DisplayName("退出判定与激活判定严格互反（遍历全部 16 种组合）")
        void disengageIsExactInverse() {
            for (int mask = 0; mask < 16; mask++) {
                boolean fullSet = (mask & 1) != 0;
                boolean module = (mask & 2) != 0;
                boolean spectator = (mask & 4) != 0;
                boolean alive = (mask & 8) != 0;
                assertEquals(
                        !VoidPhaseRules.shouldEngage(fullSet, module, spectator, alive),
                        VoidPhaseRules.shouldDisengage(fullSet, module, spectator, alive),
                        "组合 mask=" + mask + " 的退出判定与激活判定不互反");
            }
        }
    }

    @Nested
    @DisplayName("脱困候选")
    class EscapeOffsets {

        @Test
        @DisplayName("首项是原地不动 {0,0,0}")
        void firstOffsetIsOrigin() {
            int[][] offsets = VoidPhaseRules.escapeOffsets();
            assertTrue(offsets.length >= 1);
            assertEquals(0, offsets[0][0]);
            assertEquals(0, offsets[0][1]);
            assertEquals(0, offsets[0][2]);
        }

        @Test
        @DisplayName("前四项是原地竖直上抬序列 {0,0,0} {0,1,0} {0,2,0} {0,3,0}")
        void verticalLiftComesFirst() {
            int[][] offsets = VoidPhaseRules.escapeOffsets();
            for (int dy = 0; dy <= VoidPhaseRules.MAX_ESCAPE_RADIUS; dy++) {
                assertEquals(0, offsets[dy][0], "第 " + dy + " 项 x 应为 0");
                assertEquals(dy, offsets[dy][1], "第 " + dy + " 项 y 应为 " + dy);
                assertEquals(0, offsets[dy][2], "第 " + dy + " 项 z 应为 0");
            }
        }

        @Test
        @DisplayName("候选无重复")
        void noDuplicates() {
            Set<String> seen = new HashSet<>();
            for (int[] offset : VoidPhaseRules.escapeOffsets()) {
                assertEquals(3, offset.length, "候选必须是 {dx, dy, dz} 三元组");
                assertTrue(seen.add(offset[0] + "," + offset[1] + "," + offset[2]),
                        "出现重复候选 " + offset[0] + "," + offset[1] + "," + offset[2]);
            }
        }

        @Test
        @DisplayName("每个候选都在允许半径内")
        void allWithinRadius() {
            for (int[] offset : VoidPhaseRules.escapeOffsets()) {
                assertTrue(VoidPhaseRules.withinRadius(offset[0], offset[1], offset[2]),
                        "候选越界：" + offset[0] + "," + offset[1] + "," + offset[2]);
            }
        }

        @Test
        @DisplayName("候选数量在上界之内（不超过立方体枚举量）")
        void countWithinUpperBound() {
            int side = 2 * VoidPhaseRules.MAX_ESCAPE_RADIUS + 1;
            int total = VoidPhaseRules.escapeOffsets().length;
            assertTrue(total <= side * side * side,
                    "候选数 " + total + " 超过 (2r+1)^3 = " + (side * side * side));
            assertTrue(total >= 1);
        }
    }

    @Nested
    @DisplayName("脱困搜索步进")
    class EscapeSearchSteps {

        @Test
        @DisplayName("前 8 项全堵、第 8 索引可用时需两轮，第二轮命中并清零续点")
        void ninthCandidateNeedsSecondRound() {
            int candidateCount = VoidPhaseRules.escapeOffsets().length;
            assertEquals(100, candidateCount, "当前候选表应为 100 项（按 0..99 钉住）");
            AtomicInteger calls = new AtomicInteger();
            IntPredicate freeAtEight = index -> {
                calls.incrementAndGet();
                return index == 8;
            };

            VoidPhaseRules.EscapeStep first =
                    VoidPhaseRules.stepEscapeSearch(0, candidateCount, freeAtEight);
            assertEquals(-1, first.foundIndex(), "首轮前 8 项全堵应未命中");
            assertEquals(8, first.nextCursor(), "首轮预算用尽后游标应停在 8");
            assertEquals(VoidPhaseRules.MAX_ESCAPE_ATTEMPTS, calls.get(), "首轮应恰好探测 8 项");

            VoidPhaseRules.EscapeStep second =
                    VoidPhaseRules.stepEscapeSearch(first.nextCursor(), candidateCount, freeAtEight);
            assertEquals(8, second.foundIndex(), "第二轮应从游标 8 命中");
            assertEquals(0, second.nextCursor(), "命中后续点应清零");
            assertEquals(VoidPhaseRules.MAX_ESCAPE_ATTEMPTS + 1, calls.get(),
                    "第二轮命中后应立即停止探测");
        }

        @Test
        @DisplayName("目标 0..99 各自都能在 13 轮内命中，且每轮调用不超过 8 次")
        void everyTargetHitWithinThirteenRounds() {
            int candidateCount = 100;
            int maxRounds = (candidateCount + VoidPhaseRules.MAX_ESCAPE_ATTEMPTS - 1)
                    / VoidPhaseRules.MAX_ESCAPE_ATTEMPTS;
            assertEquals(13, maxRounds);

            for (int target = 0; target < candidateCount; target++) {
                int wanted = target;
                int cursor = 0;
                int found = -1;
                int rounds = 0;
                while (found < 0 && rounds < maxRounds) {
                    AtomicInteger calls = new AtomicInteger();
                    VoidPhaseRules.EscapeStep step = VoidPhaseRules.stepEscapeSearch(
                            cursor, candidateCount, index -> {
                                calls.incrementAndGet();
                                return index == wanted;
                            });
                    rounds++;
                    assertTrue(calls.get() >= 1
                                    && calls.get() <= VoidPhaseRules.MAX_ESCAPE_ATTEMPTS,
                            "目标 " + wanted + " 第 " + rounds + " 轮调用 " + calls.get()
                                    + " 次不在 1.." + VoidPhaseRules.MAX_ESCAPE_ATTEMPTS + " 内");
                    if (step.foundIndex() >= 0) {
                        found = step.foundIndex();
                        assertEquals(wanted, found, "目标 " + wanted + " 命中索引不符");
                        assertEquals(0, step.nextCursor(), "目标 " + wanted + " 命中后应清零续点");
                    } else {
                        assertEquals(-1, step.foundIndex(), "未命中应返回 -1");
                        cursor = step.nextCursor();
                    }
                }
                assertEquals(wanted, found,
                        "目标 " + target + " 应在 " + maxRounds + " 轮内命中");
                assertTrue(rounds <= maxRounds, "目标 " + target + " 超过 13 轮");
                assertEquals(target / VoidPhaseRules.MAX_ESCAPE_ATTEMPTS + 1, rounds,
                        "目标 " + target + " 的轮数应符合返回游标推进");
            }
        }

        @Test
        @DisplayName("起点 96 全堵时访问 96/97/98/99/0/1/2/3，后继游标为 4")
        void startNearTailWrapsAndReturnsSuccessor() {
            List<Integer> visited = new ArrayList<>();
            VoidPhaseRules.EscapeStep step = VoidPhaseRules.stepEscapeSearch(96, 100, index -> {
                visited.add(index);
                return false;
            });
            assertEquals(-1, step.foundIndex());
            assertEquals(4, step.nextCursor());
            assertEquals(List.of(96, 97, 98, 99, 0, 1, 2, 3), visited);
        }

        @Test
        @DisplayName("负数起点按 floorMod 归一化并回绕到末尾")
        void negativeStartUsesFloorMod() {
            List<Integer> visited = new ArrayList<>();
            VoidPhaseRules.EscapeStep step = VoidPhaseRules.stepEscapeSearch(-1, 100, index -> {
                visited.add(index);
                return false;
            });
            assertEquals(-1, step.foundIndex());
            assertEquals(7, step.nextCursor());
            assertEquals(List.of(99, 0, 1, 2, 3, 4, 5, 6), visited);
        }

        @Test
        @DisplayName("候选数少于预算时只探测全部候选，后继游标回到起点")
        void smallCandidateTableProbesAllOnce() {
            List<Integer> visited = new ArrayList<>();
            VoidPhaseRules.EscapeStep step = VoidPhaseRules.stepEscapeSearch(1, 3, index -> {
                visited.add(index);
                return false;
            });
            assertEquals(-1, step.foundIndex());
            assertEquals(1, step.nextCursor());
            assertEquals(List.of(1, 2, 0), visited);
        }

        @Test
        @DisplayName("空表或负数候选数直接未中且游标为 0，不调用谓词")
        void nonPositiveCandidateCountMissesWithoutProbing() {
            AtomicInteger calls = new AtomicInteger();
            for (int count : new int[] {0, -1, -100}) {
                VoidPhaseRules.EscapeStep step = VoidPhaseRules.stepEscapeSearch(5, count, index -> {
                    calls.incrementAndGet();
                    return true;
                });
                assertEquals(-1, step.foundIndex(), "count=" + count + " 应未命中");
                assertEquals(0, step.nextCursor(), "count=" + count + " 游标应为 0");
            }
            assertEquals(0, calls.get(), "候选数 <= 0 时不得调用谓词");
        }
    }

    @Nested
    @DisplayName("半径判定")
    class Radius {

        @Test
        @DisplayName("原点与边界都在半径内")
        void insideAndBoundaryAccepted() {
            assertTrue(VoidPhaseRules.withinRadius(0, 0, 0));
            assertTrue(VoidPhaseRules.withinRadius(
                    VoidPhaseRules.MAX_ESCAPE_RADIUS, 0, 0));
            assertTrue(VoidPhaseRules.withinRadius(
                    -VoidPhaseRules.MAX_ESCAPE_RADIUS, 0, -VoidPhaseRules.MAX_ESCAPE_RADIUS));
        }

        @Test
        @DisplayName("半径 +1 即越界（负方向同样适用）")
        void justOutsideRejected() {
            int over = VoidPhaseRules.MAX_ESCAPE_RADIUS + 1;
            assertFalse(VoidPhaseRules.withinRadius(over, 0, 0));
            assertFalse(VoidPhaseRules.withinRadius(0, over, 0));
            assertFalse(VoidPhaseRules.withinRadius(0, 0, -over));
        }
    }

    @Nested
    @DisplayName("重试退避")
    class RetryDelay {

        @Test
        @DisplayName("第 0、1 次尝试不延迟")
        void firstTwoAttemptsImmediate() {
            assertEquals(0L, VoidPhaseRules.retryDelayTicks(0));
            assertEquals(0L, VoidPhaseRules.retryDelayTicks(1));
        }

        @Test
        @DisplayName("延迟随尝试次数单调不减")
        void monotonicNonDecreasing() {
            long previous = -1L;
            for (int attempt = 0; attempt <= 64; attempt++) {
                long current = VoidPhaseRules.retryDelayTicks(attempt);
                assertTrue(current >= previous,
                        "attempt=" + attempt + " 的延迟 " + current + " 小于前一项 " + previous);
                previous = current;
            }
        }

        @Test
        @DisplayName("大 attempt 也不会超过 100 tick 上限")
        void cappedAtHundredTicks() {
            assertEquals(100L, VoidPhaseRules.retryDelayTicks(32));
            assertEquals(100L, VoidPhaseRules.retryDelayTicks(1_000));
            assertEquals(100L, VoidPhaseRules.retryDelayTicks(Integer.MAX_VALUE));
        }

        @Test
        @DisplayName("负数 attempt 按 0 处理，不抛异常")
        void negativeAttemptTreatedAsZero() {
            assertEquals(0L, VoidPhaseRules.retryDelayTicks(-1));
        }
    }

    @Nested
    @DisplayName("卡方块判定")
    class Stuck {

        @Test
        @DisplayName("两处都堵必须脱困")
        void bothBlockedMustEscape() {
            assertTrue(VoidPhaseRules.mustEscape(true, true));
        }

        @Test
        @DisplayName("只有脚或只有头被堵也必须脱困（任一处即需处理）")
        void eitherBlockedMustEscape() {
            assertTrue(VoidPhaseRules.mustEscape(true, false));
            assertTrue(VoidPhaseRules.mustEscape(false, true));
        }

        @Test
        @DisplayName("两处都不堵不需要脱困")
        void nothingBlockedNoEscape() {
            assertFalse(VoidPhaseRules.mustEscape(false, false));
        }
    }
}
