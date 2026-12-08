package dev.voidcore.logic;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

import dev.voidcore.VoidCoreConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link VoidCoreConfig.Params} 的结构守护测试。
 *
 * <h2>为什么需要它</h2>
 * <p>用户的要求是「数值升级代码写得灵活一点，因为我时不时会加一点新的升级因子」。
 * 灵活 = 加一个参数只改一两个地方，且<b>不会漏</b>。</p>
 *
 * <p>改造前 {@code Params} 是 15 个位置参数的 record，加参数要同步改 6 处
 * （字段声明、BUILDER、record 组件、fromConfig、兼容构造器、所有位置调用点）。
 * 它已经酿成过一个真实 bug：旧的 {@code UpgradeTree.applyEffects} 用 9 参兼容构造器
 * 重建 Params，把 2026-11-29 新增的 6 个联系度参数<b>静默丢成默认值</b>——
 * 编译器不报警，因为那个重载看起来完全合法。</p>
 *
 * <p><b>M2-059 Step 3a 后</b>：{@code applyEffects} 已删除（它的唯一职责是折
 * 已废弃的 {@code contactGainPerUnit}），输出侧改由因子承载。但本测试的价值不变——
 * {@code Params} 仍是非输出侧的配置载体，加参数仍然只该改三处。</p>
 *
 * <p>现在加参数只需要：① 在 {@code VoidCoreConfig} 的 {@code static{}} 里声明配置项；
 * ② 在 {@code Params} 加字段；③ 在 {@code Params.Mutable} 加同名字段。
 * 本测试守着这三者的一致性。</p>
 */
class ParamsStructureTest {

    /** 取某类所有 public 非静态字段名。 */
    private static Set<String> publicFields(Class<?> type) {
        return Arrays.stream(type.getFields())
                .filter(f -> !java.lang.reflect.Modifier.isStatic(f.getModifiers()))
                .map(Field::getName)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    @Test
    @DisplayName("Params 与 Mutable 的字段集合必须完全一致（否则 derive 会漏字段）")
    void paramsAndMutableHaveSameFields() {
        Set<String> params = publicFields(VoidCoreConfig.Params.class);
        Set<String> mutable = publicFields(VoidCoreConfig.Params.Mutable.class);

        assertTrue(!params.isEmpty(), "Params 不应没有字段");

        Set<String> onlyInParams = new LinkedHashSet<>(params);
        onlyInParams.removeAll(mutable);
        Set<String> onlyInMutable = new LinkedHashSet<>(mutable);
        onlyInMutable.removeAll(params);

        assertEquals(Set.of(), onlyInParams,
                "这些字段只在 Params 里、不在 Mutable 里 → derive 无法设置它们: " + onlyInParams);
        assertEquals(Set.of(), onlyInMutable,
                "这些字段只在 Mutable 里、不在 Params 里 → 派生后会丢失: " + onlyInMutable);
    }

    /**
     * {@code Params.Mutable} 的每个字段必须都有<b>非零</b>初值。
     *
     * <p>为什么盯这个：{@code derive} 从「一份 base 快照」复制，但 {@code new Params()}
     * （纯 JUnit 路径）走的是 Mutable 的字段初值。若某个字段加了但忘了给初值，
     * 它会静默变成 0 —— 例如 {@code contactQReference = 0} 会让对数映射除零、
     * 联系度恒为 1 或恒为 0，而且<b>只在测试里复现，游戏里正常</b>（游戏走 fromConfig）。
     * 这种「测试和游戏行为不一致」最难查。</p>
     */
    /**
     * 关键字段的默认值不能是 0。
     *
     * <p>为什么盯这个：{@code new Params()}（纯 JUnit 路径）走 {@code Mutable} 的字段初值。
     * 若某个字段加了但忘了给初值，它会静默变成 0 —— 例如 {@code contactQReference = 0}
     * 会让对数映射除零、联系度恒为 1 或恒为 0，而且<b>只在测试里复现，游戏里正常</b>
     * （游戏走 {@code fromConfig}）。这种「测试与游戏行为不一致」最难查。</p>
     *
     * <p>只检查分母/尺度类字段：{@code contactMax} 之类的合法值本就可能是 0，
     * 一律要求非零会把正常配置判成错误。</p>
     */
    @Test
    @DisplayName("分母/尺度类关键字段的默认值不能是 0")
    void criticalFieldsHaveNonZeroDefaults() {
        VoidCoreConfig.Params d = new VoidCoreConfig.Params();

        // 这些字段作为分母或曲线尺度出现，0 会让公式除零或退化。
        assertTrue(d.contactQReference > 0.0D,
                "contactQReference 是对数映射的分母，必须 > 0，实际=" + d.contactQReference);
        assertTrue(d.contactLogBend > 0.0D,
                "contactLogBend 是对数曲线的弯曲系数，必须 > 0，实际=" + d.contactLogBend);
        assertTrue(d.contactRiseMinPerTick > 0.0D,
                "contactRiseMinPerTick 是上升下限，必须 > 0，实际=" + d.contactRiseMinPerTick);
        assertTrue(d.contactRiseTicksMax > 0,
                "contactRiseTicksMax 是除数（gap/riseTicksMax），必须 > 0，实际="
                        + d.contactRiseTicksMax);
        assertTrue(d.contactDecayTicks > 0,
                "contactDecayTicks 是除数，必须 > 0，实际=" + d.contactDecayTicks);
        assertTrue(d.emaWindowTicks > 0,
                "emaWindowTicks 是除数（k=1/window），必须 > 0，实际=" + d.emaWindowTicks);
        assertTrue(d.contactCurveExp > 0.0D,
                "contactCurveExp 是 pow 的指数，必须 > 0，实际=" + d.contactCurveExp);
    }

    @Test
    @DisplayName("derive 只改指定字段，其余字段原样带过去")
    void deriveOnlyChangesWhatYouAsk() {
        VoidCoreConfig.Params base = new VoidCoreConfig.Params();
        // 挑一个「和联系度无关」的字段改，验证其余都没被动。
        VoidCoreConfig.Params out = VoidCoreConfig.Params.derive(base,
                p -> p.contactGainPerUnit = 0.123D);

        assertEquals(0.123D, out.contactGainPerUnit, 1.0E-12D, "被指定的字段应改掉");
        assertEquals(base.contactQReference, out.contactQReference, 1.0E-12D,
                "未指定的字段必须原样保留 —— 这正是旧 9 参构造器做不到的事");
        assertEquals(base.contactLogBend, out.contactLogBend, 1.0E-12D);
        assertEquals(base.contactRiseTicksMax, out.contactRiseTicksMax, 1.0E-12D);
        assertEquals(base.contactDecayTicks, out.contactDecayTicks, 1.0E-12D);
        assertEquals(base.bandwidthBase, out.bandwidthBase, 1.0E-12D);
        assertEquals(base.maxAePerTick, out.maxAePerTick, 1.0E-12D);
    }

    @Test
    @DisplayName("默认快照的字段数 = Mutable 字段数（加字段时两者同步）")
    void fieldCountsMatch() {
        int params = VoidCoreConfig.Params.class.getFields().length;
        int mutable = VoidCoreConfig.Params.Mutable.class.getFields().length;
        assertEquals(params, mutable,
                "Params 有 " + params + " 个 public 字段，Mutable 有 " + mutable
                        + " 个。加参数时两边都要加。");
    }

    /**
     * 新参数的默认值必须与文档/配置项一致。
     *
     * <p>这里只钉「默认值」而不是「配置项存在」：{@code defineInRange} 的默认值在
     * {@code ModConfigSpec} 里，纯 JUnit 读不到（碰它就会 {@code NoClassDefFoundError}）。
     * 所以守护方式是<b>双向的</b>：字段初值在这里钉死，配置项的字面量靠
     * {@link ProductionConfigSurfaceTest} 的字段清单 + 人工核对 —— 两者任一漂移，
     * 都会有一处变红或需要显式改测试。</p>
     */
    @Test
    @DisplayName("★ weaving 节的两个默认值 = 1000 / 0.25（与配置项字面量一致）")
    void weavingDefaultsMatchDocumentation() {
        VoidCoreConfig.Params d = new VoidCoreConfig.Params();
        assertEquals(1000, d.weavingFullProgressCost,
                "weaving.fullProgressCost 默认必须是 1000（正整数：它是进度条的分母）");
        assertEquals(0.25D, d.weavingContactBonus, 0.0D,
                "weaving.contactBonus 默认必须是 0.25（+25%）");
        // 0 会让进度永远不满且界面除零；这里连「初值被漏填成 0」也一并守住。
        assertTrue(d.weavingFullProgressCost > 0,
                "编织进度目标必须 > 0，实际 " + d.weavingFullProgressCost);
        assertTrue(d.weavingContactBonus >= 0.0D,
                "加成量必须非负，实际 " + d.weavingContactBonus);
    }

    @Test
    @DisplayName("derive 会带上 weaving 两字段（漏一个就是「买了升级后加成退回默认」）")
    void deriveCarriesWeavingFields() {
        VoidCoreConfig.Params base = VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> {
                    p.weavingFullProgressCost = 4321;
                    p.weavingContactBonus = 0.75D;
                });
        VoidCoreConfig.Params out = VoidCoreConfig.Params.derive(base,
                p -> p.contactGainPerUnit = 0.5D);

        assertEquals(4321, out.weavingFullProgressCost,
                "未被改动的 weaving 字段必须原样带过去");
        assertEquals(0.75D, out.weavingContactBonus, 0.0D);
        assertEquals(0.5D, out.contactGainPerUnit, 0.0D, "被指定的字段应改掉");
    }
}
