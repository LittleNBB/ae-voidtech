package dev.voidcore.upgrade.queue.craft;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.voidcore.upgrade.queue.UpgradeQueue;
import dev.voidcore.upgrade.queue.UpgradeQueueCodec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护 <b>跨字段 / 跨编解码器</b>的存档不变量（P1-B3）。
 *
 * <h2>为什么单独一个测试类</h2>
 * <p>既有的存档测试各自守<b>一个</b>编解码器：{@code UpgradeQueueCodecTest} 守队列、
 * {@code CraftPersistCodecTest} 守合成单与产物缓冲区。它们都是「我写进去、我读回来」。
 * 而实机上的存档是<b>三份数据写进同一个 {@code CompoundTag}</b> ——
 * {@code PowerCoreBlockEntity.saveAdditional} 依次调
 * {@code craftingRequester.saveToTag(tag)}（合成单 + 缓冲区）与
 * {@code UpgradeQueueCodec.encode(wrap(tag), upgradeQueue)}（队列），
 * 前面还有本类自己的 10 个标量键（{@code contact} / {@code ema} / … / {@code fe}）。</p>
 *
 * <p>这种「多写者共用一张表」的形状有一类<b>既有测试完全看不见</b>的故障：
 * <b>键名撞车</b>。撞了不会报错、不会抛异常，只会在读档时把 A 的数据当成 B 的
 * —— 表现是「队列里莫名多了一项」或「合成单的 nodeId 变成了 queue 的 nodeId」。
 * 这类 bug 与 {@code UpgradeQueueCodec} 类注释里说的「队列莫名少了几项」是同一种病，
 * 但它的成因在编解码器<b>之间</b>，任何一个单编解码器测试都不可能发现。</p>
 *
 * <h2>本类钉住的五组不变量（都是「现有测试没覆盖但重要」）</h2>
 * <ol>
 *   <li><b>I1 键名互不相交</b>：三个编解码器的键 + BE 自己的键，任意两个不相等；</li>
 *   <li><b>I2 共用一张表仍能各读各的</b>：三者写进同一个 root，互相不干扰（这是 BE 的真实形状）；</li>
 *   <li><b>I3 门禁的第三条严格更强</b>：{@code canAcceptSubmission(false)} 恒 {@code false}，
 *       与门禁常量、活动单、缓冲区内容全都无关；</li>
 *   <li><b>I4 陈旧「待移除」标记</b>：对不存在的 id 标记后，它不堵 {@code add}，
 *       但它会让 {@code removeByPlayer} 静默不记拒绝 —— 这是可解释的行为，不是自愈的；</li>
 *   <li><b>I5 {@code nextSequence} 不因 {@code clear()} 归零</b>：类注释声明的不变量，
 *       此前没有任何测试能发现它被改成 {@code nextSequence = 0}。</li>
 * </ol>
 *
 * <p><b>零 Minecraft 依赖</b>：只碰 {@code java.util.*}、JUnit 与
 * {@code dev.voidcore.upgrade.queue**} 的纯 JDK 类。全部存档形状由
 * {@link MapTagNode} 在内存里构造。</p>
 */
class PersistenceCrossFieldInvariantsTest {

    /** 反复用的物品 id，避免每个用例重复字面量。 */
    private static final String IRON = "minecraft:iron_ingot";
    private static final String NODE = "node-a";

    private static MapTagNode root() {
        return new MapTagNode();
    }

    /** 一条结构合法的落盘合成单（link 非空 + 全套 sidecar）。 */
    private static CraftTicket soundTicket(UUID craftId, String nodeId) {
        return CraftTicket.submitted(craftId, nodeId, IRON, 16L);
    }

    // =====================================================================================
    // I1. 键名互不相交
    // =====================================================================================

    @Nested
    @DisplayName("I1. 键名互不相交：三个编解码器共写一张表，键撞车不会报错")
    class KeyDisjointness {

        /**
         * {@code PowerCoreBlockEntity} 自己写进同一张 tag 的键（冻结字面量）。
         *
         * <p><b>为什么是字面量而不是反射</b>：那些常量是 {@code PowerCoreBlockEntity}
         * 的 {@code private static final String}，而那个类继承 AE2 基类 ——
         * 在零 MC 的 test 源集里连类都加载不了（{@code build.gradle:34-49}）。
         * 所以这里按 {@code PowerCoreBlockEntity.java:70-113} 的声明抄一份。
         * <b>抄错不影响本测试的价值方向</b>：它守的是「编解码器的键与 BE 的键不同」，
         * 只要 BE 的键真的不叫这些名字，撞车就会在这里暴露。</p>
         */
        private static final Set<String> BE_OWN_KEYS = Set.of(
                "contact",              // NBT_CONTACT
                "ema",                  // NBT_EMA
                "waste",                // NBT_WASTE
                "contactDecayStart",    // NBT_CONTACT_DECAY_START
                "contactDecayFrom",     // NBT_CONTACT_DECAY_FROM
                "lastConsumeTick",      // NBT_LAST_CONSUME_TICK
                "upg",                  // NBT_LEVELS_LEGACY
                "card",                 // NBT_CARD
                "fe",                   // NBT_FE
                "input");               // NBT_INPUT

        /** 队列编解码器占用（写或读）的键。 */
        private static Set<String> queueCodecKeys() {
            return Set.of(
                    UpgradeQueueCodec.K_QUEUE,
                    UpgradeQueueCodec.K_AUTO_PAUSED);
        }

        /** 合成单 + 缓冲区编解码器占用的<b>顶层</b>键。 */
        private static Set<String> craftCodecTopLevelKeys() {
            return Set.of(
                    CraftPersistCodec.K_TICKETS,
                    CraftPersistCodec.K_BUFFER);
        }

        @Test
        @DisplayName("★ 队列 codec 的顶层键 与 合成单/缓冲区 codec 的顶层键 不相交")
        void twoCodecsHaveDisjointTopLevelKeys() {
            Set<String> queueKeys = queueCodecKeys();
            Set<String> craftKeys = craftCodecTopLevelKeys();

            Set<String> intersection = new java.util.LinkedHashSet<>(queueKeys);
            intersection.retainAll(craftKeys);

            assertTrue(intersection.isEmpty(),
                    "两个编解码器的顶层键撞车：" + intersection
                            + "。它们写进<b>同一个</b> CompoundTag（PowerCoreBlockEntity.saveAdditional "
                            + "先调 craftingRequester.saveToTag 再调 UpgradeQueueCodec.encode），"
                            + "撞键会让一方覆盖另一方，而且不报错 —— "
                            + "症状是「重启后队列少了几项」或「队列里多出一行合成单的 nodeId」");
        }

        @Test
        @DisplayName("★ 两个 codec 的顶层键 与 BE 自己的 10 个标量键 都不相交")
        void codecKeysDoNotCollideWithBlockEntityKeys() {
            Set<String> codecKeys = new java.util.LinkedHashSet<>(queueCodecKeys());
            codecKeys.addAll(craftCodecTopLevelKeys());

            Set<String> intersection = new java.util.LinkedHashSet<>(codecKeys);
            intersection.retainAll(BE_OWN_KEYS);

            assertTrue(intersection.isEmpty(),
                    "编解码器与 BE 自己的键撞车：" + intersection
                            + "。BE 先写自己的标量再交给两个 codec，撞键的后果是"
                            + "「联系度被当成队列长度读」这类完全无法从日志看出的错误");
        }

        @Test
        @DisplayName("顶层键全是非空、无空白的字面量（防止 K_* 被改成空串）")
        void allTopLevelKeysAreNonBlank() {
            Set<String> all = new java.util.LinkedHashSet<>(queueCodecKeys());
            all.addAll(craftCodecTopLevelKeys());

            for (String key : all) {
                assertNotNull(key, "键常量不能为 null");
                assertFalse(key.isBlank(), "键常量不能是空白串：" + key);
            }
            assertEquals(4, all.size(),
                    "顶层键应当恰好 4 个（队列 / 暂停标志 / 合成单列表 / 产物缓冲区）。"
                            + "实际 " + all + " —— 少一个说明某个 K_* 被改名或与其他键合并了");
        }

        @Test
        @DisplayName("★ 合成单条目内部的键与缓冲区条目内部的键不相交（两份列表都是 compound）")
        void ticketEntryKeysAndBufferEntryKeysAreDistinct() {
            // 这两组键都在「列表项」这一层，看起来同名也无害（不同的父节点）。
            // 但它们共享同一个 K_AMOUNT —— 那正是审计要确认的事：
            // 这是**有意复用**（同一个语义「数量」），不是撞车。若将来有人给缓冲区的数量改名，
            // 这里会变红，逼他对齐侧车的命名。
            assertEquals("amount", CraftPersistCodec.K_AMOUNT);
            assertEquals(CraftPersistCodec.K_AMOUNT, CraftPersistCodec.K_BUFFER_AMOUNT,
                    "合成单的 amount 与缓冲区的 amount 故意同名（同一个语义）。"
                            + "若这里失败，说明两者被拆成了两个名字 —— "
                            + "那必须同时确认 decodeTickets / decodeBuffer 各自读的是自己的键");

            // nodeId 只属于合成单；缓冲区条目用 item（不是 itemId）。
            assertEquals("nodeId", CraftPersistCodec.K_NODE_ID);
            assertEquals("itemId", CraftPersistCodec.K_ITEM_ID);
            assertEquals("item", CraftPersistCodec.K_BUFFER_ITEM,
                    "缓冲区条目用 item，合成单用 itemId —— 这是刻意的："
                            + "缓冲区是「物品 → 数量」，合成单是「sidecar 的 itemId」。"
                            + "改成同名会让「缓冲区条目里多出一个 nodeId」变得可信");

            // 队列条目的键与合成单 sidecar 的键不同名（队列用 seq / addedBy / owner）。
            assertEquals("nodeId", UpgradeQueueCodec.K_NODE_ID,
                    "队列项与合成单都用 nodeId —— 这是同一个语义（节点 id），"
                            + "但它们在**不同的列表**里，不会互相覆盖");
            assertTrue(!UpgradeQueueCodec.K_SEQUENCE.equals(CraftPersistCodec.K_AMOUNT),
                    "队列的 seq 与合成单的 amount 必须不同名");
        }
    }

    // =====================================================================================
    // I2. 共用一张表：三者写进同一个 root 后各读各的
    // =====================================================================================

    @Nested
    @DisplayName("I2. 共用一张表：三者写进同一 root 后各读各的（BE 的真实形状）")
    class SharedParentRoundTrip {

        @Test
        @DisplayName("★ 队列 + 合成单 + 缓冲区 同时存在于一个 root，全部原样读回")
        void allThreeCoexistInOneRoot() {
            // ---- 造三份互不相同的数据 ----
            UUID owner = UUID.randomUUID();
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("node-a", null, owner);
            queue.add("node-b", null, owner);

            UUID craftId = UUID.randomUUID();
            CraftTicket ticket = soundTicket(craftId, "node-a");

            CraftIngestBuffer buffer = new CraftIngestBuffer(64);
            buffer.accept(IRON, 7L);
            buffer.accept("minecraft:gold_ingot", 3L);

            // ---- BE 的写法：一个 root，两次 encode ----
            MapTagNode root = root();
            CraftPersistCodec.encodeTicket(root, 0, linkTag(craftId), ticket);
            CraftPersistCodec.encodeBuffer(root, buffer);
            UpgradeQueueCodec.encode(root, queue);

            // ---- 读回来：三个解码器都不受另外两份数据影响 ----
            UpgradeQueue restoredQueue = new UpgradeQueue();
            List<String> droppedQueue = new java.util.ArrayList<>();
            int restoredCount = UpgradeQueueCodec.decodeInto(root, restoredQueue, droppedQueue);

            CraftPersistCodec.DecodeResult restoredTickets = CraftPersistCodec.decodeTickets(root);
            CraftPersistCodec.BufferResult restoredBuffer = CraftPersistCodec.decodeBuffer(root);

            assertEquals(2, restoredCount, "队列应恢复 2 项，实际丢弃：" + droppedQueue);
            assertTrue(droppedQueue.isEmpty(), "同一张表里另外两份数据不该让队列项被判损坏：" + droppedQueue);
            assertEquals(List.of("node-a", "node-b"),
                    restoredQueue.entries().stream()
                            .map(dev.voidcore.upgrade.queue.QueueEntry::nodeId).toList(),
                    "队列顺序必须原样保留");
            assertEquals(owner, restoredQueue.entries().get(0).ownerAtEnqueue(),
                    "ownerAtEnqueue 必须活着 —— 丢了它重启后整队都判 OwnerChanged");

            assertEquals(1, restoredTickets.tickets().size(),
                    "合成单应恢复 1 条，实际丢弃：" + restoredTickets.dropped());
            assertTrue(restoredTickets.dropped().isEmpty());
            assertEquals(craftId, restoredTickets.tickets().get(0).ticket().craftId());
            assertEquals("node-a", restoredTickets.tickets().get(0).ticket().nodeId(),
                    "合成单的 nodeId 不能被队列的 nodeId 覆盖 —— 那是撞键的典型症状");

            assertEquals(2, restoredBuffer.entries().size(),
                    "缓冲区应恢复 2 种物品，实际丢弃：" + restoredBuffer.dropped());
            assertTrue(restoredBuffer.dropped().isEmpty());
            assertEquals(64, restoredBuffer.savedCapacity(), "容量用于诊断，必须原样回来");
        }

        @Test
        @DisplayName("★ 空 root 上三个解码器都返回空结果且零丢弃（旧存档是正常路径）")
        void emptyRootIsNormalPathForAllThree() {
            MapTagNode root = root();

            UpgradeQueue queue = new UpgradeQueue();
            List<String> dropped = new java.util.ArrayList<>();
            assertEquals(0, UpgradeQueueCodec.decodeInto(root, queue, dropped));
            assertTrue(dropped.isEmpty(),
                    "旧存档缺键不得刷告警 —— 否则运维会被训练成忽略日志");

            assertTrue(CraftPersistCodec.decodeTickets(root).tickets().isEmpty());
            assertTrue(CraftPersistCodec.decodeTickets(root).dropped().isEmpty());

            assertTrue(CraftPersistCodec.decodeBuffer(root).entries().isEmpty());
            assertTrue(CraftPersistCodec.decodeBuffer(root).dropped().isEmpty());
        }

        @Test
        @DisplayName("★ 只有队列、没有合成单/缓冲区（从没合成过的核心）也能正常读回")
        void queueOnlyIsFine() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("solo", null, null);

            MapTagNode root = root();
            UpgradeQueueCodec.encode(root, queue);

            UpgradeQueue restored = new UpgradeQueue();
            assertEquals(1, UpgradeQueueCodec.decodeInto(root, restored, null));
            assertTrue(CraftPersistCodec.decodeTickets(root).tickets().isEmpty(),
                    "没有合成单键 → 空结果，不是错误");
            assertTrue(CraftPersistCodec.decodeBuffer(root).entries().isEmpty());
        }

        @Test
        @DisplayName("★ 只有合成单、没有队列（2A 期间不会发生，但恢复必须安全）")
        void ticketsWithoutQueueIsSafe() {
            UUID craftId = UUID.randomUUID();
            MapTagNode root = root();
            CraftPersistCodec.encodeTicket(root, 0, linkTag(craftId),
                    soundTicket(craftId, "orphan-node"));

            UpgradeQueue queue = new UpgradeQueue();
            queue.add("existing", null, null);
            assertEquals(0, UpgradeQueueCodec.decodeInto(root, queue, null),
                    "队列键缺失 → restore(空) → 0 项");
            assertTrue(queue.isEmpty(),
                    "restore 是整表替换：缺键等于「存档里没有队列」，"
                            + "所以原有内容被清掉是正确语义（读档发生在新对象上）");

            assertEquals(1, CraftPersistCodec.decodeTickets(root).tickets().size());
        }

        private static MapTagNode linkTag(UUID craftId) {
            MapTagNode link = new MapTagNode();
            link.putUuid("craftId", craftId);
            link.putBoolean("canceled", false);
            link.putBoolean("done", false);
            link.putBoolean("standalone", false);
            link.putBoolean("req", false);
            return link;
        }
    }

    // =====================================================================================
    // I3. 提交门禁：三条真实条件（阶段 3）
    // =====================================================================================

    @Nested
    @DisplayName("I3. 提交门禁：三条真实条件（阶段 3：常量已删除）")
    class SubmissionGateOrdering {

        @Test
        @DisplayName("★ canAcceptSubmission(false) 恒为 false —— 无论有没有活动单")
        void bufferNonEmptyAlwaysRejects() {
            // 空表
            CraftTicketRegistry empty = new CraftTicketRegistry(1);
            assertFalse(empty.canAcceptSubmission(false),
                    "缓冲区非空时必须拒绝：缓冲区按 itemId 聚合、<b>不记录归属</b>，"
                            + "此刻提交新单会让新旧产物的账永久混在一起，再也说不清哪件属于哪一单");

            // 有活动单（更强，但不是本用例要证明的那一条）
            CraftTicketRegistry occupied = new CraftTicketRegistry(1);
            occupied.restore(soundTicket(UUID.randomUUID(), NODE));
            assertFalse(occupied.canAcceptSubmission(false),
                    "有活动单 + 缓冲区非空同样是 false（两条条件同时不成立）");
        }

        @Test
        @DisplayName("★ 第三条条件严格更强：canAcceptSubmission(false) ⊑ canAcceptSubmission()")
        void thirdGateIsStrictlyStronger() {
            // 这是「为什么不能把两条判断复制到调用点」的可执行表述：
            // 带缓冲区的那个方法在所有输入下都 ≤ 不带的那个。
            CraftTicketRegistry empty = new CraftTicketRegistry(1);
            assertTrue(!empty.canAcceptSubmission(false) || empty.canAcceptSubmission(),
                    "带缓冲区检查的版本必须蕴含不带检查的版本（否则说明两者判据不同源）");

            CraftTicketRegistry occupied = new CraftTicketRegistry(1);
            occupied.restore(soundTicket(UUID.randomUUID(), NODE));
            assertTrue(!occupied.canAcceptSubmission(false) || occupied.canAcceptSubmission());
        }

        @Test
        @DisplayName("★ 两条判据不同：缓冲区为空时两者才可能相等")
        void gatesDifferOnlyOnBufferState() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);

            // 缓冲区为空时，两条判断只差「缓冲区」这一维，所以必须相等。
            assertEquals(registry.canAcceptSubmission(),
                    registry.canAcceptSubmission(true),
                    "缓冲区为空时，带/不带缓冲区检查的结果必须一致 —— "
                            + "否则说明两条方法里有第三条隐藏判据");

            // 缓冲区非空时，带检查的那个必须更严（不可能比不带检查的宽松）。
            assertTrue(!registry.canAcceptSubmission(false) || registry.canAcceptSubmission(),
                    "缓冲区非空只可能让结果更严，绝不可能更宽松");
        }

        @Test
        @DisplayName("★ 阶段 3：空表 + 缓冲区空 → 允许提交（不再是恒 false 的常量）")
        void idleRegistryAllowsSubmission() {
            // 阶段 2A 时门禁是写死的 false，所以「恒 false」是白送的断言。
            // 阶段 3 删掉那个常量之后，这条用例才有信息量：
            // 它证明「该允许的时候真的允许」，否则真实合成永远不会发生。
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            assertTrue(registry.canAcceptSubmission(true),
                    "没有任何阻塞条件时必须允许提交 —— 这是 QueueExecutor 真正下单的前提");
        }

        @Test
        @DisplayName("★ BE 的 gate 诊断与 canAcceptSubmission 同源（阶段 3：不再依赖常量）")
        void diagnosticsTrackRealGate() {
            // 阶段 2A 时这条用例的任务是「提醒复核 isSubmitGateOpen 传 true 的语义」——
            // 那时门禁是 false，传什么都是 false，所以那个参数无害。
            //
            // 阶段 3 删掉了常量：isSubmitGateOpen() 现在真的会返回 true，
            // 且它<b>不能</b>再传 ingestBufferEmpty=true（那会让诊断在缓冲区满时
            // 谎报「门禁开着」）。所以这里钉住的是新语义：
            // 「带真实缓冲区状态的判断才是权威，诊断必须与它同源」。
            CraftTicketRegistry registry = new CraftTicketRegistry(1);

            assertTrue(registry.canAcceptSubmission(true),
                    "空表 + 缓冲区空 → 允许提交");
            assertFalse(registry.canAcceptSubmission(false),
                    "缓冲区非空 → 拒绝提交（诊断必须反映这一点）");
            assertNotEquals(registry.canAcceptSubmission(true),
                    registry.canAcceptSubmission(false),
                    "阶段 3 起这两个参数会真的给出不同答案 —— 传 true 会掩盖缓冲区非空的状态");
        }
    }

    // =====================================================================================
    // I4. 陈旧的「待移除」标记
    // =====================================================================================

    @Nested
    @DisplayName("I4. 陈旧待移除标记：不堵 add，但会让 removeByPlayer 静默不记拒绝")
    class StalePendingRemoval {

        @Test
        @DisplayName("★ 对不存在的 id 标记 → add 仍然成功（标记不阻止入队）")
        void staleMarkDoesNotBlockAdd() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.markPendingRemoval("ghost");

            assertTrue(queue.isPendingRemoval("ghost"), "前提：标记确实落下了（类注释允许对不存在的 id 标记）");
            assertFalse(queue.contains("ghost"));

            assertTrue(queue.add("ghost", null, null),
                    "add 只判 entries 是否已有该 id，不判 pendingRemoval —— "
                            + "否则一个孤立的标记会永久挡住这个节点，而玩家完全看不到原因"
                            + "（UpgradeQueue.add 的注释明确要求这一支必须放行）");
            assertEquals(1, queue.size());
        }

        @Test
        @DisplayName("★ 但入队之后该项立刻「取消中」：removeByPlayer 返回 false 且不记拒绝")
        void afterReAddTheEntryLooksLikeItIsCancelling() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.markPendingRemoval("ghost");
            queue.add("ghost", null, null);

            assertFalse(queue.removeByPlayer("ghost"),
                    "它现在既在 entries 里、又在 pendingRemoval 里 → removeByPlayer 走「取消中」分支");
            assertTrue(queue.contains("ghost"), "队列项必须保留（等一个可能永远不来的回调）");
            assertFalse(queue.playerRejected().contains("ghost"),
                    "★ 这是本组最需要记录的一条：拒绝名单<b>没有</b>被写入。"
                            + "所以自动研究下一轮会把 ghost 当成「可买且未拥有」重新考虑 —— "
                            + "玩家刚说「我不要」，系统却可能立刻加回来，且没有任何错误提示。"
                            + "这不是理想行为，但它是当前代码的真实语义（两段式删除的必然代价）");
        }

        @Test
        @DisplayName("★ confirmRemoval 会清掉陈旧标记（这是唯一自愈路径）")
        void confirmRemovalClearsStaleMark() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.markPendingRemoval("ghost");
            queue.add("ghost", null, null);

            queue.confirmRemoval("ghost");

            assertFalse(queue.isPendingRemoval("ghost"), "标记必须被清掉");
            assertFalse(queue.contains("ghost"), "同时把队列项删掉（它在 pendingRemoval 里）");
            assertTrue(queue.isEmpty());
        }

        @Test
        @DisplayName("★ 标记本身不落盘：重启后陈旧标记自然消失（这是设计上唯一的安全阀）")
        void staleMarkDoesNotSurviveRestart() {
            UpgradeQueue source = new UpgradeQueue();
            source.markPendingRemoval("ghost");     // 只标记，不入队

            MapTagNode root = root();
            UpgradeQueueCodec.encode(root, source);

            UpgradeQueue restored = new UpgradeQueue();
            UpgradeQueueCodec.decodeInto(root, restored, null);

            assertFalse(restored.isPendingRemoval("ghost"),
                    "pendingRemoval 刻意不落盘（UpgradeQueue.restore 的注释）："
                            + "存下来会造出一个永远等不到确认的僵尸标记，玩家重启后也删不掉那一项");
            assertTrue(restored.isEmpty());
        }

        @Test
        @DisplayName("clear() 不会清掉只对不存在 id 生效的标记（逐项语义的边界）")
        void clearKeepsStaleMarkForMissingEntry() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("real", null, null);
            queue.markPendingRemoval("ghost");      // ghost 不在 entries 里

            queue.clear();

            assertFalse(queue.contains("real"), "在 entries 里且未标记 → 被清掉");
            assertTrue(queue.isPendingRemoval("ghost"),
                    "★ clear() 逐项遍历 <b>entries</b> 调 remove()，"
                            + "而 remove() 只对 entries 里的 id 判断标记 —— "
                            + "所以「只对不存在 id 生效的标记」会活过 clear()。"
                            + "这不是 leak（它随对象销毁/重启消失），但它是 clear() 不保证清空 pendingRemoval 的证据");
        }
    }

    // =====================================================================================
    // I5. sequence 的单调性跨 clear / restore
    // =====================================================================================

    @Nested
    @DisplayName("I5. nextSequence 不因 clear() 归零（类注释声明的不变量）")
    class SequenceNeverResets {

        @Test
        @DisplayName("★ clear() 之后新入队的项，sequence 仍大于清空前的最大值")
        void sequenceContinuesAfterClear() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("a", null, null);
            queue.add("b", null, null);
            long maxBefore = queue.entries().stream()
                    .mapToLong(dev.voidcore.upgrade.queue.QueueEntry::sequence).max().orElseThrow();

            queue.clear();
            assertTrue(queue.isEmpty(), "前提：清空成功");

            queue.add("c", null, null);
            long newSeq = queue.entries().get(0).sequence();

            assertTrue(newSeq > maxBefore,
                    "clear() 不能把 nextSequence 归零（UpgradeQueue.nextSequence 的注释："
                            + "「只增不减，且不因 clear() 归零」）。"
                            + "归零会让清空后入队的项拿到与历史项相同的序号 —— "
                            + "而「任何时刻所有项的 sequence 互不相同」是排序/去重/日志定位共同依赖的不变量。"
                            + "实测：清空前最大值 " + maxBefore + "，清空后新项 " + newSeq);
        }

        @Test
        @DisplayName("★ restore() 之后紧接着 clear() 再入队：sequence 仍越过全部历史值")
        void sequenceContinuesAfterRestoreThenClear() {
            UpgradeQueue restored = new UpgradeQueue();
            restored.restore(List.of(
                    new dev.voidcore.upgrade.queue.QueueEntry("x", 100L, null, null),
                    new dev.voidcore.upgrade.queue.QueueEntry("y", 200L, null, null)));

            restored.clear();
            restored.add("z", null, null);

            long seq = restored.entries().get(0).sequence();
            assertTrue(seq > 200L,
                    "restore 会把 nextSequence 设成「最大序号 + 1」= 201，"
                            + "clear 不动它 —— 所以新项必须 > 200。实测 " + seq);
        }

        @Test
        @DisplayName("★ 删除最大序号项之后入队：仍不复用它的序号（空洞不回收）")
        void removedSequenceIsNotReused() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("a", null, null);     // seq 0
            queue.add("b", null, null);     // seq 1

            queue.remove("b");              // 删掉最大的那个
            queue.add("c", null, null);

            assertEquals(2L, queue.entries().get(1).sequence(),
                    "新项拿 nextSequence=2，不是复用被删掉的 1 —— "
                            + "复用会让「序号是入队先后的证据」这条排查直觉失效，"
                            + "也会让日志里两条不同时期的记录看起来是同一时刻入队的");
        }

        @Test
        @DisplayName("★ move() 交换后不改变 nextSequence（序列仍严格大于全部现存项）")
        void moveDoesNotDisturbNextSequence() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("a", null, null);
            queue.add("b", null, null);
            queue.add("c", null, null);

            assertTrue(queue.move("a", 1), "前提：a 下移一格");
            assertEquals(List.of("b", "a", "c"),
                    queue.entries().stream()
                            .map(dev.voidcore.upgrade.queue.QueueEntry::nodeId).toList(),
                    "前提：顺序确实变成 b a c");

            long maxSeq = queue.entries().stream()
                    .mapToLong(dev.voidcore.upgrade.queue.QueueEntry::sequence).max().orElseThrow();
            queue.add("d", null, null);
            long newSeq = queue.entries().stream()
                    .filter(e -> e.nodeId().equals("d"))
                    .findFirst().orElseThrow().sequence();

            assertTrue(newSeq > maxSeq,
                    "交换只互换两个既有 sequence，最值不变，所以新项仍取 nextSequence —— "
                            + "实测新项 " + newSeq + "，现存最大值 " + maxSeq);
        }
    }

    // =====================================================================================
    // 附：本类刻意不覆盖的三件事（写下来避免被当成漏测）
    // =====================================================================================

    @Nested
    @DisplayName("附. 刻意不覆盖的边界（需要 MC classpath，只能实机验证）")
    class NotCoveredHere {

        @Test
        @DisplayName("记录：levels / legacyLevels 的存档往返无法在纯 JUnit 里验证")
        void levelsPersistenceNeedsMinecraft() {
            // UpgradeLevels.save() / load() 的签名带 CompoundTag，是 MC 类型；
            // 而它的纯数据层 UpgradeLevelData 已被 UpgradeLevelDataTest 穷举覆盖
            // （含 LEGACY_ORDER 的冻结快照逐项比对）。
            //
            // 因此「upg2 与 upg 同时存在时 upg2 优先」「legacyLevels 字节级保管」
            // 这两条只能靠：① UpgradeLevels.load 的三分支类型检查 + ② 实机存档验证。
            //
            // 本方法存在的唯一目的：把「这里没有测试」变成一条被打过勾的事实，
            // 而不是让读者以为覆盖完整。
            assertTrue(dev.voidcore.logic.UpgradeLevelData.LEGACY_ORDER.length == 9,
                    "纯数据层的迁移表是 9 项（已在 UpgradeLevelDataTest 里逐下标断言）——"
                            + "这条断言只是把「我能在这里触达哪个类」说清楚："
                            + "能触达纯数据层，触达不到带 CompoundTag 的那一层");
        }

        @Test
        @DisplayName("记录：PowerCoreBlockEntity 的 writeToNBT 顺序不在本类验证范围")
        void blockEntityWriteOrderIsOutOfScope() {
            // 「先恢复合成单、再恢复队列」（loadTag 的硬约束）与
            // 「先 flush 缓冲区、再诊断孤儿」（tickServer 的硬约束）
            // 都是 PowerCoreBlockEntity 内部的语句顺序，没有任何纯 JDK 的借口可以观测到它们。
            //
            // 它们只有两个守护手段：
            //   ① 源码注释（已写得很详细，含反例后果）；
            //   ② 人工评审。
            // 本组不受命改 PowerCoreBlockEntity 的存档写入逻辑，也不假装能测它。
            assertNull(null, "占位：这条路只能靠评审");
        }
    }
}
