package dev.voidcore.upgrade;

import java.util.ArrayList;
import java.util.List;

/**
 * 测试用的 {@link UpgradeNode} 构造器（仅测试源集，不进主代码）。
 *
 * <p><b>为什么需要它</b>：{@link UpgradeNode} 是 15 个字段的 record，直接 new 会让每个
 * 测试用例被一堆 {@code List.of()} 与 {@code null} 淹没，看不出该用例到底在测什么。
 * 这里给一个可变 builder，只覆写用例关心的字段，其余取「普通节点」的合理默认值。</p>
 *
 * <p><b>为什么不放进主代码</b>：生产路径上节点来自 JSON 反序列化，
 * 不需要 builder；而且主代码多一个可变 builder 就多一条「绕过 Codec 直接造节点」的路，
 * 与 `docs/design/RULE_COMPONENTS_DESIGN.md` §5.3「快照只能由校验器产出」的纪律相冲突。</p>
 */
final class NodeBuilder {

    private final String id;
    private final int layer;
    private UpgradeNode.Kind kind = UpgradeNode.Kind.SYSTEM;
    private UpgradeNode.Role role = UpgradeNode.Role.BRANCH;
    private UpgradeNode.Pacing pacing = UpgradeNode.Pacing.MINOR_UNLOCK;
    private final List<String> all = new ArrayList<>();
    private final List<String> any = new ArrayList<>();
    private final List<UpgradeNode.PrereqGroup> groups = new ArrayList<>();
    private final List<String> notNodes = new ArrayList<>();
    private final List<dev.voidcore.logic.CostEntry> costs = new ArrayList<>();
    private int maxLevel = 1;
    private boolean enabled = true;
    private Integer era = 1;
    private String eraEntry;
    private String note = "test";
    private String source = "builtin";
    private final List<dev.voidcore.modifier.NodeEffect> effects = new ArrayList<>();
    private UpgradeNode.Category category = UpgradeNode.Category.THROUGHPUT;

    NodeBuilder(String id, int layer) {
        this.id = id;
        this.layer = layer;
    }

    NodeBuilder kind(UpgradeNode.Kind v) { this.kind = v; return this; }
    NodeBuilder role(UpgradeNode.Role v) { this.role = v; return this; }
    NodeBuilder pacing(UpgradeNode.Pacing v) { this.pacing = v; return this; }
    NodeBuilder all(String... ids) { this.all.addAll(List.of(ids)); return this; }
    NodeBuilder any(String... ids) { this.any.addAll(List.of(ids)); return this; }
    NodeBuilder group(UpgradeNode.PrereqGroup g) { this.groups.add(g); return this; }
    NodeBuilder not(String... ids) { this.notNodes.addAll(List.of(ids)); return this; }
    NodeBuilder cost(dev.voidcore.logic.CostEntry v) { this.costs.add(v); return this; }
    NodeBuilder maxLevel(int v) { this.maxLevel = v; return this; }
    NodeBuilder enabled(boolean v) { this.enabled = v; return this; }
    NodeBuilder era(Integer v) { this.era = v; return this; }
    NodeBuilder eraEntry(String v) { this.eraEntry = v; return this; }
    NodeBuilder note(String v) { this.note = v; return this; }
    NodeBuilder source(String v) { this.source = v; return this; }
    NodeBuilder effect(dev.voidcore.modifier.NodeEffect v) { this.effects.add(v); return this; }
    NodeBuilder category(UpgradeNode.Category v) { this.category = v; return this; }

    UpgradeNode build() {
        return new UpgradeNode(id, layer, kind, role, pacing,
                List.copyOf(all), List.copyOf(any), List.copyOf(groups),
                List.copyOf(notNodes), List.copyOf(costs), maxLevel, enabled, era, eraEntry,
                note, source, List.copyOf(effects),
                category);
    }
}
