package dev.voidcore.upgrade.queue.craft;

import java.util.List;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

/**
 * 一个「标签节点」的最小读写抽象 —— 让持久化逻辑能脱离 Minecraft 被测试。
 *
 * <h2>为什么需要这层抽象（而不是直接操作 CompoundTag）</h2>
 * <p>项目硬约束：{@code test} 源集零 Minecraft 依赖（{@code build.gradle} 里
 * M2-006 那条注释写了踩过两次的坑）。而 {@code CompoundTag} 是 MC 类型，
 * 于是「存档往返」这件事长期只能靠实机验证 —— 而它恰恰是最容易出错的地方
 * （键名打错、类型不符、缺键时的默认值、JSON 层次写错），
 * 实机调一次要几分钟，且很难覆盖失败路径。</p>
 *
 * <p>本接口把「读一个字段 / 写一个字段」抽出来，于是：</p>
 * <ul>
 *   <li>{@link CraftPersistCodec} 的<b>全部</b>字段映射、默认值、校验、
 *       fail-closed 判定都能进 {@code test} 源集，用 {@link MapTagNode} 跑穷举测试；</li>
 *   <li>MC 侧只剩一层机械适配（{@code CoreCraftingRequester.CompoundTagNode}），
 *       每个方法都是一行 {@code tag.putXxx(...)} / {@code tag.getXxx(...)}，
 *       出错面积被压到最小。</li>
 * </ul>
 *
 * <p>这与项目里 {@code TreeLayout}、{@code BitPacking} 被抽出来的理由完全一致：
 * 想测 MC 类，抽纯逻辑部分出来。</p>
 *
 * <h2>为什么把 link 当成「不透明的子节点」</h2>
 * <p>AE2 的 link NBT 由 {@code ICraftingLink#writeToNBT} 全权决定（5 个键），
 * 我们<b>不解析它、也不往里加键</b> —— 解析它等于绑死 AE2 的内部格式，
 * 加键则会在 AE2 升级后被忽略或覆盖。</p>
 * <p>但「link 存不存在、是不是空的」这个判定必须属于编解码层，
 * 因为它决定一条记录是「可恢复」还是「该 fail-closed 丢弃」。
 * 所以本接口只暴露 {@link #hasNonEmptyChild(String)} 这一个问了「在不在」的能力，
 * 具体内容由 MC 侧自己交给 {@code StorageHelper.loadCraftingLink}。</p>
 *
 * <h2>类型读取的默认值语义</h2>
 * <p>所有 {@code getXxx(key, def)} 在<b>缺键或类型不符</b>时返回 {@code def}，
 * 而不是抛异常：一个被改过的存档不该让整个核心崩掉。哪些默认值是安全的
 * 由 {@link CraftPersistCodec} 决定（它会在拿到 {@code def} 之后做校验）。</p>
 *
 * <p><b>线程模型</b>：无状态契约，实现方无需线程安全（只在保存/加载时单线程使用）。</p>
 */
public interface TagNode {

    // -----------------------------------------------------------------------------------
    // 写
    // -----------------------------------------------------------------------------------

    void putString(String key, String value);

    void putLong(String key, long value);

    void putInt(String key, int value);

    void putBoolean(String key, boolean value);

    void putUuid(String key, UUID value);

    /**
     * 取（必要时创建）一个子 compound 节点用于嵌套写入。
     *
     * <p>返回的节点上继续 {@code putXxx} 会写进这个子节点。</p>
     */
    TagNode child(String key);

    /**
     * 在本节点下新建一个列表，并为第 {@code index} 项取一个 compound 节点写入。
     *
     * <p>调用方必须从 0 开始连续递增 {@code index}（与 MC 的 {@code ListTag} 语义一致）。</p>
     */
    TagNode listEntry(String key, int index);

    // -----------------------------------------------------------------------------------
    // 读
    // -----------------------------------------------------------------------------------

    /** 该键是否存在（任意类型）。 */
    boolean has(String key);

    String getString(String key, String def);

    long getLong(String key, long def);

    int getInt(String key, int def);

    boolean getBoolean(String key, boolean def);

    /** 缺键或类型不符时返回 {@code null}。 */
    @Nullable
    UUID getUuid(String key);

    /** 子 compound 是否存在<b>且非空</b>；不存在或是空 compound 都返回 {@code false}。 */
    boolean hasNonEmptyChild(String key);

    /**
     * 子 compound 节点；不存在时返回 {@code null}。
     *
     * <p>用于 MC 侧把 link 子节点交回 {@code StorageHelper.loadCraftingLink}。</p>
     */
    @Nullable
    TagNode getChild(String key);

    /**
     * 读一个 compound 列表的全部元素；缺键或类型不符返回空列表。
     *
     * <p>返回的是元素视图，不可写 —— 写请用 {@link #listEntry(String, int)}。</p>
     */
    List<TagNode> getList(String key);

    /** 列表项数（缺键或类型不符返回 0）。 */
    int listSize(String key);
}
