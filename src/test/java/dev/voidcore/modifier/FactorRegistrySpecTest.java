package dev.voidcore.modifier;

import java.util.HashSet;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link FactorRegistry} 的<b>声明规范</b>测试：把「因子规格表」逐项锁在测试里。
 *
 * <h2>为什么单独一个测试类</h2>
 * <p>{@code FactorMergerTest} 测的是<b>合并行为</b>，{@code CalculationContextGoldenTest}
 * 测的是<b>Context 与旧路径逐位一致</b>。本类只测<b>注册表本身的声明</b>：
 * 某个因子在不在、允许哪些 op、默认值在不在范围内、元数据是否齐全。
 * 这些是数据包创作契约的一部分 —— 数值改了、op 集合放宽了，都应当在这里失败。</p>
 *
 * <h2>纯度约束（build.gradle 的硬约束）</h2>
 * <p>{@code test} 源集<b>没有</b> Minecraft classpath，所以本类只用 JDK + JUnit，
 * 不引用任何 MC / DFU 类型。这也是 {@link FactorRegistry} 用 {@code String}
 * 而不是 {@code ResourceLocation} 表示 id 的原因。</p>
 *
 * <h2>为什么还要重复断言「默认值在范围内」</h2>
 * <p>{@link FactorDef} 构造期已经硬断言过一遍（违反会抛异常，整个类初始化失败）。
 * 这里再遍历断言一次，是防止将来有人给 {@link FactorDef} 开口子（例如加一个
 * 跳过校验的工厂方法）时，这条不变量在无人察觉的情况下失效。</p>
 */
class FactorRegistrySpecTest {

    /**
     * 输出链条上的六个因子（顺序 = 公式里的出现顺序，不是注册顺序）。
     *
     * <p>放在外层类而不是 {@code @Nested} 内：内层类持有非常量 static 字段在旧
     * 语言级别下会编译失败，这里不押注具体的 {@code sourceCompatibility}。</p>
     */
    private static final List<String> OUTPUT_FACTORS = List.of(
            FactorRegistry.OUTPUT_MAX_VOID_ENERGY,
            FactorRegistry.OUTPUT_CONTACT_CURVE_K,
            FactorRegistry.OUTPUT_CONTACT_BONUS,
            FactorRegistry.OUTPUT_EFFICIENCY,
            FactorRegistry.OUTPUT_MULTIPLIER_BONUS,
            FactorRegistry.OUTPUT_BASE_AE);

    // =====================================================================================
    // 1. 输出侧六个因子必须可查
    // =====================================================================================

    @Nested
    @DisplayName("1. 输出侧因子可查询")
    class OutputFactorsExist {

        @Test
        @DisplayName("六个输出因子逐个可查（get 返回非 null）")
        void everyOutputFactorResolves() {
            for (String id : OUTPUT_FACTORS) {
                FactorDef def = FactorRegistry.get(id);
                assertNotNull(def, "因子 " + id + " 必须已注册，否则数据包引用它会在加载期被隔离");
                assertEquals(id, def.id(), "注册表的 key 必须与 FactorDef.id 一致");
            }
        }

        @Test
        @DisplayName("六个输出因子同属 Stage.OUTPUT")
        void everyOutputFactorBelongsToOutputStage() {
            for (String id : OUTPUT_FACTORS) {
                FactorDef def = FactorRegistry.get(id);
                assertNotNull(def, "因子 " + id + " 必须已注册");
                assertEquals(Stage.OUTPUT, def.stage(),
                        "因子 " + id + " 必须属于 OUTPUT 阶段");
            }
        }

        @Test
        @DisplayName("output.contact_curve_k 已注册，且默认值/范围标 OPEN（占位值）")
        void contactCurveKIsRegisteredButOpen() {
            // k 的默认值 2.0 与范围 [1, 20] 在本轮是**占位值**（用户尚未裁决基数与范围）。
            // 注册它是为了让 Step 3a 的消费路径与数据包结构可以先落地。
            // 这条测试锁住「已注册」，并在失败消息里提醒：改数值时同步 FACTOR_SPEC.md。
            FactorDef def = FactorRegistry.get(FactorRegistry.OUTPUT_CONTACT_CURVE_K);
            assertNotNull(def, "k 应已注册（默认 2.0 / 范围 [1,20] 为 OPEN 占位值）。"
                    + "若用户裁决了 k 的基数与范围，请同步更新 FactorRegistry 与本测试");
            assertEquals(2.0D, def.defaultValue(), 1.0E-12D);
            assertEquals(1.0D, def.min(), 1.0E-12D);
            assertEquals(20.0D, def.max(), 1.0E-12D);
            assertEquals(MergeRule.MULTIPLY, def.defaultRule());
            assertTrue(def.doc().contains("OPEN"),
                    "doc 必须显式写出 OPEN，提醒读者这是占位值而非裁决值");
        }

        @Test
        @DisplayName("改名生效：旧 id output.base 已不存在，新 id output.max_void_energy 存在")
        void legacyOutputBaseIdIsGone() {
            assertEquals("voidcore:output.max_void_energy",
                    FactorRegistry.OUTPUT_MAX_VOID_ENERGY);
            assertNotNull(FactorRegistry.get("voidcore:output.max_void_energy"));
            assertNull(FactorRegistry.get("voidcore:output.base"),
                    "旧 id 必须彻底消失，否则数据包写旧名会有两个名字指向同一个概念");
        }

        @Test
        @DisplayName("删除生效：output.contact_exp 不再注册")
        void legacyContactExpIsGone() {
            // 它被 output.contact_curve_k 取代（pow 曲线 → 归一化指数曲线）。
            // 同时保留两个会让「输出曲线到底怎么算」有两个答案。
            assertNull(FactorRegistry.get("voidcore:output.contact_exp"),
                    "output.contact_exp 应已被 output.contact_curve_k 取代并删除");
        }

        @Test
        @DisplayName("max_void_energy 的数值保持不变（256 / MULTIPLY / [0, 1e9]）")
        void maxVoidEnergyKeepsOriginalNumbers() {
            FactorDef def = FactorRegistry.get(FactorRegistry.OUTPUT_MAX_VOID_ENERGY);
            assertNotNull(def);
            assertEquals(256.0D, def.defaultValue(), 1.0E-12D,
                    "改名不得顺带改数值：默认值仍是 256");
            assertEquals(MergeRule.MULTIPLY, def.defaultRule());
            assertEquals(0.0D, def.min(), 1.0E-12D);
            assertEquals(1.0E9D, def.max(), 1.0E-12D);
            assertEquals("void_energy", def.unit());
        }
    }

    // =====================================================================================
    // 2. allowedOps 逐项一致
    // =====================================================================================

    @Nested
    @DisplayName("2. allowedOps 与裁决逐项一致")
    class AllowedOps {

        private void assertAllowsOnly(String id, MergeRule allowed) {
            FactorDef def = FactorRegistry.get(id);
            assertNotNull(def, "因子 " + id + " 必须已注册");
            assertEquals(java.util.Set.of(allowed), def.allowedOps(),
                    "因子 " + id + " 的 allowedOps 应恰好是 {" + allowed.id() + "}，"
                            + "实际 " + def.allowedOps().stream().map(MergeRule::id)
                            .sorted().toList());
        }

        @Test
        @DisplayName("output.contact_bonus 只允许 ADD（第一版避免合并歧义）")
        void contactBonusOnlyAdd() {
            assertAllowsOnly(FactorRegistry.OUTPUT_CONTACT_BONUS, MergeRule.ADD);

            FactorDef def = FactorRegistry.get(FactorRegistry.OUTPUT_CONTACT_BONUS);
            assertTrue(def.allows(MergeRule.ADD), "必须允许 ADD");
            assertFalse(def.allows(MergeRule.MULTIPLY),
                    "MULTIPLY 会把 B_C=1 解释成「×2」，与 M_C=1+B_C 的语义重复放大");
            assertFalse(def.allows(MergeRule.MIN), "MIN 会把「增量」误当「限制」");
            assertFalse(def.allows(MergeRule.MAX), "MAX 会把「增量」误当「保底」");
            assertFalse(def.allows(MergeRule.OVERRIDE),
                    "OVERRIDE 会让两个来源互相覆盖，增量的本意是可叠加");
        }

        @Test
        @DisplayName("output.multiplier_bonus 只允许 ADD（既有裁决，防回归）")
        void multiplierBonusOnlyAdd() {
            assertAllowsOnly(FactorRegistry.OUTPUT_MULTIPLIER_BONUS, MergeRule.ADD);
        }

        @Test
        @DisplayName("contact.cap_bonus 只允许 ADD（既有裁决，防回归）")
        void capBonusOnlyAdd() {
            assertAllowsOnly(FactorRegistry.CONTACT_CAP_BONUS, MergeRule.ADD);
        }

        @Test
        @DisplayName("contact.cap_limit 只允许 MIN（既有裁决，防回归）")
        void capLimitOnlyMin() {
            assertAllowsOnly(FactorRegistry.CONTACT_CAP_LIMIT, MergeRule.MIN);
        }

        @Test
        @DisplayName("contact_curve_k：MULTIPLY / OVERRIDE，不允许 ADD")
        void contactCurveKAllowsMultiplyAndOverride() {
            FactorDef def = FactorRegistry.get(FactorRegistry.OUTPUT_CONTACT_CURVE_K);
            assertNotNull(def);
            assertEquals(java.util.Set.of(MergeRule.MULTIPLY, MergeRule.OVERRIDE),
                    def.allowedOps());
            assertFalse(def.allows(MergeRule.ADD),
                    "ADD 让 k=2 + 1 = 3，而 k 是形状参数不是增量");
        }

        @Test
        @DisplayName("output.efficiency：ADD / MULTIPLY（η 既可有固定加成也可被放大）")
        void efficiencyAllowsAddAndMultiply() {
            FactorDef def = FactorRegistry.get(FactorRegistry.OUTPUT_EFFICIENCY);
            assertNotNull(def);
            assertEquals(java.util.Set.of(MergeRule.ADD, MergeRule.MULTIPLY),
                    def.allowedOps());
        }

        @Test
        @DisplayName("output.base_ae：ADD / OVERRIDE，不允许 MULTIPLY")
        void baseAeAllowsAddAndOverride() {
            FactorDef def = FactorRegistry.get(FactorRegistry.OUTPUT_BASE_AE);
            assertNotNull(def);
            assertEquals(java.util.Set.of(MergeRule.ADD, MergeRule.OVERRIDE),
                    def.allowedOps());
            assertEquals(MergeRule.ADD, def.defaultRule());
        }

        @Test
        @DisplayName("每个因子的 defaultRule 都在自己的 allowedOps 里（省略 op 时的合法性）")
        void defaultRuleIsAlwaysAllowed() {
            for (FactorDef def : FactorRegistry.all().values()) {
                assertTrue(def.allowedOps().contains(def.defaultRule()),
                        "因子 " + def.id() + " 的默认规则 " + def.defaultRule().id()
                                + " 必须在自己允许的 op 集合里");
            }
        }
    }

    // =====================================================================================
    // 3. 默认值在范围内
    // =====================================================================================

    @Nested
    @DisplayName("3. 默认值落在声明范围内")
    class DefaultsInRange {

        @Test
        @DisplayName("遍历 all()：defaultValue ∈ [min, max]")
        void everyDefaultIsInsideRange() {
            for (FactorDef def : FactorRegistry.all().values()) {
                assertTrue(def.defaultValue() >= def.min(),
                        "因子 " + def.id() + " 的默认值 " + def.defaultValue()
                                + " 小于下界 " + def.min());
                assertTrue(def.defaultValue() <= def.max(),
                        "因子 " + def.id() + " 的默认值 " + def.defaultValue()
                                + " 大于上界 " + def.max());
                assertTrue(def.min() <= def.max(),
                        "因子 " + def.id() + " 的 min 必须 <= max");
            }
        }

        @Test
        @DisplayName("efficiency 的下界是 0.01 而不是 0（η=0 会让产出归零且除零风险）")
        void efficiencyLowerBoundIsNotZero() {
            FactorDef def = FactorRegistry.get(FactorRegistry.OUTPUT_EFFICIENCY);
            assertNotNull(def);
            assertEquals(0.01D, def.min(), 1.0E-12D,
                    "FactorDef 只支持闭区间，η 的下界只能用技术性下限 0.01 表达");
            assertTrue(def.min() > 0.0D, "下界必须严格大于 0");
        }

        @Test
        @DisplayName("contact_bonus 默认 0 表示「未升级时倍率 = 1」，不是 0")
        void contactBonusDefaultIsZeroNotOne() {
            FactorDef def = FactorRegistry.get(FactorRegistry.OUTPUT_CONTACT_BONUS);
            assertNotNull(def);
            assertEquals(0.0D, def.defaultValue(), 1.0E-12D,
                    "默认 0 → M_C = 1 + 0 = 1（无加成）；若默认 1 会变成 2 倍");
        }
    }

    // =====================================================================================
    // 4. 元数据非空
    // =====================================================================================

    @Nested
    @DisplayName("4. 元数据完整（stage / unit / doc / 命名空间）")
    class Metadata {

        @Test
        @DisplayName("每个因子：stage 非 null，unit/doc 非空白，id 带 voidcore: 前缀")
        void everyFactorHasCompleteMetadata() {
            for (FactorDef def : FactorRegistry.all().values()) {
                assertNotNull(def.stage(), "因子 " + def.id() + " 缺少 stage");
                assertNotNull(def.unit(), "因子 " + def.id() + " 缺少 unit");
                assertNotNull(def.doc(), "因子 " + def.id() + " 缺少 doc");
                assertFalse(def.unit().isBlank(),
                        "因子 " + def.id() + " 的 unit 不能是空白");
                assertFalse(def.doc().isBlank(),
                        "因子 " + def.id() + " 的 doc 不能是空白");
                assertTrue(def.id().startsWith("voidcore:"),
                        "因子 " + def.id() + " 必须以 voidcore: 开头（数据包命名空间）");
            }
        }

        @Test
        @DisplayName("doc 不得只是占位符（防止复制粘贴后忘改）")
        void docsAreNotPlaceholders() {
            for (FactorDef def : FactorRegistry.all().values()) {
                assertTrue(def.doc().length() >= 6,
                        "因子 " + def.id() + " 的 doc 太短，可能忘了写：" + def.doc());
            }
        }
    }

    // =====================================================================================
    // 5. id 唯一
    // =====================================================================================

    @Nested
    @DisplayName("5. id 唯一且规模自洽")
    class Uniqueness {

        @Test
        @DisplayName("ids() 无重复")
        void idsAreUnique() {
            List<String> ids = FactorRegistry.ids();
            assertEquals(ids.size(), new HashSet<>(ids).size(),
                    "存在重复 id：" + ids);
        }

        @Test
        @DisplayName("count() 等于 all().size()（规模不符会早失败）")
        void countMatchesAllSize() {
            assertEquals(FactorRegistry.all().size(), FactorRegistry.count(),
                    "count() 与 all().size() 必须一致，否则某个查询路径漏了因子");
        }

        @Test
        @DisplayName("因子总数 = 16（13 − 1 删除 + 4 新增）")
        void totalCount() {
            // 13（Step 1 既有）
            //   − 1（删除 output.contact_exp）
            //   + 4（新增 contact_curve_k / contact_bonus / efficiency / base_ae）
            //   ± 0（改名 output.base → max_void_energy 不改数量）
            // = 16
            assertEquals(16, FactorRegistry.count(),
                    "13 个既有因子 − 1（删除 output.contact_exp）"
                            + " + 4（新增 contact_curve_k / contact_bonus / efficiency"
                            + " / base_ae）= 16。改名不改数量");
        }

        @Test
        @DisplayName("byStage(OUTPUT) 恰好 6 个因子")
        void outputStageHasSixFactors() {
            assertEquals(6, FactorRegistry.byStage(Stage.OUTPUT).size(),
                    "输出阶段应为 max_void_energy / contact_curve_k / contact_bonus"
                            + " / efficiency / multiplier_bonus / base_ae 共 6 个");
        }
    }

    // =====================================================================================
    // 6. 全表快照（便于诊断时一眼看出谁改了）
    // =====================================================================================

    @Nested
    @DisplayName("6. 只读快照")
    class Snapshot {

        @Test
        @DisplayName("all() 不可变（调用方改不动注册表）")
        void allIsUnmodifiable() {
            Map<String, FactorDef> all = FactorRegistry.all();
            assertNotNull(all);
            boolean threw = false;
            try {
                all.put("voidcore:injected", null);
            } catch (UnsupportedOperationException expected) {
                threw = true;
            }
            assertTrue(threw, "all() 必须返回不可变视图，否则数据包路径可能被注入新因子");
        }

        @Test
        @DisplayName("ids() 不可变")
        void idsIsUnmodifiable() {
            List<String> ids = FactorRegistry.ids();
            boolean threw = false;
            try {
                ids.add("voidcore:injected");
            } catch (UnsupportedOperationException expected) {
                threw = true;
            }
            assertTrue(threw, "ids() 必须返回不可变列表");
        }
    }
}
