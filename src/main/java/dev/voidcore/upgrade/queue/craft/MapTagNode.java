package dev.voidcore.upgrade.queue.craft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

/**
 * {@link TagNode} 的纯 JDK 内存实现 —— 用于让「存档往返」变成可自动化测试的事。
 *
 * <h2>为什么它放在 main 而不是 test 源集</h2>
 * <p>它本身零外部依赖，放进 {@code test} 也能编译。放在 main 的理由是
 * <b>它是契约的一部分</b>：它示范了「一个正确的 TagNode 实现该有什么语义」
 * （缺键返回默认值、类型不符当缺键、列表 index 连续、空 compound 判 false），
 * 而 MC 侧的适配器必须与它逐条对齐。若把它藏进 test，那两个实现的差异
 * 就没有任何东西能对照了。</p>
 *
 * <p>代价是它多占一点主代码体积。这个代价可接受：它不会进任何运行时路径
 * （生产代码只创建 {@code CompoundTagNode}），只是被测试与诊断命令使用。</p>
 *
 * <h2>类型严格性</h2>
 * <p>存的是 {@code Object}，读时按目标类型判定：类型不符一律返回默认值，
 * <b>不抛异常、不做隐式转换</b>。这与 {@code CompoundTag} 的行为取向一致
 * （{@code getString} 对 INT 键返回 {@code ""} 而不是抛），也让
 * 「存档被改坏」表现为「当成缺键」这种可恢复的降级。</p>
 */
public final class MapTagNode implements TagNode {

    /** 值容器：String / Long / Integer / Boolean / UUID / MapTagNode（子节点）/ List&lt;MapTagNode&gt;。 */
    private final Map<String, Object> values = new LinkedHashMap<>();

    public MapTagNode() {
    }

    // -----------------------------------------------------------------------------------
    // 写
    // -----------------------------------------------------------------------------------

    @Override
    public void putString(String key, String value) {
        values.put(key, value == null ? "" : value);
    }

    @Override
    public void putLong(String key, long value) {
        values.put(key, value);
    }

    @Override
    public void putInt(String key, int value) {
        values.put(key, value);
    }

    @Override
    public void putBoolean(String key, boolean value) {
        values.put(key, value);
    }

    @Override
    public void putUuid(String key, UUID value) {
        if (value != null) {
            values.put(key, value);
        }
    }

    @Override
    public TagNode child(String key) {
        Object existing = values.get(key);
        if (existing instanceof MapTagNode node) {
            return node;
        }
        MapTagNode created = new MapTagNode();
        values.put(key, created);
        return created;
    }

    @Override
    public TagNode listEntry(String key, int index) {
        Object existing = values.get(key);
        List<MapTagNode> list;
        if (existing instanceof List<?> raw) {
            @SuppressWarnings("unchecked")
            List<MapTagNode> cast = (List<MapTagNode>) raw;
            list = cast;
        } else {
            list = new ArrayList<>();
            values.put(key, list);
        }
        // 与 MC 的 ListTag 一致：index 必须连续递增。跳号时补空位，
        // 而不是抛异常 —— 补空位会在解码时表现为「列表项不是 compound」并被丢弃，
        // 这比崩掉更容易诊断。
        while (list.size() <= index) {
            list.add(null);
        }
        MapTagNode entry = new MapTagNode();
        list.set(index, entry);
        return entry;
    }

    // -----------------------------------------------------------------------------------
    // 读
    // -----------------------------------------------------------------------------------

    @Override
    public boolean has(String key) {
        return values.containsKey(key);
    }

    @Override
    public String getString(String key, String def) {
        Object v = values.get(key);
        return v instanceof String s ? s : def;
    }

    @Override
    public long getLong(String key, long def) {
        Object v = values.get(key);
        // 只接受 Long。int 字面量在 Java 里是 Integer，但 putLong 存的一定是 Long，
        // 所以这里不兼容 Integer —— 与「类型不符当缺键」一致（写错了就该暴露）。
        return v instanceof Long l ? l : def;
    }

    @Override
    public int getInt(String key, int def) {
        Object v = values.get(key);
        return v instanceof Integer i ? i : def;
    }

    @Override
    public boolean getBoolean(String key, boolean def) {
        Object v = values.get(key);
        return v instanceof Boolean b ? b : def;
    }

    @Nullable
    @Override
    public UUID getUuid(String key) {
        Object v = values.get(key);
        return v instanceof UUID u ? u : null;
    }

    @Override
    public boolean hasNonEmptyChild(String key) {
        Object v = values.get(key);
        // 空 compound 与「不存在」等价：AE2 的 link 若一个键都没写，
        // 交给 StorageHelper.loadCraftingLink 会抛 IllegalStateException（缺 "req"），
        // 所以在结构层就判成「没有」，让解码把它当坏记录丢弃而不是留到后面炸。
        return v instanceof MapTagNode node && !node.values.isEmpty();
    }

    @Nullable
    @Override
    public TagNode getChild(String key) {
        Object v = values.get(key);
        return v instanceof MapTagNode node ? node : null;
    }

    @Override
    public List<TagNode> getList(String key) {
        Object v = values.get(key);
        if (!(v instanceof List<?> raw)) {
            return List.of();
        }
        List<TagNode> out = new ArrayList<>(raw.size());
        for (Object o : raw) {
            // null 元素原样带出（作为 null），让解码层能报告「列表项不是 compound」。
            //
            // 【2026-12-02 修正】这里最后**不能**用 List.copyOf：
            // 它拒绝 null 元素并抛 NPE，于是：
            //   ①「列表项不是 compound」那条分支变得不可达；
            //   ② NPE 会一路传给调用方（CoreCraftingRequester#restoreFromTag 没 catch），
            //      失败方式从「丢弃该条并报告」退化成「加载时抛异常」——
            //      这直接违反 TagNode「类型不符当缺键、不抛」的契约。
            // 改成 unmodifiableList 包一个普通 ArrayList：保留 null，
            // 同时仍然不可写（外部改不动它）。
            out.add(o instanceof MapTagNode node ? node : null);
        }
        return java.util.Collections.unmodifiableList(out);
    }

    @Override
    public int listSize(String key) {
        Object v = values.get(key);
        return v instanceof List<?> raw ? raw.size() : 0;
    }

    // -----------------------------------------------------------------------------------
    // 诊断
    // -----------------------------------------------------------------------------------

    /**
     * 供测试断言与日志：把内容转成人类可读的形状。
     *
     * <p>不追求与 MC 的 {@code toString} 一致 —— 它的用途是「测试失败时能看懂
     * 里面到底写了什么」，而不是生成快照。</p>
     */
    public Map<String, Object> toDebugMap() {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : values.entrySet()) {
            Object v = e.getValue();
            if (v instanceof MapTagNode node) {
                out.put(e.getKey(), node.toDebugMap());
            } else if (v instanceof List<?> raw) {
                List<Object> list = new ArrayList<>(raw.size());
                for (Object o : raw) {
                    list.add(o instanceof MapTagNode node ? node.toDebugMap() : null);
                }
                out.put(e.getKey(), list);
            } else {
                out.put(e.getKey(), v);
            }
        }
        return out;
    }

    /** 直接删键（测试构造「坏存档」用）。 */
    public void remove(String key) {
        values.remove(key);
    }
}
