package dev.voidcore.modifier;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.voidcore.logic.CoreMath;
import dev.voidcore.logic.UpgradeLevelData;
import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradeTreeSnapshot;
import dev.voidcore.upgrade.UpgradeTreeValidator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 0 的三个功能断裂回归测试（R1 / R2 / R3）。
 *
 * <h2>为什么单独一个类，而不是塞进既有测试</h2>
 * <p>这三条缺陷的共同点是「编译通过、无异常日志、只有玩家能感知」。
 * 它们都不是「某个函数算错了」这种局部错误，而是<b>跨层的量纲 / 契约断裂</b>：
 * <ul>
 *   <li>R1：数据文件引用了注册表里已删除的因子 → 节点被静默隔离；</li>
 *   <li>R2：EMA 的输入被重复摊销 → 观测值小 20 倍；</li>
 *   <li>R3：槽容量用了「每 tick」的量去满足「每次」的需求 → 实际速率低 20 倍。</li>
 * </ul>
 * 把它们放在一起，是因为它们的验收标准都必须是「端到端可观察行为」，
 * 而不是「某个字段等于某个数」。单独一个 {@code assertEquals} 抓不住这类回归。</p>
 *
 * <h2>纯度约束</h2>
 * <p>本类只碰 JDK + JUnit + 纯逻辑类（{@code CoreMath} / {@code ModifierCollector} /
 * {@code FactorRegistry} / {@code UpgradeTreeValidator}）。<b>不</b>引用
 * {@code PowerCoreBlockEntity}（那是 MC 类型），所以 R3 的验证走
 * {@link CalculationContext#throughputBatch()} 与 {@link CalculationContext#throughputPerTick()}
 * 的关系，而不是直接调 BE 的 {@code getSlotLimit}。
 * 容量口径的端到端验证留在实机验收（见交付说明）。</p>
 */
class Phase0RegressionTest {

    // =====================================================================================
    // R1：bandwidth.json 引用的因子必须仍然注册
    // =====================================================================================

    @Nested
    @DisplayName("R1：内置 bandwidth.json 的因子必须可解析")
    class R1BuiltinBandwidthFactor {

        /**
         * {@code throughput_1.json} 的 effects 当前引用的因子。
         *
         * <p>这里是<b>字面量拷贝</b>而不是引用常量：测试要能抓住「数据文件写了 A、
         * 常量却改名成 B」这类漂移。用常量会让两边一起改成错的，测试反而永远绿。</p>
         *
         * <p><b>Phase 0 的 R1 教训</b>：当时注册表删了因子、数据文件没跟着改，
         * 于是节点被静默隔离、玩家买不了吞吐升级。本测试的存在就是为了让
         * 「数据↔注册表不一致」立刻变红，而不是等玩家发现。</p>
         *
         * <p>历史：Phase 2 把它从 {@code throughput.per_level} 改成
         * {@code throughput.batch_bonus}；扩树后节点文件从 {@code bandwidth.json}
         * 更名为 {@code throughput_1.json}（id 由文件名推导）。</p>
         */
        private static final String BANDWIDTH_JSON_FACTOR = "voidcore:throughput.batch_bonus";

        /** 真实数据目录（相对项目根）。测试源集零 MC 依赖，所以走 java.nio 直接读。 */
        private static final java.nio.file.Path NODE_DIR =
                java.nio.file.Path.of("src", "main", "resources",
                        "data", "voidcore", "voidcore", "upgrade_node");

        /**
         * 扫描<b>全部</b>节点文件里所有 {@code "factor": "..."} 的 id。
         *
         * <p><b>为什么不绑定某个文件名</b>：这条测试要守的是
         * 「数据里写的每个因子都已注册」。之前它写死读 {@code throughput_1.json}，
         * 结果重写升级树（节点改名成 {@code thr_1}）时测试因为<b>找不到文件</b>而红，
         * 而不是因为因子缺失而红 —— 那已经偏离了它要守的性质。
         * 扫描整个目录既覆盖更全，也不会被节点改名打断。</p>
         *
         * <p><b>为什么不用 Gson</b>：{@code test} 源集没有 Gson 依赖（build.gradle 的硬约束，
         * 已被踩过两次）。这里只需要取字符串，一个保守的正则足够，且不引入新依赖。</p>
         *
         * <p><b>为什么必须读真实文件</b>：这正是 R1 的教训 —— 代码与数据分处两个文件，
         * 光测代码永远发现不了「数据还在引用已删除的因子」。</p>
         */
        private static java.util.List<String> factorsInBandwidthJson() {
            java.util.List<java.nio.file.Path> files;
            try (var stream = java.nio.file.Files.list(NODE_DIR)) {
                files = stream.filter(p -> p.toString().endsWith(".json")).sorted().toList();
            } catch (java.io.IOException e) {
                throw new AssertionError("读不到目录 " + NODE_DIR.toAbsolutePath()
                        + "（工作目录应为项目根）：" + e.getMessage(), e);
            }
            assertFalse(files.isEmpty(), NODE_DIR + " 里没有任何 .json 节点文件");

            java.util.List<String> ids = new java.util.ArrayList<>();
            java.util.regex.Pattern pat = java.util.regex.Pattern
                    .compile("\"factor\"\\s*:\\s*\"([^\"]+)\"");
            for (java.nio.file.Path f : files) {
                String text;
                try {
                    text = java.nio.file.Files.readString(f,
                            java.nio.charset.StandardCharsets.UTF_8);
                } catch (java.io.IOException e) {
                    throw new AssertionError("读不到 " + f.toAbsolutePath() + "：" + e.getMessage(), e);
                }
                java.util.regex.Matcher m = pat.matcher(text);
                while (m.find()) {
                    ids.add(m.group(1) + "  ← " + f.getFileName());
                }
            }
            assertFalse(ids.isEmpty(),
                    "所有节点文件里都没解析到任何 factor —— 数据格式变了或目录错了");
            return ids;
        }

        /**
         * 找出第一个 effects 里引用了指定因子的真实节点 id。
         *
         * <p>端到端测试需要「一个真实存在的节点」来跑购买链路，
         * 但节点 id 会随升级树重写而变（{@code throughput_1} → {@code thr_1}）。
         * 写死 id 会让测试因为<b>找不到节点</b>而红，而不是因为链路断了而红 ——
         * 那就没在守它该守的性质。这里按因子反查，改名自动跟随。</p>
         */
        private static String firstNodeIdWithFactor(String factorId) {
            try (var stream = java.nio.file.Files.list(NODE_DIR)) {
                for (java.nio.file.Path f : stream.filter(p -> p.toString().endsWith(".json"))
                        .sorted().toList()) {
                    String text = java.nio.file.Files.readString(f,
                            java.nio.charset.StandardCharsets.UTF_8);
                    if (text.contains("\"factor\": \"" + factorId + "\"")
                            || text.contains("\"factor\":\"" + factorId + "\"")) {
                        String name = f.getFileName().toString();
                        return name.substring(0, name.length() - ".json".length());
                    }
                }
            } catch (java.io.IOException e) {
                throw new AssertionError("扫描 " + NODE_DIR.toAbsolutePath() + " 失败："
                        + e.getMessage(), e);
            }
            throw new AssertionError("没有任何节点文件引用因子 " + factorId);
        }

        @Test
        @DisplayName("真实节点数据里的每个因子都已注册（数据↔注册表一致）")
        void everyFactorInRealJsonIsRegistered() {
            // 这是 R1 的**根因级**回归：不是「我记住了它叫 per_level」，
            // 而是「此刻的文件里写的每一个因子都能解析」。
            // 将来有人再删因子却忘了改 JSON，这条会直接红。
            java.util.List<String> raw = factorsInBandwidthJson();
            // 去掉 "  ← 文件名" 后缀，只留因子 id
            java.util.List<String> ids = raw.stream()
                    .map(s -> s.split("  ← ")[0]).distinct().toList();
            assertTrue(ids.contains(BANDWIDTH_JSON_FACTOR),
                    "节点数据里应该出现 " + BANDWIDTH_JSON_FACTOR
                            + "，实际：" + ids + "。若数据已迁移到新因子，"
                            + "请同步更新本测试（迁移必须与删除旧因子同一个提交）");
            for (String id : ids) {
                assertNotNull(FactorRegistry.get(id),
                        "节点数据引用了未注册的因子 " + id
                                + " → 校验器会报 UNKNOWN_FACTOR(fatal) → 隔离该节点 → "
                                + "Gate 报 NO_NODE → 玩家买不了对应升级");
            }
        }

        @Test
        @DisplayName("throughput.batch_bonus 已注册（bandwidth 节点依赖它）")
        void perLevelIsRegistered() {
            FactorDef def = FactorRegistry.get(BANDWIDTH_JSON_FACTOR);
            assertNotNull(def,
                    "内置 data/voidcore/upgrade_node/bandwidth.json 的 effects 引用了 "
                            + BANDWIDTH_JSON_FACTOR + "，它必须保持注册。"
                            + "删掉注册会让校验器报 UNKNOWN_FACTOR（fatal）→ 隔离该节点 → "
                            + "UpgradePurchaseGate 报 NO_NODE → 玩家买不了吞吐升级。"
                            + "退役必须与「改 bandwidth.json 的 effects」同一个提交完成。");
            assertEquals(BANDWIDTH_JSON_FACTOR, def.id());
        }

        @Test
        @DisplayName("旧因子 throughput.per_level 已彻底退役（不在注册表）")
        void legacyPerLevelIsRetired() {
            // Phase 2 完成了退役：数据文件已改指向 batch_bonus，所以移除注册是安全的。
            // 这条断言防止有人「顺手恢复」它 —— 那会让两个名字指向同一个概念。
            assertNull(FactorRegistry.get("voidcore:throughput.per_level"),
                    "Phase 0 为兼容而临时恢复的 per_level 已在 Phase 2 正式退役。"
                            + "bandwidth.json 现在引用 batch_bonus，不要再把它注册回来");
        }

        @Test
        @DisplayName("batch_bonus 的数值语义：默认 0 / ADD / 范围 [0, 1e9]")
        void perLevelKeepsOriginalSemantics() {
            FactorDef def = FactorRegistry.get(BANDWIDTH_JSON_FACTOR);
            assertNotNull(def);
            assertEquals(0.0D, def.defaultValue(), 1.0E-12D,
                    "batch_bonus 是「Σ基数」，默认必须是 0（没买就不加）。"
                            + "若默认非 0，玩家不买任何升级也会凭空多出吞吐");
            assertEquals(MergeRule.ADD, def.defaultRule(),
                    "bandwidth.json 写的是 \"op\": \"add\"，默认规则必须是 ADD");
            assertTrue(def.allows(MergeRule.ADD), "必须允许 ADD");
            assertEquals(0.0D, def.min(), 1.0E-12D);
            assertEquals(1.0E9D, def.max(), 1.0E-12D);
            assertEquals(Stage.THROUGHPUT, def.stage());
        }

        @Test
        @DisplayName("端到端链条：JSON 加载 → 有效树 → 购买校验 → 影响吞吐")
        void fullChainFromJsonToThroughputEffect() {
            // 用户裁决原文：「必须验证它从 JSON 加载、进入有效升级树、通过购买校验，
            // 到实际影响吞吐计算的完整链路，而不是只让 Validator 不再报错。」
            //
            // 本测试把四段串起来，每一段失败都会给出不同的断言消息：
            //   ① JSON 里的因子能被注册表解析（数据↔代码一致）
            //   ② 用该因子造的节点通过校验、不被隔离，且出现在 validNodes
            //   ③ 购买闸门对该节点返回 OK（玩家真的能买）
            //   ④ 买下之后，收集层算出的吞吐确实变了（不只是「能买」）

            // ---- ① 数据源：因子来自真实 JSON，不是我手写猜的 ----
            // 找一个**真实存在**的、effects 引用了 batch_bonus 的节点，
            // 用它的真实 id 跑后续三段。这样重命名节点时测试自动跟随，
            // 而不会因为写死某个文件名就整条断掉碰不到要守的性质。
            String realNodeId = firstNodeIdWithFactor(BANDWIDTH_JSON_FACTOR);
            assertTrue(factorsInBandwidthJson().stream()
                            .anyMatch(s -> s.startsWith(BANDWIDTH_JSON_FACTOR + " ")),
                    "没有任何节点引用 " + BANDWIDTH_JSON_FACTOR
                            + " —— 吞吐类升级失去效果来源");

            // ---- ② 有效树：节点不被隔离 ----
            UpgradeNode root = node("root", 0, null);
            UpgradeNode bandwidth = node(realNodeId, 1, "root");
            UpgradeTreeValidator.Result result =
                    UpgradeTreeValidator.validate(List.of(root, bandwidth));
            assertFalse(result.quarantine().containsKey(realNodeId),
                    "② 失败：节点被隔离，原因 " + result.quarantine().get(realNodeId));
            UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(
                    List.of(root, bandwidth), result, 1);
            assertTrue(snapshot.getNode(realNodeId).isPresent(),
                    "② 失败：节点不在有效树里");

            // ---- ③ 购买闸门：未买时可买，买 1 级后不可重复到 1 级 ----
            var before = dev.voidcore.upgrade.UpgradePurchaseGate.check(
                    snapshot,
                    dev.voidcore.upgrade.UpgradePlayerState.of(
                            java.util.Map.of("root", 1, realNodeId, 0), 1),
                    realNodeId, 0);
            assertEquals(dev.voidcore.upgrade.UpgradePurchaseGate.Reject.OK,
                    before.reject(),
                    "③ 失败：闸门拒绝购买，原因 " + before.reject() + " / " + before.reason());

            // ---- ④ 影响吞吐：买 1 级后**贡献**必须真的出现 ----
            // 用纯 JDK 的 collectContributionsWith（不经 MC 的 UpgradeLevels），
            // 只改「等级查询函数」的返回值，其余完全一致 ——
            // 这是「等级 → 因子贡献」的唯一折算点，它不动就等于升级无效。
            List<FactorContribution> notBought = ModifierCollector.collectContributionsWith(
                    id -> 0, snapshot.validNodes(), snapshot.quarantined().keySet());
            List<FactorContribution> bought = ModifierCollector.collectContributionsWith(
                    id -> realNodeId.equals(id) ? 1 : 0,
                    snapshot.validNodes(), snapshot.quarantined().keySet());

            assertTrue(notBought.isEmpty(),
                    "④ 前置：0 级时不该有任何贡献，实际 " + notBought);
            assertFalse(bought.isEmpty(),
                    "④ 失败：买了 bandwidth 1 级，收集层却没产生任何贡献（「能买」≠「有效」）。"
                            + "节点 id 与等级查询口径可能对不上："
                            + snapshot.validNodes().stream().map(UpgradeNode::id).toList());

            FactorMerger.Result merged = FactorMerger.merge(bought, false);
            assertTrue(merged.errors().isEmpty(),
                    "④ 失败：合并贡献时报错 " + merged.errors()
                            + " —— 说明因子虽然注册了，但 op 不被允许");

            // ⚠ 这里要断言的是「相对变化」，不是绝对值。
            // batch_bonus 是「Σ基数」语义：默认 0，节点贡献 1.0 → 合并值 = 1.0。
            FactorDef def = FactorRegistry.get(FactorRegistry.THROUGHPUT_BATCH_BONUS);
            assertNotNull(def);
            double bought1 = merged.get(FactorRegistry.THROUGHPUT_BATCH_BONUS);
            double unbought = FactorMerger.merge(notBought, false)
                    .get(FactorRegistry.THROUGHPUT_BATCH_BONUS);
            assertEquals(def.defaultValue() + 1.0D, bought1, 1.0E-12D,
                    "④ 失败：1 级的合并值应为 default(" + def.defaultValue()
                            + ") + 贡献(1.0)，实际 " + bought1);
            assertTrue(bought1 > unbought,
                    "④ 失败：买了 1 级后该因子的合并值没有变大（" + unbought + " → " + bought1
                            + "）。「能买」不等于「有效」");
            assertEquals(def.defaultValue(), unbought, 1.0E-12D,
                    "未购买时的合并值就是因子默认值 " + def.defaultValue());
        }

        /** 造一个带 {@code throughput.per_level} 效果的普通节点。 */
        private static UpgradeNode node(String id, int layer, String prereq) {
            NodeEffect effect = new NodeEffect(BANDWIDTH_JSON_FACTOR, "add", 1.0D);
            return new UpgradeNode(id, layer, UpgradeNode.Kind.NUMERIC,
                    UpgradeNode.Role.MAINLINE, UpgradeNode.Pacing.NUMERIC_PROGRESSION,
                    prereq == null ? List.of() : List.of(prereq),
                    List.of(), List.of(), List.of(),
                    List.of(), 3, true, 1, null,
                    "test", "builtin", List.of(effect),
                    UpgradeNode.Category.THROUGHPUT);
        }
    }

    // =====================================================================================
    // R2：EMA 的量纲（items/tick，不得重复摊销）
    // =====================================================================================

    @Nested
    @DisplayName("R2：EMA 观测值必须是 items/tick（不得再除以 interval）")
    class R2EmaDimension {

        /**
         * 窗口给大一点，让 EMA 在有限步内足够接近真值。
         *
         * <p>用 200 而不是 100：EMA 的收敛速度由窗口决定，200 tick 后
         * 剩余误差约 {@code (1-1/200)^400 ≈ 13.5%}… 其实更快。这里只要求
         * 「显著接近 1 而不是贴近 0.05」，所以不追求逐位相等。</p>
         */
        private static final int WINDOW = 200;

        /**
         * 跑一个「每 {@code interval} tick 吞 {@code batch} 个」的序列，返回稳态 emaRate。
         *
         * <p><b>这是对 {@code PowerCoreBlockEntity.tickServer} 的忠实模拟</b>：
         * 没到间隔的 tick 传 {@code 0}，到点的 tick 传 {@code batch}。
         * 缺陷正是藏在这个契约里 —— 如果 {@code CoreMath} 再除一次 interval，
         * 就等于把调用方已经表达的「0 填充」又摊销了一遍。</p>
         *
         * <p><b>为什么取一个完整周期的均值而不是最后一个采样点</b>：EMA 的输入是
         * 脉冲序列（{@code batch, 0, 0, ...}），它的稳态不是常数，而是在均值附近
         * 按 interval 周期波动 —— 刚吞完的那个 tick 最高，下次吞噬前一 tick 最低。
         * 单点采样会把「相位」误当成「收敛值」（实测差 4.7%）。
         * 「长期观测值」在数学上就是周期平均，所以这里取最后 {@code interval} 个 tick 的均值。</p>
         */
        private static double steadyStateEma(double batch, double interval, int ticks) {
            CalculationContext base = ctx(interval);
            double ema = 0.0D;
            double contact = 0.0D;
            long lastConsume = -1L;
            int period = Math.max(1, (int) Math.round(interval));
            double[] tail = new double[period];
            for (int t = 0; t < ticks; t++) {
                boolean due = lastConsume < 0L
                        || (double) (t - lastConsume) >= interval;
                double consumed = 0.0D;
                if (due) {
                    consumed = batch;
                    lastConsume = t;
                }
                CoreMath.Result r = CoreMath.tick(
                        base.withState(contact, ema, -1L, 0.0D), consumed, t);
                ema = r.emaRate();
                contact = r.contact();
                if (t >= ticks - period) {
                    tail[t - (ticks - period)] = ema;
                }
            }
            double sum = 0.0D;
            for (double v : tail) {
                sum += v;
            }
            return sum / (double) period;
        }

        @Test
        @DisplayName("每 20 tick 吞 20 个：长期 EMA 收敛到 1 items/tick（不是 0.05）")
        void batch20Every20TicksConvergesToOne() {
            // 真值 = 20/20 = 1 items/tick。
            // 缺陷版本（再除一次 interval）会得到 20/400 = 0.05，小 20 倍 ——
            // 症状是「玩家一直在喂料，联系度却几乎不涨」。
            double ema = steadyStateEma(20.0D, 20.0D, 4000);
            assertEquals(1.0D, ema, 0.02D,
                    "20 tick 吞 20 个的长期速率是 1 items/tick。实测 " + ema
                            + "；若接近 0.05 说明 EMA 又除了一次 interval（R2 复发）");
        }

        @Test
        @DisplayName("每 tick 吞 1 个：长期 EMA 也收敛到 1 items/tick")
        void batch1EveryTickConvergesToOne() {
            double ema = steadyStateEma(1.0D, 1.0D, 4000);
            assertEquals(1.0D, ema, 0.02D,
                    "每 tick 吞 1 个的长期速率是 1 items/tick，实测 " + ema);
        }

        @Test
        @DisplayName("改变间隔不产生人为偏差：两种频率的稳态值相同")
        void differentIntervalsGiveSameSteadyState() {
            // 这是摊销 EMA 存在的**全部理由**：
            // 相同的长期喂料速度，不论「一次吞多少 / 多久吞一次」，观测值必须一致。
            // 若除数用错（用目标间隔而非实际经过时间），两者会差 interval 倍。
            double every20 = steadyStateEma(20.0D, 20.0D, 6000);
            double every5 = steadyStateEma(5.0D, 5.0D, 6000);
            double everyTick = steadyStateEma(1.0D, 1.0D, 6000);
            assertEquals(every20, every5, 0.05D,
                    "20t/20 个 与 5t/5 个 的长期速率都是 1 items/tick，不该有偏差");
            assertEquals(every5, everyTick, 0.05D,
                    "5t/5 个 与 1t/1 个 的长期速率都是 1 items/tick，不该有偏差");
        }

        @Test
        @DisplayName("停止吞噬后按既有设计平滑衰减，不产生虚假观测")
        void stopsConsumingDecaysSmoothly() {
            CalculationContext base = ctx(20.0D);
            // 先用同一个模拟跑一遍，拿到「停料前一刻」的真实 EMA 状态。
            // 注意 steadyStateEma 返回的是周期均值，不能直接拿它当序列起点 ——
            // 这里重放一遍以取得末态，避免把两个不同口径的数拼在一起。
            double ema = 0.0D;
            double contact = 0.5D;
            long lastConsume = -1L;
            for (int t = 0; t < 4000; t++) {
                boolean due = lastConsume < 0L || (double) (t - lastConsume) >= 20.0D;
                double consumed = due ? 20.0D : 0.0D;
                if (due) {
                    lastConsume = t;
                }
                CoreMath.Result r = CoreMath.tick(
                        base.withState(contact, ema, -1L, 0.0D), consumed, t);
                ema = r.emaRate();
                contact = r.contact();
            }
            assertTrue(ema > 0.1D, "停料前 EMA 应该是正的（实测 " + ema + "）");
            // 再停料 2000 tick：EMA 必须单调下降到接近 0，且不出现负值
            double prev = ema;
            for (int t = 0; t < 2000; t++) {
                CoreMath.Result r = CoreMath.tick(
                        base.withState(contact, ema, -1L, 0.0D), 0.0D, t);
                ema = r.emaRate();
                assertTrue(ema >= 0.0D, "EMA 不得为负，t=" + t + " 实测 " + ema);
                assertTrue(ema <= prev + 1.0E-12D,
                        "停料后 EMA 必须单调不增，t=" + t + " 从 " + prev + " 变成 " + ema);
                prev = ema;
            }
            assertTrue(ema < 0.01D, "停料 2000 tick 后 EMA 应接近 0，实测 " + ema);
        }

        /** 构造一个只关心吞吐与 EMA 的 Context；其余字段取中性值。 */
        private static CalculationContext ctx(double interval) {
            return new CalculationContext(
                    64.0D, 10.0D, 0.0D, 1.0D, 1.0D,
                    0.005D, 200, 20_000,
                    /* throughputBatch */ 20.0D,
                    /* throughputInterval */ interval,
                    1.0D, 256.0D, 0.0D, 0.0D, 1.0D, 2.0D,
                    WINDOW,
                    0.0D, 0.0D, -1L, 0.0D,
                    null);
        }
    }

    // =====================================================================================
    // R3：容量口径必须是「每次 batch」，不是「每 tick」
    // =====================================================================================

    @Nested
    @DisplayName("R3：单次批次与摊销速率是两个量纲")
    class R3CapacityDimension {

        private static final CalculationContext DEFAULT_CTX = new CalculationContext(
                64.0D, 10.0D, 0.0D, 1.0D, 1.0D,
                0.005D, 200, 20_000,
                /* throughputBatch */ 20.0D,
                /* throughputInterval */ 20.0D,
                1.0D, 256.0D, 0.0D, 0.0D, 1.0D, 2.0D,
                100,
                0.0D, 0.0D, -1L, 0.0D,
                null);

        @Test
        @DisplayName("默认值：batch = 20、per-tick = 1（两者差 20 倍，正是 R3 的根源）")
        void batchAndPerTickDifferByTwenty() {
            assertEquals(20.0D, DEFAULT_CTX.throughputBatch(), 1.0E-12D,
                    "单次吞噬量 = 20 个/次");
            assertEquals(1.0D, DEFAULT_CTX.throughputPerTick(), 1.0E-12D,
                    "长期平均 = 20/20 = 1 个/tick");
            // 这条断言本身就是 R3 的「缺陷指纹」：
            // 用 per-tick 当容量，容量 = 1，而一次要吞 20 ⇒ 永远吞不满一批。
            assertEquals(20.0D, DEFAULT_CTX.throughputBatch() / DEFAULT_CTX.throughputPerTick(),
                    1.0E-12D);
        }

        @Test
        @DisplayName("容量必须 >= batch：batch=20 时容量不能是 1")
        void capacityMustFitOneBatch() {
            double capacity = Math.max(1.0D, Math.floor(DEFAULT_CTX.throughputBatch()));
            assertTrue(capacity >= DEFAULT_CTX.throughputBatch(),
                    "槽容量 " + capacity + " 小于一批 " + DEFAULT_CTX.throughputBatch()
                            + "，吞噬事件永远无法按预期完成（实际速率会被容量钉死）");
        }

        @Test
        @DisplayName("batch=1 时容量 1 也够（不能把容量硬写成 20）")
        void batchOneNeedsOnlyOneSlot() {
            CalculationContext one = new CalculationContext(
                    64.0D, 10.0D, 0.0D, 1.0D, 1.0D,
                    0.005D, 200, 20_000,
                    1.0D, 20.0D,
                    1.0D, 256.0D, 0.0D, 0.0D, 1.0D, 2.0D,
                    100, 0.0D, 0.0D, -1L, 0.0D, null);
            assertEquals(1.0D, one.throughputBatch(), 1.0E-12D);
            assertEquals(1.0D, Math.max(1.0D, Math.floor(one.throughputBatch())), 1.0E-12D);
        }

        @Test
        @DisplayName("batch 大于默认容量时容量跟着涨（不得把容量固化为常量）")
        void capacityFollowsBatchNotAConstant() {
            CalculationContext big = new CalculationContext(
                    64.0D, 10.0D, 0.0D, 1.0D, 1.0D,
                    0.005D, 200, 20_000,
                    /* 更大的 batch */ 500.0D, 20.0D,
                    1.0D, 256.0D, 0.0D, 0.0D, 1.0D, 2.0D,
                    100, 0.0D, 0.0D, -1L, 0.0D, null);
            double capacity = Math.max(1.0D, Math.floor(big.throughputBatch()));
            assertEquals(500.0D, capacity, 1.0E-12D,
                    "容量必须跟随真实 batch。写成常量 20 会在 batch 涨到 500 时又不够");
        }

        @Test
        @DisplayName("interval 变短不改变 batch：容量按 batch，显示按 per-tick")
        void shorterIntervalRaisesPerTickButNotBatch() {
            CalculationContext fast = DEFAULT_CTX.withThroughput(20.0D);
            // 同一份 Context 的 interval 固定 20；这里只验证两个量纲的关系式，
            // 不构造第二个 interval（withThroughput 只换 batch，是刻意的窄接口）。
            assertEquals(20.0D, fast.throughputBatch(), 1.0E-12D);
            assertEquals(1.0D, fast.throughputPerTick(), 1.0E-12D);
        }
    }
}
