package dev.voidcore.logic;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * <b>纯 JDK</b> 的材料支付规划：把「需求」翻译成「具体扣哪些物品、各扣多少」。
 *
 * <h2>为什么要有这一层</h2>
 * <p>Phase 3 之后一次购买只有 <b>0 或 1 条</b> {@link CostEntry}，而这一条可能是
 * 一个具体物品，也可能是<b>一个物品标签</b>。标签的语义是
 * 「<b>这些候选物品加起来</b>凑够一个总数」，不是「每个候选各凑这么多」。</p>
 *
 * <p>旧实现把标签展开成「每个成员一条需求，数量都等于标签声明的数量」，
 * 于是 {@code #c:ingots/copper ×10}（标签里有 A、B 两个成员）会被读成
 * 「A 要 10 个 <b>并且</b> B 要 10 个」，总共 20 个 —— 这是错的。
 * 正确语义：{@code A 4 个 + B 6 个 = 10 个} 即可支付。</p>
 *
 * <h2>为什么是「读只」的</h2>
 * <p>{@link #plan(List, Availability)} 只<b>问</b>可用量，不扣任何东西；
 * 调用方拿到 {@link Result} 之后自己去扣（ME 的 {@code MODULATE} / 背包的
 * {@code shrink}）。预检与实际扣款因此可以共用<b>同一份</b>计划 ——
 * 不存在「检查时说够、扣的时候不够」的窗口。</p>
 *
 * <h2>为什么不做最大流</h2>
 * <p>候选之间彼此等价（都是同一个标签的成员），所以只要「按固定顺序尽量取，
 * 取到总数为止」就足够，而且结果可预测、可复现。引入最大流/最优分配只会让
 * 玩家看到「同样的库存，两次算出不同的扣法」，没有任何实际收益。</p>
 *
 * <h2>本类零 Minecraft 依赖</h2>
 * <p>只认物品 <b>id 字符串</b>与 {@code long} 数量，因此可以被零 MC 依赖的
 * test 源集直接覆盖（见 {@code PaymentPlanTest}）。MC 类型（{@code Item} /
 * {@code TagKey} / {@code AEItemKey}）的解析全部留在调用方。</p>
 */
public final class PaymentPlan {

    private PaymentPlan() {
    }

    /**
     * 一条需求：<b>若干等价候选物品 + 一个总数</b>。
     *
     * <p>具体物品就是「只有一个候选」的退化情形；标签是「多个候选」。</p>
     *
     * @param candidates 候选物品 id，<b>非空</b>且已去重，顺序即扣取优先顺序
     * @param count      这一条需求要凑够的总数，恒 {@code > 0}
     */
    public record Need(List<String> candidates, long count) {

        /**
         * 紧凑构造器：把两条不变式钉死在这里。
         *
         * <p><b>空候选列表必须构造失败</b>，这一点尤其重要：一个「没有任何成员」的
         * 标签在语义上是<b>不可支付</b>，如果允许构造成空候选的 {@code Need}，
         * 它会在 {@link #plan} 里被静默算成「这一条不需要任何东西」= 免费。
         * 调用方必须把「标签展不开」翻译成 {@code null} / 不可用，而不是空需求。</p>
         */
        public Need {
            Objects.requireNonNull(candidates, "候选物品列表不能为 null");
            List<String> cleaned = new ArrayList<>(candidates.size());
            for (String candidate : candidates) {
                if (candidate == null || candidate.isBlank()) {
                    throw new IllegalArgumentException("候选物品 id 不能为 null 或空白");
                }
                if (!cleaned.contains(candidate)) {
                    cleaned.add(candidate);   // 去重：同一成员出现在两条路径上不该被算两份
                }
            }
            if (cleaned.isEmpty()) {
                throw new IllegalArgumentException(
                        "候选物品列表不能为空 —— 空标签/空候选是不可支付，不是零需求");
            }
            if (count <= 0L) {
                throw new IllegalArgumentException("需求数量必须 > 0，实际 " + count);
            }
            candidates = List.copyOf(cleaned);
        }
    }

    /** 具体物品形式的需求（只有一个候选）。 */
    public static Need item(String itemId, long count) {
        return new Need(List.of(itemId), count);
    }

    /** 标签形式的需求：任一候选都算数，合计凑够 {@code count}。 */
    public static Need anyOf(List<String> itemIds, long count) {
        return new Need(itemIds, count);
    }

    /**
     * 只读的可用量查询。
     *
     * <p><b>契约</b>：返回该物品<b>当前总共</b>可用多少个（不是「还能再拿多少」）；
     * 允许在 {@code atMost} 处截断作答（实现方可以只数到 {@code atMost} 就停，
     * 这对 ME 的 {@code SIMULATE} 很关键 —— 传
     * {@code Integer.MAX_VALUE} 会让返回值失去意义）。</p>
     *
     * <p>{@code atMost} 已经包含了「前面几条需求在这一物品上预留走的量」，
     * 所以实现方不需要自己记账。</p>
     */
    @FunctionalInterface
    public interface Availability {
        long availableOf(String itemId, long atMost);
    }

    /** 一条实际要扣的账：某物品扣多少个。 */
    public record Take(String itemId, long amount) {
        public Take {
            Objects.requireNonNull(itemId, "itemId 不能为 null");
            if (amount <= 0L) {
                throw new IllegalArgumentException("扣除数量必须 > 0，实际 " + amount);
            }
        }
    }

    /**
     * 一条缺口：还差多少个。
     *
     * <p>{@code itemId} 取该需求的<b>第一个候选</b>作为代表 —— 缺口是「这一条需求」
     * 的缺口，而不是「某个候选」的缺口；挑一个确定的代表只是为了能显示出来。</p>
     */
    public record Shortfall(String itemId, long amount) {
        public Shortfall {
            Objects.requireNonNull(itemId, "itemId 不能为 null");
            if (amount <= 0L) {
                throw new IllegalArgumentException("缺口数量必须 > 0，实际 " + amount);
            }
        }
    }

    /**
     * 规划结果。
     *
     * @param takes      要扣的账（按需求声明顺序、候选顺序，已按物品合并）
     * @param shortfalls 还差的部分；为空表示整单可付
     */
    public record Result(List<Take> takes, List<Shortfall> shortfalls) {

        public Result {
            takes = List.copyOf(Objects.requireNonNull(takes, "takes 不能为 null"));
            shortfalls = List.copyOf(Objects.requireNonNull(shortfalls, "shortfalls 不能为 null"));
        }

        /** 整单可付。 */
        public boolean complete() {
            return shortfalls.isEmpty();
        }

        /** 所有缺口之和（跨通道比较用：选「总缺口最小」的那条通道）。 */
        public long deficitTotal() {
            long sum = 0L;
            for (Shortfall gap : shortfalls) {
                sum += gap.amount();
            }
            return sum;
        }

        /** 所有扣账之和（诊断用）。 */
        public long takenTotal() {
            long sum = 0L;
            for (Take take : takes) {
                sum += take.amount();
            }
            return sum;
        }
    }

    /**
     * 规划整单。
     *
     * <p>对每条需求：按 {@code candidates} 的<b>固定顺序</b>逐个询问「还能拿多少」，
     * 取到这条需求的总数为止；已经在前面的需求里预留掉的量会被扣掉（通过
     * {@code atMost} 把「已预留」带回去给 {@link Availability}），
     * 所以同一个物品不会被两条需求各算一遍。</p>
     *
     * <p>同一条用的扣账按物品<b>合并</b>（{@link Take} 每个物品最多一条），
     * 这样调用方按账扣款时不会对同一物品发起两次抽取 —— 那是静默账目错误的温床。</p>
     *
     * @param needs        需求列表；空列表 = 免费（返回完整结果）
     * @param availability 只读可用量
     * @return 规划结果（永不为 {@code null}；不可付时 {@link Result#shortfalls()} 非空）
     */
    public static Result plan(List<Need> needs, Availability availability) {
        Objects.requireNonNull(needs, "needs 不能为 null");
        Objects.requireNonNull(availability, "availability 不能为 null");

        Map<String, Long> reserved = new LinkedHashMap<>();
        List<Shortfall> shortfalls = new ArrayList<>();

        for (Need need : needs) {
            Objects.requireNonNull(need, "需求项不能为 null");
            long remaining = need.count();
            for (String candidate : need.candidates()) {
                if (remaining <= 0L) {
                    break;
                }
                long already = reserved.getOrDefault(candidate, 0L);
                // atMost 带上「已预留」：实现方只需回答总数，记账在本方法里。
                long atMost = already + remaining;
                long reported = availability.availableOf(candidate, atMost);
                long available = Math.min(Math.max(reported, 0L), atMost);
                long usable = available - already;
                if (usable <= 0L) {
                    continue;
                }
                reserved.put(candidate, already + usable);
                remaining -= usable;
            }
            if (remaining > 0L) {
                // 代表取第一个候选：缺口属于「这一条需求」，不属于某个候选。
                shortfalls.add(new Shortfall(need.candidates().get(0), remaining));
            }
        }

        List<Take> takes = new ArrayList<>(reserved.size());
        reserved.forEach((itemId, amount) -> {
            if (amount > 0L) {
                takes.add(new Take(itemId, amount));
            }
        });
        return new Result(takes, shortfalls);
    }
}
