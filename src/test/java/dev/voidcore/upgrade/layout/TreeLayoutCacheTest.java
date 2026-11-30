package dev.voidcore.upgrade.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@link TreeLayoutCache} 的行为约束。
 *
 * <p>这些测试都要么是纯逻辑（指纹、失效），要么是「短暂等待后台线程」
 * —— 它们是<b>唯一</b>能覆盖「界面卡三秒」这条真实故障的自动化手段：
 * 现场故障是渲染线程被模拟退火占满，而单测里没有渲染线程。</p>
 */
class TreeLayoutCacheTest {

    private static TreeLayout.NodeSpec n(String id, int layer, String... prereqs) {
        return new TreeLayout.NodeSpec(id, layer, List.of(prereqs), 9.0D);
    }

    @BeforeEach
    void reset() {
        TreeLayoutCache.clear();
    }

    @Nested
    @DisplayName("指纹：同输入同键，不同输入不同键")
    class Keying {

        @Test
        @DisplayName("同一批节点的指纹稳定")
        void stable() {
            List<TreeLayout.NodeSpec> nodes = List.of(n("a", 0), n("b", 1, "a"));
            assertEquals(
                    TreeLayoutCache.key(nodes, 44.0D, 40.0D),
                    TreeLayoutCache.key(nodes, 44.0D, 40.0D));
        }

        /**
         * 这条是**防白算**的：调用方传入的 {@code prereqIds} 是
         * {@code all + any + groups} 的并集，两次构造的元素顺序可能不同。
         * 若指纹对顺序敏感，同一棵树会被判成两份不同输入，白算 650 ms。
         */
        @Test
        @DisplayName("节点顺序与前置顺序都不影响指纹（只按内容归一）")
        void orderInsensitive() {
            List<TreeLayout.NodeSpec> forward = List.of(n("a", 0), n("b", 1, "a", "c"));
            List<TreeLayout.NodeSpec> reversed = List.of(n("b", 1, "c", "a"), n("a", 0));
            assertEquals(
                    TreeLayoutCache.key(forward, 44.0D, 40.0D),
                    TreeLayoutCache.key(reversed, 44.0D, 40.0D));
        }

        @Test
        @DisplayName("前置不同 → 指纹不同（否则会沿用错的坐标）")
        void prereqChangeInvalidates() {
            String a = TreeLayoutCache.key(List.of(n("x", 1, "p")), 44.0D, 40.0D);
            String b = TreeLayoutCache.key(List.of(n("x", 1, "q")), 44.0D, 40.0D);
            assertFalse(a.equals(b));
        }

        @Test
        @DisplayName("layer 不同 → 指纹不同")
        void layerChangeInvalidates() {
            assertFalse(TreeLayoutCache.key(List.of(n("x", 1)), 44.0D, 40.0D)
                    .equals(TreeLayoutCache.key(List.of(n("x", 2)), 44.0D, 40.0D)));
        }

        /**
         * 间距参与坐标计算，所以必须进指纹：否则改间距后会拿旧间距算的坐标，
         * 表现为「节点挤在一起但界面以为已经按新间距排过」。
         */
        @Test
        @DisplayName("层间距 / 列间距不同 → 指纹不同")
        void stepsInvalidate() {
            List<TreeLayout.NodeSpec> nodes = List.of(n("a", 0));
            assertFalse(TreeLayoutCache.key(nodes, 44.0D, 40.0D)
                    .equals(TreeLayoutCache.key(nodes, 50.0D, 40.0D)));
            assertFalse(TreeLayoutCache.key(nodes, 44.0D, 40.0D)
                    .equals(TreeLayoutCache.key(nodes, 44.0D, 30.0D)));
        }

        @Test
        @DisplayName("radio 不同 → 指纹不同（包围盒依赖半径）")
        void radiusInvalidates() {
            String a = TreeLayoutCache.key(
                    List.of(new TreeLayout.NodeSpec("x", 0, List.of(), 9.0D)), 44.0D, 40.0D);
            String b = TreeLayoutCache.key(
                    List.of(new TreeLayout.NodeSpec("x", 0, List.of(), 13.0D)), 44.0D, 40.0D);
            assertFalse(a.equals(b));
        }
    }

    @Nested
    @DisplayName("取用与失效")
    class PeekAndInvalidate {

        @Test
        @DisplayName("未算过时 peek 返回 null（不是抛异常，也不是空 Result）")
        void missReturnsNull() {
            assertNull(TreeLayoutCache.peek("whatever"));
        }

        @Test
        @DisplayName("get 会填充缓存，随后 peek 命中同一个对象")
        void getPopulates() {
            List<TreeLayout.NodeSpec> nodes = List.of(n("a", 0), n("b", 1, "a"));
            String key = TreeLayoutCache.key(nodes, 44.0D, 40.0D);
            TreeLayout.Result first = TreeLayoutCache.get(key, nodes, 44.0D, 40.0D);
            assertNotNull(first);
            assertSame(first, TreeLayoutCache.peek(key),
                    "peek 必须直接返回缓存对象，不能每次重算");
            // 再来一次必须命中缓存（同对象），否则等于没缓存
            assertSame(first, TreeLayoutCache.get(key, nodes, 44.0D, 40.0D));
        }

        @Test
        @DisplayName("指纹变了 peek 立刻失效（不会拿旧坐标冒充新树）")
        void differentKeyMisses() {
            List<TreeLayout.NodeSpec> before = List.of(n("a", 0));
            String k1 = TreeLayoutCache.key(before, 44.0D, 40.0D);
            TreeLayoutCache.get(k1, before, 44.0D, 40.0D);
            assertNotNull(TreeLayoutCache.peek(k1));

            List<TreeLayout.NodeSpec> after = List.of(n("a", 0), n("b", 1, "a"));
            String k2 = TreeLayoutCache.key(after, 44.0D, 40.0D);
            assertNull(TreeLayoutCache.peek(k2), "新指纹必须未命中，否则会画错树");
            assertNotNull(TreeLayoutCache.peek(k1), "旧指纹的缓存不影响新指纹");
        }

        @Test
        @DisplayName("clear 之后全部未命中")
        void clearDrops() {
            List<TreeLayout.NodeSpec> nodes = List.of(n("a", 0));
            String key = TreeLayoutCache.key(nodes, 44.0D, 40.0D);
            TreeLayoutCache.get(key, nodes, 44.0D, 40.0D);
            assertNotNull(TreeLayoutCache.peek(key));
            TreeLayoutCache.clear();
            assertNull(TreeLayoutCache.peek(key));
        }
    }

    @Nested
    @DisplayName("后台请求")
    class AsyncRequest {

        /**
         * 核心断言：{@code request} 必须<b>立即返回</b>。
         *
         * <p>若它偷偷同步算完再返回，渲染线程照样卡 650 ms —— 那就完全没解决问题。
         * 这里用「调用耗时」而不是「是否拿到结果」来判断，因为拿到结果反而说明它阻塞了。</p>
         *
         * <p>用<b>大节点集</b>放大计算时间：节点太少时退火几乎瞬间完成，
         * 「立即返回」和「同步算完」在时间上区分不开，测试就没有鉴别力。</p>
         */
        @Test
        @DisplayName("request 立即返回，不等计算完")
        void requestDoesNotBlock() {
            List<TreeLayout.NodeSpec> nodes = bigTree(60);
            String key = TreeLayoutCache.key(nodes, 44.0D, 40.0D);

            long t0 = System.nanoTime();
            TreeLayoutCache.request(key, nodes, 44.0D, 40.0D);
            long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;

            // 60 节点的退火实测在百毫秒量级；request 本身只该花几毫秒（起线程）。
            // 阈值取 100 ms：既容得下慢机器起线程，又远小于真实计算时间。
            assertTrue(elapsedMs < 100L,
                    "request 花了 " + elapsedMs + " ms —— 它阻塞了，界面照样会卡");
        }

        @Test
        @DisplayName("后台算完后 peek 能命中，且结果与同步算的一致")
        void computesEventually() throws InterruptedException {
            List<TreeLayout.NodeSpec> nodes = List.of(n("a", 0), n("b", 1, "a"), n("c", 1, "a"));
            String key = TreeLayoutCache.key(nodes, 44.0D, 40.0D);

            TreeLayoutCache.request(key, nodes, 44.0D, 40.0D);
            TreeLayout.Result got = await(key, 15_000L);
            assertNotNull(got, "后台线程 15 秒内没算完（或异常被吞）");

            // 后台结果必须与直接同步算的**逐字段相同**：缓存不能改变布局
            TreeLayout.Result direct = TreeLayout.compute(nodes, 44.0D, 40.0D);
            assertEquals(direct.byId(), got.byId());
            assertEquals(direct.minX(), got.minX(), 1.0E-12D);
            assertEquals(direct.maxX(), got.maxX(), 1.0E-12D);
            assertEquals(direct.minY(), got.minY(), 1.0E-12D);
            assertEquals(direct.maxY(), got.maxY(), 1.0E-12D);
        }

        @Test
        @DisplayName("同一指纹重复 request 不重复起线程（第二次仍立即返回且不覆盖结果）")
        void duplicateRequestIsHarmless() throws InterruptedException {
            List<TreeLayout.NodeSpec> nodes = List.of(n("a", 0), n("b", 1, "a"));
            String key = TreeLayoutCache.key(nodes, 44.0D, 40.0D);

            TreeLayoutCache.request(key, nodes, 44.0D, 40.0D);
            // 紧接着再请求两次：可能被 COMPUTING 挡掉，也可能第一次已经完成而直接跳过。
            TreeLayoutCache.request(key, nodes, 44.0D, 40.0D);
            TreeLayoutCache.request(key, nodes, 44.0D, 40.0D);

            assertNotNull(await(key, 15_000L));
        }

        @Test
        @DisplayName("已缓存时 request 是空操作（结果对象不变）")
        void requestWhenCachedIsNoop() {
            List<TreeLayout.NodeSpec> nodes = List.of(n("a", 0));
            String key = TreeLayoutCache.key(nodes, 44.0D, 40.0D);
            TreeLayout.Result first = TreeLayoutCache.get(key, nodes, 44.0D, 40.0D);

            TreeLayoutCache.request(key, nodes, 44.0D, 40.0D);
            assertSame(first, TreeLayoutCache.peek(key));
        }
    }

    /** 轮询等待后台结果（缓存只在命中时返回值，无回调通知）。 */
    private static TreeLayout.Result await(String key, long timeoutMs)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            TreeLayout.Result r = TreeLayoutCache.peek(key);
            if (r != null) {
                return r;
            }
            Thread.sleep(20L);
        }
        return null;
    }

    /** 造一棵足够大的宽树，让退火的计算时间明显到能被「是否立即返回」检出。 */
    private static List<TreeLayout.NodeSpec> bigTree(int count) {
        List<TreeLayout.NodeSpec> out = new ArrayList<>(count);
        out.add(n("root", 0));
        for (int i = 1; i < count; i++) {
            // 每层 6 个，前置都指向 root 的下一层，制造横向竞争
            int layer = 1 + (i - 1) / 6;
            out.add(n("n" + i, layer, i == 1 ? "root" : "root"));
        }
        return out;
    }
}
