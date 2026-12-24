package dev.voidcore.logic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link CrystalReturn} 的纯算术测试 —— <b>纯 JDK</b>，不碰配置、不碰 MC 类型。
 *
 * <h2>这组测试防的是哪一类缺陷</h2>
 * <p>返还这件事的错法都很安静：</p>
 * <ol>
 *   <li><b>零头被取整丢掉</b>：1% 下 100 次「每次消耗 1 个」一颗都不发，玩家以为返还坏了；</li>
 *   <li><b>切换返还率时零头丢失或重发</b>：1% → 10% 时把余数清掉，或把余数又加一遍；</li>
 *   <li><b>待入库量被压成 32 位</b>：几十亿的数量转 int 变负数，点领取拿到 0 个；</li>
 *   <li><b>解锁门槛用了显示值</b>：略低于 {@code 0.25} 的实际值可能显示为 250‰，
 *       拿展示值判门槛会提前解锁，必须使用未舍入的实际联系度。</li>
 * </ol>
 * <p>四者都不会报错、不会崩，只会让账目悄悄错掉。所以这里逐条把「总数守恒」写成可执行断言。</p>
 */
class CrystalReturnTest {

    /** 一次结算后把「累计发出的整颗 + 当前零头/100」换成「这批料该给的量」，用于守恒检查。 */
    private static double totalOf(long crystalsPaid, int residueHundredths) {
        return crystalsPaid + residueHundredths / (double) CrystalReturn.HUNDREDTHS;
    }

    @Nested
    @DisplayName("1. 单批整百：整除时恰好发出，不留零头")
    class WholeBatch {

        @Test
        @DisplayName("1% × 100 单位 → 1 颗、余数 0")
        void onePercentOfHundred() {
            CrystalReturn.Payout p = CrystalReturn.settle(100L, CrystalReturn.PERCENT_NORMAL, 0);
            assertEquals(1L, p.crystals());
            assertEquals(0, p.residueHundredths());
            assertTrue(p.paid());
        }

        @Test
        @DisplayName("★ 10% × 10 单位 → 1 颗、余数 0（物质转换环加成）")
        void tenPercentOfTen() {
            CrystalReturn.Payout p = CrystalReturn.settle(10L, CrystalReturn.PERCENT_MATTER_RING, 0);
            assertEquals(1L, p.crystals());
            assertEquals(0, p.residueHundredths());
        }

        @Test
        @DisplayName("10% × 1000 单位 → 100 颗")
        void tenPercentOfThousand() {
            CrystalReturn.Payout p = CrystalReturn.settle(1000L, CrystalReturn.PERCENT_MATTER_RING, 0);
            assertEquals(100L, p.crystals(), "1000 × 10 / 100 = 100");
            assertEquals(0, p.residueHundredths());
        }

        @Test
        @DisplayName("零消耗 / 零返还率：不发、余数原样带回（不能把零头吞掉）")
        void nothingHappens() {
            assertEquals(new CrystalReturn.Payout(0L, 37),
                    CrystalReturn.settle(0L, CrystalReturn.PERCENT_MATTER_RING, 37));
            assertEquals(new CrystalReturn.Payout(0L, 37),
                    CrystalReturn.settle(500L, 0, 37), "未解锁时一次结算不得清掉已有的零头");
            assertEquals(new CrystalReturn.Payout(0L, 37),
                    CrystalReturn.settle(-5L, CrystalReturn.PERCENT_MATTER_RING, 37),
                    "负消耗按 0 处理（坏存档不该变成倒扣）");
            assertFalse(CrystalReturn.settle(1L, CrystalReturn.PERCENT_NORMAL, 0).paid());
        }
    }

    @Nested
    @DisplayName("2. 碎批余量：零头跨批次累积，总数守恒")
    class ResidueAccumulation {

        @Test
        @DisplayName("★ 1% 每批 1 单位做 100 次：前 99 次不发且余数 1..99，第 100 次发 1 颗")
        void onePercentOneUnitAtATime() {
            long paid = 0L;
            int residue = 0;
            for (int i = 1; i <= 99; i++) {
                CrystalReturn.Payout p = CrystalReturn.settle(1L, CrystalReturn.PERCENT_NORMAL, residue);
                paid += p.crystals();
                residue = p.residueHundredths();
                assertEquals(0L, p.crystals(), "第 " + i + " 次不足一颗，不能提前发");
                assertEquals(i, residue, "第 " + i + " 次的零头应当是 " + i + " 个百分之一颗");
            }
            CrystalReturn.Payout last = CrystalReturn.settle(1L, CrystalReturn.PERCENT_NORMAL, residue);
            assertEquals(1L, last.crystals(), "第 100 次恰好凑满一颗");
            assertEquals(0, last.residueHundredths());
            assertEquals(1.0D, totalOf(paid + last.crystals(), last.residueHundredths()), 0.0D,
                    "100 个 × 1% = 恰好 1 颗，零头归零");
        }

        @Test
        @DisplayName("★ 10% 每批 1 单位：第 1..9 次余数 10..90 且不发，第 10 次发 1 颗")
        void tenPercentOneUnitAtATime() {
            int residue = 0;
            for (int i = 1; i <= 9; i++) {
                CrystalReturn.Payout p = CrystalReturn.settle(1L, CrystalReturn.PERCENT_MATTER_RING, residue);
                assertEquals(0L, p.crystals(), "第 " + i + " 次不该发");
                residue = p.residueHundredths();
                assertEquals(i * 10, residue, "每次涨 10 个百分之一颗（10%）");
            }
            CrystalReturn.Payout tenth = CrystalReturn.settle(1L, CrystalReturn.PERCENT_MATTER_RING, residue);
            assertEquals(1L, tenth.crystals(), "第 10 次凑满一颗");
            assertEquals(0, tenth.residueHundredths());
        }

        @Test
        @DisplayName("★ 总数守恒：任意序列的「发出颗数 + 零头/100」= 消耗量 × 返还率")
        void totalIsConserved() {
            // 用一串长短不一的批次（含 0 与不足一颗的），把两条返还率各跑一遍。
            long[] batches = {1L, 7L, 3L, 0L, 55L, 1L, 99L, 13L};
            for (int percent : new int[] {CrystalReturn.PERCENT_NORMAL, CrystalReturn.PERCENT_MATTER_RING}) {
                long consumed = 0L;
                long paid = 0L;
                int residue = 0;
                for (long units : batches) {
                    consumed += units;
                    CrystalReturn.Payout p = CrystalReturn.settle(units, percent, residue);
                    paid += p.crystals();
                    residue = p.residueHundredths();
                    assertTrue(residue >= 0 && residue < CrystalReturn.HUNDREDTHS,
                            "零头必须始终落在 [0,99]，实际 " + residue);
                }
                double expected = consumed * (double) percent / CrystalReturn.HUNDREDTHS;
                assertEquals(expected, totalOf(paid, residue), 1.0E-12D,
                        percent + "% 下 " + consumed + " 单位的账必须严丝合缝："
                                + "发出 " + paid + " 颗 + 零头 " + residue);
            }
        }

        @Test
        @DisplayName("超大单批不溢出：按 long 上界饱和，不会回绕成负数")
        void hugeBatchSaturatesInsteadOfWrapping() {
            CrystalReturn.Payout p = CrystalReturn.settle(Long.MAX_VALUE, 100, 0);
            assertTrue(p.crystals() > 0L, "饱和后必须仍是巨大正数，实际 " + p.crystals());
            assertTrue(p.residueHundredths() >= 0 && p.residueHundredths() < CrystalReturn.HUNDREDTHS);
        }
    }

    @Nested
    @DisplayName("3. 返还率切换：零头原样带走，不丢不重发")
    class RateSwitch {

        @Test
        @DisplayName("★ 1% 攒 55 → 切 10% 喂 5 单位 → (5×10+55)=105 → 1 颗、余 5")
        void oneToTenKeepsResidue() {
            CrystalReturn.Payout first = CrystalReturn.settle(55L, CrystalReturn.PERCENT_NORMAL, 0);
            assertEquals(0L, first.crystals(), "1% × 55 不足一颗");
            assertEquals(55, first.residueHundredths());

            CrystalReturn.Payout afterSwitch =
                    CrystalReturn.settle(5L, CrystalReturn.PERCENT_MATTER_RING, first.residueHundredths());
            assertEquals(1L, afterSwitch.crystals(), "5×10 + 55 = 105 → 1 颗");
            assertEquals(5, afterSwitch.residueHundredths(), "105 % 100 = 5，零头必须跨率带过去");
        }

        @Test
        @DisplayName("★ 再切回 1% 喂 95 单位 → (95×1+5)=100 → 1 颗、余 0（不重发）")
        void backToOneDoesNotDoublePay() {
            int residue = 5;   // 上一阶段剩下的
            CrystalReturn.Payout p = CrystalReturn.settle(95L, CrystalReturn.PERCENT_NORMAL, residue);
            assertEquals(1L, p.crystals(), "95×1 + 5 = 100 → 恰好 1 颗");
            assertEquals(0, p.residueHundredths());
        }

        @Test
        @DisplayName("同一次切换前后总账不变：切率既不凭空生料，也不吞料")
        void switchingNeverCreatesOrLoses() {
            int residue = 0;
            long paid = 0L;
            long consumed = 0L;
            // 前 3 批走 1%，后 3 批走 10%，零头一直传下去。
            for (long units : new long[] {33L, 33L, 34L}) {
                consumed += units;
                CrystalReturn.Payout p = CrystalReturn.settle(units, CrystalReturn.PERCENT_NORMAL, residue);
                paid += p.crystals();
                residue = p.residueHundredths();
            }
            double afterNormal = consumed * 0.01D;
            assertEquals(afterNormal, totalOf(paid, residue), 1.0E-12D,
                    "1% 阶段的账必须先自洽");

            long consumedWeaving = 0L;
            for (long units : new long[] {7L, 7L, 6L}) {
                consumedWeaving += units;
                CrystalReturn.Payout p = CrystalReturn.settle(units, CrystalReturn.PERCENT_MATTER_RING, residue);
                paid += p.crystals();
                residue = p.residueHundredths();
            }
            assertEquals(afterNormal + consumedWeaving * 0.10D, totalOf(paid, residue), 1.0E-12D,
                    "切换点两侧各自的贡献相加，必须等于总数");
        }
    }

    @Nested
    @DisplayName("4. 解锁门槛与返还率")
    class Unlock {

        @Test
        @DisplayName("★ 实际值 0.249 / 0.25 / 1.0：恰好 25% 才解锁")
        void unlockThreshold() {
            assertEquals(0.25D, CrystalReturn.UNLOCK_CONTACT, 0.0D, "生产门槛必须为 25%");
            assertFalse(CrystalReturn.unlockedAt(0.249D), "24.9% 未达到 25%");
            assertTrue(CrystalReturn.unlockedAt(CrystalReturn.UNLOCK_CONTACT), "恰好 25% 即解锁");
            assertTrue(CrystalReturn.unlockedAt(1.0D), "100% 当然解锁");
        }

        @Test
        @DisplayName("★ 门槛使用实际值：nextDown(0.25) 未解锁，nextUp(0.25) 解锁")
        void justBelowThresholdDoesNotUnlock() {
            assertFalse(CrystalReturn.unlockedAt(Math.nextDown(CrystalReturn.UNLOCK_CONTACT)),
                    "比 25% 小一个可表示步长必须保持未解锁");
            assertTrue(CrystalReturn.unlockedAt(Math.nextUp(CrystalReturn.UNLOCK_CONTACT)),
                    "比 25% 大一个可表示步长必须解锁");
        }

        @Test
        @DisplayName("★ 未解锁 → 0%（环成型也不发）；已解锁 → 1%；已解锁 + 物质转换环 → 10%")
        void onlyThreeValues() {
            assertEquals(0, CrystalReturn.returnPercent(false, false));
            assertEquals(0, CrystalReturn.returnPercent(false, true), "没解锁时环成型也不发");
            assertEquals(1, CrystalReturn.returnPercent(true, false));
            assertEquals(10, CrystalReturn.returnPercent(true, true));
        }

        @Test
        @DisplayName("★ 解锁后联系度回落：返还率只掉回 1%，不会锁回去")
        void fallingBackDowngradesNotLocks() {
            // 「解锁」是持久化在 BE 里的一个布尔；回落之后它仍然是 true，
            // 所以这里入参仍是 unlocked=true —— 掉的是物质转换环那 9 个百分点。
            assertEquals(1, CrystalReturn.returnPercent(true, false),
                    "回落后返还率必须是 1%（不是 0）：解锁永久，掉的是物质转换环加成");
            assertTrue(CrystalReturn.returnPercent(true, false)
                    > CrystalReturn.returnPercent(false, false),
                    "已解锁的核心即使回落到很低联系度，也必须比从没解锁过的核心多");
        }

        @Test
        @DisplayName("负数 / NaN 都不解锁")
        void negativeOrNaNNeverUnlocks() {
            assertFalse(CrystalReturn.unlockedAt(-1.0D));
            assertFalse(CrystalReturn.unlockedAt(-0.0001D));
            assertFalse(CrystalReturn.unlockedAt(Double.NEGATIVE_INFINITY));
            assertFalse(CrystalReturn.unlockedAt(Double.NaN),
                    "NaN 与任何数比较都为假 → 不解锁（不能落进「已达门槛」那一侧）");
        }
    }

    @Nested
    @DisplayName("5. 投入进度与满进度门槛")
    class WeavingProgress {

        @Test
        @DisplayName("★ 线性加成：(0/1000)=0、(500/1000)=½、(1000/1000)=满额、(2000/1000) 仍封顶")
        void bonusIsLinearAndCapped() {
            assertEquals(0.0D, CrystalReturn.weavingBonusRatio(0, 1000, 0.25D), 0.0D);
            assertEquals(0.125D, CrystalReturn.weavingBonusRatio(500, 1000, 0.25D), 1.0E-12D,
                    "半进度给一半加成");
            assertEquals(0.25D, CrystalReturn.weavingBonusRatio(1000, 1000, 0.25D), 1.0E-12D);
            assertEquals(0.25D, CrystalReturn.weavingBonusRatio(2000, 1000, 0.25D), 1.0E-12D,
                    "投过头不再涨（不是 0.5）");
        }

        @Test
        @DisplayName("★ 无效目标 / 非正全额 / 非有限值 → 0（不进 NaN）")
        void invalidInputsGiveZero() {
            assertEquals(0.0D, CrystalReturn.weavingBonusRatio(500, 0, 0.25D), 0.0D);
            assertEquals(0.0D, CrystalReturn.weavingBonusRatio(500, -1, 0.25D), 0.0D);
            assertEquals(0.0D, CrystalReturn.weavingBonusRatio(500, 1000, 0.0D), 0.0D);
            assertEquals(0.0D, CrystalReturn.weavingBonusRatio(500, 1000, -0.25D), 0.0D);
            assertEquals(0.0D, CrystalReturn.weavingBonusRatio(500, 1000, Double.NaN), 0.0D,
                    "NaN 一旦流进因子会污染整条合并");
            assertEquals(0.0D, CrystalReturn.weavingBonusRatio(500, 1000,
                    Double.POSITIVE_INFINITY), 0.0D);
            assertEquals(0.0D, CrystalReturn.weavingBonusRatio(-100, 1000, 0.25D), 0.0D,
                    "负投入按 0 进度（不是负加成）");
        }

        @Test
        @DisplayName("★ isWeavingComplete：999 未满 / 1000 满 / target 0 永远不满")
        void completeRequiresReachingTarget() {
            assertFalse(CrystalReturn.isWeavingComplete(999, 1000));
            assertTrue(CrystalReturn.isWeavingComplete(1000, 1000));
            assertTrue(CrystalReturn.isWeavingComplete(1500, 1000), "超额当然算满");
            assertFalse(CrystalReturn.isWeavingComplete(0, 0),
                    "没有目标时不能算「已满」：界面会显示一个从未投入过的 100%");
            assertFalse(CrystalReturn.isWeavingComplete(100, 0));
        }

        @Test
        @DisplayName("remainingToInvest：0 / 部分 / 超额 三个边界都归到非负")
        void remainingIsNeverNegative() {
            assertEquals(1000, CrystalReturn.remainingToInvest(0, 1000));
            assertEquals(400, CrystalReturn.remainingToInvest(600, 1000), "还差 400");
            assertEquals(0, CrystalReturn.remainingToInvest(1000, 1000), "刚好满 → 还差 0");
            assertEquals(0, CrystalReturn.remainingToInvest(5000, 1000), "超额 → 还差 0，不是负数");
            assertEquals(0, CrystalReturn.remainingToInvest(0, 0), "无目标 → 0");
            assertEquals(1000, CrystalReturn.remainingToInvest(-50, 1000),
                    "负投入按 0 算 → 还差满额，而不是「超出目标」");
        }
    }

    @Nested
    @DisplayName("6. 持久字段的数值边界")
    class PersistedFields {

        @Test
        @DisplayName("sanitizeResidue：负数 / 100 / MAX_VALUE 都夹到 [0,99]")
        void residueIsClamped() {
            assertEquals(0, CrystalReturn.sanitizeResidue(-1));
            assertEquals(99, CrystalReturn.sanitizeResidue(100), "100 必须夹到 99（分母是 100）");
            assertEquals(99, CrystalReturn.sanitizeResidue(Integer.MAX_VALUE));
            assertEquals(99, CrystalReturn.sanitizeResidue(99), "上界本身不该被动");
            assertEquals(0, CrystalReturn.sanitizeResidue(0));
            for (int bad : new int[] {-1, 100, 500, Integer.MAX_VALUE, Integer.MIN_VALUE}) {
                int clean = CrystalReturn.sanitizeResidue(bad);
                assertTrue(clean >= 0 && clean < CrystalReturn.HUNDREDTHS,
                        "清洗后必须落在 [0,99]，输入 " + bad + " 得到 " + clean);
            }
        }

        @Test
        @DisplayName("★ 脏余数参与结算也被夹稳（不能靠调用方自觉）")
        void dirtyResidueIsSanitizedInsideSettle() {
            CrystalReturn.Payout idle = CrystalReturn.settle(0L, CrystalReturn.PERCENT_NORMAL, 500);
            assertEquals(99, idle.residueHundredths(),
                    "空结算也要夹：返回值恒在 [0,99] 这条不变式没有例外");
            assertEquals(0L, idle.crystals(), "空结算不发明结晶");

            CrystalReturn.Payout loaded = CrystalReturn.settle(1L, CrystalReturn.PERCENT_NORMAL, 500);
            assertTrue(loaded.residueHundredths() >= 0
                            && loaded.residueHundredths() < CrystalReturn.HUNDREDTHS,
                    "从坏存档读来的余数必须先夹，否则 1% 会一次发出 5 颗");
            assertEquals(1L, loaded.crystals(),
                    "夹到 99 之后：1×1 + 99 = 100 → 恰好 1 颗（未夹则是 5 颗，多发的都是空气）");
            assertEquals(0, loaded.residueHundredths());
        }

        @Test
        @DisplayName("sanitizePending：Long.MIN_VALUE 归 0，Long.MAX_VALUE 原样保留")
        void pendingIsNonNegative() {
            assertEquals(0L, CrystalReturn.sanitizePending(Long.MIN_VALUE));
            assertEquals(0L, CrystalReturn.sanitizePending(-1L));
            assertEquals(0L, CrystalReturn.sanitizePending(0L));
            assertEquals(Long.MAX_VALUE, CrystalReturn.sanitizePending(Long.MAX_VALUE),
                    "大数不该被压成 int 范围");
        }

        @Test
        @DisplayName("★ settleInsert：accepted 为负 / 超过 / 等于 pending 三种情况")
        void insertDrainsByAcceptedAmount() {
            assertEquals(100L, CrystalReturn.settleInsert(100L, -5L),
                    "负接受量 = 没接受，待入库不能反弹成 105");
            assertEquals(0L, CrystalReturn.settleInsert(100L, 5000L),
                    "接受量超过待入库 → 清零，不能变负数");
            assertEquals(40L, CrystalReturn.settleInsert(100L, 60L), "按实际接受量扣减");
            assertEquals(0L, CrystalReturn.settleInsert(100L, 100L), "刚好全接受");
            assertEquals(0L, CrystalReturn.settleInsert(0L, 10L), "本来就没有待入库");
            assertEquals(0L, CrystalReturn.settleInsert(-20L, 10L), "坏入参不产生负数");
        }

        @Test
        @DisplayName("★ claimAmount：pending 小于 / 等于 / 大于一个栈，且 > INT_MAX 不溢出")
        void claimIsOneStackAtMost() {
            int stack = 64;
            assertEquals(10, CrystalReturn.claimAmount(10L, stack), "不足一栈就全领");
            assertEquals(64, CrystalReturn.claimAmount(64L, stack), "刚好一栈");
            assertEquals(64, CrystalReturn.claimAmount(1000L, stack), "多于一栈只领一栈");
            assertEquals(0, CrystalReturn.claimAmount(0L, stack));
            assertEquals(0, CrystalReturn.claimAmount(-3L, stack), "负数待入库领 0");
            assertEquals(0, CrystalReturn.claimAmount(10L, 0), "栈大小 0 → 领 0");

            int huge = CrystalReturn.claimAmount(5_000_000_000L, stack);
            assertEquals(64, huge, "超过 Integer.MAX_VALUE 的数量不能被截成负数");
            assertTrue(huge > 0, "溢出会让「点领取拿到 0 个」，这里必须仍是一栈");
        }
    }

    @Nested
    @DisplayName("7. 两个 int 槽的 64 位往返")
    class SlotPacking {

        /** 覆盖 0/1、符号位、两个半部的极值、以及低 32 位为负的组合。 */
        private static final long[] SAMPLES = {
                0L,
                1L,
                99L,
                Long.MAX_VALUE,
                Long.MIN_VALUE,
                -1L,
                0x0000_0001_0000_0000L,
                // 低 32 位最高位为 1（低半部是负数）：漏掉 & 0xFFFFFFFFL 时这条会红。
                0x0000_0000_FFFF_FFFFL,
                -0x8000_0000L,
        };

        @Test
        @DisplayName("★ join(highOf(v), lowOf(v)) == v 对全部 64 位成立")
        void roundTripsEveryValue() {
            for (long v : SAMPLES) {
                assertEquals(v, CrystalReturn.join(CrystalReturn.highOf(v), CrystalReturn.lowOf(v)),
                        "往返失败（值 = " + v + "）：低半部的符号位扩散到了高半部");
            }
        }

        @Test
        @DisplayName("半部的取值就是原值的两半（不是别的编码）")
        void halvesAreTheRealHalves() {
            long v = 0x0123_4567_89AB_CDEFL;
            assertEquals(0x0123_4567, CrystalReturn.highOf(v));
            assertEquals(0x89AB_CDEF, CrystalReturn.lowOf(v));
            assertEquals(1, CrystalReturn.highOf(0x0000_0001_0000_0000L));
            assertEquals(0, CrystalReturn.lowOf(0x0000_0001_0000_0000L));
        }

        @Test
        @DisplayName("★ > 2^31 的精确值（待入库那种量）不会被压成 32 位")
        void aboveIntRangeSurvives() {
            long pending = 3_000_000_007L;   // > Integer.MAX_VALUE
            int high = CrystalReturn.highOf(pending);
            int low = CrystalReturn.lowOf(pending);

            long back = CrystalReturn.join(high, low);
            assertEquals(pending, back, "待入库量必须完整 64 位往返");
            assertTrue(back > Integer.MAX_VALUE,
                    "只存低 32 位会读成一个负数（" + (int) pending + "），玩家点领取会拿到 0 个");
            assertEquals(64, CrystalReturn.claimAmount(back, 64),
                    "往返之后的量仍能正常领取一栈");
        }

        @Test
        @DisplayName("负值也往返（符号位在高半部，靠 lowOf 的截断 + join 的掩码还原）")
        void negativesRoundTrip() {
            for (long v : new long[] {-1L, Long.MIN_VALUE, -123_456_789_012L}) {
                assertEquals(v, CrystalReturn.join(CrystalReturn.highOf(v), CrystalReturn.lowOf(v)));
            }
        }
    }
}
