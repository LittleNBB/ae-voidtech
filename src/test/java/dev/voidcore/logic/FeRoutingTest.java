package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * FE 直存的记账回归（{@link FeRouting}）—— 纯 JDK，不需要 MC / AE2。
 *
 * <p>覆盖的是「最容易算错、错了就是丢电或造电」的那些组合：零发电仍要推送存量、
 * 本地容量为 0 仍能直存、网络只收一部分、小数残渣、配置改小后的遗留超额、
 * 以及「缓冲满 + 网络不收」这个唯一诚实溢出的场景。</p>
 */
class FeRoutingTest {

    /** 常用容量（与 {@code economy.feBufferCapacity} 默认值同量级，取小便于读断言）。 */
    private static final int CAP = 100;

    /** 小数比较容差（{@code double} 相减会产生尾巴）。 */
    private static final double EPS = 1.0E-9D;

    @Nested
    @DisplayName("要约量")
    class Offered {

        @Test
        @DisplayName("零发电时要约量等于缓冲存量（旧缓冲必须仍能推出去）")
        void zeroGenerationStillOffersBuffer() {
            assertEquals(40L, FeRouting.offered(40.0D, 0.0D));
        }

        @Test
        @DisplayName("要约量 = floor(既有精确缓冲 + 本 tick 新发)")
        void bufferPlusGainFlooredOnce() {
            assertEquals(50L, FeRouting.offered(20.0D, 30.0D));
        }

        @Test
        @DisplayName("两个来源的小数可以合并凑整：12.7 + 0.9 要约 13")
        void fractionalPartsCombine() {
            // 只取整一次，所以存量的小数零头能补足新发电的零头。
            assertEquals(13L, FeRouting.offered(12.7D, 0.9D));
        }

        @Test
        @DisplayName("合计不足 1 时不产生要约量")
        void belowOneProducesNothing() {
            assertEquals(0L, FeRouting.offered(0.4D, 0.5D));
        }

        @Test
        @DisplayName("NaN / 负数 / 负发电都不产生要约量")
        void garbageProducesZero() {
            assertEquals(0L, FeRouting.offered(Double.NaN, 0.0D));
            assertEquals(0L, FeRouting.offered(-5.0D, -7.0D));
            assertEquals(0L, FeRouting.offered(0.0D, Double.NaN));
        }

        @Test
        @DisplayName("无穷大被夹到 long 上限，不绕成负数")
        void infinityIsClamped() {
            assertEquals(Long.MAX_VALUE, FeRouting.offered(Double.POSITIVE_INFINITY, 0.0D));
        }
    }

    @Nested
    @DisplayName("结账")
    class Settle {

        @Test
        @DisplayName("网络全收时本地缓冲不增长，也不计浪费")
        void allAccepted() {
            FeRouting.Result r = FeRouting.settle(0.0D, 30.0D, 30L, CAP);
            assertEquals(30L, r.offered());
            assertEquals(0.0D, r.drainedFromBuffer(), EPS);
            assertEquals(0.0D, r.bufferedAfter());
            assertEquals(0.0D, r.storedLocally());
            assertEquals(0.0D, r.wasted());
        }

        @Test
        @DisplayName("零发电也能把存量全部推给网络")
        void flushesBufferWithoutGeneration() {
            FeRouting.Result r = FeRouting.settle(40.0D, 0.0D, 40L, CAP);
            assertEquals(40L, r.offered());
            assertEquals(40.0D, r.drainedFromBuffer(), EPS);
            assertEquals(0.0D, r.bufferedAfter());
            assertEquals(0.0D, r.wasted());
        }

        @Test
        @DisplayName("网络只收一部分：剩下的新发电进本地缓冲")
        void partialAcceptanceFillsLocalBuffer() {
            // 要约 30（全是新发），网络只收 12 → 18 进本地。
            FeRouting.Result r = FeRouting.settle(0.0D, 30.0D, 12L, CAP);
            assertEquals(30L, r.offered());
            assertEquals(0.0D, r.drainedFromBuffer(), EPS);
            assertEquals(18.0D, r.storedLocally());
            assertEquals(18.0D, r.bufferedAfter());
            assertEquals(0.0D, r.wasted());
        }

        @Test
        @DisplayName("网络收的量先算在既有缓冲头上，剩余才算新发")
        void drainedFirstThenGain() {
            // 存量 40、新发 30，要约 70，网络收 55 → 先耗掉 40 存量，再吃 15 新发。
            FeRouting.Result r = FeRouting.settle(40.0D, 30.0D, 55L, CAP);
            assertEquals(70L, r.offered());
            assertEquals(40.0D, r.drainedFromBuffer(), EPS);
            assertEquals(15.0D, r.storedLocally());
            assertEquals(15.0D, r.bufferedAfter());
            assertEquals(0.0D, r.wasted());
        }

        @Test
        @DisplayName("12.7 + 0.9 可入库 13，留下 0.6，溢出为 0")
        void fractionalSourcesMergeIntoFullUnits() {
            FeRouting.Result r = FeRouting.settle(12.7D, 0.9D, 13L, CAP);
            assertEquals(13L, r.offered());
            // 存量承担 12.7（精确扣除），新发承担剩下的 0.3。
            assertEquals(12.7D, r.drainedFromBuffer(), EPS);
            assertEquals(0.6D, r.bufferedAfter(), EPS);
            assertEquals(0.0D, r.wasted(), EPS);
        }

        @Test
        @DisplayName("本地容量为 0 时仍可直存，网络收多少就是多少")
        void zeroCapacityStillStoresDirectly() {
            FeRouting.Result r = FeRouting.settle(0.0D, 50.0D, 50L, 0);
            assertEquals(50L, r.offered());
            assertEquals(0.0D, r.bufferedAfter());
            assertEquals(0.0D, r.wasted());

            // 网络不收时才产生浪费（容量 0 = 没有本地去处）。
            FeRouting.Result rejected = FeRouting.settle(0.0D, 50.0D, 0L, 0);
            assertEquals(50.0D, rejected.wasted());
        }

        @Test
        @DisplayName("容量为 0 时，旧缓冲在没有新增产能的 tick 里照样能入库")
        void zeroCapacityFlushesLegacyBuffer() {
            // 要约 floor(12.7) = 12，网络全收 → 只剩 0.7 的小数残渣，零浪费。
            FeRouting.Result r = FeRouting.settle(12.7D, 0.0D, 12L, 0);
            assertEquals(12L, r.offered());
            assertEquals(12.0D, r.drainedFromBuffer(), EPS);
            assertEquals(0.7D, r.bufferedAfter(), EPS);
            assertEquals(0.0D, r.wasted(), EPS);
        }

        @Test
        @DisplayName("缓冲满 + 网络不收 = 诚实溢出（只有这一种浪费）")
        void fullBufferAndRejectingNetworkWastes() {
            FeRouting.Result r = FeRouting.settle(100.0D, 30.0D, 0L, CAP);
            assertEquals(30.0D, r.wasted());
            assertEquals(100.0D, r.bufferedAfter());
        }

        @Test
        @DisplayName("缓冲满但网络能吃下：存量出门，新发电照样进门，零浪费")
        void fullBufferWithAcceptingNetworkDoesNotWaste() {
            FeRouting.Result r = FeRouting.settle(100.0D, 30.0D, 130L, CAP);
            assertEquals(130L, r.offered());
            assertEquals(100.0D, r.drainedFromBuffer(), EPS);
            assertEquals(0.0D, r.wasted());
            // 存量 100 + 新发 30 全被网络收走 → 缓冲清空。
            assertEquals(0.0D, r.bufferedAfter());
        }

        @Test
        @DisplayName("小数残渣留在缓冲里，不被搬走也不被算作浪费")
        void fractionalRemainderStays() {
            // 缓冲 10.5、新发 0.9：要约 11，网络只收 10 → 剩 0.5 + 0.9 = 1.4 仍在账上。
            FeRouting.Result r = FeRouting.settle(10.5D, 0.9D, 10L, CAP);
            assertEquals(11L, r.offered());
            assertEquals(10.0D, r.drainedFromBuffer(), EPS);
            assertEquals(1.4D, r.bufferedAfter(), EPS);
            assertEquals(0.0D, r.wasted(), EPS);
        }

        @Test
        @DisplayName("配置改小后的遗留超额不被夹掉，且不再往里塞新的")
        void legacySurplusAboveCapacityIsPreserved() {
            // 容量被改成 50，但缓冲里还有 80。网络收 10 → 剩 70，新发 30 无处可去 → 浪费 30。
            FeRouting.Result r = FeRouting.settle(80.0D, 30.0D, 10L, 50);
            assertEquals(10.0D, r.drainedFromBuffer(), EPS);
            assertEquals(70.0D, r.bufferedAfter());
            assertEquals(0.0D, r.storedLocally());
            assertEquals(30.0D, r.wasted());
        }

        @Test
        @DisplayName("唤醒：外部实现返回超过要约量的值只认要约量")
        void overAcceptanceIsClamped() {
            FeRouting.Result r = FeRouting.settle(0.0D, 30.0D, 9_999L, CAP);
            assertEquals(30L, r.offered());
            assertEquals(0.0D, r.bufferedAfter());
            assertEquals(0.0D, r.wasted());
        }

        @Test
        @DisplayName("负数接受量按 0 处理")
        void negativeAcceptanceIsZero() {
            FeRouting.Result r = FeRouting.settle(0.0D, 30.0D, -5L, CAP);
            assertEquals(30.0D, r.storedLocally());
            assertEquals(0.0D, r.wasted());
        }

        @Test
        @DisplayName("无发电且无存量时整轮是空操作")
        void idleRoundIsNoop() {
            FeRouting.Result r = FeRouting.settle(0.0D, 0.0D, 0L, CAP);
            assertEquals(0L, r.offered());
            assertEquals(0.0D, r.bufferedAfter());
            assertEquals(0.0D, r.wasted());
        }
    }
}
