package dev.voidcore.upgrade.queue.craft;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护 {@link CraftIngestBuffer} 的<b>物品不丢 / 物品不复制</b>契约。
 *
 * <h2>为什么这个类是阶段 2B 的胜负手</h2>
 * <p>AE2 的 {@code CraftingCpuLogic#pushItems} 会忽略 {@code insertCraftedItems}
 * 返回的未插入量，照样 {@code finishJob(true)}。也就是说：<b>「没放进去」这个事实
 * 不能交回给 AE2</b>，必须我们在同一次调用里把物品接住。本类就是那只手 ——
 * 所以它一旦判错，代价直接是玩家资产蒸发（丢物）或凭空多出物品（复制）。</p>
 *
 * <h2>本类钉住的三组不变量</h2>
 * <ol>
 *   <li><b>接住多少就报多少</b>：{@code accept} 的返回值是「我真的接住了多少」，
 *       受 {@code free()} 限制，绝不谎报；接不下就是 0，不是异常也不是静默吞掉。</li>
 *   <li><b>只扣真正插入成功的量</b>：{@code flush} 必须「先摘快照、再试插入、
 *       最后扣账」。顺序反了就会「插入失败但账已扣」（丢物）或
 *       「插入了却不扣账」（下次再插一遍 → 复制）。</li>
 *   <li><b>容量是硬上限</b>：无上限的缓冲区等于让物品凭空住在核心方块里，
 *       玩家可以当无限箱子用，也能靠它绕过网络容量。{@code restore} 超限时
 *       按顺序收下、后面的丢弃并<b>如实报告</b>数量。</li>
 * </ol>
 *
 * <p><b>零 Minecraft 依赖</b>：只碰 {@code java.util.*}、{@code java.util.concurrent.atomic}
 * （仅为统计 sink 总插入量）、JUnit 与本类。</p>
 */
class CraftIngestBufferTest {

    private static final String IRON = "minecraft:iron_ingot";
    private static final String GOLD = "minecraft:gold_ingot";
    private static final String DIAMOND = "minecraft:diamond";

    // =====================================================================================
    // 构造与容量
    // =====================================================================================

    @Nested
    @DisplayName("构造与容量：容量是硬上限，且必须为正")
    class CapacityContract {

        @Test
        @DisplayName("capacity <= 0 构造器抛 IllegalArgumentException")
        void rejectsNonPositiveCapacity() {
            assertThrows(IllegalArgumentException.class, () -> new CraftIngestBuffer(0),
                    "容量 0 的缓冲区等于「什么都不接」，但调用方会以为物品被接住了 —— "
                            + "那是把丢物伪装成成功");
            assertThrows(IllegalArgumentException.class, () -> new CraftIngestBuffer(-1),
                    "负容量是上游算错的信号，必须在构造期就炸，而不是等到 accept 时行为诡异");
            assertEquals(CraftIngestBuffer.DEFAULT_CAPACITY, new CraftIngestBuffer().capacity(),
                    "无参构造必须用声明的默认容量（8192）—— 换个数字就是静默改变了"
                            + "「核心能暂存多少物品」这个玩家可感知的设定");
        }

        @Test
        @DisplayName("canReserve：刚好够 → true；多 1 → false；不需要空间 → true")
        void canReserveBoundaries() {
            CraftIngestBuffer buffer = new CraftIngestBuffer(10);
            assertEquals(5L, buffer.accept(IRON, 5L), "前提：先占掉 5 个");

            assertTrue(buffer.canReserve(5L),
                    "刚好够就必须放行：这里返回 false 会让调度器白白放弃一次本可完成的合成");
            assertFalse(buffer.canReserve(6L),
                    "多 1 个就要拒绝：AE2 是在任务跑到最后才投产物，那时才发现装不下就晚了 —— "
                            + "预留校验是唯一的拦截点");
            assertTrue(buffer.canReserve(0L), "0 件不需要空间，返回 false 会让空产出计划被莫名其妙拒绝");
            assertTrue(buffer.canReserve(-3L), "负数同样不需要空间；报 false 会让上游把它当成容量不足");
        }

        @Test
        @DisplayName("缓冲区满之后 accept 返回 0（并且账目不再增长）")
        void fullBufferAcceptsNothing() {
            CraftIngestBuffer buffer = new CraftIngestBuffer(10);
            assertEquals(10L, buffer.accept(IRON, 10L), "前提：正好填满");
            assertEquals(0L, buffer.free(), "满时剩余容量必须是 0，不能是负数");

            assertEquals(0L, buffer.accept(GOLD, 1L),
                    "满了还返回正数就是谎报 —— 调用方会据此认为物品已安顿好而不再重试");
            assertEquals(10L, buffer.used(), "失败的 accept 不得改动 used");
            assertEquals(0L, buffer.amountOf(GOLD), "接不下的物品一个都不许记账");
        }
    }

    // =====================================================================================
    // accept
    // =====================================================================================

    @Nested
    @DisplayName("accept()：返回值是「真的接住了多少」")
    class Accepting {

        @Test
        @DisplayName("完整接收：空间足够时全额收下")
        void acceptsInFull() {
            CraftIngestBuffer buffer = new CraftIngestBuffer(100);
            assertEquals(16L, buffer.accept(IRON, 16L),
                    "空间足够就必须全额接住：少接一个就是丢一个玩家的产物");
            assertEquals(16L, buffer.used());
            assertEquals(84L, buffer.free());
            assertEquals(16L, buffer.amountOf(IRON));
        }

        @Test
        @DisplayName("部分插入：容量 10 时 accept(15) 只收 10，并如实返回 10")
        void acceptsPartialWhenCapacityLimited() {
            CraftIngestBuffer buffer = new CraftIngestBuffer(10);
            assertEquals(10L, buffer.accept(IRON, 15L),
                    "返回值必须是「实际接住」而不是「请求量」—— 谎报 15 会让上游以为 5 个也进去了");
            assertEquals(10L, buffer.used(), "账目按实际接住的数量记");
            assertEquals(0L, buffer.free(), "挤满之后没有剩余");
            assertTrue(buffer.selfCheck().isEmpty(), "部分接收之后内部仍须自洽");
        }

        @Test
        @DisplayName("同种产物跨多个 ItemStack：连续 accept 是累加，不是覆盖")
        void accumulatesSameItemId() {
            CraftIngestBuffer buffer = new CraftIngestBuffer(100);
            buffer.accept(IRON, 3L);
            buffer.accept(IRON, 4L);
            buffer.accept(IRON, 5L);

            assertEquals(12L, buffer.amountOf(IRON),
                    "AE2 会把同一种产物分成多个 ItemStack 分几次投递；若这里是覆盖写入，"
                            + "前两次的物品就凭空消失了");
            assertEquals(12L, buffer.used(), "used 必须跟着累加");
            assertEquals(1, buffer.contents().size(), "同一个 itemId 只该有一条账");
        }

        @Test
        @DisplayName("多种产物：三个键俱全，used 等于总和")
        void tracksMultipleItemIds() {
            CraftIngestBuffer buffer = new CraftIngestBuffer(100);
            buffer.accept(IRON, 3L);
            buffer.accept(GOLD, 4L);
            buffer.accept(DIAMOND, 5L);

            Map<String, Long> contents = buffer.contents();
            assertEquals(3, contents.size(), "三种产物必须各自记账，不能互相顶替");
            assertEquals(3L, contents.get(IRON).longValue());
            assertEquals(4L, contents.get(GOLD).longValue());
            assertEquals(5L, contents.get(DIAMOND).longValue());
            assertEquals(12L, buffer.used(), "used 必须是三者的总和（它决定还能接多少）");
            assertTrue(buffer.selfCheck().isEmpty());
        }

        @Test
        @DisplayName("非法入参：null → NPE；空白 → IAE；amount <= 0 → 返回 0 且不记账")
        void rejectsIllegalInput() {
            CraftIngestBuffer buffer = new CraftIngestBuffer(10);
            assertThrows(NullPointerException.class, () -> buffer.accept(null, 1L),
                    "null itemId 无法落盘、也无法在日志里 grep，必须在入口挡住");
            assertThrows(IllegalArgumentException.class, () -> buffer.accept("   ", 1L),
                    "空白 itemId 与 null 同罪：它会在存档里变成一条无名账");
            assertEquals(0L, buffer.accept(IRON, 0L),
                    "0 件不是错误，只是没有东西可接 —— 抛异常会打断 AE2 的投递循环");
            assertEquals(0L, buffer.accept(IRON, -5L),
                    "负数不该记账：放过它会让 used 变成负数，free 虚高，最终接受超量物品");
            assertEquals(0L, buffer.used(), "以上调用一个都不许改动账目");
            assertTrue(buffer.isEmpty(), "账目仍为空");
        }
    }

    // =====================================================================================
    // flush
    // =====================================================================================

    @Nested
    @DisplayName("flush()：只扣「真正插入成功」的量，失败原样留账")
    class Flushing {

        @Test
        @DisplayName("ME 网络离线：sink 恒返回 0 → 返回空列表，账目完全不变")
        void offlineLeavesLedgerUntouched() {
            CraftIngestBuffer buffer = new CraftIngestBuffer(100);
            buffer.accept(IRON, 16L);

            List<CraftIngestBuffer.Flushed> flushed = buffer.flush((itemId, amount) -> 0L);

            assertTrue(flushed.isEmpty(),
                    "没插进去任何东西就不能报「已转存」—— 那会让日志骗人，也会让人以为可以清账");
            assertEquals(16L, buffer.amountOf(IRON),
                    "网络离线时物品必须原样留在账上：这是「不丢物」的底线");
            assertEquals(16L, buffer.used(), "used 不得因一次失败的 flush 变化");
            assertEquals(1, buffer.snapshot().size(), "快照内容不变，下次网络恢复还能再试");
        }

        @Test
        @DisplayName("恢复转存中途再次卸载：只成功一半 → 剩余留账，再 flush 继续")
        void partialFlushKeepsRemainder() {
            CraftIngestBuffer buffer = new CraftIngestBuffer(100);
            buffer.accept(IRON, 10L);

            // 网络只收下 5 个就满了（区块卸载 / CPU 离线 / 网络变满，都是这个形态）。
            List<CraftIngestBuffer.Flushed> first = buffer.flush((itemId, amount) -> 5L);
            assertEquals(1, first.size(), "成功了一部分就必须有记录，供日志与补偿排查");
            assertEquals(5L, first.get(0).amount(), "只记真正进去的那 5 个");
            assertEquals(5L, buffer.amountOf(IRON),
                    "剩下的 5 个必须留在账上 —— 扣掉它们就是凭空销毁玩家物品");
            assertEquals(5L, buffer.used());

            // 网络恢复，再 flush 一次把剩下的送走。
            List<CraftIngestBuffer.Flushed> second = buffer.flush((itemId, amount) -> amount);
            assertEquals(1, second.size());
            assertEquals(5L, second.get(0).amount(), "第二次只该送走剩下那 5 个，不能重送前面的");
            assertEquals(0L, buffer.used());
            assertTrue(buffer.isEmpty(), "全部转存后账目自然清空（靠 flush，不是靠 clear）");
        }

        @Test
        @DisplayName("重复转存不重复产生物品：已空的 buffer 再 flush 返回空列表，总量不变")
        void repeatedFlushDoesNotDuplicate() {
            CraftIngestBuffer buffer = new CraftIngestBuffer(100);
            buffer.accept(DIAMOND, 7L);

            AtomicLong insertedTotal = new AtomicLong();
            CraftIngestBuffer.FlushSink countingSink = (itemId, amount) -> {
                insertedTotal.addAndGet(amount);
                return amount;
            };

            assertEquals(7L, buffer.flush(countingSink).get(0).amount());
            assertEquals(0L, buffer.used(), "第一次就全送走了");

            assertTrue(buffer.flush(countingSink).isEmpty(),
                    "同一个已空的 buffer 第二次 flush 必须什么都不做 —— "
                            + "这是最直接的防复制断言：否则网络每 tick 都会多出一份产物");
            assertEquals(7L, insertedTotal.get(),
                    "两次 flush 之后进入网络的物品总量必须仍是 7。变成 14 就是复制，"
                            + "在 ME 网络里等同于刷物品");
        }

        @Test
        @DisplayName("sink 返回超过请求量时被夹住：不超扣、不出现负账")
        void clampsOversizedInsertResult() {
            CraftIngestBuffer buffer = new CraftIngestBuffer(100);
            buffer.accept(IRON, 5L);

            List<CraftIngestBuffer.Flushed> flushed = buffer.flush((itemId, amount) -> 100L);
            assertEquals(1, flushed.size());
            assertEquals(5L, flushed.get(0).amount(),
                    "转存器自报 100 只能是实现 bug；按 100 扣账会把 used 扣成负数");
            assertEquals(0L, buffer.used(), "账目最多只能清到我实际拥有的量");
            assertFalse(buffer.used() < 0L, "used 一旦为负，free() 就会虚高，后续会接收超量物品");
            assertTrue(buffer.isEmpty());
            assertTrue(buffer.selfCheck().isEmpty(), "夹住之后内部必须自洽");

            // 反向：转存器返回负数（同样是 bug）必须当作「没进去」，绝不加账也不会减少。
            buffer.accept(GOLD, 3L);
            assertTrue(buffer.flush((itemId, amount) -> -1L).isEmpty(),
                    "负数返回值不是「已转存」，不能记成成功");
            assertEquals(3L, buffer.amountOf(GOLD), "账目原样保留，下次再试");
        }

        @Test
        @DisplayName("转存器抛异常：该物品原样留账，不影响其它物品")
        void sinkExceptionIsIsolatedPerItem() {
            CraftIngestBuffer buffer = new CraftIngestBuffer(100);
            buffer.accept(IRON, 5L);
            buffer.accept(GOLD, 6L);

            List<CraftIngestBuffer.Flushed> flushed = buffer.flush((itemId, amount) -> {
                if (IRON.equals(itemId)) {
                    throw new IllegalStateException("模拟 AE2 侧在插入时抛错");
                }
                return amount;
            });

            assertEquals(1, flushed.size(), "只有黄金那一条该成功；铁那一单抛异常不该中断整次 flush");
            assertEquals(GOLD, flushed.get(0).itemId());
            assertEquals(5L, buffer.amountOf(IRON),
                    "抛异常的物品必须原样留在账上 —— 异常不等于「已转存」，扣账就是丢物");
            assertEquals(0L, buffer.amountOf(GOLD), "成功的那一条正常扣账");
            assertEquals(5L, buffer.used());
            assertTrue(buffer.selfCheck().isEmpty(), "异常路径之后内部仍须自洽");
        }
    }

    // =====================================================================================
    // 存档往返
    // =====================================================================================

    @Nested
    @DisplayName("snapshot() / restore()：跨重启不丢、不超容量、坏条目不算「放不下」")
    class Persistence {

        @Test
        @DisplayName("NBT 往返：snapshot → 新 buffer restore → contents 相等")
        void snapshotRoundTrips() {
            CraftIngestBuffer original = new CraftIngestBuffer(100);
            original.accept(IRON, 3L);
            original.accept(GOLD, 4L);
            original.accept(DIAMOND, 5L);

            List<CraftIngestBuffer.Entry> entries = original.snapshot();
            assertEquals(3, entries.size(), "每种产物一条条目");

            CraftIngestBuffer restored = new CraftIngestBuffer(100);
            assertEquals(0L, restored.restore(entries), "容量足够时不许丢弃任何条目");

            assertEquals(original.contents(), restored.contents(),
                    "落盘再读回来必须一模一样：这里差一个数，服务器重启就吞掉玩家一份产物");
            assertEquals(original.used(), restored.used(), "used 必须能由恢复内容重建");
            assertTrue(restored.selfCheck().isEmpty(), "恢复出来的账必须自洽");
        }

        @Test
        @DisplayName("容量超限的 restore：按顺序收下，dropped 非零，used == capacity")
        void restoreClampsToCapacity() {
            CraftIngestBuffer buffer = new CraftIngestBuffer(10);
            long dropped = buffer.restore(List.of(
                    new CraftIngestBuffer.Entry("a:first", 8L),
                    new CraftIngestBuffer.Entry("b:second", 8L)));

            assertEquals(6L, dropped,
                    "放不下的量必须如实报告 —— 调用方要把它记成 ERROR，那是数据损坏的信号");
            assertEquals(10L, buffer.used(), "used 必须停在 capacity，不能越界");
            assertEquals(0L, buffer.free());
            assertEquals(8L, buffer.amountOf("a:first"), "前面的条目先被收下（整体拒绝会让全部缓冲物品消失）");
            assertEquals(2L, buffer.amountOf("b:second"), "后面的按剩余容量部分收下");
            assertTrue(buffer.selfCheck().isEmpty(), "被截断之后内部仍须自洽");
        }

        @Test
        @DisplayName("restore 跳过坏条目，且不把它算进 dropped")
        void restoreSkipsBadEntries() {
            CraftIngestBuffer buffer = new CraftIngestBuffer(100);
            long dropped = buffer.restore(List.of(
                    new CraftIngestBuffer.Entry(IRON, 0L),
                    new CraftIngestBuffer.Entry(GOLD, -5L),
                    new CraftIngestBuffer.Entry(DIAMOND, 4L)));

            assertEquals(0L, dropped,
                    "坏条目不是「容量不够」，混进 dropped 会让存档损坏被报成容量不足，排查方向全错");
            assertEquals(4L, buffer.used(), "只有合法条目被收下");
            assertEquals(0L, buffer.restore(null), "null 表示没有要恢复的内容，不是错误");
        }
    }

    // =====================================================================================
    // 诊断与清空
    // =====================================================================================

    @Nested
    @DisplayName("selfCheck() / clear() / describe()")
    class Diagnostics {

        @Test
        @DisplayName("selfCheck() 在正常状态下返回空列表")
        void selfCheckIsCleanWhenHealthy() {
            CraftIngestBuffer empty = new CraftIngestBuffer(10);
            assertTrue(empty.selfCheck().isEmpty(), "空 buffer 是自洽的；这里报问题会让调试命令永远在喊狼来了");

            empty.accept(IRON, 4L);
            empty.accept(GOLD, 6L);
            empty.flush((itemId, amount) -> amount);
            empty.accept(DIAMOND, 1L);
            assertTrue(empty.selfCheck().isEmpty(),
                    "正常收发之后 used 与实际求和必须一致；不一致说明某条路径漏了加减账");
        }

        @Test
        @DisplayName("clear() 之后 used == 0 且 isEmpty()")
        void clearResetsEverything() {
            CraftIngestBuffer buffer = new CraftIngestBuffer(10);
            buffer.accept(IRON, 5L);
            assertFalse(buffer.isEmpty(), "前提：清空前确实有东西");

            buffer.clear();
            assertEquals(0L, buffer.used(), "清空必须同时归零 used —— 只清 map 会让 free() 永远偏小");
            assertTrue(buffer.isEmpty(), "isEmpty 走的是 map 判空，必须同步");
            assertEquals(10L, buffer.free(), "清空后容量应当全部可用");
            assertTrue(buffer.selfCheck().isEmpty());
            assertTrue(buffer.describe() != null && buffer.describe().contains("空"),
                    "describe() 在空态要给出一眼可辨的文案（日志排查用）");
        }
    }
}
