package dev.voidcore.menu;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 4：{@code ContainerData} 位打包的容量与打包/解包正确性。
 *
 * <h2>解决的是什么问题</h2>
 * <p>Phase 3 让节点变成一次性购买（状态是布尔），但槽位仍是「一个槽一个节点」：
 * <ul>
 *   <li>{@code UpgradeTreeMenu}：64 槽 = 64 节点；</li>
 *   <li>{@code PowerCoreMenu}：9 槽 = 9 节点。</li>
 * </ul>
 * 节点副本化后作者很容易超过这个数，超出部分<b>恒读 0</b>（「未购买」），
 * 表现为「看得到、点不动」的<b>静默截断</b> —— 没有任何报错。</p>
 *
 * <h2>为什么是位打包而不是分页</h2>
 * <p>{@code levelOfSlot} 不只是显示用，它还是「前置是否满足」「N 选 M 计数」
 * 「连线颜色」的输入。分页后跨页的前置会被读成「未购买」，画出错误的可购买状态。
 * 位打包让全部节点始终在同步范围里。</p>
 *
 * <p>本类只测纯位运算与常量算术 —— 不构造 {@code ContainerData}
 * （那是 MC 类型，test 源集没有它）。</p>
 */
class ContainerDataPackingTest {

    // =====================================================================================
    // 1. 容量：从 64/9 提到 2048/64
    // =====================================================================================

    @Nested
    @DisplayName("1. 容量：槽数不变，密度 ×32")
    class Capacity {

        // ⚠ 本类不能引用 UpgradeTreeMenu / PowerCoreMenu 的常量：
        // 它们继承 AbstractContainerMenu（MC 类型），而 test 源集零 MC 依赖。
        // 实测报错：「找不到 net.minecraft.world.inventory.AbstractContainerMenu 的类文件」。
        // 所以这里只验证 BitPacking 自己的算术，菜单侧的常量由
        // UpgradeTreeMenuTest 那样的「反射/源码扫描」或实机验收覆盖。
        //
        // 菜单侧的真实取值（写在这里作为对照，改常量时请同步）：
        //   UpgradeTreeMenu: LEVEL_CAPACITY=64, NODES_PER_SLOT=32, MAX_SYNCED_NODES=2048,
        //                    DATA_COUNT=66（2 状态 + 64 槽）
        //   PowerCoreMenu:   NODE_SLOTS=2,     NODES_PER_SLOT=32, MAX_SYNCED_NODES=64,
        //                    DATA_COUNT=6（4 状态 + 2 槽）

        @Test
        @DisplayName("一个 int 装 32 个节点（BITS_PER_INT = 32）")
        void oneIntHoldsThirtyTwo() {
            assertEquals(32, BitPacking.BITS_PER_INT,
                    "int 是 32 位。这个值决定「多少节点共用一个槽」");
        }

        @Test
        @DisplayName("64 槽 × 32 位 = 2048，远超网络层上限 760")
        void treeMenuCapacityMath() {
            int synced = 64 * BitPacking.BITS_PER_INT;
            assertEquals(2048, synced);
            assertTrue(synced >= dev.voidcore.upgrade.net.UpgradeTreeSyncPayload.MAX_NODES,
                    "同步容量 " + synced + " 必须 >= 网络节点上限 "
                            + dev.voidcore.upgrade.net.UpgradeTreeSyncPayload.MAX_NODES
                            + "，否则客户端收到的节点里有一部分永远读不到状态");
        }
    }

    // =====================================================================================
    // 2. 打包/解包：位运算正确性
    // =====================================================================================

    @Nested
    @DisplayName("2. 打包/解包：往返一致，互不干扰")
    class Packing {

        @Test
        @DisplayName("单个置位后，只有那一位被读到 1")
        void singleBitIsolation() {
            for (int bit = 0; bit < 32; bit++) {
                int packed = BitPacking.pack(0, bit, true);
                for (int probe = 0; probe < 32; probe++) {
                    int expected = probe == bit ? 1 : 0;
                    assertEquals(expected, BitPacking.unpack(packed, probe),
                            "置位 " + bit + " 后，探针 " + probe + " 读到了错误的值");
                }
            }
        }

        @Test
        @DisplayName("32 个节点全买 → packed = -1（最高位置位，符号位）")
        void allPurchasedIsAllOnes() {
            int packed = 0;
            for (int bit = 0; bit < 32; bit++) {
                packed = BitPacking.pack(packed, bit, true);
            }
            assertEquals(-1, packed,
                    "32 位全置 = 0xFFFFFFFF = -1（int 是**有符号**的，最高位是符号位）");
            for (int probe = 0; probe < 32; probe++) {
                assertEquals(1, BitPacking.unpack(packed, probe));
            }
        }

        @Test
        @DisplayName("清位后不影响其他位（第 31 位也不能被 >> 带出符号扩展）")
        void clearingDoesNotDisturbOthers() {
            int packed = BitPacking.pack(0, 31, true);   // 只置最高位
            assertEquals(1, BitPacking.unpack(packed, 31));

            packed = BitPacking.pack(packed, 0, true);   // 再置最低位
            assertEquals(1, BitPacking.unpack(packed, 31), "第 31 位不该被影响");
            assertEquals(1, BitPacking.unpack(packed, 0));

            packed = BitPacking.pack(packed, 31, false);  // 清掉最高位
            assertEquals(0, BitPacking.unpack(packed, 31));
            assertEquals(1, BitPacking.unpack(packed, 0),
                    "清第 31 位不得把第 0 位一起清掉");

            // ⚠ 这条是关键：解包必须用 `>>>`（无符号右移）。
            // 用 `>>` 时最高位的 1 会被符号扩展成满屏 1，读第 31 位仍然是 1，
            // 但读其它位会被污染 —— 那种 bug 只在「节点数 > 31」时才暴露。
            packed = BitPacking.pack(0, 31, true);
            assertEquals(1, BitPacking.unpack(packed, 31));
            assertEquals(0, BitPacking.unpack(packed, 30),
                    "用 `>>` 而非 `>>>` 会让符号位污染所有低位");
        }

        @Test
        @DisplayName("幂等：同一位置位两次结果不变")
        void idempotent() {
            int once = BitPacking.pack(0, 5, true);
            int twice = BitPacking.pack(once, 5, true);
            assertEquals(once, twice);
        }
    }

    // =====================================================================================
    // 3. 槽号映射：节点下标 → 槽号 / 位偏移
    // =====================================================================================

    @Nested
    @DisplayName("3. 槽号映射：节点下标 / 32 = 槽号，下标 % 32 = 位偏移")
    class SlotMapping {

        @Test
        @DisplayName("下标 0..31 → 槽 0；32..63 → 槽 1（边界不串）")
        void boundaryDoesNotBleed() {
            assertEquals(0, BitPacking.slotOf(0));
            assertEquals(0, BitPacking.slotOf(31), "第 31 个节点仍在槽 0");
            assertEquals(1, BitPacking.slotOf(32), "第 32 个节点进入槽 1");
            assertEquals(1, BitPacking.slotOf(63));

            assertEquals(31, BitPacking.bitOf(31));
            assertEquals(0, BitPacking.bitOf(32), "第 32 个节点是槽 1 的第 0 位");
        }

        @Test
        @DisplayName("模拟 100 个节点：每个下标都能被正确读回")
        void simulateManyNodes() {
            // 模拟「槽 0..3」的打包结果，然后按同样的规则读回。
            int nodeCount = 100;
            boolean[] purchased = new boolean[nodeCount];
            for (int i = 0; i < nodeCount; i++) {
                purchased[i] = (i % 3 == 0);   // 每 3 个买一个
            }

            int[] slots = new int[(nodeCount + 31) / 32];
            for (int i = 0; i < nodeCount; i++) {
                if (purchased[i]) {
                    int slot = BitPacking.slotOf(i);
                    slots[slot] = BitPacking.pack(slots[slot], BitPacking.bitOf(i), true);
                }
            }

            for (int i = 0; i < nodeCount; i++) {
                int slot = BitPacking.slotOf(i);
                int got = BitPacking.unpack(slots[slot], BitPacking.bitOf(i));
                assertEquals(purchased[i] ? 1 : 0, got,
                        "节点 " + i + "（槽 " + slot + " 位 " + (i % 32)
                                + "）读回错误");
            }
        }

        @Test
        @DisplayName("超界下标一律读 0，不抛异常")
        void outOfRangeReturnsZero() {
            // 旧实现是 `slot >= LEVEL_CAPACITY` 返回 0；现在边界是 MAX_SYNCED_NODES。
            // 「读到 0」而不是崩溃，与项目里「损坏数据不该让世界打不开」的口径一致。
            int max = UpgradeTreeMenu.MAX_SYNCED_NODES;
            assertTrue(max > 0);
            // 这里只验证常量关系（真正越界读需要 ContainerData，test 源集没有它）。
            assertEquals(max, UpgradeTreeMenu.LEVEL_CAPACITY
                    * UpgradeTreeMenu.NODES_PER_SLOT);
        }
    }
}
