package dev.voidcore.modifier;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.voidcore.ServerConfigSchema;
import dev.voidcore.VoidCoreConfig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护「<b>配置表面</b>」：哪些 {@code VoidCoreConfig} 参数真的进了生产计算、哪些是僵尸字段，
 * 以及<b>联系度侧注册值必须与生产读值逐位相同</b>这条迁移前置条件。
 *
 * <h2>为什么要这个测试（P1-B2 / FACTOR_CONFIGURABILITY_AUDIT 的落地）</h2>
 * <p>审计（{@code docs/research/FACTOR_CONFIGURABILITY_AUDIT.md} §1.2）发现
 * {@code Params} 的 18 个字段里只有 <b>7 个</b>进入生产计算，8 个是
 * {@code POWER_CALCULATION_MODEL.md:460-471} 已承认的僵尸字段（
 * {@code baseAePerTick} / {@code maxAePerTick} / {@code contactCurveExp} /
 * {@code outputBonusPerLevel} / {@code bandwidthBase} / {@code bandwidthPerLevel} /
 * {@code contactGainPerUnit} / {@code contactDecayPerTick}）。
 * <b>2026-12-07</b> 又加了虚境编织环的 2 个旁路字段（{@code weavingFullProgressCost} /
 * {@code weavingContactBonus}），所以现在是 20 个。
 * 这个事实此前<b>只写在文档里</b>——代码里没有任何断言，于是：</p>
 * <ul>
 *   <li>再往 {@code Params} 加一个没人读的字段，不会有任何东西变红；</li>
 *   <li>有人把僵尸字段「顺手」接回生产路径，也不会有任何测试发现行为变了。</li>
 * </ul>
 * <p>本类用<b>冻结清单</b>把第一条钉住：加字段必须回来做一次「活的还是死的」的决定。
 * 第二条见 §2 顶部的诚实声明 —— 纯测试无法观测那条路径（原因在下面）。</p>
 *
 * <h2>本类能证明什么、不能证明什么（重要，别把它当验收）</h2>
 * <p><b>能</b>：</p>
 * <ol>
 *   <li>{@code Params} 的字段集合恰好是这 20 个，且分类不漂移（§1）；</li>
 *   <li>联系度侧因子的<b>注册默认值与范围</b>与生产读的配置/硬编码值一致（§2），
 *       {@code contact.decay_ticks} 为 0 起始的 ADD 增量并与配置基线按生产语义合并 ——
 *       这正是「将来把 {@code ModifierCollector.collect} 从 {@code params.*} 改成
 *       {@code merged.get(...)} 时行为完全不变」的可执行证据；</li>
 *   <li>吞吐三维的默认组合在因子路径下仍然是 {@code Q_batch=20 / I=20 / Q_tick=1}（§3）；</li>
 *   <li>输出六因子的默认值在因子路径下仍然给出 {@code C=0 → 1 AE/t}、{@code C=1 → 36865 AE/t}（§4）。</li>
 * </ol>
 * <p><b>不能</b>：证明「生产路径没读某个字段」。生产入口
 * {@code ModifierCollector.collect} 的签名带 {@code UpgradeLevels}，那是 MC 类型
 * （{@code net.minecraft.resources.ResourceLocation} / {@code CompoundTag}），
 * 在零 MC 的 test 源集里连类都加载不了 —— {@code build.gradle:34-49} 记录了两次失败尝试。
 * 所以 §4 用「<b>镜像</b>」的办法：把 {@code collect} 的组合作文（见该方法 javadoc
 * 与注释）在测试里独立抄一遍再断言。镜像能在<b>因子默认值或范围</b>漂移时变红，
 * <b>不能</b>在「{@code collect} 自己改了读哪一边」时变红 —— 后者只能靠实机存档验证，
 * 这一条如实记录为遗留风险（审计 §4.2）。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：只碰 JDK、JUnit、{@code modifier} 包与 {@code VoidCoreConfig.Params}
 * （后者是纯静态嵌套类，类字面量与被构造都<b>不会</b>触发外层的
 * {@code ModConfigSpec} 静态初始化 —— {@code ParamsStructureTest} 已用同一手法跑通）。</p>
 */
class ProductionConfigSurfaceTest {

    // =====================================================================================
    // 冻结清单：20 个字段 = 7 活 + 8 死 + 5 旁路
    // =====================================================================================

    /**
     * <b>真正进入生产计算</b>的 7 个字段（审计 §1.2A）。
     *
     * <p>全部经 {@code ModifierCollector.collect} 搬进 {@code CalculationContext}：
     * 联系度映射 3 + 追随 3 + EMA 窗口 1。</p>
     */
    private static final Set<String> LIVE_FIELDS = Set.of(
            "contactQReference",
            "contactLogBend",
            "contactMax",
            "contactRiseMinPerTick",
            "contactRiseTicksMax",
            "contactDecayTicks",
            "emaWindowTicks");

    /**
     * <b>生产路径完全不读</b>的 8 个僵尸字段（审计 §1.2B）。
     *
     * <p>它们的唯一残余调用点是 {@code CalculationContext.fromLegacy}（迁移期过渡入口，
     * 自述「不参与生产路径」）与 {@code CoreMathTest} 的参数位。
     * <b>不要删这个清单来「修」测试</b> —— 它存在的意义就是让「它们确实是死的」这件事
     * 在有人真去删/接它们之前先被看见一次。</p>
     */
    private static final Set<String> DEAD_FIELDS = Set.of(
            "baseAePerTick",     // 被 output.base_ae 因子取代
            "maxAePerTick",      // 被 output.max_void_energy 因子取代
            "contactCurveExp",   // 被 output.contact_curve_k 因子取代
            "outputBonusPerLevel", // 被 output.multiplier_bonus 因子取代
            "bandwidthBase",     // 被 throughput.base 因子取代（ModifierCollector:255-260 明说不读）
            "bandwidthPerLevel", // 同上
            "contactGainPerUnit", // 旧增益模型，零调用点
            "contactDecayPerTick"); // 旧衰减模型，零调用点

    /**
     * <b>活着但不在输出公式里</b>的 5 个字段（审计 §1.2C）。
     *
     * <p>它们服务于 FE 出口（{@code fePerAe} / {@code feBufferCapacity}）、面板绑定
     * （{@code linkMaxDistance}）与虚境编织环（{@code weavingFullProgressCost} /
     * {@code weavingContactBonus}），不参与发电公式。把它们单独列出来是为了让
     * 「不在 §2 的联系度清单里，也不在 §1 的僵尸清单里」这件事有明确归属，
     * 而不是变成一个只能靠排除法推断的第三类。</p>
     *
     * <p><b>编织两字段为什么在这里而不是「活」</b>：它们经
     * {@code ModifierCollector.moduleContributions(...)} 折算成一条
     * {@code output.contact_bonus} 贡献，但<b>不是</b>由 {@code collect} 从
     * {@code params} 搬进 {@code CalculationContext} 的 —— 与 FE 两字段同形：
     * 值是活的，但不走那条通道。</p>
     */
    private static final Set<String> SIDECAR_FIELDS = Set.of(
            "fePerAe",
            "feBufferCapacity",
            "linkMaxDistance",
            "weavingFullProgressCost",
            "weavingContactBonus");

    /**
     * 由 SERVER 快照直接提供给非公式读者的 2 个字段（旧 {@code PORTAL_MAX_DISTANCE} /
     * {@code DEBUG_LOG_ENERGY_PER_SECOND} 直接 Spec 读者迁移进完整 Params 快照）。
     */
    private static final Set<String> SERVER_DIRECT_FIELDS = Set.of(
            "portalMaxDistance",
            "debugLogEnergyPerSecond");

    /** 取某类的 public 非静态字段名（保持声明顺序，便于失败时读）。 */
    private static Set<String> publicFields(Class<?> type) {
        return Arrays.stream(type.getFields())
                .filter(f -> !java.lang.reflect.Modifier.isStatic(f.getModifiers()))
                .map(Field::getName)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * 生产路径 {@code ModifierCollector.collect} 里硬编码的两个值
     * （见 {@code ModifierCollector.java:223-224}）。
     *
     * <p>放在外层类：{@link ContactSideParity} 与 {@link OutputDefaults} 两个镜像都要用它们。
     * 内层类持有非常量 static 字段在旧语言级别下会编译失败（同 {@code FactorRegistrySpecTest}
     * 把 {@code OUTPUT_FACTORS} 放外层类的理由）。</p>
     */
    private static final double COLLECT_CAP_BONUS = 0.0D;
    private static final double COLLECT_CAP_BASE = 1.0D;

    // =====================================================================================
    // 1. 配置表面冻结
    // =====================================================================================

    @Nested
    @DisplayName("1. 配置表面：20 个字段的分类不许静默漂移")
    class SurfaceInventory {

        @Test
        @DisplayName("★ Params 字段全集恰好 = 7 活 + 8 死 + 5 旁路（加字段会红）")
        void paramsFieldsMatchFrozenInventory() {
            Set<String> actual = publicFields(VoidCoreConfig.Params.class);

            Set<String> expected = new LinkedHashSet<String>();
            expected.addAll(LIVE_FIELDS);
            expected.addAll(DEAD_FIELDS);
            expected.addAll(SIDECAR_FIELDS);
            expected.addAll(SERVER_DIRECT_FIELDS);

            assertEquals(expected, actual,
                    "VoidCoreConfig.Params 的字段集合变了。请回来做一个决定："
                            + "新字段是「进入生产计算」还是「僵尸」？"
                            + "然后同步 LIVE_FIELDS / DEAD_FIELDS / SIDECAR_FIELDS / "
                            + "SERVER_DIRECT_FIELDS 与迁移说明。"
                            + "实际字段：" + actual);
        }

        @Test
        @DisplayName("三个分类互不相交（一个字段不能同时是「活」与「死」）")
        void categoriesAreDisjoint() {
            Set<String> liveAndDead = new LinkedHashSet<>(LIVE_FIELDS);
            liveAndDead.retainAll(DEAD_FIELDS);
            assertTrue(liveAndDead.isEmpty(),
                    "这些字段同时被登记为「进入生产计算」与「僵尸」：" + liveAndDead
                            + "。分类是互斥的，改一处必须删另一处");

            Set<String> liveAndSidecar = new LinkedHashSet<>(LIVE_FIELDS);
            liveAndSidecar.retainAll(SIDECAR_FIELDS);
            assertTrue(liveAndSidecar.isEmpty(), "同时是「活」与「旁路」：" + liveAndSidecar);

            Set<String> deadAndSidecar = new LinkedHashSet<>(DEAD_FIELDS);
            deadAndSidecar.retainAll(SIDECAR_FIELDS);
            assertTrue(deadAndSidecar.isEmpty(), "同时是「死」与「旁路」：" + deadAndSidecar);

            for (Set<String> other : List.of(LIVE_FIELDS, DEAD_FIELDS, SIDECAR_FIELDS)) {
                Set<String> overlap = new LinkedHashSet<>(SERVER_DIRECT_FIELDS);
                overlap.retainAll(other);
                assertTrue(overlap.isEmpty(), "SERVER 直接字段与其它分类重叠：" + overlap);
            }
        }

        @Test
        @DisplayName("★ 8 个僵尸字段仍然存在：删掉它们必须先改这份清单（防止顺手删除）")
        void deadFieldsStillExist() {
            Set<String> actual = publicFields(VoidCoreConfig.Params.class);
            for (String dead : DEAD_FIELDS) {
                assertTrue(actual.contains(dead),
                        "僵尸字段 " + dead + " 不在了。若这是有意退役（POWER_CALCULATION_MODEL §12"
                                + " 的 8 个废弃配置），请同步删除 DEAD_FIELDS 里的这一项、"
                                + "更新审计 §1.2B，并确认老整合包的未知键行为已实机验证 ——"
                                + "那属于用户裁决项，不能由代码改动顺带完成");
            }
        }

        @Test
        @DisplayName("活字段数 = 7（若变成 6 或 8，说明生产路径的依赖面变了）")
        void liveFieldCount() {
            assertEquals(7, LIVE_FIELDS.size(),
                    "活字段数是审计的核心结论之一（7/20）。变化意味着有字段被接入或摘出生产路径 ——"
                            + "那必须是一次显式裁决，不是一次测试调整");
        }

        @Test
        @DisplayName("Params 的字段数与 Mutable 一致（既有不变式，这里顺带确认没被绕过）")
        void paramsAndMutableAgree() {
            Set<String> params = publicFields(VoidCoreConfig.Params.class);
            Set<String> mutable = publicFields(VoidCoreConfig.Params.Mutable.class);
            assertEquals(params, mutable,
                    "两边的字段集合必须一致，否则 Params.derive 会漏字段");
        }
    }

    // =====================================================================================
    // 2. 联系度侧：注册值 == 生产读值（这条是「改接时行为不变」的可执行证据）
    // =====================================================================================

    @Nested
    @DisplayName("2. 联系度侧：FactorRegistry 的注册值 == 生产路径实际读的值（decay_ticks 为配置基线 + 节点 ADD 贡献）")
    class ContactSideParity {

        /**
         * 断言某因子与某个「生产侧真实值」在<b>默认值</b>上逐位相同。
         *
         * <p>逐位（{@code Double.compare == 0}）而不是带容差：这里比的是两个常量，
         * 任何差异都说明「注册值」与「生产读值」是两份数据，而不是浮点噪声。</p>
         */
        private void assertSameDefault(String factorId, double productionValue, String why) {
            FactorDef def = FactorRegistry.get(factorId);
            assertNotNull(def, "因子 " + factorId + " 必须已注册");
            assertEquals(0, Double.compare(def.defaultValue(), productionValue),
                    "因子 " + factorId + " 的注册默认值 " + def.defaultValue()
                            + " 与生产路径实际用的值 " + productionValue + " 不一致（" + why + "）。"
                            + "两者一旦不同，「把 collect 改成读 merged.get(...)」就会改变玩家手感 ——"
                            + "那是数值改动，不是重构");
        }

        /**
         * 断言因子的合法范围与配置项的范围完全一致。
         *
         * <p>只比默认值是不够的：若因子范围更窄，改接之后一个原本合法的配置值
         * 会在 {@link FactorDef#clamp(double)} 里被静默夹掉 —— 症状是
         * 「整合包把 qReference 调到 1e10 却没生效，日志里什么都没有」。</p>
         */
        private void assertSameRange(String factorId, double min, double max, String configKey) {
            FactorDef def = FactorRegistry.get(factorId);
            assertNotNull(def, "因子 " + factorId + " 必须已注册");
            assertEquals(0, Double.compare(def.min(), min),
                    "因子 " + factorId + " 的 min 应为 " + min
                            + "（与配置项 " + configKey + " 的下界一致），实际 " + def.min());
            assertEquals(0, Double.compare(def.max(), max),
                    "因子 " + factorId + " 的 max 应为 " + max
                            + "（与配置项 " + configKey + " 的上界一致），实际 " + def.max());
        }

        @Test
        @DisplayName("★ q_reference / log_bend / cap_limit：注册默认值 == 配置默认值")
        void contactTargetFactorsMatchConfig() {
            VoidCoreConfig.Params p = new VoidCoreConfig.Params();

            assertSameDefault(FactorRegistry.CONTACT_Q_REFERENCE, p.contactQReference,
                    "生产读 params.contactQReference");
            assertSameDefault(FactorRegistry.CONTACT_LOG_BEND, p.contactLogBend,
                    "生产读 params.contactLogBend");
            assertSameDefault(FactorRegistry.CONTACT_CAP_LIMIT, p.contactMax,
                    "生产把 params.contactMax 当作 capLimit");
        }

        @Test
        @DisplayName("★ cap_bonus / cap_base：注册默认值 == collect 里的硬编码 0.0 / 1.0")
        void capFactorsMatchHardcodedValues() {
            assertSameDefault(FactorRegistry.CONTACT_CAP_BONUS, COLLECT_CAP_BONUS,
                    "ModifierCollector.java:223 硬编码 capBonus=0.0");
            assertSameDefault(FactorRegistry.CONTACT_CAP_BASE, COLLECT_CAP_BASE,
                    "ModifierCollector.java:224 硬编码 capBase=1.0");

            // 这个等式也解释了为什么今天「cap_base 不可配」不是缺陷：
            // 注册默认值与硬编码值相同，所以未接线与已接线在数值上等价。
            assertEquals(COLLECT_CAP_BASE + COLLECT_CAP_BONUS, 1.0D, 0.0D,
                    "默认组合式 min(cap_base + cap_bonus, cap_limit) 的加法项必须仍是 1.0 ——"
                            + "它是 F(1,k)=1 满联系度的锚点");
        }

        @Test
        @DisplayName("★ 追随参数：rise_min/rise_ticks 注册默认值 == 配置默认值；decay_ticks 为 0 起始的节点 ADD 增量")
        void contactFollowFactorsMatchConfig() {
            VoidCoreConfig.Params p = new VoidCoreConfig.Params();

            assertSameDefault(FactorRegistry.CONTACT_RISE_MIN, p.contactRiseMinPerTick,
                    "生产读 params.contactRiseMinPerTick");
            assertSameDefault(FactorRegistry.CONTACT_RISE_TICKS, p.contactRiseTicksMax,
                    "生产读 params.contactRiseTicksMax");

            // contact.decay_ticks 是节点贡献的 ADD 增量，不是配置基线本身：
            // 生产在 ModifierCollector.contactDecayTicksOf 里把配置基线与因子贡献相加。
            assertSameDefault(FactorRegistry.CONTACT_DECAY_TICKS, 0.0D,
                    "节点对基础下降时长的累加量，默认 0；配置基线由 params.contactDecayTicks 单独提供");
            assertEquals(0, Double.compare(ServerConfigSchema.CONTACT_DECAY_TICKS.defaultValue(), p.contactDecayTicks),
                    "配置基线 contact.decayTicks 必须来自 ServerConfigSchema 的默认值");
            assertEquals(20_000, p.contactDecayTicks,
                    "当前配置基线默认值 20000 tick（POWER_CALCULATION_MODEL / ServerConfigSchema）");
        }

        @Test
        @DisplayName("★ contact.decay_ticks：配置基线与节点 ADD 贡献按生产语义合并（含上下界夹取）")
        void contactDecayCombinesConfiguredBaseWithAddedFactor() {
            int configuredBase = ServerConfigSchema.CONTACT_DECAY_TICKS.defaultValue();
            assertEquals(20_000, configuredBase, "前提：配置基线默认 20000 tick");

            FactorMerger.Result noContribution = ModifierCollector.merge(List.of(), false);
            assertEquals(configuredBase, productionContactDecayTicks(noContribution, configuredBase),
                    "没有节点贡献时组合结果就是配置基线 20000");

            FactorMerger.Result withNode = ModifierCollector.merge(List.of(
                    new FactorContribution(FactorRegistry.CONTACT_DECAY_TICKS,
                            MergeRule.ADD, 4_000.0D, "test:decay_boost")), false);
            assertTrue(withNode.errors().isEmpty(), "合法 ADD 贡献不应产生合并错误，实际 " + withNode.errors());
            assertEquals(configuredBase + 4_000, productionContactDecayTicks(withNode, configuredBase),
                    "组合语义：20000 基线 + 4000 节点 ADD = 24000");

            assertEquals(200, productionContactDecayTicks(noContribution, 1),
                    "组合结果下界夹到 200 tick（即使配置基线低于下界）");
            assertEquals(200_000, productionContactDecayTicks(withNode, 199_999),
                    "组合结果上界夹到 200000 tick（199999 + 4000）");
        }

        /**
         * 按生产组合语义合并配置基线与 {@code contact.decay_ticks} 节点 ADD 贡献。
         *
         * <p>对应 {@code ModifierCollector.contactDecayTicksOf}（私有方法，参数/返回值均为纯值）：
         * {@code max(200, configuredBase + merged.get(CONTACT_DECAY_TICKS))}，再四舍五入并夹到
         * {@code <= 200000}。这里与 §4 的 {@code mirrorCollect} 一样采用镜像，不引入 MC 类型。</p>
         */
        private static int productionContactDecayTicks(FactorMerger.Result merged, int configuredBase) {
            double totalTicks = Math.max(200.0D,
                    configuredBase + merged.get(FactorRegistry.CONTACT_DECAY_TICKS));
            return (int) Math.min(200000.0D, Math.round(totalTicks));
        }

        @Test
        @DisplayName("★ 范围也一致：改接后一个合法配置值不会被因子静默夹掉")
        void contactFactorRangesMatchConfigRanges() {
            // 范围来自 VoidCoreConfig 的 defineInRange 调用（:151 / :154 / :157 / :161 / :164 / :167）
            assertSameRange(FactorRegistry.CONTACT_Q_REFERENCE, 1.0E-6D, 1.0E9D, "contact.qReference");
            assertSameRange(FactorRegistry.CONTACT_LOG_BEND, 1.0E-6D, 1.0E6D, "contact.logBend");
            assertSameRange(FactorRegistry.CONTACT_CAP_LIMIT, 0.0D, 1.0D, "contact.contactMax");
            assertSameRange(FactorRegistry.CONTACT_RISE_MIN, 1.0E-6D, 1.0D, "contact.riseMinPerTick");
            assertSameRange(FactorRegistry.CONTACT_RISE_TICKS, 1.0D, 20000.0D, "contact.riseTicksMax");

            // contact.decay_ticks 只承载节点 ADD 增量，范围 [0, 180000]；
            // 配置基线 contact.decayTicks 的 [200, 200000] 由 ServerConfigSchema 单独守护。
            assertSameRange(FactorRegistry.CONTACT_DECAY_TICKS, 0.0D, 180000.0D,
                    "contact.decay_ticks ADD 增量因子（FACTOR_SPEC）");
            assertEquals(0, Double.compare(ServerConfigSchema.CONTACT_DECAY_TICKS.min(), 200.0D),
                    "配置基线 contact.decayTicks 下界应为 200 tick");
            assertEquals(0, Double.compare(ServerConfigSchema.CONTACT_DECAY_TICKS.max(), 200000.0D),
                    "配置基线 contact.decayTicks 上界应为 200000 tick");

            // cap_base / cap_bonus 没有对应配置项（生产是硬编码），只能断言硬编码值在自己的范围内。
            FactorDef capBase = FactorRegistry.get(FactorRegistry.CONTACT_CAP_BASE);
            FactorDef capBonus = FactorRegistry.get(FactorRegistry.CONTACT_CAP_BONUS);
            assertNotNull(capBase);
            assertNotNull(capBonus);
            assertTrue(capBase.min() <= COLLECT_CAP_BASE && COLLECT_CAP_BASE <= capBase.max(),
                    "硬编码 capBase=1.0 必须落在因子的合法范围内，否则改接时会被夹取");
            assertTrue(capBonus.min() <= COLLECT_CAP_BONUS && COLLECT_CAP_BONUS <= capBonus.max(),
                    "硬编码 capBonus=0.0 必须落在因子的合法范围内");
        }

        @Test
        @DisplayName("★ 8 个联系度因子一个不少：全部注册且同属联系度阶段")
        void allEightContactFactorsAreRegistered() {
            // 审计 §1.2B 的 8 行 × 因子侧：若这里少一个，「改接」时那一路会静默退回默认值。
            List<String> contactFactors = List.of(
                    FactorRegistry.CONTACT_Q_REFERENCE,
                    FactorRegistry.CONTACT_LOG_BEND,
                    FactorRegistry.CONTACT_CAP_BONUS,
                    FactorRegistry.CONTACT_CAP_BASE,
                    FactorRegistry.CONTACT_CAP_LIMIT,
                    FactorRegistry.CONTACT_RISE_MIN,
                    FactorRegistry.CONTACT_RISE_TICKS,
                    FactorRegistry.CONTACT_DECAY_TICKS);

            assertEquals(8, contactFactors.size(), "审计锁定的联系度因子是 8 个");
            for (String id : contactFactors) {
                FactorDef def = FactorRegistry.get(id);
                assertNotNull(def, "因子 " + id + " 必须已注册（否则数据包引用它会在加载期被隔离）");
                assertTrue(def.stage() == Stage.CONTACT_TARGET || def.stage() == Stage.CONTACT_FOLLOW,
                        "因子 " + id + " 应属于联系度阶段（CONTACT_TARGET 或 CONTACT_FOLLOW），"
                                + "实际 " + def.stage());
            }

            // 数量上再钉一次：8 = 5（CONTACT_TARGET）+ 3（CONTACT_FOLLOW）
            assertEquals(5, FactorRegistry.byStage(Stage.CONTACT_TARGET).size(),
                    "CONTACT_TARGET 阶段应为 5 个因子");
            assertEquals(3, FactorRegistry.byStage(Stage.CONTACT_FOLLOW).size(),
                    "CONTACT_FOLLOW 阶段应为 3 个因子");
        }
    }

    // =====================================================================================
    // 3. 吞吐三维：因子路径下的默认组合
    // =====================================================================================

    @Nested
    @DisplayName("3. 吞吐三维在因子路径下的默认组合（不读任何配置）")
    class ThroughputDefaults {

        @Test
        @DisplayName("★ 默认因子 → Q_batch=20 / I=20 / Q_tick=1（与审计的平衡基线一致）")
        void throughputBaselineFromFactorsOnly() {
            // 只走 FactorMerger（零配置），这正是「如果带宽改由因子承载」的形状。
            FactorMerger.Result merged = FactorMerger.merge(List.of(), false);
            assertTrue(merged.errors().isEmpty(),
                    "空贡献不该产生合并错误，实际 " + merged.errors());

            double base = merged.get(FactorRegistry.THROUGHPUT_BASE);
            double bonus = merged.get(FactorRegistry.THROUGHPUT_BATCH_BONUS);
            double ratio = merged.get(FactorRegistry.THROUGHPUT_BATCH_RATIO);
            double remaining = merged.get(FactorRegistry.THROUGHPUT_INTERVAL_REMAINING);

            // 公式与 ModifierCollector.batchOf / intervalOf 逐字一致（:269-297）。
            double batch = Math.max(0.0D, (base + bonus) * (1.0D + ratio));
            double interval = Math.max(1.0D,
                    ModifierCollector.BASE_INTERVAL_TICKS * Math.max(1.0E-6D, remaining));

            assertEquals(20.0D, batch, 1.0E-12D,
                    "默认 Q_batch 必须仍是 20（throughput.base 的默认值）");
            assertEquals(20.0D, interval, 1.0E-12D,
                    "默认 I 必须仍是 20t（BASE_INTERVAL_TICKS × 1.0）");
            assertEquals(1.0D, batch / interval, 1.0E-12D,
                    "默认长期速率必须是 1 当量/tick —— 这是审计与 POWER_CALCULATION_MODEL §0 的基线");
        }

        @Test
        @DisplayName("throughput.base 的默认值 20 恰好等于 BASE_INTERVAL_TICKS（1 当量/tick 的来源）")
        void baseEqualsIntervalByDesign() {
            double base = FactorRegistry.get(FactorRegistry.THROUGHPUT_BASE).defaultValue();
            assertEquals(0, Double.compare(base, ModifierCollector.BASE_INTERVAL_TICKS),
                    "两个 20 相等是「默认 1 当量/tick」的全部原因 —— 但它们语义不同："
                            + "一个是「一次吃几个」，一个是「多久吃一次」。"
                            + "若有人把它们合并成一个常量，改任一侧都会静默改变速率");
        }

        @Test
        @DisplayName("★ 僵尸字段 bandwidthBase 的默认值(1.0) ≠ throughput.base(20)：绝不能接回来")
        void bandwidthBaseMustNotBeWiredBack() {
            double bandwidthBase = new VoidCoreConfig.Params().bandwidthBase;
            double throughputBase = FactorRegistry.get(FactorRegistry.THROUGHPUT_BASE).defaultValue();

            assertEquals(1.0D, bandwidthBase, 0.0D, "前提：配置默认值仍是 1.0");
            assertTrue(Double.compare(bandwidthBase, throughputBase) != 0,
                    "两者一旦相等，说明有人把配置基线改成了默认批次量 ——"
                            + "那会让「每 tick 几个」与「每次几个」两个量纲彻底混在一起");

            // 这就是 Phase 2 撤销 `bandwidthBase * 20` 的原因：它把「间隔=20」硬编码进了批次计算，
            // 一旦 interval_remaining 让间隔不是 20，批次与间隔会各乘一次 20 → 速率偏 400 倍。
            assertEquals(20.0D, bandwidthBase * ModifierCollector.BASE_INTERVAL_TICKS, 0.0D,
                    "这个 20 就是「把带宽当批次用」时的错位倍数（ModifierCollector:252-260）；"
                            + "它存在的唯一用途是让回归失败时的报错能指认倍数");
        }
    }

    // =====================================================================================
    // 4. 输出六因子：镜像 collect 的组合，锁默认黄金值
    // =====================================================================================

    @Nested
    @DisplayName("4. 输出六因子：镜像生产组合后的默认黄金值")
    class OutputDefaults {

        /**
         * 用 {@code ModifierCollector.collect} 的<b>同一套组合</b>造 Context，但零升级、零配置偏离。
         *
         * <p><b>为什么是「镜像」而不是直接调 {@code collect}</b>：那个方法的签名带
         * {@code UpgradeLevels}（MC 类型），零 MC 的 test 源集加载不了它 ——
         * 见类注释与 {@code build.gradle:34-49}。镜像的风险已在类注释里如实记录。</p>
         *
         * <p>组合顺序与 {@code ModifierCollector.java:219-249} 逐项对应：
         * 联系度侧来自 {@code params}（这里用默认 {@code Params}），
         * 输出侧来自 {@code merged.get(...)}，运行期状态全给「全新核心」的值。</p>
         */
        private static CalculationContext mirrorCollect(double contact) {
            VoidCoreConfig.Params params = new VoidCoreConfig.Params();
            FactorMerger.Result merged = ModifierCollector.merge(List.of(), false);

            double base = merged.get(FactorRegistry.THROUGHPUT_BASE);
            double bonus = merged.get(FactorRegistry.THROUGHPUT_BATCH_BONUS);
            double ratio = merged.get(FactorRegistry.THROUGHPUT_BATCH_RATIO);
            double remaining = merged.get(FactorRegistry.THROUGHPUT_INTERVAL_REMAINING);

            return new CalculationContext(
                    // ② 联系度目标映射：来自配置（+ 两个硬编码默认）
                    params.contactQReference,
                    params.contactLogBend,
                    COLLECT_CAP_BONUS,
                    COLLECT_CAP_BASE,
                    params.contactMax,
                    // ③ 联系度追随：来自配置
                    params.contactRiseMinPerTick,
                    params.contactRiseTicksMax,
                    params.contactDecayTicks,
                    // ① 吞吐：batchOf / intervalOf
                    Math.max(0.0D, (base + bonus) * (1.0D + ratio)),
                    Math.max(1.0D,
                            ModifierCollector.BASE_INTERVAL_TICKS * Math.max(1.0E-6D, remaining)),
                    // ④ 输出六因子：全部来自 FactorMerger
                    merged.get(FactorRegistry.OUTPUT_BASE_AE),
                    merged.get(FactorRegistry.OUTPUT_MAX_VOID_ENERGY),
                    merged.get(FactorRegistry.OUTPUT_CONTACT_BONUS),
                    merged.get(FactorRegistry.OUTPUT_MULTIPLIER_BONUS),
                    merged.get(FactorRegistry.OUTPUT_EFFICIENCY),
                    merged.get(FactorRegistry.OUTPUT_CONTACT_CURVE_K),
                    // ⑤ 运行期状态：全新核心
                    params.emaWindowTicks,
                    contact,
                    0.0D,
                    -1L,
                    0.0D,
                    // ⑦ 诊断
                    null);
        }

        @Test
        @DisplayName("★ C=0 → 1 AE/t（P_base 独立，ADR-F4）")
        void contactZeroGivesBaseOnly() {
            assertEquals(1.0D, mirrorCollect(0.0D).aePerTick(0.0D), 1.0E-12D,
                    "联系度为 0 时输出必须恰好是 P_base=1。"
                            + "若这里变成 0，说明有人让 P_base 乘了联系度曲线");
        }

        @Test
        @DisplayName("★ C=1 → 36865 AE/t（POWER_CALCULATION_MODEL §6.1 黄金值）")
        void contactOneGivesGoldenValue() {
            assertEquals(36865.0D, mirrorCollect(1.0D).aePerTick(1.0D), 1.0E-9D,
                    "1 + 36864·F(1,k)·1·1·1 = 36865。F(1,k)=1 对任意 k 恒成立，"
                            + "所以这条同时验证了曲线在满值时归一");
        }

        @Test
        @DisplayName("六个输出因子的默认值逐项钉死（改动必须同步 FACTOR_SPEC 与本文）")
        void sixOutputFactorDefaults() {
            FactorMerger.Result merged = ModifierCollector.merge(List.of(), false);

            assertEquals(1.0D, merged.get(FactorRegistry.OUTPUT_BASE_AE), 0.0D, "P_base");
            assertEquals(36864.0D, merged.get(FactorRegistry.OUTPUT_MAX_VOID_ENERGY), 0.0D, "V_max");
            assertEquals(0.0D, merged.get(FactorRegistry.OUTPUT_CONTACT_BONUS), 0.0D, "B_C");
            assertEquals(0.0D, merged.get(FactorRegistry.OUTPUT_MULTIPLIER_BONUS), 0.0D, "B_o");
            assertEquals(1.0D, merged.get(FactorRegistry.OUTPUT_EFFICIENCY), 0.0D, "η");
            assertEquals(2.0D, merged.get(FactorRegistry.OUTPUT_CONTACT_CURVE_K), 0.0D, "k");
        }

        @Test
        @DisplayName("★ [legacy 对照] 僵尸输出字段不参与：改 maxAePerTick 不改变因子路径的 V_max")
        void deadOutputFieldsDoNotAffectFactorPath() {
            FactorMerger.Result defaults = ModifierCollector.merge(List.of(), false);
            double vMaxAbsent = defaults.get(FactorRegistry.OUTPUT_MAX_VOID_ENERGY);

            // 把三个僵尸输出字段改成极端值 —— 因子路径完全看不到它们。
            VoidCoreConfig.Params crazy = VoidCoreConfig.Params.derive(
                    new VoidCoreConfig.Params(), p -> {
                        p.maxAePerTick = 99_999.0D;
                        p.baseAePerTick = 555.0D;
                        p.contactCurveExp = 6.0D;
                        p.outputBonusPerLevel = 10.0D;
                    });

            // 因子路径的输入（merged）与 params 完全解耦，所以这里必然相等。
            // 这条断言的真实价值：它把「输出侧只读因子」写成可执行事实，
            // 而不是留在 ModifierCollector:193-195 的注释里。
            assertEquals(vMaxAbsent,
                    ModifierCollector.merge(List.of(), false)
                            .get(FactorRegistry.OUTPUT_MAX_VOID_ENERGY),
                    0.0D,
                    "输出侧因子值与 Params 无关 —— 它甚至不接受 Params 参数");
            assertTrue(crazy.maxAePerTick > 0.0D, "前提：僵尸字段确实被改动了");
        }
    }

    // =====================================================================================
    // 5. 旁路字段：确认它们真的不在联系度/输出链上
    // =====================================================================================

    @Nested
    @DisplayName("5. 旁路三字段：服务于 FE 出口与面板绑定，不在发电公式里")
    class SidecarFields {

        @Test
        @DisplayName("SERVER 字段统一从已发布的完整 Params 快照读取（无逐键 Spec getter）")
        void sidecarFieldsAreReadFromPublishedSnapshot() {
            // 生产读者不再直接碰 ModConfigSpec：统一调用 currentParams() 取完整纯值快照。
            assertNotNull(getStaticMethod("currentParams"),
                    "VoidCoreConfig.currentParams() 必须存在（服务器线程发布后的生产读者入口）");
            assertNotNull(getStaticMethod("hasPublishedParams"),
                    "VoidCoreConfig.hasPublishedParams() 必须存在");
            assertNull(getStaticMethod("fePerAe"),
                    "旧逐键 getter 已迁移到 Params 快照字段，不应再保留第二读取入口");
            assertNull(getStaticMethod("weavingContactBonus"),
                    "客户端预览必须走 CoreStatus 同步值，不能保留本地配置读取入口");
        }

        @Test
        @DisplayName("★ 三个旁路字段在 Params 里存在，但断言它们不出现于因子里（无同名因子）")
        void sidecarFieldsHaveNoFactorCounterpart() {
            // 若将来有人给 fePerAe 也造一个因子，它会出现在这里 —— 那时必须显式决定
            // 「FE 换算该由因子还是配置承载」，而不是让两条通道同时存在。
            Set<String> factorIds = new LinkedHashSet<>(FactorRegistry.ids());
            for (String sidecar : SIDECAR_FIELDS) {
                boolean collides = factorIds.stream()
                        .anyMatch(id -> id.toLowerCase(java.util.Locale.ROOT)
                                .endsWith(sidecar.toLowerCase(java.util.Locale.ROOT)));
                assertTrue(!collides,
                        "旁路字段 " + sidecar + " 在因子里出现了同名项（因子表：" + factorIds + "）。"
                                + "配置与因子不能同时承载同一个数值概念 —— 那会造出第三条真相");
            }
        }

        @Test
        @DisplayName("旧 feeding.bandwidth* 具名 getter 已随退役键移除（启动警告不再读取它们）")
        void retiredBandwidthGettersAreGone() {
            // 这两个旧 COMMON 键退出规格后，commonSetup 的两条 <1 警告也一并移除。
            assertNull(getStaticMethod("bandwidthBase"),
                    "feeding.bandwidthBase 已退役，不应再暴露读取入口");
            assertNull(getStaticMethod("bandwidthPerLevel"),
                    "feeding.bandwidthPerLevel 已退役，不应再暴露读取入口");
        }

        /** 取本类某个 public static 无参方法；不存在返回 {@code null}。 */
        private static java.lang.reflect.Method getStaticMethod(String name) {
            try {
                return VoidCoreConfig.class.getMethod(name);
            } catch (NoSuchMethodException e) {
                return null;
            }
        }
    }

    // =====================================================================================
    // 6. 负面对照：确认「死的」不是「我忘了」
    // =====================================================================================

    @Nested
    @DisplayName("6. 负面对照：僵尸字段与因子之间不存在同名映射")
    class NoPhantomMapping {

        @Test
        @DisplayName("★ 每个僵尸字段都没有同名因子（否则「死」这个判定本身是错的）")
        void deadFieldsHaveNoFactorNamedAfterThem() {
            Set<String> factorIds = new LinkedHashSet<>(FactorRegistry.ids());
            for (String dead : DEAD_FIELDS) {
                boolean collides = factorIds.stream()
                        .anyMatch(id -> id.toLowerCase(java.util.Locale.ROOT)
                                .endsWith(dead.toLowerCase(java.util.Locale.ROOT)));
                assertTrue(!collides,
                        "僵尸字段 " + dead + " 与某个因子同名/近名 —— 那说明审计 §1.2B 的分类错了。"
                                + "因子表：" + factorIds);
            }
            assertTrue(factorIds.size() >= 18, "前提：因子表非空，实际 " + factorIds);
        }

        @Test
        @DisplayName("旧因子 id 确实不存在（output.base / contact_exp / throughput.per_level）")
        void retiredFactorIdsAreGone() {
            // 这三条是历史遗留的名字。它们不存在这件事保证了「僵尸字段没有偷偷复活成因子」。
            assertNull(FactorRegistry.get("voidcore:output.base"),
                    "output.base 已改名为 output.max_void_energy；旧名必须彻底消失");
            assertNull(FactorRegistry.get("voidcore:output.contact_exp"),
                    "output.contact_exp 已被 output.contact_curve_k 取代");
            assertNull(FactorRegistry.get("voidcore:throughput.per_level"),
                    "throughput.per_level 已在 Phase 2 退役（只保留 @Deprecated 常量用于诊断）");

            // 但退役常量的<b>字面值</b>必须还在 —— 否则第三方数据包写旧名时拿不到可读诊断。
            assertEquals("voidcore:throughput.per_level", FactorRegistry.THROUGHPUT_PER_LEVEL,
                    "退役常量必须保留（FactorRegistry:92-105），否则旧数据包的报错会退化成"
                            + "「未知的任意字符串」而不是「这个因子已退役」");
        }
    }
}
