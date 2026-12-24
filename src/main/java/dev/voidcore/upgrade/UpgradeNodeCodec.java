package dev.voidcore.upgrade;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

/**
 * {@link UpgradeNode} 的 JSON Codec 与网络 StreamCodec。
 *
 * <p>JSON 形状严格按 {@code docs/design/UPGRADE_TREE_GRAPH_DESIGN.md} §5.0 的字段表 +
 * {@code docs/design/PREREQUISITE_MODEL.md} §2.1 的 {@code prerequisites} 对象：</p>
 *
 * <pre>{@code
 * {
 *   "id": "voidcore:throughput/batch_1",
 *   "layer": 1,
 *   "kind": "numeric",
 *   "role": "mainline",
 *   "pacing": "numeric_progression",
 *   "prerequisites": {
 *     "all":   ["voidcore:a"],
 *     "any":   ["voidcore:b"],
 *     "groups": [ { "nodes": ["a", "b", "c"], "min_required": 2 } ],
 *     "not":   ["voidcore:forbidden"]
 *   },
 *   "costs": [ { "item": "minecraft:flint", "count": 8 } ],
 *   "enabled": true,
 *   "era": 1,
 *   "era_entry": "voidcore:era1/entry",
 *   "note": ""
 * }
 * }</pre>
 *
 * <p><b>{@code source} 不是 JSON 字段，也不进网络包</b>（§5.0.5）：{@code builtin} /
 * {@code datapack:<packId>} 是<b>加载器</b>才知道的信息，作者写什么都不能采信。
 * 所以两只 Codec 都<b>不写</b>它；反序列化时传 {@code null} 给紧凑构造器，
 * 由它统一补成 {@code "builtin"}，再由加载层按来源覆写。这样数据包作者无法自称
 * {@code builtin} 绕过 {@code docs/design/PREREQUISITE_MODEL.md} §7 的分级隔离。</p>
 *
 * <p><b>{@code era} / {@code era_entry} 可空</b>：root 没有 {@code era}，非入口节点没有
 * {@code era_entry}，所以两者都用 {@code optionalFieldOf}（写成 Optional，缺省 -> null）。</p>
 *
 * <p><b>枚举一律按字符串写</b>，取值为各自的 {@code id()}，非法取值返回
 * {@link DataResult#error} 而不是静默退回默认值 —— 静默兜底会让「作者写错 kind」变成
 * 「节点莫名换了形状」这种极难排查的问题。</p>
 *
 * <p><b>默认值</b>（在 Codec 侧声明，与 {@link UpgradeNode} 紧凑构造器互补，互不冲突）：
 * {@code enabled=true} / {@code note=""} / {@code costs=[]} /
 * 所有列表缺省为空表 / {@code min_required} 缺省 1。紧凑构造器只负责 {@code note}/{@code source} 的 null 兜底
 * 与列表 {@code copyOf} 规范化，<b>不碰</b> {@code kind}/{@code role}/{@code pacing}
 * （它们不是「有默认值」的字段，是「必须有值」的字段），所以这里必须强制它们存在。</p>
 *
 * <p>未知 JSON 字段由 Codec 默认忽略（NeoForge 行为），不在此额外处理。</p>
 */
public final class UpgradeNodeCodec {

    private UpgradeNodeCodec() {
    }

    /** {@code kind}：取值见 {@link UpgradeNode.Kind#id()}。 */
    private static final Codec<UpgradeNode.Kind> KIND_CODEC =
            Codec.STRING.comapFlatMap(UpgradeNodeCodec::parseKind, UpgradeNode.Kind::id);

    /** {@code role}：取值见 {@link UpgradeNode.Role#id()}。 */
    private static final Codec<UpgradeNode.Role> ROLE_CODEC =
            Codec.STRING.comapFlatMap(UpgradeNodeCodec::parseRole, UpgradeNode.Role::id);

    /** {@code pacing}：取值见 {@link UpgradeNode.Pacing#id()}。 */
    private static final Codec<UpgradeNode.Pacing> PACING_CODEC =
            Codec.STRING.comapFlatMap(UpgradeNodeCodec::parsePacing, UpgradeNode.Pacing::id);

    /**
     * 节点 JSON 的 Codec。字段顺序与 {@link UpgradeNode} record 的 15 个组成部分一一对应，
     * 唯一例外是 {@code source}（运行时元数据，见类注释）。
     */
    public static final Codec<UpgradeNode> CODEC = RecordCodecBuilder.<UpgradeNode>create(instance -> instance.group(
            // id 在数据包文件里**不写**（由注册表路径决定），这里可选、缺省空串；
            // 加载层会用 codecWithId(路径推导的 id) 覆盖它。见 codecWithId 的注释。
            Codec.STRING.optionalFieldOf("id", "").forGetter(UpgradeNode::id),
            Codec.INT.fieldOf("layer").forGetter(UpgradeNode::layer),
            KIND_CODEC.fieldOf("kind").forGetter(UpgradeNode::kind),
            ROLE_CODEC.fieldOf("role").forGetter(UpgradeNode::role),
            PACING_CODEC.fieldOf("pacing").forGetter(UpgradeNode::pacing),
            // all/any/groups/not 在 JSON 里是一个 prerequisites 对象（docs/design/PREREQUISITE_MODEL.md §2.1），
            // 在 record 里则是 4 个平铺字段，所以这里用一个私有中间 record 承载这一小段。
            Prereqs.CODEC.optionalFieldOf("prerequisites", Prereqs.EMPTY).forGetter(Prereqs::of),
            // 每级成本（docs/design/UPGRADE_COST_DESIGN.md §1.1）：缺省空表 = 纯前置条件节点，等价于免费。
            // 只解析 ResourceLocation，不查注册表，所以裸 JsonOps 下也能工作。
            CostSpecJsonCodec.CODEC.listOf()
                    .optionalFieldOf("costs", List.of()).forGetter(UpgradeNode::costs),
            // Phase 3：max_level 已退役。节点一次可买，"等级上限"这个概念不存在了。
            // 这里**不再声明**该字段：旧 JSON 里多出的 "max_level" 会被 DFU 忽略
            // （RecordCodecBuilder 不拒绝未知字段），所以旧数据包仍能加载。
            Codec.BOOL.optionalFieldOf("enabled", true).forGetter(UpgradeNode::enabled),
            Codec.INT.optionalFieldOf("era").forGetter(node -> Optional.ofNullable(node.era())),
            Codec.STRING.optionalFieldOf("era_entry").forGetter(node -> Optional.ofNullable(node.eraEntry())),
            Codec.STRING.optionalFieldOf("note", "").forGetter(UpgradeNode::note),
            // 2026-11-29 Step 2：升级效果声明。**optionalFieldOf + 默认空表** ——
            // 旧 JSON / 第三方数据包没有这个字段时解析成空列表，永远不失败。
            NodeEffectCodec.LIST_CODEC
                    .optionalFieldOf("effects", List.of()).forGetter(UpgradeNode::effects),
            // M2-060：设计侧分类。**故意用 STRING 而不是枚举 Codec** ——
            // 用枚举 Codec 时未知值会让整个节点解析失败，错误信息只说「invalid category」，
            // 不告诉作者合法值有哪些。用 STRING 保留原文，交由 Validator 给出
            // 「你写的是 x，允许的是 throughput/contact/convenience」这种可定位诊断，
            // 并**隔离该节点**（用户裁决）。缺省 = null（兼容旧数据包）。
            Codec.STRING.optionalFieldOf("category")
                    .forGetter(node -> Optional.ofNullable(node.categoryRaw()))
    ).apply(instance, UpgradeNodeCodec::create));

    /**
     * 网络同步用的 StreamCodec（GUI 需要节点定义才能画图，客户端不可能读到服务端的数据包文件）。
     *
     * <p>手写而不是 {@code StreamCodec.composite}：本 record 有 14 个要同步的组成部分，
     * 超过 composite 的舒适区，且列表/可空字段本来就要带长度与存在位。写入顺序与
     * {@link #CODEC} 的字段顺序一致，便于对读。</p>
     *
     * <p><b>{@code eraEntry} 与生产 payload 共用单字符串空串哨兵</b>：
     * {@link dev.voidcore.upgrade.net.UpgradeTreeSyncPayload} 的 {@code NODE_CODEC} 用
     * {@code STRING_UTF8} 写单个字符串——{@code null} 与空串都编码为空串（{@code 0x00}），
     * 解码时空串归约为 {@code null}，非空字符串原样保留。本 codec 采用同一布局
     * （{@code writeUtf}/{@code readUtf} 在目标 MC 版本与 {@code STRING_UTF8} 共用
     * {@code Utf8String}），故两条路径对同一节点的节点字节逐字节一致；
     * {@code categoryRaw} 仍沿用 payload 的「存在位 + 可选 UTF」布局。</p>
     *
     * <p>{@code source} 同样不发（见类注释）；客户端解出来的节点 {@code source} 为
     * {@code "builtin"}，仅用于展示，不参与任何隔离判定。</p>
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, UpgradeNode> STREAM_CODEC =
            new StreamCodec<RegistryFriendlyByteBuf, UpgradeNode>() {

                @Override
                public void encode(RegistryFriendlyByteBuf buf, UpgradeNode node) {
                    buf.writeUtf(node.id());
                    buf.writeVarInt(node.layer());
                    buf.writeUtf(node.kind().id());
                    buf.writeUtf(node.role().id());
                    buf.writeUtf(node.pacing().id());
                    writeStringList(buf, node.all());
                    writeStringList(buf, node.any());
                    buf.writeVarInt(node.groups().size());
                    for (UpgradeNode.PrereqGroup group : node.groups()) {
                        writeStringList(buf, group.nodes());
                        buf.writeVarInt(group.minRequired());
                    }
                    writeStringList(buf, node.notNodes());
                    // Phase 3：max_level 已从线格式删除（节点一次可买）。
                    // ⚠ 这里必须与 UpgradeTreeSyncPayload.NODE_CODEC 的读写**逐字节一致**，
                    // 否则客户端会把 enabled 的布尔当成本节点的其它字段读，整包串位。
                    buf.writeBoolean(node.enabled());
                    buf.writeBoolean(node.era() != null);
                    if (node.era() != null) {
                        buf.writeVarInt(node.era());
                    }
                    // era_entry 与 UpgradeTreeSyncPayload.NODE_CODEC 共用 STRING_UTF8 单字符串
                    // 空串哨兵：null 与 "" 都写空串（0x00），解码时空串归约为 null，非空原样保留。
                    buf.writeUtf(node.eraEntry() == null ? "" : node.eraEntry());
                    buf.writeUtf(node.note());
                    // M2-043：成本随节点下发，两处线格式共用 CostSpec.writeList
                    dev.voidcore.upgrade.net.CostSpecRegistryBufCodec.writeList(buf, node.costs());
                    // Step 2：效果随节点下发。**写在 costs 之后**，与 UpgradeTreeSyncPayload
                    // 的 NODE_CODEC 保持严格相同的顺序 —— 这两处不一致会直接导致
                    // 「服务端算对了、客户端显示了别的」，且只在真实联机时才暴露。
                    dev.voidcore.upgrade.net.NodeEffectWire.writeList(buf, node.effects());
                    // M2-060：category 随节点下发（客户端不需要显示，但**必须同步**——
                    // 否则客户端解出的节点 category 恒为 null，与「作者没写」无法区分，
                    // 将来若做按分类筛选/着色就会在联机时静默失效）。
                    // 位置固定在 effects 之后，与 UpgradeTreeSyncPayload.NODE_CODEC 逐字节同序。
                    writeNullableUtf(buf, node.categoryRaw());
                }

                @Override
                public UpgradeNode decode(RegistryFriendlyByteBuf buf) {
                    String id = buf.readUtf();
                    int layer = buf.readVarInt();
                    UpgradeNode.Kind kind = UpgradeNode.Kind.fromId(buf.readUtf());
                    if (kind == null) {
                        throw new DecoderException("voidcore: 非法的 upgrade node kind");
                    }
                    UpgradeNode.Role role = UpgradeNode.Role.fromId(buf.readUtf());
                    if (role == null) {
                        throw new DecoderException("voidcore: 非法的 upgrade node role");
                    }
                    UpgradeNode.Pacing pacing = UpgradeNode.Pacing.fromId(buf.readUtf());
                    if (pacing == null) {
                        throw new DecoderException("voidcore: 非法的 upgrade node pacing");
                    }
                    List<String> all = readStringList(buf);
                    List<String> any = readStringList(buf);
                    int groupCount = readSize(buf);
                    List<UpgradeNode.PrereqGroup> groups = new ArrayList<>(groupCount);
                    for (int i = 0; i < groupCount; i++) {
                        List<String> nodes = readStringList(buf);
                        int minRequired = buf.readVarInt();
                        groups.add(new UpgradeNode.PrereqGroup(nodes, minRequired));
                    }
                    List<String> notNodes = readStringList(buf);
                    // Phase 3：max_level 已从线格式删除，这里不再读。
                    boolean enabled = buf.readBoolean();
                    Integer era = buf.readBoolean() ? Integer.valueOf(buf.readVarInt()) : null;
                    // era_entry 与 UpgradeTreeSyncPayload.NODE_CODEC 对齐：单字符串 + 空串哨兵，
                    // 空串归约为 null，非空原样保留。
                    String eraEntry = buf.readUtf();
                    if (eraEntry.isEmpty()) {
                        eraEntry = null;
                    }
                    String note = buf.readUtf();
                    // M2-043：成本随节点下发，与写入侧顺序严格一致
                    List<dev.voidcore.logic.CostSpec> costs =
                            dev.voidcore.upgrade.net.CostSpecRegistryBufCodec.readList(buf);
                    // Step 2：效果（顺序与 encode 严格一致）
                    List<dev.voidcore.modifier.NodeEffect> effects =
                            dev.voidcore.upgrade.net.NodeEffectWire.readList(buf);
                    // M2-060：category（顺序与 encode 严格一致）
                    String categoryRaw = readNullableUtf(buf);
                    // source 传 null：紧凑构造器补 "builtin"（加载层之后按来源覆写）。
                    return new UpgradeNode(id, layer, kind, role, pacing, all, any, groups,
                            notNodes, costs, enabled, era, eraEntry, note, null,
                            effects, categoryRaw);
                }
            };

    // -----------------------------------------------------------------------
    // 组装与校验
    // -----------------------------------------------------------------------

    private static UpgradeNode create(String id,
                                      int layer,
                                      UpgradeNode.Kind kind,
                                      UpgradeNode.Role role,
                                      UpgradeNode.Pacing pacing,
                                      Prereqs prereqs,
                                      List<dev.voidcore.logic.CostSpec> costs,
                                      boolean enabled,
                                      Optional<Integer> era,
                                      Optional<String> eraEntry,
                                      String note,
                                      List<dev.voidcore.modifier.NodeEffect> effects,
                                      Optional<String> categoryRaw) {
        // M2-060：category 原始串**原样保留**（不在这里解析成枚举）。
        // 理由见 UpgradeNode.categoryRaw 的注释：加载期要能区分「没写」与「写错」。
        // 解析成枚举用 node.category()，校验器用它判断合法性。
        return new UpgradeNode(id, layer, kind, role, pacing,
                prereqs.all(), prereqs.any(), prereqs.groups(), prereqs.not(),
                costs, enabled, era.orElse(null), eraEntry.orElse(null), note, null,
                effects, categoryRaw.orElse(null));
    }

    /**
     * **加载器专用** Codec：{@code id} 不来自 JSON，而是由文件路径注入。
     *
     * <p><b>为什么需要它</b>：Minecraft 的数据包注册表按文件路径决定元素 id
     * （{@code RegistryDataLoader} 用 {@code fileToId(ResourceLocation)} 推导），
     * JSON 内部<b>没有</b> {@code id} 字段。而 {@link #CODEC} 里 {@code id} 是必填的
     * —— 因为 record 的 {@code id} 在内部模型里不可少（校验器、快照、判定器全按 id 索引）。</p>
     *
     * <p>所以拆成两层：</p>
     * <ul>
     *   <li>{@link #CODEC}：{@code id} 可选（缺省空串）。用于「JSON 里本来就没写 id」的数据包文件。</li>
     *   <li>本方法：解析完再**覆盖** id。加载层拿到 {@code ResourceKey#location()} 后调它。</li>
     * </ul>
     *
     * <p><b>为什么不直接让 JSON 写 id</b>：那样每个节点文件都要手写一遍，
     * 而且一旦与路径不一致，就出现了两个真相 —— 校验器按 JSON 的 id 建图，
     * 注册表按路径索引，两边会对不上。</p>
     *
     * @param id 由注册表路径推导出的节点 id，例如 {@code voidcore:throughput/batch_1}
     * @return 注入了该 id 的 Codec
     */
    public static Codec<UpgradeNode> codecWithId(String id) {
        Objects.requireNonNull(id, "id");
        return CODEC.xmap(node -> withId(node, id), node -> node);
    }

    /**
     * 复制一个节点并替换它的 id（record 不可变，只能重建）。
     *
     * <p><b>重建必须逐字段转发，一个都不能漏</b>：{@link UpgradeNode} 是 record，
     * 没有 setter，改一个字段只能新建一个实例。而「漏转发某个字段」在这里的后果
     * 是<b>静默丢数据</b> —— 编译期看不出（17 参构造器就是合法代码，缺字段时
     * 编译器会选中 16 参的兼容重载并静默补 {@code List.of()}），单测也看不出
     * （{@code build.gradle:34-49} 记录了 test 源集零 MC 依赖，没有任何测试真的
     * 解析过节点 JSON），只有玩法上表现为「升级买了但没效果」。</p>
     *
     * <p>这条正是 Step 2 遗留缺陷所在：本方法曾用 16 参构造器重建，
     * 于是 JSON 里写的 {@code effects} 永远到不了校验器。</p>
     */
    private static UpgradeNode withId(UpgradeNode n, String id) {
        // ⚠ record 不可变，重建必须**逐字段转发**。M2-057 曾在这里漏掉 effects，
        // 导致 JSON 里写的效果永远到不了校验器，而 279 个测试全绿（test 源集
        // 零 DFU，没有任何测试真的解析过 JSON）。加字段时务必同步这里。
        return new UpgradeNode(id, n.layer(), n.kind(), n.role(), n.pacing(),
                n.all(), n.any(), n.groups(), n.notNodes(), n.costs(),
                n.enabled(), n.era(), n.eraEntry(),
                n.note(), n.source(), n.effects(), n.categoryRaw());
    }

    /** 单个包内集合长度的上限：防止恶意包用一个巨大 VAR_INT 触发巨量分配。 */
    private static final int MAX_LIST_SIZE = 4096;

    private static DataResult<UpgradeNode.Kind> parseKind(String raw) {
        UpgradeNode.Kind value = UpgradeNode.Kind.fromId(raw);
        if (value == null) {
            return unknown("kind", raw);
        }
        return DataResult.success(value);
    }

    private static DataResult<UpgradeNode.Role> parseRole(String raw) {
        UpgradeNode.Role value = UpgradeNode.Role.fromId(raw);
        if (value == null) {
            return unknown("role", raw);
        }
        return DataResult.success(value);
    }

    private static DataResult<UpgradeNode.Pacing> parsePacing(String raw) {
        UpgradeNode.Pacing value = UpgradeNode.Pacing.fromId(raw);
        if (value == null) {
            return unknown("pacing", raw);
        }
        return DataResult.success(value);
    }

    /**
     * 非法枚举取值：<b>报错不兜底</b>。静默退回某个默认值会让「作者拼错一个字符」变成
     * 「节点换了形状/节奏」这类只在玩法上体现、日志里什么都看不到的问题。
     */
    private static <T> DataResult<T> unknown(String field, String raw) {
        return DataResult.error(() -> "voidcore: upgrade node 的 " + field + " 取值非法: \"" + raw + "\"");
    }

    // -----------------------------------------------------------------------
    // prerequisites 中间表示（JSON 里的一个对象 <-> record 的 4 个平铺字段）
    // -----------------------------------------------------------------------

    /**
     * JSON {@code "prerequisites"} 对象的内存形态：{@code all} / {@code any} / {@code groups} /
     * {@code not} 四项，对应 {@link UpgradeNode} 的 {@code all} / {@code any} / {@code groups} /
     * {@code notNodes}（JSON 叫 {@code not}，Java 字段叫 {@code notNodes}，避免与关键字混淆）。
     *
     * <p>四者之间是 <b>AND</b>（{@code docs/design/PREREQUISITE_MODEL.md} §2.3）；{@code all}/{@code any}
     * 只是 {@code groups} 的语法糖，判定与校验统一走 {@link UpgradeNode#effectiveGroups()}。</p>
     */
    private record Prereqs(List<String> all,
                           List<String> any,
                           List<UpgradeNode.PrereqGroup> groups,
                           List<String> not) {

        /** 整段缺省：没有前置条件（≠ 已完成，见 {@code docs/design/PREREQUISITE_MODEL.md} §3.1）。 */
        private static final Prereqs EMPTY = new Prereqs(List.of(), List.of(), List.of(), List.of());

        /** 一组 N of M：{@code nodes} + {@code min_required}（JSON 用 snake_case）。 */
        private static final Codec<UpgradeNode.PrereqGroup> GROUP_CODEC =
                RecordCodecBuilder.create(instance -> instance.group(
                        Codec.STRING.listOf().fieldOf("nodes").forGetter(UpgradeNode.PrereqGroup::nodes),
                        // 缺省 1 = 「至少一个」，与 "any" 同义，比缺省 0（永远不满足）安全。
                        // 1 <= min_required <= nodes.size() 的合法性仍由 UpgradeTreeValidator 判。
                        Codec.INT.optionalFieldOf("min_required", 1)
                                .forGetter(UpgradeNode.PrereqGroup::minRequired)
                ).apply(instance, UpgradeNode.PrereqGroup::new));

        private static final Codec<Prereqs> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.listOf().optionalFieldOf("all", List.of()).forGetter(Prereqs::all),
                Codec.STRING.listOf().optionalFieldOf("any", List.of()).forGetter(Prereqs::any),
                GROUP_CODEC.listOf().optionalFieldOf("groups", List.of()).forGetter(Prereqs::groups),
                // JSON 字段名是 "not"；record 字段是 notNodes。
                Codec.STRING.listOf().optionalFieldOf("not", List.of()).forGetter(Prereqs::not)
        ).apply(instance, Prereqs::new));

        /** 从节点取出四项（供 {@code forGetter} 使用；不改变语义，只做搬运）。 */
        private static Prereqs of(UpgradeNode node) {
            return new Prereqs(node.all(), node.any(), node.groups(), node.notNodes());
        }
    }

    // -----------------------------------------------------------------------
    // 字节层小工具
    // -----------------------------------------------------------------------

    private static void writeStringList(FriendlyByteBuf buf, List<String> values) {
        buf.writeVarInt(values.size());
        for (String value : values) {
            buf.writeUtf(value);
        }
    }

    private static List<String> readStringList(FriendlyByteBuf buf) {
        int size = readSize(buf);
        List<String> out = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            out.add(buf.readUtf());
        }
        return out;
    }

    private static int readSize(FriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size < 0 || size > MAX_LIST_SIZE) {
            throw new DecoderException("voidcore: upgrade node 列表长度非法: " + size);
        }
        return size;
    }

    /** 可空字符串：先写存在位再写内容（{@code categoryRaw} 用；{@code era_entry} 用单字符串空串哨兵）。 */
    private static void writeNullableUtf(FriendlyByteBuf buf, @Nullable String value) {
        buf.writeBoolean(value != null);
        if (value != null) {
            buf.writeUtf(value);
        }
    }

    @Nullable
    private static String readNullableUtf(FriendlyByteBuf buf) {
        return buf.readBoolean() ? buf.readUtf() : null;
    }
}


