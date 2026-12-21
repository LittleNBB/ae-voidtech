package dev.voidcore.upgrade.net;

import java.util.ArrayList;
import java.util.List;

import com.mojang.serialization.Codec;

import dev.voidcore.upgrade.UpgradeNode;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 → 客户端的升级树同步包。
 *
 * <h2>为什么单独一个数据结构，而不是直接发 {@link UpgradeNode}</h2>
 * 用户裁决 §二.2：「本轮不要直接将 {@code UpgradeNode} 的内部实现当成网络协议。」
 *
 * <p>本包传输客户端绘制升级树所需的节点拓扑、启用状态、时代、材料和效果等字段。
 * 节点的 {@code source} 是服务端运行时元数据。</p>
 *
 * <h2>大小约束（用户裁决 §三.4）</h2>
 * 现在 9 个节点，整包几十 KB，远低于 Minecraft 的包上限（2 MiB）。
 * 但**不能留一个没有上限的入口**：{@link #MAX_NODES} 在解码时直接拒绝超限包，
 * 防止未来某个数据包塞进上万个节点把客户端打爆。
 *
 * <p>节点数真的涨到几百以后，再考虑分包 —— 那时改的是本类，
 * 不影响 {@link UpgradeNode} 与 Validator。</p>
 */
public record UpgradeTreeSyncPayload(
        int generation,
        boolean available,
        List<UpgradeNode> nodes,
        List<QueueItemWire> queue,
        String queueAction,
        String pauseReason,
        int queueLimit,
        boolean autoResearchPaused) implements CustomPacketPayload {

    /**
     * 队列项数上限（线格式侧的保护）。
     *
     * <p>服务端的队列上限是 {@code AutoResearch.DEFAULT_MAX_QUEUE_SIZE = 8}，
     * 但手动 {@code add} 没有硬上限。这里给线格式一个宽松但明确的上界：
     * 超过它说明服务端数据异常（或包被构造坏了），拒绝解码而不是尝试分配。</p>
     *
     * <p><b>为什么是 64 而不是 8</b>：手动加队列不受 8 的限制，
     * 而「先拒绝合法数据」比「多传几个」坏得多 —— 玩家会看到整个面板空白。
     * 64 足够容纳任何现实的手动队列，同时把「读到 10 万个项」这种攻击挡住。</p>
     */
    public static final int MAX_QUEUE_ITEMS = 64;

    /**
     * 单包最多接受的节点数。超限视为恶意/损坏包，直接解码失败。
     *
     * <p><b>为什么是 800</b>（2026-11-29 重算，含 {@code effects} 字段）：</p>
     * <p>线格式在 M2-057 Step 2 增加了 {@code effects} 列表，单节点字节数随之上升。
     * {@code UpgradeTreeSyncSizeBudgetTest} 实测最坏单节点为 <b>2496 字节</b>
     * （64 字符 id/前置 ×6、3 个 N-of-M 组、200 字符 note、32 条最长 effect）：</p>
     * <pre>
     *   2496 × 2048 ≈ 5.11 MB   ← 超过 2 MiB 包上限，包根本发不出去
     *   2496 ×  800 ≈ 1.90 MB   ← 安全
     *   2097152 / 2496 ≈ 840    ← 理论上限，取 800 留余量
     * </pre>
     * <p>历史：最早是 4096（最坏 3.49 MB，也已超限），Step 2 之前降到 2048
     * （当时无 effects，最坏 894 字节 → 1.75 MB 合格）。这次因为 effects 再次超限，
     * 降到 800。**Phase 1 再降到 760** —— 见下。</p>
     *
     * <h2>为什么 800 → 760（Phase 1，引入 MULTIPLY_RAW）</h2>
     * <p>新增 {@code multiply_raw} 后，最长的 op 字符串从 9 字符（{@code multiply} /
     * {@code override}）变成 12 字符，每条 effect 多 3 字节。
     * 最坏节点有 32 条 effect → 每节点多 96 字节；
     * 800 节点 × 96 = <b>76,800 字节</b>，把最坏总量从 1.99 MB 推到 2,099,200 字节，
     * <b>超出 2 MiB（2,097,152）2048 字节</b> —— 恰好是「合法但发不出去」的那类故障。</p>
     *
     * <p>{@code UpgradeTreeSyncSizeBudgetTest} 抓到了它（这是那条测试存在的意义）。
     * 修法不是豁免测试，而是<b>按测试自己的指引下调上限</b>：760 × 2624 字节/节点
     * ≈ 1,994,240 字节，留有约 100 KB 余量应对将来再加规则。</p>
     *
     * <p>注意这里<b>不是</b>「为了通过测试而改数字」：真实规模是 9 个节点 1 KB 左右，
     * 760 仍是极宽松的余量（400 个节点已是极大的天赋树）。真要更多节点应<b>分包</b>，
     * 而不是继续抬这个数。</p>
     *
     * <p><b>真实数据规模参考</b>：当前 9 个节点共 1 KB 左右。</p>
     */
    public static final int MAX_NODES = 760;

    /**
     * Payload 类型 id：{@code voidcore:upgrade_tree_sync}（用户裁决 §1：独立于注册表）。
     *
     * <p><b>为什么不用 {@code CustomPacketPayload.createType(String)}</b>：
     * 它内部是 {@code ResourceLocation.withDefaultNamespace(id)}，会落到 {@code minecraft:}
     * 命名空间；而 NeoForge 的 {@code PayloadRegistrar} 明确拒绝注册 {@code minecraft:} 域的
     * 自定义包（"Cannot register payload minecraft:... using the domain minecraft"）。
     * 实机启动时才会暴露，编译与单测都发现不了。必须显式给 {@code voidcore:} 前缀。</p>
     */
    public static final CustomPacketPayload.Type<UpgradeTreeSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                            dev.voidcore.VoidCore.MODID, "upgrade_tree_sync"));

    /**
     * 协议版本 —— <b>本包线格式的唯一真相</b>。
     *
     * <p>与 {@code generation} 是两个概念：{@code generation} 是「数据第几版」，
     * 本值是「协议格式第几版」。格式变了才改这里。</p>
     *
     * <h2>为什么升到 "2"（2026-11-29，Step 2 D3）</h2>
     * <p>线格式在 {@code costs} <b>之后</b>新增了 {@code effects} 字段
     * （{@code NodeEffectWire.writeList}）。这是纯粹的追加 —— 但追加意味着旧客户端
     * 读完 {@code costs} 就把 effects 的字节当成下一个节点的 id 继续读，
     * 整包从此串位、逐字节错开，症状是「解析出一堆不存在的节点」而不是「干脆失败」。
     * 所以字段一变就必须升号。</p>
     *
     * <p>此前本常量与 {@code UpgradeTreeSyncSender.PAYLOAD_VERSION} 是两份独立真相
     * 且值都是 "1"，而只有后者真的传给了 {@code event.registrar(...)} ——
     * 于是本常量成了没人读的死代码。现在发送器直接引用本常量，升号只有一个地方要改。</p>
     *
     * <h2>为什么升到 "3"（Phase 1，引入 MULTIPLY_RAW）</h2>
     * <p>Phase 1 让 {@code op} 字符串多了一个合法值 {@code multiply_raw}（12 字符，
     * 比原最长的 {@code multiply} 多 3 字节），最坏单节点从 2624... 见
     * {@link #MAX_NODES} 的重算说明：上限随之从 800 降到 760。</p>
     *
     * <p><b>为什么这是「格式变更」而不是「纯服务端改动」</b>：
     * <ol>
     *   <li>旧客户端不认识 {@code multiply_raw}，收到含它的节点会把它当
     *       {@code INVALID_OP} 处理 —— 而服务端认为数据合法。两边对同一份数据
     *       得出不同结论，属于典型的「静默语义分叉」；</li>
     *   <li>{@link #MAX_NODES} 是<b>两端共享的契约</b>：服务端按 760 编码、
     *       旧客户端按 800 解码不会出错，但「760/800 之间」的行为无法预期。</li>
     * </ol>
     * 升号让 NeoForge 在握手阶段就拒绝不一致的客户端（见下），
     * 而不是等玩家点开升级树才发现某个节点点了没反应。</p>
     *
     * <h2>为什么升到 "4"（Phase 3，退役 max_level）</h2>
     * <p>节点的线格式<b>删除</b>了 {@code max_level} 字段。这是比追加更危险的一类改动：
     * 旧客户端会少读一个 varint，之后所有字段整体前移，
     * 症状与 M2-045 那次「VarInt too big」同源 —— 进世界时崩溃或解析出一堆不存在的节点。</p>
     *
     * <p>升号让 NeoForge 在握手阶段就拒绝不一致的客户端（见下），
     * 而不是等玩家点开升级树才发现某个节点点了没反应。</p>
     *
     * <h2>为什么升到 "5"（队列 GUI，2026-12-03）</h2>
     * <p>在 {@code nodes} <b>之后</b>追加了队列段：{@code queue} 列表、
     * {@code queueAction}、{@code pauseReason}、{@code queueLimit}。
     * 这是纯追加，但同样必须升号 —— 旧客户端读完 {@code nodes} 就把队列段的字节
     * 当成「包结束」，于是它收到的是一份<b>看起来完全正常但没有队列</b>的数据，
     * 玩家看到的是「队列面板永远是空的」而不是「连接被拒绝」。
     * 那种症状最难排查，因为它像业务 bug 而不像协议问题。</p>
     *
     * <h2>为什么升到 "6"（自动研究暂停标志，2026-12-04）</h2>
     * <p>在 {@code queueLimit} 之后追加 {@code autoResearchPaused}（一个 bool）。</p>
     *
     * <p><b>为什么必须让客户端知道它</b>：玩家执行 {@code queue clear} 之后，
     * 队列变空且自动研究暂停。若客户端收不到这个标志，面板只会显示「队列为空」——
     * 而玩家会以为「系统马上就又会填满」（那正是他遇到的问题）。
     * 看不到「已暂停」这三个字，他的操作就像是没生效。</p>
     *
     * <h2>为什么升到 "8"（多方块结构状态，2026-12-05）</h2>
     * <p>{@link dev.voidcore.menu.CoreStatus} 的<b>数据槽</b>（不是本包）追加了两个多方块结构报告
     * 与一个量子链接状态：8 → 19 槽。数据槽走的是 NeoForge 的
     * {@code AdvancedContainerSetDataPayload}，与本包是两条独立通道；<b>升号的理由不是字节串位</b>，
     * 而是「两端对同一份读数的解释必须同一版」：</p>
     * <ol>
     *   <li>旧客户端的 {@code CoreStatus} 只有 8 个槽，它会忽略多出来的 11 个槽 ——
     *       界面不崩，但<b>永远看不到结构状态</b>，玩家会以为球体没建好；</li>
     *   <li>{@code FormationState} 与 {@code QuantumLinkState} 的 <b>ordinal 就是线协议</b>。
     *       任一枚举在后续版本里插入一个成员（例如给环加一个中间态），
     *       旧客户端就会把新状态 id 显示成另一个既有状态的文案 —— 那是静默的语义分叉，
     *       比解析失败难查得多。</li>
     * </ol>
     * <p>升号让 NeoForge 在握手阶段就拒绝版本不一致的客户端（见下），而不是让玩家
     * 对着一个「状态永远检测中」的界面猜原因。</p>
     *
     * <h2>版本不一致时框架会拒绝连接（无需自写兼容层）</h2>
     * <p>NeoForge 在握手阶段协商通道版本：{@code NetworkComponentNegotiator} 发现
     * 两端版本字符串不等就判定协商失败（{@code version.mismatch}），下发
     * {@code ModdedNetworkSetupFailedPayload} 并断开连接。所以旧客户端<b>不会</b>
     * 读到错位的数据 —— 它在世界加载前就被挡在门外了。这也是本模组不需要
     * 「按版本分支解码」的原因：版本号本身就是拒绝条件。</p>
     *
     * <p>协议 9 在同一通道注册 {@link dev.voidcore.structure.MaterialPreviewPayload}，
     * 并在节点的排除前置列表后同步一字节 {@code enabled}。</p>
     *
     * <h2>为什么升到 "10"（虚境编织环）</h2>
     * <p>{@link dev.voidcore.menu.CoreStatus} 的数据槽<b>再</b>追加一份结构报告：
     * 19 → 24 槽（虚境编织环 = 期望方块 + xyz + 状态 id 共 5 个槽，追加在量子链接槽之后、
     * 连接状态槽之前 —— 既有下标一个都没动）。同一次改动里，建造目标编码从
     * {@code 1/2} 扩到 {@code 1/2/3}，按钮 id 从 {@code 0..4} 扩到 {@code 0..6}。</p>
     * <p>升号理由与 "8" 完全同构，但更硬：旧客户端只认 19 个槽，它会<b>忽略</b>多出来的
     * 编织环报告 —— 界面不崩，但玩家新建成的第二个环永远显示「检测中」；
     * 而目标编码 3 在旧客户端走的是「非 2 即球体」的兜底，于是编织环的材料清单会被
     * 画在球体标题下。两条都是静默的语义分叉，只能靠握手期拒绝版本不一致的客户端来根治。</p>
     *
     * <h2>为什么升到 "11"（编织进度 / 结晶返还 / 领取结晶）</h2>
     * <p>{@link dev.voidcore.menu.CoreStatus} 的数据槽<b>再</b>追加四个读数：
     * 24 → 29 槽（编织环已投入、满进度目标、结晶返还百分比、待入库结晶高/低 32 位，
     * 追加在编织环报告之后、连接状态槽之前 —— 既有下标一个都没动）。同一次改动里，
     * 只读状态页多了「领取结晶」按钮（id 200），状态页面板 216 → 236。</p>
     * <p>升号理由仍同构：旧客户端只认 24 个槽，它会<b>忽略</b>多出来的五个读数 ——
     * 界面不崩，但编织进度条永远不动、结晶返还那一行永远不出现，玩家会以为
     * 「材料投进去没起作用」。这又是静默的语义分叉，只能靠握手期拒绝版本不一致的客户端。</p>
     *
     * <h2>版本 12：SERVER 配置编织加成同步</h2>
     * <p>CoreStatus 从 29 增至 31 槽，同步服务端权威 weavingContactBonus；客户端升级预览
     * 读取该同步值，避免与本机配置分叉，因此旧版本客户端需在握手时拒绝。</p>
     */
    // 版本 13：CoreStatus 31→32，槽 30 为准入确认（0 = 未确认/未同步），连接态最后。
    // 旧客户端会错读建造块起点，必须在共享 registrar 握手期拒绝。
    public static final String PROTOCOL_VERSION = "13";

    // -----------------------------------------------------------------------
    // 单个节点的线格式
    // -----------------------------------------------------------------------

    /**
     * 节点的线格式：只包含客户端画树需要的字段。
     *
     * <p>用固定顺序手写而不是 {@code StreamCodec.composite}：字段有 14 个，
     * composite 的泛型嵌套会非常难读，而手写的顺序是显式的、改起来一目了然。</p>
     */
    private static final StreamCodec<ByteBuf, UpgradeNode> NODE_CODEC =
            new StreamCodec<>() {
                @Override
                public UpgradeNode decode(ByteBuf buf) {
                    String id = ByteBufCodecs.STRING_UTF8.decode(buf);
                    int layer = ByteBufCodecs.VAR_INT.decode(buf);
                    UpgradeNode.Kind kind = UpgradeNode.Kind.fromId(ByteBufCodecs.STRING_UTF8.decode(buf));
                    UpgradeNode.Role role = UpgradeNode.Role.fromId(ByteBufCodecs.STRING_UTF8.decode(buf));
                    UpgradeNode.Pacing pacing = UpgradeNode.Pacing.fromId(ByteBufCodecs.STRING_UTF8.decode(buf));

                    List<String> all = ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()).decode(buf);
                    List<String> any = ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()).decode(buf);

                    int groupCount = ByteBufCodecs.VAR_INT.decode(buf);
                    List<UpgradeNode.PrereqGroup> groups = new ArrayList<>(groupCount);
                    for (int i = 0; i < groupCount; i++) {
                        List<String> groupNodes =
                                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()).decode(buf);
                        int minRequired = ByteBufCodecs.VAR_INT.decode(buf);
                        groups.add(new UpgradeNode.PrereqGroup(groupNodes, minRequired));
                    }


                    List<String> not = ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()).decode(buf);
                    boolean enabled = buf.readBoolean();
                    // Phase 3：max_level 已删除，此处不再读（顺序见 encode 侧注释）。
                    boolean eraPresent = buf.readBoolean();
                    Integer era = eraPresent ? ByteBufCodecs.VAR_INT.decode(buf) : null;
                    String eraEntry = ByteBufCodecs.STRING_UTF8.decode(buf);
                    if (eraEntry.isEmpty()) {
                        eraEntry = null;
                    }
                    String note = ByteBufCodecs.STRING_UTF8.decode(buf);
                    // M2-043：成本随节点下发（与 UpgradeNodeCodec 共用同一套字节布局）
                    java.util.List<dev.voidcore.logic.CostSpec> costs =
                            CostSpecFriendlyBufCodec.readList(asFriendly(buf));
                    // Step 2：效果随节点下发。**必须紧跟 costs**，与 UpgradeNodeCodec
                    // 的 STREAM_CODEC 逐字节一致 —— 两处顺序不同会让客户端解出乱码，
                    // 且只在真实联机时暴露（M2-045 已经踩过一次这个坑）。
                    java.util.List<dev.voidcore.modifier.NodeEffect> effects =
                            dev.voidcore.upgrade.net.NodeEffectWire.readList(asFriendly(buf));
                    // M2-060：category 紧跟 effects（与 UpgradeNodeCodec.STREAM_CODEC
                    // 逐字节同序；两处不一致只在真实联机时暴露，M2-045 已踩过）
                    String categoryRaw = asFriendly(buf).readBoolean()
                            ? asFriendly(buf).readUtf() : null;
                    return new UpgradeNode(id, layer, kind, role, pacing,
                            all, any, groups, not,
                            costs, enabled, era, eraEntry, note, "builtin", effects, categoryRaw);
                }

                @Override
                public void encode(ByteBuf buf, UpgradeNode node) {
                    ByteBufCodecs.STRING_UTF8.encode(buf, node.id());
                    ByteBufCodecs.VAR_INT.encode(buf, node.layer());
                    ByteBufCodecs.STRING_UTF8.encode(buf, node.kind().id());
                    ByteBufCodecs.STRING_UTF8.encode(buf, node.role().id());
                    ByteBufCodecs.STRING_UTF8.encode(buf, node.pacing().id());

                    ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()).encode(buf, node.all());
                    ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()).encode(buf, node.any());

                    ByteBufCodecs.VAR_INT.encode(buf, node.groups().size());
                    for (UpgradeNode.PrereqGroup group : node.groups()) {
                        ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list())
                                .encode(buf, group.nodes());
                        ByteBufCodecs.VAR_INT.encode(buf, group.minRequired());
                    }

                    // M2-045: notNodes must come AFTER groups. UpgradeNodeCodec orders
                    // all/any/groups/not; this class had all/any/not/groups - the two
                    // layouts never agreed, and nothing showed it until real data was
                    // sent. Live client died with 'VarInt too big' on entering a world.
                    ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()).encode(buf, node.notNodes());
                    buf.writeBoolean(node.enabled());

                    // Phase 3：max_level 已从线格式删除（节点一次可买）。
                    // ⚠ 必须与 UpgradeNodeCodec.STREAM_CODEC 的读写顺序**逐字节一致** ——
                    // 这两处不一致会直接导致「服务端算对了、客户端显示了别的」，
                    // 且只在真实联机时才暴露（M2-045 就是这么炸过一次）。
                    buf.writeBoolean(node.era() != null);
                    if (node.era() != null) {
                        ByteBufCodecs.VAR_INT.encode(buf, node.era());
                    }
                    ByteBufCodecs.STRING_UTF8.encode(
                            buf, node.eraEntry() == null ? "" : node.eraEntry());
                    ByteBufCodecs.STRING_UTF8.encode(buf, node.note());
                    // M2-043：成本必须在 note 之后写，与 decode 顺序严格一致
                    CostSpecFriendlyBufCodec.writeList(asFriendly(buf), node.costs());
                    // Step 2：效果紧跟 costs（与 decode 顺序严格一致，也与
                    // UpgradeNodeCodec.STREAM_CODEC 的写入位置一致）
                    dev.voidcore.upgrade.net.NodeEffectWire.writeList(asFriendly(buf), node.effects());
                    // M2-060：category 紧跟 effects（顺序与 decode 严格一致，
                    // 也与 UpgradeNodeCodec.STREAM_CODEC 的写入位置一致）
                    asFriendly(buf).writeBoolean(node.categoryRaw() != null);
                    if (node.categoryRaw() != null) {
                        asFriendly(buf).writeUtf(node.categoryRaw());
                    }
                }
            };


    /**
     * 把裸 {@code ByteBuf} 视作 {@code FriendlyByteBuf}。
     *
     * <p>整包 codec 的泛型是 {@code ByteBuf}，但 {@code CostSpec} 的读写
     * 用的是 {@code FriendlyByteBuf} 的 writeVarInt/writeUtf。两者操作同一段字节，
     * 类型上需要一次显式转换。</p>
     */
    private static net.minecraft.network.FriendlyByteBuf asFriendly(ByteBuf buf) {
        if (buf instanceof net.minecraft.network.FriendlyByteBuf friendly) {
            return friendly;
        }
        throw new IllegalStateException(
                "voidcore: 成本编解码需要 FriendlyByteBuf，实际收到 "
                        + buf.getClass().getName());
    }
    // -----------------------------------------------------------------------
    // 整包 Codec
    // -----------------------------------------------------------------------

    /**
     * 整包编解码。
     *
     * <p><b>为什么不用 {@code StreamCodec.composite}：</b>需要校验节点数上限
     * （{@link #MAX_NODES}），而 composite 的第四个参数是纯工厂、拿不到「先验证再构造」的机会。
     * 手写 decode 能在构造前直接抛错。</p>
     */
    public static final StreamCodec<ByteBuf, UpgradeTreeSyncPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public UpgradeTreeSyncPayload decode(ByteBuf buf) {
                    int generation = ByteBufCodecs.VAR_INT.decode(buf);
                    boolean available = buf.readBoolean();

                    int count = ByteBufCodecs.VAR_INT.decode(buf);
                    // 上限保护：拒绝超限包而不是尝试分配 —— 这是「不留没有大小约束的入口」（§三.4）
                    if (count < 0 || count > MAX_NODES) {
                        throw new IllegalArgumentException(
                                "升级树同步包节点数非法：" + count + "（上限 " + MAX_NODES + "）");
                    }

                    List<UpgradeNode> nodes = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        nodes.add(NODE_CODEC.decode(buf));
                    }

                    // ---- 队列段（PROTOCOL_VERSION 4 新增，必须在 nodes 之后读写）----
                    int queueCount = ByteBufCodecs.VAR_INT.decode(buf);
                    if (queueCount < 0 || queueCount > MAX_QUEUE_ITEMS) {
                        throw new IllegalArgumentException(
                                "队列同步项数非法：" + queueCount + "（上限 " + MAX_QUEUE_ITEMS + "）");
                    }
                    List<QueueItemWire> queue = new ArrayList<>(queueCount);
                    for (int i = 0; i < queueCount; i++) {
                        queue.add(QueueItemWire.STREAM_CODEC.decode(buf));
                    }
                    String queueAction = ByteBufCodecs.STRING_UTF8.decode(buf);
                    String pauseReason = ByteBufCodecs.STRING_UTF8.decode(buf);
                    int queueLimit = ByteBufCodecs.VAR_INT.decode(buf);
                    boolean autoPaused = ByteBufCodecs.BOOL.decode(buf);

                    return new UpgradeTreeSyncPayload(generation, available, List.copyOf(nodes),
                            List.copyOf(queue), queueAction, pauseReason, queueLimit, autoPaused);
                }

                @Override
                public void encode(ByteBuf buf, UpgradeTreeSyncPayload payload) {
                    ByteBufCodecs.VAR_INT.encode(buf, payload.generation());
                    buf.writeBoolean(payload.available());

                    List<UpgradeNode> nodes = payload.nodes();
                    if (nodes.size() > MAX_NODES) {
                        // 编码侧也拦一次：宁可日志里报错，也不要发出对端一定解不开的包
                        throw new IllegalArgumentException(
                                "升级树同步包节点数超限：" + nodes.size() + "（上限 " + MAX_NODES + "）");
                    }
                    ByteBufCodecs.VAR_INT.encode(buf, nodes.size());
                    for (UpgradeNode node : nodes) {
                        NODE_CODEC.encode(buf, node);
                    }

                    // ---- 队列段 ----
                    List<QueueItemWire> queue = payload.queue();
                    if (queue.size() > MAX_QUEUE_ITEMS) {
                        throw new IllegalArgumentException(
                                "队列同步项数超限：" + queue.size() + "（上限 " + MAX_QUEUE_ITEMS + "）");
                    }
                    ByteBufCodecs.VAR_INT.encode(buf, queue.size());
                    for (QueueItemWire item : queue) {
                        QueueItemWire.STREAM_CODEC.encode(buf, item);
                    }
                    ByteBufCodecs.STRING_UTF8.encode(buf, payload.queueAction());
                    ByteBufCodecs.STRING_UTF8.encode(buf, payload.pauseReason());
                    ByteBufCodecs.VAR_INT.encode(buf, payload.queueLimit());
                    ByteBufCodecs.BOOL.encode(buf, payload.autoResearchPaused());
                }
            };

    public UpgradeTreeSyncPayload {
        nodes = nodes == null ? List.of() : List.copyOf(nodes);
        queue = queue == null ? List.of() : List.copyOf(queue);
        queueAction = queueAction == null ? "" : queueAction;
        pauseReason = pauseReason == null ? "" : pauseReason;
    }

    /** 构造一个「服务器没有可用升级树」的包（用户裁决 §1：不能伪装成空树）。 */
    public static UpgradeTreeSyncPayload unavailable(int generation) {
        return new UpgradeTreeSyncPayload(generation, false, List.of(),
                List.of(), "", "", 0, false);
    }

    /** 构造一个正常快照包（不带队列数据 —— 仅测试与旧调用点用）。 */
    public static UpgradeTreeSyncPayload of(int generation, List<UpgradeNode> nodes) {
        return new UpgradeTreeSyncPayload(generation, true, nodes, List.of(), "", "", 0, false);
    }

    /** 构造一个带队列数据的完整包（不含暂停标志 —— 仅测试用）。 */
    public static UpgradeTreeSyncPayload of(int generation, List<UpgradeNode> nodes,
                                            List<QueueItemWire> queue, String queueAction,
                                            String pauseReason, int queueLimit) {
        return new UpgradeTreeSyncPayload(generation, true, nodes, queue, queueAction,
                pauseReason, queueLimit, false);
    }

    /** 构造一个带队列数据与暂停标志的完整包（生产路径用）。 */
    public static UpgradeTreeSyncPayload of(int generation, List<UpgradeNode> nodes,
                                            List<QueueItemWire> queue, String queueAction,
                                            String pauseReason, int queueLimit,
                                            boolean autoResearchPaused) {
        return new UpgradeTreeSyncPayload(generation, true, nodes, queue, queueAction,
                pauseReason, queueLimit, autoResearchPaused);
    }

    /**
     * 队列可见内容 + 本轮动作 + 暂停原因的<b>指纹</b>，用于「变了才发包」的比对。
     *
     * <p><b>为什么需要它</b>：队列状态每 20 tick 重算一次（材料可能自己到齐），
     * 若只在「玩家操作时」同步，面板会一直显示「缺材料」而实际早就够了。
     * 而每 20 tick 无脑发包又会在玩家挂机时持续占流量。</p>
     *
     * <p><b>覆盖范围（用户裁决逐条对应）</b>：状态、缺口及数量、阻塞原因、
     * 探测进度、活动/待删除状态、本轮动作、暂停原因。<b>不含</b> {@code sequence} ——
     * 顺序变化必然导致 {@code queue} 列表的内容顺序变化，而已有字段的拼接
     * 对顺序敏感（列表是按序列化顺序拼的），所以它被间接覆盖了。</p>
     *
     * <p>刻意不含 {@code generation}：那是升级树的版本，变化时有专门的广播路径。</p>
     *
     * @return 可直接用 {@code equals} 比对的字符串
     */
    public String queueFingerprint() {
        // 全部规则搬到纯 JDK 的 QueueFingerprint —— 本 record 实现 CustomPacketPayload
        // （MC 类型），若规则留在这里就永远进不了零 MC 的 test 源集，
        // 而「漏掉某类变化导致永不重发」恰恰只能靠测试抓。
        List<dev.voidcore.upgrade.queue.QueueFingerprint.Item> items = new ArrayList<>(queue.size());
        for (QueueItemWire item : queue) {
            List<dev.voidcore.upgrade.queue.QueueFingerprint.Gap> gaps =
                    new ArrayList<>(item.gaps().size());
            for (QueueItemWire.GapWire gap : item.gaps()) {
                gaps.add(new dev.voidcore.upgrade.queue.QueueFingerprint.Gap(
                        gap.itemId(), gap.amount()));
            }
            items.add(new dev.voidcore.upgrade.queue.QueueFingerprint.Item(
                    item.nodeId(), item.status(), item.reasonText(),
                    item.probesDone(), item.probesRequired(), item.inFlight(),
                    item.gapOverflow(), gaps));
        }
        return dev.voidcore.upgrade.queue.QueueFingerprint.of(
                items, queueAction, pauseReason, queueLimit, autoResearchPaused);
    }

    @Override
    public CustomPacketPayload.Type<UpgradeTreeSyncPayload> type() {
        return TYPE;
    }

    /**
     * 协议 id（供日志与调试）。
     *
     * <p>刻意**不**复用原来的 {@code ResourceKey<Registry<...>>}：
     * registry 已经取消，那个键表达的是「注册表身份」，用它当包 id 会把两个概念混在一起
     * （用户裁决 §1 明确要求分开）。</p>
     */
    public static ResourceLocation id() {
        return TYPE.id();
    }
}

