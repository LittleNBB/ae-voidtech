package dev.voidcore.upgrade.queue.craft;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护 {@link CraftPersistCodec} + {@link MapTagNode} 组成的<b>存档往返</b>契约。
 *
 * <h2>这个测试守护什么</h2>
 * <ol>
 *   <li><b>重启后「哪张单还在飞」必须判对</b>。判错的方向只有两个，两边都是资产损失：
 *       把还在跑的判成结束 → 队列静默跳过一整次升级且无痕迹；
 *       把结束的判成还在跑 → 队列永久卡在一张不存在的单上。</li>
 *   <li><b>损坏的 link 绝不能被解释成 DONE</b>。推断失败为成功是本模块最坏的一类错误。</li>
 *   <li><b>ORPHANED 的诊断信息跨重启不丢</b>，否则玩家的「需要你处理」提示每次重启消失一次，
 *       而队列仍然卡着。</li>
 *   <li><b>逐条容错</b>：一条坏记录不得让整批单丢失，也不得让整批被静默吞掉。</li>
 * </ol>
 *
 * <h2>它替代了什么，又没能替代什么（重要）</h2>
 * <p>在这层抽象出现之前，「存档往返」只能靠<b>实机验证</b>：直接写 {@code CompoundTag}
 * 意味着 MC 类型进不了 {@code test} 源集（项目硬约束，{@code build.gradle} 有注释记为
 * 踩过两次的坑）。所以本类把原来必须开游戏才能确认的东西 —— 键名、缺键默认值、
 * 类型不符的降级、逐字段校验、空/缺 link 的判定、状态位只落 ORPHANED 这条规则 ——
 * 全部变成几十毫秒可重跑的断言。</p>
 *
 * <p><b>但它不能证明 MC 侧的适配正确。</b>{@code CoreCraftingRequester.CompoundTagNode}
 * 每个方法都是一行转发，仍有一整类问题只存在于那一层，本测试<b>验收不到</b>：</p>
 * <ul>
 *   <li>{@code putUUID} 写出的是 INT_ARRAY，而 AE2 的 link NBT 用的是什么类型；</li>
 *   <li>NBT 的布尔其实是 BYTE，{@code contains(key, TAG_BYTE)} 与 {@code getBoolean} 的配合；</li>
 *   <li>{@code ListTag} 的元素类型混装（COMPOUND 列表里混入别类型时 {@code getList} 的行为）；</li>
 *   <li>真实 {@code ICraftingLink#writeToNBT} 写出的 5 个键能否被
 *       {@code StorageHelper.loadCraftingLink} 读回（本层的 {@link CraftPersistCodec}
 *       刻意<b>不</b>解析 link 内容，只判「在不在」）。</li>
 * </ul>
 * <p>这些仍必须实机验证，且本测试的通过<b>不得</b>被当成「存档功能已验收」。</p>
 *
 * <p><b>零 Minecraft / AE2 依赖</b>：只碰 {@code java.util.*}、JUnit、
 * {@code dev.voidcore.upgrade.queue.craft.*}。存档形状由 {@link MapTagNode} 在内存里构造。</p>
 */
class CraftPersistCodecTest {

    private static final String IRON = "minecraft:iron_ingot";
    private static final String GOLD = "minecraft:gold_ingot";
    private static final String DIAMOND = "minecraft:diamond";
    private static final String NODE_ID = "node-queue-1";

    // =====================================================================================
    // A. 合成单状态往返
    // =====================================================================================

    @Nested
    @DisplayName("A. 状态往返：盘上只落 ORPHANED，其余一律加载成 UNKNOWN")
    class StateRoundTrip {

        @Test
        @DisplayName("SUBMITTED → UNKNOWN，仍然占槽")
        void submittedBecomesUnknown() {
            UUID craftId = UUID.randomUUID();
            CraftTicket saved = CraftTicket.submitted(craftId, NODE_ID, IRON, 16L);
            assertTrue(saved.state().isActive(), "前提：SUBMITTED 在内存里是活跃状态");

            CraftTicket restored = roundTripTicket(saved).ticket();

            assertEquals(CraftTicketState.UNKNOWN, restored.state(),
                    "SUBMITTED 不落盘：盘上的「已提交」只是保存那一刻的快照，"
                            + "而 nexus 不持久化 —— 恢复后必须由 AE2 重新给结论");
            assertFieldsIntact(restored, craftId, NODE_ID, IRON, 16L);
            assertFalse(restored.cancelRequested(), "没点过取消的单不许凭空带上取消意图");
            assertNoTerminalTicket(roundTripTicket(saved));
            assertStillOccupiesSlot(restored);
        }

        @Test
        @DisplayName("CANCEL_REQUESTED → UNKNOWN，但 cancelRequested 保留，仍然占槽")
        void cancelRequestedBecomesUnknownButKeepsFlag() {
            UUID craftId = UUID.randomUUID();
            CraftTicket saved = CraftTicket.submitted(craftId, NODE_ID, IRON, 16L).requestCancel();
            assertEquals(CraftTicketState.CANCEL_REQUESTED, saved.state(), "前提");

            CraftTicket restored = roundTripTicket(saved).ticket();

            assertEquals(CraftTicketState.UNKNOWN, restored.state(),
                    "取消中的状态不落盘：还没收到 AE2 的权威结论，恢复后只能是不确定");
            assertTrue(restored.cancelRequested(),
                    "「玩家点过取消」必须跨重启保留 —— 丢了等于让玩家点了一次完全没生效的按钮，"
                            + "而状态恰好会在恢复时被重算成 UNKNOWN，所以这两个字段不能合并");
            assertFieldsIntact(restored, craftId, NODE_ID, IRON, 16L);
            assertStillOccupiesSlot(restored);
        }

        @Test
        @DisplayName("UNKNOWN → UNKNOWN，仍然占槽（恢复的常规落点）")
        void unknownStaysUnknown() {
            UUID craftId = UUID.randomUUID();
            CraftTicket saved = CraftTicket.submitted(craftId, NODE_ID, IRON, 16L)
                    .withState(CraftTicketState.UNKNOWN);

            CraftTicket restored = roundTripTicket(saved).ticket();

            assertEquals(CraftTicketState.UNKNOWN, restored.state(), "UNKNOWN 是幂等的");
            assertFieldsIntact(restored, craftId, NODE_ID, IRON, 16L);
            assertStillOccupiesSlot(restored);
        }

        @Test
        @DisplayName("ORPHANED → ORPHANED（跨重启保留），仍然占槽")
        void orphanedSurvivesRestart() {
            UUID craftId = UUID.randomUUID();
            CraftTicket saved = CraftTicket.submitted(craftId, NODE_ID, IRON, 16L)
                    .withState(CraftTicketState.ORPHANED);

            CraftTicket restored = roundTripTicket(saved).ticket();

            assertEquals(CraftTicketState.ORPHANED, restored.state(),
                    "ORPHANED 是唯一必须落盘的状态：它是「已经诊断过、查不到结论、等玩家处理」，"
                            + "降级成 UNKNOWN 会让待处理提示每次重启消失一次，而队列仍然卡着");
            assertFieldsIntact(restored, craftId, NODE_ID, IRON, 16L);
            assertStillOccupiesSlot(restored);
        }

        @Test
        @DisplayName("DONE → 加载成 UNKNOWN（不是 DONE！）：盘上不落终局位")
        void doneBecomesUnknownAfterRestart() {
            UUID craftId = UUID.randomUUID();
            CraftTicket saved = CraftTicket.submitted(craftId, NODE_ID, IRON, 16L)
                    .withState(CraftTicketState.DONE);
            assertFalse(saved.occupiesSlot(), "前提：内存里的 DONE 不占槽");

            MapTagNode parent = root();
            CraftPersistCodec.encodeTicket(parent, 0, linkTag(craftId, true, false), saved);

            // 机械原因：encodeTicket 只在 state == ORPHANED 时写状态位，DONE 什么都不写。
            TagNode encoded = parent.getList(CraftPersistCodec.K_TICKETS).get(0);
            assertFalse(encoded.has(CraftPersistCodec.K_STATE_ORPHANED),
                    "前提：DONE 不落任何状态位 —— 所以「加载后是 UNKNOWN」不是解码器的偏好，"
                            + "而是「盘上根本没有这个信息」的必然结果");

            CraftTicket restored = decodeSingle(parent).ticket();

            // 【骗局警告】这张表的直觉预期是「DONE 存进去、DONE 读回来」，但代码不是这样。
            // 而这不是缺陷，是刻意的：盘上的终局是保存瞬间的快照（AE2 的 CraftingLink#writeToNBT
            // 写的是当时的值，且它挂的 nexus 不持久化），所以「存档里写着 DONE」既可能太早
            // （区块卸载期间才完成）也可能被改写。**盘上终局不落盘，必须由 AE2 重判。**
            assertEquals(CraftTicketState.UNKNOWN, restored.state(),
                    "终局不落盘：读回来必须是不确定，等 AE2 给权威结论。"
                            + "若这里读回 DONE，一张其实还在跑的单就会被当成跑完了，队列跳过这次升级");
            assertFieldsIntact(restored, craftId, NODE_ID, IRON, 16L);
            // 于是它占槽：宁可挡着等 AE2 重判，也不能放一个「其实还在跑」的槽出去。
            assertStillOccupiesSlot(restored);
        }

        @Test
        @DisplayName("CANCELED → 加载成 UNKNOWN（不是 CANCELED），原因同 DONE")
        void canceledBecomesUnknownAfterRestart() {
            UUID craftId = UUID.randomUUID();
            CraftTicket saved = CraftTicket.submitted(craftId, NODE_ID, IRON, 16L)
                    .withState(CraftTicketState.CANCELED);
            assertFalse(saved.occupiesSlot(), "前提：内存里的 CANCELED 不占槽");

            MapTagNode parent = root();
            CraftPersistCodec.encodeTicket(parent, 0, linkTag(craftId, false, true), saved);
            CraftTicket restored = decodeSingle(parent).ticket();

            assertEquals(CraftTicketState.UNKNOWN, restored.state(),
                    "取消终局同样不落盘：CANCELED 之后 CPU 的 storeItems 是「稍后的 tick」才 dump 回网络，"
                            + "材料是否真的退回只能由 AE2 说；盘上写 CANCELED 会伪造一个结论");
            assertFieldsIntact(restored, craftId, NODE_ID, IRON, 16L);
            assertFalse(restored.cancelRequested(),
                    "这里刻意只测「AE2 确认取消」而不带取消意图：两者是不同字段，别混在一起断言");
            assertStillOccupiesSlot(restored);
        }
    }

    // =====================================================================================
    // B. 损坏的 link
    // =====================================================================================

    @Nested
    @DisplayName("B. 损坏的 link 绝不能被解释成 DONE")
    class BrokenLink {

        @Test
        @DisplayName("link 子节点缺失 → 该条 dropped，且没有 DONE")
        void missingLinkIsDropped() {
            MapTagNode parent = root();
            soundEntry(parent, 0, UUID.randomUUID());
            MapTagNode entry = (MapTagNode) parent.getList(CraftPersistCodec.K_TICKETS).get(0);
            entry.remove(CraftPersistCodec.K_LINK);   // 结构上彻底没有 link

            CraftPersistCodec.DecodeResult result = CraftPersistCodec.decodeTickets(parent);

            assertTrue(result.tickets().isEmpty(),
                    "缺 link 的记录必须丢弃：link 读不出来不等于任务已结束，"
                            + "凭空恢复一张没有 link 的单只会让队列永久卡住");
            assertEquals(1, result.dropped().size(), "必须报告出来 —— 静默吞掉会让玩家以为单还在");
            assertEquals(0, result.dropped().get(0).index(), "下标要指回原位置，否则日志无法定位坏条目");
            assertTrue(result.dropped().get(0).reason().contains("link"),
                    "原因必须提到 link，否则运维看到「已丢弃」也不知道该去查哪一段存档");
            assertNoTerminalTicket(result);
        }

        @Test
        @DisplayName("link 子节点存在但是空 compound → 同样 dropped（hasNonEmptyChild 为 false）")
        void emptyLinkIsDropped() {
            MapTagNode parent = root();
            TagNode entry = parent.listEntry(CraftPersistCodec.K_TICKETS, 0);
            entry.child(CraftPersistCodec.K_LINK);   // 建了子节点但一个键都没写
            entry.putUuid(CraftPersistCodec.K_CRAFT_ID, UUID.randomUUID());
            entry.putString(CraftPersistCodec.K_NODE_ID, NODE_ID);
            entry.putString(CraftPersistCodec.K_ITEM_ID, IRON);
            entry.putLong(CraftPersistCodec.K_AMOUNT, 16L);

            CraftPersistCodec.DecodeResult result = CraftPersistCodec.decodeTickets(parent);

            assertTrue(result.tickets().isEmpty(),
                    "空 compound 与「不存在」等价：空 link 交给 StorageHelper.loadCraftingLink 会抛"
                            + "IllegalStateException（缺 req），所以在结构层就判成「没有」");
            assertEquals(1, result.dropped().size(), "「存在但是空的 link」必须与缺失一样被报告");
            assertTrue(result.dropped().get(0).reason().contains("link"), "原因同样要提到 link");
            assertNoTerminalTicket(result);
        }

        @Test
        @DisplayName("link 自己写着 done=true，但 sidecar 坏了 → 仍然丢弃，不产出 DONE")
        void linkClaimingDoneNeverProducesDoneTicket() {
            MapTagNode parent = root();
            UUID craftId = UUID.randomUUID();
            TagNode entry = parent.listEntry(CraftPersistCodec.K_TICKETS, 0);
            copyLink(entry, craftId, true, false);        // AE2 的 link NBT 里 done=true
            entry.putUuid(CraftPersistCodec.K_CRAFT_ID, craftId);
            entry.putString(CraftPersistCodec.K_NODE_ID, "   ");   // 坏：nodeId 空白
            entry.putString(CraftPersistCodec.K_ITEM_ID, IRON);
            entry.putLong(CraftPersistCodec.K_AMOUNT, 16L);

            CraftPersistCodec.DecodeResult result = CraftPersistCodec.decodeTickets(parent);

            assertTrue(result.tickets().isEmpty(), "侧车坏了就是坏记录，不该因为 link 自称完成而网开一面");
            assertTrue(result.dropped().get(0).reason().contains("nodeId"), "原因要指向真正坏掉的字段");
            // 这是本组最重要的一条：编解码层压根不读 link 的 done/canceled。
            assertNoTerminalTicket(result);
        }
    }

    // =====================================================================================
    // C. 其它损坏字段
    // =====================================================================================

    @Nested
    @DisplayName("C. 其它损坏字段：逐条容错，坏的不连累好的")
    class BrokenFields {

        @Test
        @DisplayName("缺 craftId → dropped（它是唯一的稳定身份）")
        void missingCraftIdIsDropped() {
            MapTagNode parent = root();
            MapTagNode entry = (MapTagNode) soundEntry(parent, 0, UUID.randomUUID());
            entry.remove(CraftPersistCodec.K_CRAFT_ID);

            CraftPersistCodec.DecodeResult result = CraftPersistCodec.decodeTickets(parent);

            assertTrue(result.tickets().isEmpty(),
                    "没有 craftId 就无法在 AE2 侧认领这张单，恢复它只是造一个永不结束的占槽项");
            assertTrue(result.dropped().get(0).reason().contains("craftId"), "原因要可 grep");
            assertNoTerminalTicket(result);
        }

        @Test
        @DisplayName("nodeId 空白 → dropped（不知道这一单属于哪个队列项）")
        void blankNodeIdIsDropped() {
            MapTagNode parent = root();
            brokenEntry(parent, 0, UUID.randomUUID(), "  \t ", IRON, 16L);

            CraftPersistCodec.DecodeResult result = CraftPersistCodec.decodeTickets(parent);

            assertTrue(result.tickets().isEmpty(),
                    "nodeId 空白的单完成时不知道要推进队列里哪一项；放行它等于让某个节点永远等不到产物");
            assertTrue(result.dropped().get(0).reason().contains("nodeId"), "原因要指向 nodeId");
        }

        @Test
        @DisplayName("itemId 空白 → dropped")
        void blankItemIdIsDropped() {
            MapTagNode parent = root();
            brokenEntry(parent, 0, UUID.randomUUID(), NODE_ID, " ", 16L);

            CraftPersistCodec.DecodeResult result = CraftPersistCodec.decodeTickets(parent);

            assertTrue(result.tickets().isEmpty(), "itemId 是诊断与缺料清单的唯一来源，空白的单没有意义");
            assertTrue(result.dropped().get(0).reason().contains("itemId"), "原因要指向 itemId");
        }

        @Test
        @DisplayName("amount == 0 → dropped")
        void zeroAmountIsDropped() {
            MapTagNode parent = root();
            brokenEntry(parent, 0, UUID.randomUUID(), NODE_ID, IRON, 0L);

            CraftPersistCodec.DecodeResult result = CraftPersistCodec.decodeTickets(parent);

            assertTrue(result.tickets().isEmpty(), "0 件的单不可能是真的；放行会让队列空转一圈");
            assertTrue(result.dropped().get(0).reason().contains("amount"),
                    "reason 里要带上具体数量（「amount ≤ 0（0）」），否则无法区分是坏账还是默认值兜底");
        }

        @Test
        @DisplayName("amount 为负数 → dropped（同时验证缺省 -1 不会被当成合法值）")
        void negativeAmountIsDropped() {
            MapTagNode parent = root();
            brokenEntry(parent, 0, UUID.randomUUID(), NODE_ID, IRON, -5L);

            CraftPersistCodec.DecodeResult result = CraftPersistCodec.decodeTickets(parent);

            assertTrue(result.tickets().isEmpty(), "负数量的单一定是坏账");
            assertTrue(result.dropped().get(0).reason().contains("-5"),
                    "reason 要写出实际读到的值：这和「键缺失 → 取默认 -1 → amount ≤ 0」是两种"
                            + "不同的损坏，日志里必须能区分");
            // 顺带钉住默认值的语义：amount 键整个缺失时走的是 -1 → 同样被丢弃。
            MapTagNode missingAmount = root();
            MapTagNode entry = (MapTagNode) soundEntry(missingAmount, 0, UUID.randomUUID());
            entry.remove(CraftPersistCodec.K_AMOUNT);
            assertTrue(CraftPersistCodec.decodeTickets(missingAmount).tickets().isEmpty(),
                    "amount 键缺失必须走「默认 -1 → 判非法」这条路，绝不能默认成某个正数");
        }

        @Test
        @DisplayName("一条坏 + 一条好：好的仍然被保留（逐条容错，不整体拒绝）")
        void oneBadOneGoodKeepsTheGoodOne() {
            MapTagNode parent = root();
            UUID badId = UUID.randomUUID();
            UUID goodId = UUID.randomUUID();
            brokenEntry(parent, 0, badId, NODE_ID, "  ", 16L);   // 坏：itemId 空白
            soundEntry(parent, 1, goodId);                        // 好

            CraftPersistCodec.DecodeResult result = CraftPersistCodec.decodeTickets(parent);

            assertEquals(1, result.tickets().size(),
                    "整体拒绝会让一条被改坏的记录带走其余所有单 —— 那比「丢一条」严重得多");
            assertEquals(1, result.dropped().size(), "坏的那条必须被单独报告");
            assertEquals(0, result.dropped().get(0).index(), "dropped 的下标要能定位到坏条目");
            assertEquals(goodId, result.tickets().get(0).ticket().craftId(),
                    "留下的必须是好的那条，不能张冠李戴");
            assertFieldsIntact(result.tickets().get(0).ticket(), goodId, NODE_ID, IRON, 16L);
        }
    }

    // =====================================================================================
    // D. 重复恢复
    // =====================================================================================

    @Nested
    @DisplayName("D. 重复恢复不得产生第二张活动单")
    class RepeatedRestore {

        @Test
        @DisplayName("同一份存档解码两次：两次都得到 1 条（解码本身无状态）")
        void decodingTwiceIsStateless() {
            UUID craftId = UUID.randomUUID();
            MapTagNode parent = root();
            CraftPersistCodec.encodeTicket(parent, 0, linkTag(craftId, false, false),
                    CraftTicket.submitted(craftId, NODE_ID, IRON, 16L));

            CraftPersistCodec.DecodeResult first = CraftPersistCodec.decodeTickets(parent);
            CraftPersistCodec.DecodeResult second = CraftPersistCodec.decodeTickets(parent);

            assertEquals(1, first.tickets().size(), "前提：第一次解码得到 1 条");
            assertEquals(1, second.tickets().size(), "解码器必须无状态：不能持有、累加或缓存上一次的结果");
            assertEquals(first.tickets().get(0).ticket(), second.tickets().get(0).ticket(),
                    "record 值相等：两次解码必须产出完全相同的单（含 craftId，因为「同 craftId」"
                            + "正是登记表去重的依据）");
        }

        @Test
        @DisplayName("两条同 craftId 的单恢复进同一登记表：第二次返回 false，始终只有一张活动单")
        void restoringTwiceKeepsSingleActiveTicket() {
            UUID craftId = UUID.randomUUID();
            MapTagNode parent = root();
            CraftPersistCodec.encodeTicket(parent, 0, linkTag(craftId, false, false),
                    CraftTicket.submitted(craftId, NODE_ID, IRON, 16L));

            // 模拟「区块卸载 → 重新加载 → 又卸载 → 又加载」：同一份盘上数据被恢复两次。
            CraftPersistCodec.DecodeResult firstPass = CraftPersistCodec.decodeTickets(parent);
            CraftPersistCodec.DecodeResult secondPass = CraftPersistCodec.decodeTickets(parent);

            CraftTicketRegistry registry = new CraftTicketRegistry();
            assertTrue(registry.restore(firstPass.tickets().get(0).ticket()), "前提：第一次恢复必须成功");
            assertFalse(registry.restore(secondPass.tickets().get(0).ticket()),
                    "同 craftId 的第二次恢复必须被拒绝（幂等）：否则一次重载就能把一张单变成两张，"
                            + "两笔账改同一份 ME 库存");
            assertEquals(1, registry.allTickets().size(), "登记表里最多只能有一张");

            CraftTicket active = registry.activeTicket();
            assertNotNull(active, "必须有一张活动单");
            assertTrue(registry.hasActiveTicket(),
                    "hasActiveTicket 必须为 true：它决定调度器会不会立刻再提交一张");
            assertEquals(craftId, active.craftId(), "留在表里的必须是原来那一张，不是新造的身份");
            assertTrue(registry.selfCheck().isEmpty(),
                    "selfCheck 必须干净 —— 它专门检查「同时存在两张活动单」这种数据损坏");
        }
    }

    // =====================================================================================
    // E. fail-closed
    // =====================================================================================

    @Nested
    @DisplayName("E. 读取失败时 fail-closed：缺键是正常路径，不是错误")
    class FailClosed {

        @Test
        @DisplayName("父节点完全没有 K_TICKETS 键 → 空结果、dropped 为空（旧存档是正常路径）")
        void absentTicketsKeyIsNormalPath() {
            CraftPersistCodec.DecodeResult result = CraftPersistCodec.decodeTickets(root());

            assertTrue(result.tickets().isEmpty(), "没有单就是没有单");
            assertTrue(result.dropped().isEmpty(),
                    "这里绝对不能有 dropped：把「缺」当「坏」会让每一个升级前的旧存档都产生一批"
                            + "ERROR 日志，运维会被训练成忽略它们 —— 那真正损坏时也没人看");
            assertEquals(0, result.tickets().size(), "再次确认空结果而不是 null");
            // null 父节点同样必须安全：调用方可能在 BE 尚未挂上存档数据时就读。
            CraftPersistCodec.DecodeResult fromNull = CraftPersistCodec.decodeTickets(null);
            assertTrue(fromNull.tickets().isEmpty(), "null 父节点必须安全降级成空");
            assertTrue(fromNull.dropped().isEmpty(), "null 父节点同样不该报「坏记录」");
        }

        @Test
        @DisplayName("K_TICKETS 存在但不是列表（放一个 String）→ 空列表，不抛异常")
        void wrongTypeTicketsKeyDegradesToEmpty() {
            MapTagNode parent = root();
            parent.putString(CraftPersistCodec.K_TICKETS, "这不是列表，而是被改坏的存档");

            CraftPersistCodec.DecodeResult result = assertDoesNotThrowDecode(parent);

            assertTrue(result.tickets().isEmpty(),
                    "类型不符当缺键：一个被改过的存档不该让核心在加载时崩掉");
            assertTrue(result.dropped().isEmpty(),
                    "这里也允许为空：类型不符在 TagNode 契约里被定义成「缺键」，"
                            + "与「列表里某一条坏」是两种不同的损坏，前者没有条目可定位");
        }

        @Test
        @DisplayName("列表里混入 null（跳号补位）→ 该条 dropped，解码不抛异常")
        void nullListElementIsDropped() {
            MapTagNode parent = root();
            parent.listEntry(CraftPersistCodec.K_TICKETS, 1);   // index 0 是空洞
            assertEquals(2, parent.listSize(CraftPersistCodec.K_TICKETS),
                    "前提：MapTagNode 会给跳号补空位 —— 只写了 index 1，长度却是 2");

            // 「混入 null」是被要求覆盖的一条 fail-closed 路径：列表项不是 compound 时，
            // 该条必须被丢弃并报告，而不是让整次加载炸掉。
            // 注意这条路径曾经不可达：MapTagNode#getList 末尾用过 List.copyOf（它拒绝 null，
            // 会抛 NPE），现已改为 unmodifiableList，null 能被如实带出。
            List<TagNode> listed = assertDoesNotThrow(
                    () -> parent.getList(CraftPersistCodec.K_TICKETS),
                    "getList 对含 null 的列表不得抛异常");
            assertEquals(2, listed.size(), "长度如实反映 2 个位置");
            assertNull(listed.get(0), "空洞位置就是 null，不补造、不吞掉");

            CraftPersistCodec.DecodeResult result = assertDoesNotThrowDecode(parent);

            assertTrue(result.tickets().isEmpty(), "两个位置都不是合法记录，一条也解不出来");
            assertEquals(2, result.dropped().size(), "两个 null 元素各产生一条丢弃原因");
            assertTrue(result.dropped().stream().allMatch(d -> d.reason().contains("compound")),
                    "原因要指向「列表项不是 compound」，否则日志里无法定位坏条目");
            assertNoTerminalTicket(result);
        }
    }

    // =====================================================================================
    // F. ORPHANED 诊断信息
    // =====================================================================================

    @Nested
    @DisplayName("F. ORPHANED 的诊断信息不丢失")
    class OrphanedDiagnostics {

        @Test
        @DisplayName("ORPHANED 往返：nodeId / itemId / amount / cancelRequested 全部原样，link 也带回来")
        void orphanedSidecarIsIntact() {
            UUID craftId = UUID.randomUUID();
            CraftTicket saved = CraftTicket.submitted(craftId, NODE_ID, IRON, 64L)
                    .requestCancel()                       // 先点过取消
                    .withState(CraftTicketState.ORPHANED); // 再被判成孤儿
            assertTrue(saved.cancelRequested(), "前提：这张单确实带着取消意图");

            CraftPersistCodec.PersistedTicket persisted = roundTripTicket(saved);
            CraftTicket restored = persisted.ticket();

            assertEquals(CraftTicketState.ORPHANED, restored.state(), "孤儿状态必须原样回来");
            assertFieldsIntact(restored, craftId, NODE_ID, IRON, 64L);
            assertTrue(restored.cancelRequested(),
                    "「玩家点过取消」与「已被判孤儿」是两份独立信息，任何一份丢了都会误导玩家"
                            + "（前者丢了他会以为取消没生效，后者丢了队列会看起来无故卡住）");
            assertNotNull(persisted.linkTag(),
                    "link 载体必须一起回来：没有它，MC 侧无法交给 StorageHelper.loadCraftingLink");
            assertEquals(craftId, persisted.linkTag().getUuid("craftId"),
                    "link 里的 craftId 必须与 sidecar 一致 —— MC 侧 restoreOne 会校验，"
                            + "不一致就丢弃该条（所以两者必须是同一个 UUID）");
        }

        @Test
        @DisplayName("孤儿重生后仍占槽：restore 保留 ORPHANED，hasActiveTicket 为 true")
        void orphanedStillOccupiesSlotAfterRestore() {
            UUID craftId = UUID.randomUUID();
            CraftTicket saved = CraftTicket.submitted(craftId, NODE_ID, IRON, 64L)
                    .withState(CraftTicketState.ORPHANED);
            CraftTicket restored = roundTripTicket(saved).ticket();

            CraftTicketRegistry registry = new CraftTicketRegistry();
            assertTrue(registry.restore(restored), "前提：空登记表里恢复必须成功");
            assertTrue(registry.hasActiveTicket(),
                    "孤儿必须仍占槽：否则队列会在一张其实还卡着的单上继续提交新单，两单并行");

            CraftTicket active = registry.activeTicket();
            assertNotNull(active, "活动单必须仍然是这张孤儿");
            assertEquals(CraftTicketState.ORPHANED, active.state(),
                    "restore 是唯一保留 ORPHANED 的状态迁移：降级成 UNKNOWN 会让"
                            + "「需要你处理」的提示每次重启消失一次，而队列仍然卡着");
            assertEquals(NODE_ID, active.nodeId(), "诊断要告诉玩家是哪一项卡住了");
            assertTrue(registry.selfCheck().isEmpty(), "只有一张活动单，自检必须干净");
        }
    }

    // =====================================================================================
    // G. 产物缓冲区
    // =====================================================================================

    @Nested
    @DisplayName("G. 产物缓冲区往返：不丢、不复制、坏条目单独报告")
    class BufferRoundTrip {

        @Test
        @DisplayName("空缓冲区 → 不产生任何键（与「从没缓冲过」在盘上同形）")
        void emptyBufferWritesNoKey() {
            MapTagNode parent = root();
            CraftPersistCodec.encodeBuffer(parent, new CraftIngestBuffer());

            assertFalse(parent.has(CraftPersistCodec.K_BUFFER),
                    "空缓冲区不落任何键：否则每个从没合成过的核心都会在存档里多出一堆空节点，"
                            + "而「空」与「没有」本来该是同一个状态");

            CraftPersistCodec.BufferResult result = CraftPersistCodec.decodeBuffer(parent);
            assertTrue(result.entries().isEmpty(), "读回来当然是空的");
            assertEquals(0, result.savedCapacity(), "没有节点就没有容量可读");
            assertTrue(result.dropped().isEmpty(), "空存档是正常路径，不该刷 ERROR");
        }

        @Test
        @DisplayName("非空缓冲区 → 容量与全部条目原样往返")
        void nonEmptyBufferRoundTrips() {
            CraftIngestBuffer buffer = new CraftIngestBuffer(64);
            buffer.accept(IRON, 3L);
            buffer.accept(GOLD, 4L);

            CraftPersistCodec.BufferResult result = encodeThenDecode(buffer);

            assertEquals(64, result.savedCapacity(),
                    "容量写盘只用于诊断：容量是核心的属性而非存档的属性，恢复时以当前实例为准"
                            + "（MC 侧会用它与当前容量比对后打一条 info）");
            assertEquals(buffer.contents(), asMap(result.entries()),
                    "内容必须一模一样：这里差一个数，服务器重启就吞掉玩家一份产物");
            assertEquals(buffer.snapshot(), result.entries(),
                    "条目顺序也要一致 —— encode 按 snapshot 顺序写，恢复出来应当是同一个列表，"
                            + "否则同一份存档每次加载的日志顺序都不同");
            assertTrue(result.dropped().isEmpty(), "合法内容不该产生丢弃记录");
        }

        @Test
        @DisplayName("多物品 + 同物品累加：累加后只有一条账，往返后总量不变")
        void multipleItemsAndAccumulationRoundTrip() {
            CraftIngestBuffer buffer = new CraftIngestBuffer(100);
            buffer.accept(IRON, 3L);
            buffer.accept(IRON, 4L);      // AE2 会把同种产物分多个 ItemStack 分几次投递
            buffer.accept(GOLD, 5L);
            buffer.accept(DIAMOND, 2L);

            CraftPersistCodec.BufferResult result = encodeThenDecode(buffer);

            Map<String, Long> expected = new LinkedHashMap<>();
            expected.put(IRON, 7L);
            expected.put(GOLD, 5L);
            expected.put(DIAMOND, 2L);

            assertEquals(expected, asMap(result.entries()),
                    "同物品累加必须在盘上是「一个键一个总数」：若写成多条，恢复后要么重复计账，"
                            + "要么靠 CraftIngestBuffer 再累一次 —— 两条路都容易多算");
            assertEquals(3, result.entries().size(), "三种物品三条账");
            assertEquals(14L, buffer.used(), "前提：账目总和是 14");
        }

        @Test
        @DisplayName("缓冲区条目 amount ≤ 0 → dropped（0 与负数各一条）")
        void nonPositiveBufferAmountIsDropped() {
            MapTagNode parent = root();
            MapTagNode node = (MapTagNode) parent.child(CraftPersistCodec.K_BUFFER);
            node.putInt(CraftPersistCodec.K_BUFFER_CAPACITY, 100);
            bufferItem(node, 0, IRON, 0L);
            bufferItem(node, 1, GOLD, -3L);
            bufferItem(node, 2, DIAMOND, 5L);

            CraftPersistCodec.BufferResult result = CraftPersistCodec.decodeBuffer(parent);

            assertEquals(1, result.entries().size(),
                    "逐条容错：一条坏账不得把整批缓冲物品一起清掉（那比丢这一条更糟）");
            assertEquals(DIAMOND, result.entries().get(0).itemId(), "留下的必须是好的那条");
            assertEquals(2, result.dropped().size(), "两条坏账都要报告");
            assertEquals(100, result.savedCapacity(),
                    "坏条目不影响容量读取：容量用于诊断「是不是被调小过」");
        }

        @Test
        @DisplayName("缓冲区 item 空白（或缺失）→ dropped")
        void blankOrMissingBufferItemIsDropped() {
            MapTagNode parent = root();
            MapTagNode node = (MapTagNode) parent.child(CraftPersistCodec.K_BUFFER);
            node.putInt(CraftPersistCodec.K_BUFFER_CAPACITY, 100);
            bufferItem(node, 0, "   ", 5L);            // 空白
            TagNode noItem = node.listEntry(CraftPersistCodec.K_BUFFER_ITEMS, 1);
            noItem.putLong(CraftPersistCodec.K_BUFFER_AMOUNT, 5L);   // 干脆没有 item 键

            CraftPersistCodec.BufferResult result = CraftPersistCodec.decodeBuffer(parent);

            assertTrue(result.entries().isEmpty(),
                    "没有物品 id 的缓冲条目无法在任何一侧被还原成 ItemStack，"
                            + "恢复它只会在日志里留一条无名账");
            assertEquals(2, result.dropped().size(), "空白与缺失都要被判为坏条目");
            assertTrue(result.dropped().get(0).reason().contains("item"), "原因要指向 item");
        }

        @Test
        @DisplayName("编解码产物能被 CraftIngestBuffer 消费：恢复进更小的新缓冲区 → dropped 非零")
        void decodedEntriesFeedRestoreAndReportCapacityLoss() {
            CraftIngestBuffer big = new CraftIngestBuffer(100);
            big.accept(IRON, 8L);
            big.accept(GOLD, 8L);

            CraftPersistCodec.BufferResult result = encodeThenDecode(big);
            assertEquals(16L, big.used(), "前提：存档里共 16 件");

            CraftIngestBuffer smaller = new CraftIngestBuffer(10);   // 核心被换成了一个更小的
            long dropped = smaller.restore(result.entries());

            assertEquals(6L, dropped,
                    "装不下的量必须如实报告 —— 调用方要把它记成 ERROR，那是真实的物品损失信号");
            assertEquals(10L, smaller.used(), "used 必须停在 capacity，不能越界");
            assertEquals(8L, smaller.amountOf(IRON), "前面的条目先被收下");
            assertEquals(2L, smaller.amountOf(GOLD), "后面的按剩余容量部分收下");
            assertTrue(smaller.selfCheck().isEmpty(), "被截断之后账目仍须自洽");
        }
    }

    // =====================================================================================
    // H. TagNode / MapTagNode 契约
    // =====================================================================================

    @Nested
    @DisplayName("H. TagNode / MapTagNode 的类型严格性（编解码层全部默认值语义的地基）")
    class TagNodeContract {

        @Test
        @DisplayName("getLong 只认 Long：putInt 之后取 long 得到默认值（类型不符当缺键）")
        void getLongAcceptsOnlyLong() {
            MapTagNode node = root();
            node.putInt("k", 7);

            assertEquals(-1L, node.getLong("k", -1L),
                    "putInt 存的是 Integer，而 getLong 只接受 Long —— 这不是疏忽：写错类型就该暴露成"
                            + "「缺键」，静默转换会把一次写入 bug 变成一条永远读不出的数据");
            assertEquals(7, node.getInt("k", -1), "反向必须正常：Integer 用 getInt 读得到");

            node.putLong("k", 42L);
            assertEquals(42L, node.getLong("k", -1L), "putLong 写入的必须能原样读回");
            assertEquals(-1L, node.getLong("absent", -1L), "缺键返回默认值，不抛异常");
        }

        @Test
        @DisplayName("getString 同理：只认 String，类型不符返回默认值")
        void getStringAcceptsOnlyString() {
            MapTagNode node = root();
            node.putInt("k", 7);
            assertEquals("def", node.getString("k", "def"),
                    "与 getLong 同一取向：不隐式 toString —— 否则一条被改坏的存档会读出一个"
                            + "「看起来像物品 id」的字符串，问题会推迟到很远的地方才爆");

            node.putString("k", "minecraft:iron_ingot");
            assertEquals("minecraft:iron_ingot", node.getString("k", "def"), "putString 必须能读回");
            assertEquals("def", node.getString("absent", "def"), "缺键返回默认值");
            node.putString("n", null);
            assertEquals("", node.getString("n", "def"),
                    "putString(null) 落成空串而不是 null：MapTagNode 的值容器不接受 null 值，"
                            + "而空串恰好会被编解码层的 isBlank 判为坏记录，方向是对的");
        }

        @Test
        @DisplayName("hasNonEmptyChild：空 compound → false；有内容 → true；缺失/非 compound → false")
        void hasNonEmptyChildDistinguishesEmptyFromMissing() {
            MapTagNode node = root();
            TagNode child = node.child("c");

            assertTrue(node.has("c"), "前提：子节点确实被创建了（has 只问「键在不在」）");
            assertFalse(node.hasNonEmptyChild("c"),
                    "「存在但是空」必须与「不存在」等价 —— AE2 的空 link 交给 "
                            + "loadCraftingLink 会抛 IllegalStateException（缺 req），"
                            + "所以要在结构层就判成「没有」，而不是留到后面炸");

            child.putBoolean("canceled", false);
            // 注意：写入一个 false 布尔后子节点就「非空」了 —— 这正是 encodeTicket 的 copyInto
            // 会无条件写 4 个布尔的原因，它保证真实路径上的 link 子节点永远非空。
            assertTrue(node.hasNonEmptyChild("c"),
                    "只要写进任何键（哪怕是 false）就算有内容：判据是「有没有键」，不是「值是不是真」");

            assertFalse(node.hasNonEmptyChild("absent"), "没有这个子节点");
            node.putString("s", "not-a-compound");
            assertFalse(node.hasNonEmptyChild("s"), "非 compound 类型的值不算子节点");
        }

        @Test
        @DisplayName("listEntry 跳号 → 补 null，listSize 反映真实长度；补位后可正常读回")
        void listEntryPadsHoles() {
            MapTagNode node = root();
            node.listEntry("l", 0).putString("a", "0");
            node.listEntry("l", 2).putString("a", "2");   // 跳过 index 1

            assertEquals(3, node.listSize("l"),
                    "跳号必须补空位而不是抛异常（与 ListTag 一致）：只写了 0 和 2，长度却是 3 —— "
                            + "这证明中间那个位置被补了空");

            node.listEntry("l", 1).putString("a", "1");   // 回填空洞
            List<TagNode> list = node.getList("l");
            assertEquals(3, list.size(), "回填之后长度不变");
            assertEquals("0", list.get(0).getString("a", "?"));
            assertEquals("1", list.get(1).getString("a", "?"), "回填的位置能被按序读出");
            assertEquals("2", list.get(2).getString("a", "?"));
        }

        @Test
        @DisplayName("getList 在键不存在或类型不符时返回空列表而不是 null")
        void getListNeverReturnsNull() {
            MapTagNode node = root();

            List<TagNode> absent = node.getList("absent");
            assertNotNull(absent, "返回 null 会让解码器在 for 循环上直接 NPE，"
                    + "而「没有这个列表」恰恰是旧存档的正常路径");
            assertTrue(absent.isEmpty(), "缺键 → 空列表");

            node.putString("s", "不是列表");
            assertTrue(node.getList("s").isEmpty(), "类型不符同样返回空列表");
            assertEquals(0, node.listSize("s"), "listSize 与之一致：类型不符当缺键");
            assertEquals(0, node.listSize("absent"), "缺键的长度是 0");
        }

        @Test
        @DisplayName("getUuid 类型不符返回 null；putUuid(null) 不落键；getInt/getBoolean 同样严格")
        void uuidAndScalarStrictness() {
            MapTagNode node = root();
            UUID id = UUID.randomUUID();
            node.putUuid("id", id);
            assertEquals(id, node.getUuid("id"), "UUID 必须能原样读回（它是 craftId 的唯一载体）");

            node.putString("id2", id.toString());
            assertNull(node.getUuid("id2"),
                    "字符串形式的 UUID 不算 UUID：MC 侧 getUUID 在类型不符时会返回全零 UUID，"
                            + "所以适配层先判类型再取；本层的契约是「类型不符 → null」");

            node.putUuid("id3", null);
            assertFalse(node.has("id3"),
                    "putUuid(null) 必须不落键：落一个全零/空值会让 craftId 看起来存在但永远对不上");

            node.putLong("n", 5L);
            assertEquals(-1, node.getInt("n", -1),
                    "getInt 只认 Integer —— 与 getLong 对称，不做窄化转换");
            node.putInt("b", 1);
            assertFalse(node.getBoolean("b", false), "getBoolean 只认 Boolean，不会被 1 当成 true");
        }
    }

    // =====================================================================================
    // 已知缺陷
    // =====================================================================================

    @Nested
    @DisplayName("I. 回归守卫：列表空洞必须『丢弃并报告』而不是『加载时抛异常』")
    class ListHoleRegression {

        @Test
        @DisplayName("列表跳号补出的 null 被如实带出，解码层丢弃该条而**不**抛异常")
        void holeInListIsDroppedNotThrown() {
            // 【2026-12-02 修正】原实现最后一步是 List.copyOf(out)，而它拒绝 null 元素。
            // 于是：
            //   ①「列表项不是 compound」那条分支不可达；
            //   ② NPE 一路传给调用方（restoreFromTag 当时没 catch），
            //      失败方式从「丢弃该条并报告」退化成「加载时抛异常」——
            //      这直接违反 TagNode「类型不符当缺键、不抛」的契约。
            //
            // 现在 getList 用 unmodifiableList 包 ArrayList：保留 null 且仍不可写。
            // 解码层因此真正 fail-closed：坏条目被丢弃并进 dropped，加载不崩。
            MapTagNode parent = root();
            parent.listEntry(CraftPersistCodec.K_TICKETS, 2);   // 0 与 1 是空洞
            assertEquals(3, parent.listSize(CraftPersistCodec.K_TICKETS), "前提：空洞确实被补了出来");

            List<TagNode> listed = assertDoesNotThrow(
                    () -> parent.getList(CraftPersistCodec.K_TICKETS),
                    "getList 不该抛：TagNode 的契约是「类型不符当缺键」，列表空洞同理");
            assertEquals(3, listed.size(), "空洞位置如实带出 null，不吞掉、不补造");
            assertNull(listed.get(0), "空洞元素就是 null");

            CraftPersistCodec.DecodeResult result = assertDoesNotThrow(
                    () -> CraftPersistCodec.decodeTickets(parent),
                    "解码层必须 fail-closed：坏条目丢弃并报告，而不是让加载崩掉");
            assertTrue(result.tickets().isEmpty(), "没有一条能被解码出来");
            // 下标 0 与 1 是空洞（null）→ 「列表项不是 compound」；
            // 下标 2 是一个真实的空 compound → 缺 link。
            // 两者都各自产生一条丢弃原因，总共 3 条。
            assertEquals(3, result.dropped().size(), "两个空洞 + 一个缺 link，各一条原因");
            assertEquals(2, result.dropped().stream()
                            .filter(d -> d.reason().contains("compound")).count(),
                    "两个空洞的原因要指向「列表项不是 compound」");
            assertEquals(1, result.dropped().stream()
                            .filter(d -> d.reason().contains("link")).count(),
                    "下标 2 是真空条目，原因是缺 link —— 不是缺 compound");
        }
    }

    // =====================================================================================
    // 辅助
    // =====================================================================================

    private static MapTagNode root() {
        return new MapTagNode();
    }

    /**
     * 一条「结构合法」的落盘记录：合法非空 link + 全套 sidecar 字段。
     *
     * <p>先写合法结构、再把被测字段改坏，可以保证 dropped 的原因指向真正被测的字段，
     * 而不是被「link 缺失」抢先判掉。</p>
     */
    private static TagNode soundEntry(MapTagNode parent, int index, UUID craftId) {
        TagNode entry = parent.listEntry(CraftPersistCodec.K_TICKETS, index);
        copyLink(entry, craftId, false, false);
        entry.putUuid(CraftPersistCodec.K_CRAFT_ID, craftId);
        entry.putString(CraftPersistCodec.K_NODE_ID, NODE_ID);
        entry.putString(CraftPersistCodec.K_ITEM_ID, IRON);
        entry.putLong(CraftPersistCodec.K_AMOUNT, 16L);
        entry.putBoolean(CraftPersistCodec.K_CANCEL_REQUESTED, false);
        return entry;
    }

    /** 合法结构 + 指定 sidecar 值（用于「只坏一个字段」的实验）。 */
    private static TagNode brokenEntry(MapTagNode parent, int index, UUID craftId,
                                       String nodeId, String itemId, long amount) {
        TagNode entry = soundEntry(parent, index, craftId);
        entry.putString(CraftPersistCodec.K_NODE_ID, nodeId);
        entry.putString(CraftPersistCodec.K_ITEM_ID, itemId);
        entry.putLong(CraftPersistCodec.K_AMOUNT, amount);
        return entry;
    }

    /** AE2 link NBT 的 5 个键（craftId / canceled / done / standalone / req），形状与真实写出对齐。 */
    private static MapTagNode linkTag(UUID craftId, boolean done, boolean canceled) {
        MapTagNode link = new MapTagNode();
        fillLinkContent(link, craftId, done, canceled);
        return link;
    }

    /** 把 link 的 5 个键写进 <b>目标节点自身</b>（它本身就是那个不透明的 link compound）。 */
    private static void fillLinkContent(TagNode link, UUID craftId, boolean done, boolean canceled) {
        link.putUuid("craftId", craftId);
        link.putBoolean("canceled", canceled);
        link.putBoolean("done", done);
        link.putBoolean("standalone", false);
        link.putBoolean("req", false);
    }

    /** 把一条完整的 link 写进 {@code target} 的 {@code link} 子节点（落盘记录里的真实形状）。 */
    private static void copyLink(TagNode target, UUID craftId, boolean done, boolean canceled) {
        fillLinkContent(target.child(CraftPersistCodec.K_LINK), craftId, done, canceled);
    }

    private static CraftPersistCodec.PersistedTicket roundTripTicket(CraftTicket ticket) {
        MapTagNode parent = root();
        CraftPersistCodec.encodeTicket(parent, 0, linkTag(ticket.craftId(), false, false), ticket);
        return decodeSingle(parent);
    }

    /** 解码并断言「恰好一条、无丢弃」，用于前提已知合法的用例。 */
    private static CraftPersistCodec.PersistedTicket decodeSingle(MapTagNode parent) {
        CraftPersistCodec.DecodeResult result = CraftPersistCodec.decodeTickets(parent);
        assertEquals(1, result.tickets().size(),
                "前提：这条记录应当能被解码出来（0 条会让后面的断言失去意义）");
        assertTrue(result.dropped().isEmpty(), "前提：这条记录不该被判为损坏");
        return result.tickets().get(0);
    }

    private static void bufferItem(MapTagNode bufferNode, int index, String itemId, long amount) {
        TagNode one = bufferNode.listEntry(CraftPersistCodec.K_BUFFER_ITEMS, index);
        one.putString(CraftPersistCodec.K_BUFFER_ITEM, itemId);
        one.putLong(CraftPersistCodec.K_BUFFER_AMOUNT, amount);
    }

    private static CraftPersistCodec.BufferResult encodeThenDecode(CraftIngestBuffer buffer) {
        MapTagNode parent = root();
        CraftPersistCodec.encodeBuffer(parent, buffer);
        return CraftPersistCodec.decodeBuffer(parent);
    }

    private static Map<String, Long> asMap(List<CraftIngestBuffer.Entry> entries) {
        Map<String, Long> map = new LinkedHashMap<>();
        for (CraftIngestBuffer.Entry e : entries) {
            map.put(e.itemId(), e.amount());
        }
        return map;
    }

    private static void assertFieldsIntact(CraftTicket ticket, UUID craftId, String nodeId,
                                           String itemId, long amount) {
        assertEquals(craftId, ticket.craftId(),
                "craftId 是唯一的稳定身份（AE2 的 getCraftingID），错一个字符就认领不回那一单");
        assertEquals(nodeId, ticket.nodeId(),
                "nodeId 必须原样回来：它回答「这一单是为队列里哪一项下的」，而 AE2 侧完全没有这个概念");
        assertEquals(itemId, ticket.itemId(), "itemId 用于诊断与缺料清单");
        assertEquals(amount, ticket.amount(), "数量必须原样回来，否则缺料清单会算错");
    }

    private static void assertStillOccupiesSlot(CraftTicket restored) {
        assertTrue(restored.occupiesSlot(),
                "恢复出来的单必须占槽（状态是 UNKNOWN / ORPHANED，两者都算活跃）："
                        + "若这里为 false，调度器下一轮就会再提交一张，与 AE2 里可能还在跑的那单并行 —— "
                        + "两笔账改同一份 ME 库存，那正是恢复机制存在的主要理由");
        CraftTicketRegistry registry = new CraftTicketRegistry();
        assertTrue(registry.restore(restored), "前提：空登记表里恢复必须成功");
        assertTrue(registry.hasActiveTicket(), "登记表也必须报「有活动单」，否则调度器照样会提交");
    }

    private static void assertNoTerminalTicket(CraftPersistCodec.DecodeResult result) {
        assertTrue(result.tickets().stream().noneMatch(
                        p -> p.ticket().state() == CraftTicketState.DONE
                                || p.ticket().state() == CraftTicketState.CANCELED),
                "解码结果里绝不允许出现终局状态：把损坏的 link 解释成 DONE/CANCELED 会让队列"
                        + "静默跳过一整次升级，而玩家以为它已经跑完了 —— 没有痕迹，也无法事后发现");
    }

    /** 单条版本：{@code roundTripTicket} 的返回值直接喂进来。 */
    private static void assertNoTerminalTicket(CraftPersistCodec.PersistedTicket persisted) {
        assertTrue(persisted.ticket().state() != CraftTicketState.DONE
                        && persisted.ticket().state() != CraftTicketState.CANCELED,
                "解码结果里绝不允许出现终局状态：把损坏的 link 解释成 DONE/CANCELED 会让队列"
                        + "静默跳过一整次升级，而玩家以为它已经跑完了 —— 没有痕迹，也无法事后发现");
    }

    private static CraftPersistCodec.DecodeResult assertDoesNotThrowDecode(MapTagNode parent) {
        return assertDoesNotThrow(
                () -> CraftPersistCodec.decodeTickets(parent),
                "被改坏的存档不该让核心在加载时崩掉：TagNode 的契约是「类型不符当缺键」");
    }
}
