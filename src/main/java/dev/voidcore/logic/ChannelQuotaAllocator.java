package dev.voidcore.logic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 使用纯 JDK 类型，为一个吞料周期分配物品、流体和化学品额度。
 *
 * <p>每个需求量是已经通过输入门槛和白名单、并折算为整数当量的库存。
 * 手动额度 {@code -1} 表示自动，非负整数表示周期硬上限。候选池比例为
 * 80% 公共池、每通道 10% 专属池，闲置专属额度只借用一次且借用 50%。</p>
 */
public final class ChannelQuotaAllocator {

    public static final long AUTOMATIC_LIMIT = -1L;

    private static final int CHANNEL_COUNT = Channel.values().length;
    private static final double PUBLIC_POOL_RATIO = 0.8D;
    private static final double EXCLUSIVE_POOL_RATIO = 0.1D;
    private static final double IDLE_BORROW_RATIO = 0.5D;

    private ChannelQuotaAllocator() {
    }

    public enum Channel {
        ITEM,
        FLUID,
        CHEMICAL
    }

    /** 已通过门槛与白名单的整数当量库存，以及可选的整数当量硬上限。 */
    public record Demand(boolean eligible, long availableUnits, long manualLimitUnits) {
        public static Demand automatic(boolean eligible, long availableUnits) {
            return new Demand(eligible, availableUnits, AUTOMATIC_LIMIT);
        }
    }

    public record Quotas(int item, int fluid, int chemical) {
        public int forChannel(Channel channel) {
            return switch (channel) {
                case ITEM -> this.item;
                case FLUID -> this.fluid;
                case CHEMICAL -> this.chemical;
            };
        }

        public long total() {
            return (long) this.item + this.fluid + this.chemical;
        }
    }

    /** 轮转起点由核心持久化的游标提供；同余数时从该通道开始分配整数余数。 */
    public static Quotas allocate(double batch, int rotationOffset,
                                  Demand item, Demand fluid, Demand chemical) {
        if (!Double.isFinite(batch) || batch <= 0.0D) {
            return new Quotas(0, 0, 0);
        }

        Demand[] requests = { item, fluid, chemical };
        double[] demand = new double[CHANNEL_COUNT];
        double[] allocation = new double[CHANNEL_COUNT];
        double exclusive = batch * EXCLUSIVE_POOL_RATIO;
        double idleExclusive = 0.0D;
        double remainingDemand = 0.0D;

        for (int index = 0; index < CHANNEL_COUNT; index++) {
            demand[index] = eligibleDemand(requests[index]);
            allocation[index] = Math.min(exclusive, demand[index]);
            idleExclusive += exclusive - allocation[index];
            remainingDemand += demand[index] - allocation[index];
        }

        double sharedPool = batch * PUBLIC_POOL_RATIO + idleExclusive * IDLE_BORROW_RATIO;
        sharedPool = Math.min(sharedPool, remainingDemand);
        fillByMaxMin(allocation, demand, sharedPool);

        return roundOnce(allocation, demand, rotationOffset);
    }

    private static double eligibleDemand(Demand request) {
        if (request == null || !request.eligible() || request.availableUnits() <= 0L) {
            return 0.0D;
        }

        long available = Math.min(request.availableUnits(), Integer.MAX_VALUE);
        long limit = request.manualLimitUnits();
        if (limit == AUTOMATIC_LIMIT) {
            return available;
        }
        if (limit < 0L) {
            return 0.0D;
        }
        return Math.min(available, limit);
    }

    private static void fillByMaxMin(double[] allocation, double[] demand, double pool) {
        double remainingPool = pool;
        for (int pass = 0; pass < CHANNEL_COUNT && remainingPool > 0.0D; pass++) {
            int activeCount = 0;
            double smallestHeadroom = Double.POSITIVE_INFINITY;
            for (int index = 0; index < CHANNEL_COUNT; index++) {
                double headroom = demand[index] - allocation[index];
                if (headroom > 0.0D) {
                    activeCount++;
                    smallestHeadroom = Math.min(smallestHeadroom, headroom);
                }
            }
            if (activeCount == 0) {
                return;
            }

            double step = Math.min(remainingPool / activeCount, smallestHeadroom);
            if (!(step > 0.0D)) {
                return;
            }

            for (int index = 0; index < CHANNEL_COUNT; index++) {
                double headroom = demand[index] - allocation[index];
                if (headroom > 0.0D) {
                    allocation[index] = step == smallestHeadroom && headroom == smallestHeadroom
                            ? demand[index]
                            : Math.min(demand[index], allocation[index] + step);
                }
            }
            remainingPool = Math.max(0.0D, remainingPool - step * activeCount);

            if (step < smallestHeadroom) {
                return;
            }
        }
    }

    private static Quotas roundOnce(double[] allocation, double[] demand, int rotationOffset) {
        int[] whole = new int[CHANNEL_COUNT];
        double allocatedTotal = 0.0D;
        long wholeTotal = 0L;
        for (int index = 0; index < CHANNEL_COUNT; index++) {
            allocatedTotal += allocation[index];
            whole[index] = (int) Math.floor(allocation[index]);
            wholeTotal += whole[index];
        }

        long targetTotal = (long) Math.floor(allocatedTotal);
        long remainingUnits = Math.max(0L, targetTotal - wholeTotal);
        int rotation = Math.floorMod(rotationOffset, CHANNEL_COUNT);
        List<Integer> order = new ArrayList<>(CHANNEL_COUNT);
        for (int index = 0; index < CHANNEL_COUNT; index++) {
            order.add(index);
        }
        order.sort(Comparator
                .<Integer>comparingDouble(index -> allocation[index] - Math.floor(allocation[index]))
                .reversed()
                .thenComparingInt(index -> Math.floorMod(index - rotation, CHANNEL_COUNT)));

        for (int index : order) {
            if (remainingUnits == 0L) {
                break;
            }
            if (whole[index] < demand[index]) {
                whole[index]++;
                remainingUnits--;
            }
        }

        return new Quotas(whole[0], whole[1], whole[2]);
    }
}
