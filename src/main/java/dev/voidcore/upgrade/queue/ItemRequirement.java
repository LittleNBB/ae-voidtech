package dev.voidcore.upgrade.queue;

import java.util.Objects;

/**
 * 一条<b>具体的</b>物品需求：某个物品 id 差多少个。
 *
 * <h2>为什么只有两个字段（这是刻意的）</h2>
 * <p>上游 {@code dev.voidcore.logic.UpgradeCost} 的成本项可能是<b>物品标签</b>（如
 * {@code c:ingots/copper}），由 {@code CostEntry} 记录「这是个 tag 还是具体物品」。但
 * {@code UpgradeCost#items()} 已经把标签<b>展开成具体物品</b>了 —— 每个 tag 成员各占一项，
 * 且每项数量都等于 tag 声明的需求量（语义是「任一成员都算数」）。</p>
 *
 * <p>所以队列这一层看到的永远是「已展开」的形状。若这里再加一个 {@code fromTag} 之类的来源标记，
 * 就会产生两个后果：</p>
 * <ul>
 *   <li><b>没人能正确用它</b>。调度器要下合成单（{@link QueueAction.Craft}），而 AE2 的合成请求
 *       必须落到具体物品上；「这是个 tag」这个信息在展开之后已经<b>不可执行</b>了。</li>
 *   <li><b>它会引诱后来者重新解释 tag</b>。一旦有字段暗示「本项来自 tag」，
 *       下一个人就会想「那我是不是该在这里再做一次 tag 匹配」。而 tag 的绑定时机是本项目踩过的坑
 *       （见 {@code UpgradeCost} 类注释：{@code AddReloadListenerEvent} 阶段 tag size=0，
 *       服务端启动后才 1）。队列<b>严格复用既有成本语义</b>，不自己重新解释 tag —— 展开一次、
 *       在 {@code UpgradeCost} 那一层完成，是本项目唯一的正确位置。</li>
 * </ul>
 *
 * <p>换句话说：这两个字段不是「够用的近似」，而是<b>展开之后的全部信息</b>。
 * 少一个字段会丢信息，多一个字段则会造出一个假的决策点。</p>
 *
 * <h2>为什么 {@code amount} 是 {@code long}</h2>
 * <p>与 AE2 的库存口径对齐：{@code MEStorage#extract} 的数量参数与返回值都是 {@code long}
 * （一个网络里某种物品的存量可以是几十万），而 {@code ItemStack#getCount()} 只有 {@code int}。
 * 缺口在跨过「模拟抽取」这一步之后就是 ME 口径的量，用 {@code long} 承载可以避免在
 * 「库存 40 万个、缺 3 个」这种场景下把一个大数挤进 {@code int} 而溢出成负数 ——
 * 溢出的负数会被判定成「已经够了」（{@code amount <= 0}），是最坏的一类静默错误。</p>
 *
 * <h2>不变式</h2>
 * <ul>
 *   <li>{@code itemId} 非 {@code null}、非空白串 —— 空 id 在 UI 上是一行无名条目，
 *       在日志里是一段没法 grep 的空白；</li>
 *   <li>{@code amount > 0} —— 一条「还要 0 个」的需求不是需求，它只可能是上游算错了。
 *       让它构造失败（而不是静默允许）可以把错误挡在数据入口，而不是在调度器里变成一次莫名的空合成单。</li>
 * </ul>
 *
 * @param itemId 物品注册 id，形如 {@code minecraft:iron_ingot} / {@code ae2:fluix_crystal}
 *               （命名空间必须带上：队列要跨模组边界去问库存，省略命名空间会让
 *               {@code minecraft:iron_ingot} 与某个模组的同名物品混为一谈）
 * @param amount 还差多少个，恒 {@code > 0}
 */
public record ItemRequirement(String itemId, long amount) {

    /**
     * 紧凑构造器：把两条不变式在校验点上钉死。
     *
     * <p>用 {@code IllegalArgumentException} 而不是 {@code NullPointerException}（对空白串）：
     * 调用方（{@link QueueContext#missingFor} 的实现）拿到的是<b>业务数据非法</b>，
     * 而不是「传了个 null 引用」。至于 {@code itemId == null}，那是编程错误，
     * 走 {@link Objects#requireNonNull} 的 NPE 更贴近惯例。</p>
     */
    public ItemRequirement {
        Objects.requireNonNull(itemId, "itemId 不能为空");
        if (itemId.isBlank()) {
            throw new IllegalArgumentException("itemId 不能是空白串");
        }
        if (amount <= 0L) {
            throw new IllegalArgumentException("amount 必须 > 0，实际为 " + amount);
        }
    }

    /**
     * 人类可读描述，形如 {@code "16x minecraft:iron_ingot"}。
     *
     * <p><b>为什么这里要提供它，而不是让每个 UI 各拼一遍</b>：这句文案会出现在三处 ——
     * 面板的阻塞提示、聊天栏通知、以及日志。三处各拼一次的结果是三份格式略有差异的字符串
     * （{@code "16个铁锭"} / {@code "iron_ingot x16"} / {@code "16 x iron"}），
     * 于是「按日志搜玩家看到的提示」就搜不到了。</p>
     *
     * <p>格式选 {@code 数量x 空格 物品id}（而不是反过来）是为了与
     * {@code UpgradeCost#describe()} / {@code Payments#describe(...)} 的既有习惯一致 ——
     * 玩家在购买面板上看到的成本就是「16x minecraft:iron_ingot」这种形状，
     * 队列的缺口清单与成本清单长得一样，才不会被误读成两种不同的东西。</p>
     *
     * <p><b>不翻译成中文物品名是刻意的</b>：物品名要查 {@code Component} / {@code lang}，
     * 那是 Minecraft 侧的事；本包零 MC 依赖（见 {@link QueueStatus} 类注释末段），
     * 本地化留给 UI 层拿 {@code itemId} 自己去查。</p>
     *
     * @return 形如 {@code "16x minecraft:iron_ingot"} 的字符串
     */
    public String describe() {
        return amount + "x " + itemId;
    }
}
