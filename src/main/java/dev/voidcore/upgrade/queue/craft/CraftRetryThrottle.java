package dev.voidcore.upgrade.queue.craft;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.jetbrains.annotations.Nullable;

/**
 * 合成重试节流：让「算不出来 / CPU 没空 / 缺料」这类<b>暂时性</b>失败不要每轮重来。
 *
 * <h2>为什么必须有它（不加会怎样）</h2>
 * <p>调度器每 20 tick 求值一次。若一次真实提交失败（AE2 返回 {@code NO_CPU_FOUND}、
 * {@code MISSING_INGREDIENT}，或计算结果是模拟/缺料），而失败<b>不留下任何痕迹</b>，
 * 下一轮它就会再算一遍、再失败一遍：</p>
 * <ul>
 *   <li>每次失败都真的调一次 {@code beginCraftingCalculation} —— 那是后台线程池里的
 *       一棵<b>完整配方树模拟</b>，大整合包里单次可达几十毫秒；每 20 tick 一次就是
 *       常态化的卡顿来源，而玩家完全看不到原因；</li>
 *   <li>日志被同一行刷屏，真正的异常被淹掉；</li>
 *   <li>{@code MISSING_INGREDIENT} 尤其典型：它常常是「样板在、原料还没运进来」，
 *       几秒后就自愈了 —— 这种失败<b>注定会自己好</b>，密集重试纯属浪费。</li>
 * </ul>
 *
 * <h2>指数退避，按「队列项 + 物品」记账</h2>
 * <p>键是 {@code nodeId + '|' + itemId}，不是整个核心：节点 A 缺铁锭失败，不该
 * 连带让节点 B 的另一件材料也等着。退避序列 40 → 80 → 160 → 320 → 600 tick
 * （2s 起，封顶 30s）。封顶很关键：材料的「自愈」可能很久（等一趟矿车），
 * 但玩家手动补料之后我们希望它<b>最迟 30 秒</b>内动起来，而不是越等越久。</p>
 *
 * <h2>成功即清零</h2>
 * <p>{@link #recordSuccess} 会把该键的失败计数删掉。留着它会让「昨天失败过 5 次」
 * 影响今天的第一次重试 —— 那是把历史当现状。</p>
 *
 * <h2>零 Minecraft 依赖</h2>
 * <p>只吃 {@code long} tick 与字符串，所以退避曲线、键隔离、清零都能在
 * 零 MC 的 test 源集里被穷举测试。时间源由调用方传入（不读时钟）——
 * 这让测试可以直接「把时间拨到未来」，而不需要 sleep。</p>
 */
public final class CraftRetryThrottle {

    /** 第一次失败后的冷却（tick）。2 秒：够一次材料投递/一次 CPU 交班完成。 */
    public static final int BASE_COOLDOWN_TICKS = 40;

    /** 冷却上限（tick）。30 秒：封顶保证玩家手动补料后不会等太久。 */
    public static final int MAX_COOLDOWN_TICKS = 600;

    /**
     * 单个键的失败记录。
     *
     * @param failures      连续失败次数
     * @param cooldownTicks 本次冷却长度
     * @param retryAfterTick 冷却结束的 tick（{@code now < retryAfterTick} 期间不再重试）
     */
    private record Entry(int failures, int cooldownTicks, long retryAfterTick) {
    }

    /** 键 → 记录。插入顺序稳定，供诊断输出可复现。 */
    private final Map<String, Entry> entries = new LinkedHashMap<>();

    /** 组装键。用 {@code |} 分隔：物品 id 里不会出现它（{@code namespace:path}）。 */
    private static String keyOf(String nodeId, String itemId) {
        return nodeId + "|" + itemId;
    }

    /**
     * 现在是否处于冷却中。
     *
     * @param nowTick 当前游戏 tick
     * @return {@code true} = 这一轮不要为它发起计算/提交
     */
    public boolean isCoolingDown(String nodeId, String itemId, long nowTick) {
        if (nodeId == null || itemId == null) {
            return false;
        }
        Entry entry = entries.get(keyOf(nodeId, itemId));
        return entry != null && nowTick < entry.retryAfterTick();
    }

    /**
     * 记一次失败，返回本次冷却长度（tick）。
     *
     * <p><b>调用方必须按 {@code retryable()} 过滤</b>：不可自愈的失败
     * （换主人、队列项被删）重试也没用，把它们也塞进退避只会让日志更难读 ——
     * 那些情况下一轮的求值结论本来就会变成别的状态。</p>
     *
     * @return 本次的冷却长度（tick），恒 {@code > 0}
     */
    public int recordFailure(String nodeId, String itemId, long nowTick) {
        Objects.requireNonNull(nodeId, "nodeId 不能为空");
        Objects.requireNonNull(itemId, "itemId 不能为空");
        String key = keyOf(nodeId, itemId);
        Entry previous = entries.get(key);
        int failures = (previous == null ? 0 : previous.failures()) + 1;
        int cooldown = cooldownFor(failures);
        entries.put(key, new Entry(failures, cooldown, nowTick + cooldown));
        return cooldown;
    }

    /**
     * 记一次成功：清掉该键的失败历史。
     *
     * <p>只清<b>这一个键</b>：别的节点的失败与它无关，顺手清掉会让它们
     * 立刻各多算一次。</p>
     */
    public void recordSuccess(String nodeId, String itemId) {
        if (nodeId == null || itemId == null) {
            return;
        }
        entries.remove(keyOf(nodeId, itemId));
    }

    /** 清掉某个节点的全部记录（该节点被删 / 已出队时调用）。 */
    public void clearNode(String nodeId) {
        if (nodeId == null) {
            return;
        }
        entries.keySet().removeIf(key -> key.startsWith(nodeId + "|"));
    }

    /** 清空全部（世界卸载 / 网格重建）。 */
    public void clear() {
        entries.clear();
    }

    /**
     * 第 {@code failures} 次失败对应的冷却长度。
     *
     * <p>指数退避：{@code BASE << (failures-1)}，再夹到 {@link #MAX_COOLDOWN_TICKS}。
     * 用移位而不是 {@code Math.pow}：次数多了不会溢出到 {@code double} 的奇怪取值，
     * 而且 {@code failures} 很大时自然被夹住。</p>
     */
    public static int cooldownFor(int failures) {
        if (failures <= 1) {
            return BASE_COOLDOWN_TICKS;
        }
        int shift = Math.min(failures - 1, 16);   // 上限以上反正会被夹住，别让移位爆掉
        long value = (long) BASE_COOLDOWN_TICKS << shift;
        return (int) Math.min(value, (long) MAX_COOLDOWN_TICKS);
    }

    /** 某键的连续失败次数（诊断 / 测试用）。 */
    public int failuresOf(String nodeId, String itemId) {
        if (nodeId == null || itemId == null) {
            return 0;
        }
        Entry entry = entries.get(keyOf(nodeId, itemId));
        return entry == null ? 0 : entry.failures();
    }

    /** 该键还剩多少 tick 冷却（{@code 0} = 已过 / 无记录）。 */
    public long remainingCooldown(String nodeId, String itemId, long nowTick) {
        if (nodeId == null || itemId == null) {
            return 0L;
        }
        Entry entry = entries.get(keyOf(nodeId, itemId));
        if (entry == null) {
            return 0L;
        }
        return Math.max(0L, entry.retryAfterTick() - nowTick);
    }

    /** 当前正在退避的键数（诊断用）。 */
    public int size() {
        return entries.size();
    }

    /** 供日志：一行摘要；没有退避时为「无」。 */
    public String describe(@Nullable Long nowTick) {
        if (entries.isEmpty()) {
            return "无重试退避";
        }
        StringBuilder sb = new StringBuilder();
        entries.forEach((key, entry) -> {
            if (sb.length() > 0) {
                sb.append("；");
            }
            sb.append(key).append(" 失败 ").append(entry.failures()).append(" 次");
            if (nowTick != null) {
                sb.append("，剩 ").append(Math.max(0L, entry.retryAfterTick() - nowTick))
                        .append(" tick");
            }
        });
        return sb.toString();
    }
}
