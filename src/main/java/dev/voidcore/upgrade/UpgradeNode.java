package dev.voidcore.upgrade;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 升级树节点的**纯数据**定义，行为基准是 {@code tools/dag_rules.py} 的 {@code Node}。
 *
 * <p><b>为什么这里用 {@link String} 而不是 {@code ResourceLocation}：</b>
 * {@code RULE_COMPONENTS_DESIGN.md} §7 要求规则层「能在一个没有 MC 运行时的环境里跑完」，
 * {@code PREREQUISITE_MODEL.md} §6 又禁止规则层依赖数据加载层。
 * 一旦这个 record 引用 {@code net.minecraft.resources.ResourceLocation}，
 * 校验器就再也不能在纯 JDK 环境（单测、离线工具）里加载 —— 那时「规则层」就变成了
 * 「只能在游戏里跑的规则层」，正是 §7 要堵的那条依赖方向。
 * id 的合法性（namespace/path 格式）属于数据加载层的职责，不在这里判断。</p>
 *
 * <p><b>字段职责边界（2026-11-28 冻结，见 {@code UPGRADE_TREE_GRAPH_DESIGN.md} §5.0）：</b></p>
 * <ul>
 *   <li>{@code layer} / {@code era} 是<b>设计数据</b>，由作者填写；
 *       {@link UpgradeTreeValidator} 只检查它们之间的一致性，<b>绝不反推覆盖</b>。</li>
 *   <li>{@code eraEntry} 存的是「入口节点自己的 id」，不是时代编号；
 *       要拿时代编号看 {@code era}。两者混用会让「时代2入口」这类命名影响数据语义。</li>
 *   <li>{@code source} <b>不是作者字段</b>，是加载器记录的运行时元数据
 *       （{@code builtin} / {@code datapack:<packId>}）。Codec 不应反序列化它，
 *       否则数据包作者可以自称 {@code builtin} 从而绕过隔离分级。</li>
 *   <li>{@code enabled=false} 的语义固定为「参与拓扑校验，但不进购买与效果计算」，
 *       <b>绝不能</b>被当成「已完成」。</li>
 * </ul>
 *
 * <p>{@code all} / {@code any} 只是语法糖，判定与校验统一走 {@link #effectiveGroups()}，
 * 避免两条路径迟早不一致（{@code PREREQUISITE_MODEL.md} §2.4）。</p>
 *
 * @param id       节点身份（全局唯一，存档按它存等级）
 * @param layer    垂直层级；所有依赖边必须满足 {@code layer(目标) > layer(前置)}
 * @param kind     节点内容类型
 * @param role     拓扑角色；<b>不参与效果分类</b>
 * @param pacing   机制节奏定位；只影响校验器判定（数值缓冲）
 * @param all      全部满足（语法糖，展开为 {@code minRequired = size()}）
 * @param any      至少一个（语法糖，展开为 {@code minRequired = 1}）
 * @param groups   N of M 条件组
 * @param notNodes 否定条件；第一版只允许表达「该节点未达某等级」
 * @param maxLevel 最大购买等级
 * @param enabled  是否参与实际游戏
 * @param era      时代编号（严格递增）；root 用 {@code null}
 * @param eraEntry 本节点是哪个时代的入口（值是入口节点自己的 id）；非入口为 {@code null}
 * @param note     备注（禁用节点应说明原因）
 * @param source   运行时元数据：{@code builtin} / {@code datapack:<packId>}
 */
public record UpgradeNode(
        String id,
        int layer,
        Kind kind,
        Role role,
        Pacing pacing,
        List<String> all,
        List<String> any,
        List<PrereqGroup> groups,
        List<String> notNodes,
        int maxLevel,
        boolean enabled,
        Integer era,
        String eraEntry,
        String note,
        String source) {

    /**
     * 规范化：列表永不为 {@code null} 且不可变，保证 record 的「不可变」承诺成立；
     * {@code note} / {@code source} 在 Python 侧有默认值（{@code ""} / {@code "builtin"}），
     * Java record 缺省为 {@code null}，这里补齐默认值 —— 这样两侧对同一份输入的行为一致。
     *
     * <p>注意：这里<b>只</b>补运行时默认值与容器规范化，
     * 不碰 {@code layer} / {@code era} / {@code role} 等设计数据（那是作者的选择）。</p>
     */
    public UpgradeNode {
        Objects.requireNonNull(id, "id 不能为空");
        all = copy(all);
        any = copy(any);
        groups = copy(groups);
        notNodes = copy(notNodes);
        note = note == null ? "" : note;
        source = source == null ? "builtin" : source;
    }

    private static <T> List<T> copy(List<T> src) {
        return src == null || src.isEmpty() ? List.of() : List.copyOf(src);
    }

    /**
     * 所有前置 id（去重保序）。对应 {@code dag_rules.py: Node.all_prereq_ids}。
     *
     * <p><b>为什么去重：</b>同一个 id 同时出现在 {@code all} 与 {@code groups} 里时，
     * 若不去重，拓扑规则（{@code NOT_UPWARD} / {@code DANGLING}）会对同一条边报两次错，
     * 让「一条边一条信息」的对照关系失效。</p>
     *
     * <p>刻意<b>不</b>包含 {@code notNodes}：{@code not} 是排除条件，不是出边，
     * 不参与向上规则、不可达性与时代边界判定（{@code UPGRADE_TREE_GRAPH_DESIGN.md} §5.0.3）。</p>
     */
    public List<String> allPrereqIds() {
        Set<String> ordered = new LinkedHashSet<>();
        ordered.addAll(all);
        ordered.addAll(any);
        for (PrereqGroup group : groups) {
            ordered.addAll(group.nodes());
        }
        return List.copyOf(ordered);
    }

    /**
     * 把 {@code all} / {@code any} 展开成统一的 group 列表。
     * 对应 {@code dag_rules.py: Node.effective_groups}。
     *
     * <p><b>为什么必须展开：</b>{@code PREREQUISITE_MODEL.md} §2.4 —— 判定实现只走
     * {@code groups} 一套逻辑。否则 {@code all} 会走出第二条分支，迟早出现
     * 「{@code all} 忘了检查节点是否存在」这类只在一处出现的 bug。</p>
     *
     * <p>顺序与 Python 一致：显式 {@code groups} 在前，{@code all} 组、{@code any} 组依次追加。</p>
     */
    public List<UpgradeNode.PrereqGroup> effectiveGroups() {
        List<PrereqGroup> out = new ArrayList<>(groups.size() + 2);
        out.addAll(groups);
        if (!all.isEmpty()) {
            out.add(new PrereqGroup(all, all.size()));
        }
        if (!any.isEmpty()) {
            out.add(new PrereqGroup(any, 1));
        }
        return List.copyOf(out);
    }

    /**
     * 是否有任何前置条件。对应 {@code dag_rules.py: Node.has_any_prereq}。
     *
     * <p>空前置 ≠ 节点已完成（{@code PREREQUISITE_MODEL.md} §3.1）：
     * 空前置只表示「没有解锁门槛，可以购买」，与「已支付并拥有」是两件事。
     * 本方法只回答「有没有门槛」，不回答「能不能买」。</p>
     */
    public boolean hasAnyPrereq() {
        return !all.isEmpty() || !any.isEmpty() || !groups.isEmpty();
    }

    /**
     * 时代排序键：{@code era == null}（root）视为 0。
     * 对应 {@code dag_rules.py: Node.era_rank}。
     */
    public int eraRank() {
        return era == null ? 0 : era;
    }

    /**
     * 本节点是否声明自己是某个时代的入口（{@code eraEntry} 指向自己）。
     * 对应 {@code dag_rules.py: Node.is_era_entry}。
     */
    /**
     * 显示名 lang key，例如 {@code voidcore.upgrade.bandwidth}。
     *
     * <p>沿用旧约定（{@code voidcore.upgrade.<id>}）而不是新增 JSON 字段：
     * 迁移的目标是「换数据来源」而不是「改文案体系」，lang 文件里已有的条目要能继续用。</p>
     */
    public String nameKey() {
        return "voidcore.upgrade." + id;
    }

    public boolean isEraEntry() {
        return eraEntry != null && eraEntry.equals(id);
    }

    /** 节点内容类型（{@code UPGRADE_TREE_GRAPH_DESIGN.md} §5.0 的 {@code kind}）。 */
    public enum Kind {
        ROOT("root"),
        NUMERIC("numeric"),
        SYSTEM("system"),
        CONTENT("content"),
        RULE("rule");

        private final String id;

        Kind(String id) {
            this.id = id;
        }

        /** JSON 里的稳定写法，供后续 Codec 反序列化使用。 */
        public String id() {
            return id;
        }

        /** 由 JSON 字符串取枚举；未知取值返回 {@code null}，由加载层决定是报错还是兜底。 */
        public static Kind fromId(String id) {
            if (id == null) {
                return null;
            }
            return switch (id) {
                case "root" -> ROOT;
                case "numeric" -> NUMERIC;
                case "system" -> SYSTEM;
                case "content" -> CONTENT;
                case "rule" -> RULE;
                default -> null;
            };
        }
    }

    /**
     * 拓扑角色（{@code UPGRADE_TREE_GRAPH_DESIGN.md} §5.1 的 {@code topologyRole}）。
     *
     * <p>只影响拓扑表达与 UI 连线形态，<b>不参与效果分类</b>：换角色不该改变节点能做什么。</p>
     */
    public enum Role {
        ROOT("root"),
        MAINLINE("mainline"),
        BRANCH("branch"),
        SUB_BRANCH("sub_branch"),
        JUNCTION("junction"),
        LEAF_REWARD("leaf_reward");

        private final String id;

        Role(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public static Role fromId(String id) {
            if (id == null) {
                return null;
            }
            return switch (id) {
                case "root" -> ROOT;
                case "mainline" -> MAINLINE;
                case "branch" -> BRANCH;
                case "sub_branch" -> SUB_BRANCH;
                case "junction" -> JUNCTION;
                case "leaf_reward" -> LEAF_REWARD;
                default -> null;
            };
        }
    }

    /**
     * 机制节奏定位（{@code UPGRADE_TREE_GRAPH_DESIGN.md} §3）。
     *
     * <p><b>为什么它必须独立于 {@code kind} / {@code role}：</b>它只影响
     * 「两个 {@code major_mechanism} 之间是否需要 {@code numeric_progression} 缓冲」
     * 这一条校验（见 {@code dag_rules.py: rule_pacing_buffer}），
     * 混进内容分类后就会变成「为了通过校验而改节点类型」。
     */
    public enum Pacing {
        MAJOR_MECHANISM("major_mechanism"),
        MINOR_UNLOCK("minor_unlock"),
        NUMERIC_PROGRESSION("numeric_progression"),
        MILESTONE("milestone");

        private final String id;

        Pacing(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public static Pacing fromId(String id) {
            if (id == null) {
                return null;
            }
            return switch (id) {
                case "major_mechanism" -> MAJOR_MECHANISM;
                case "minor_unlock" -> MINOR_UNLOCK;
                case "numeric_progression" -> NUMERIC_PROGRESSION;
                case "milestone" -> MILESTONE;
                default -> null;
            };
        }
    }

    /**
     * N of M 条件组（{@code PREREQUISITE_MODEL.md} §2）。
     *
     * <p>{@code all} / {@code any} 解析后也变成这个类型：
     * {@code all -> minRequired = nodes.size()}，{@code any -> minRequired = 1}。
     * 于是校验与判定只有一套逻辑（{@code 1 <= minRequired <= nodes.size()}）。</p>
     *
     * @param nodes       候选节点 id（组内不应重复）
     * @param minRequired 需要满足的个数，必须 ≥ 1
     */
    public record PrereqGroup(List<String> nodes, int minRequired) {

        public PrereqGroup {
            nodes = nodes == null || nodes.isEmpty() ? List.of() : List.copyOf(nodes);
        }
    }
}
