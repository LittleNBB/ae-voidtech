package dev.voidcore.logic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link CostEntry} 的**边界测试**：只锁死 test 源集能安全触及的部分。
 *
 * <h2>为什么这里没有「互斥 / 非空 / 正数」的构造器测试</h2>
 *
 * <p>本项目 test 源集是**纯 JDK + JUnit**，实测
 * {@code gradlew dependencies --configuration testCompileClasspath} 只有
 * {@code org.junit:junit-bom} 与 {@code junit-jupiter} —— <b>没有任何 Minecraft
 * / NeoForge 构件</b>（主源的 MC 依赖是 {@code compileOnly}，不会被 test 继承，
 * 见 build.gradle 第 34–49 行的既定说明）。</p>
 *
 * <p>{@link CostEntry} 的构造器签名是
 * {@code (ResourceLocation, ResourceLocation, int)}，也就是说<b>连构造一个实例</b>
 * 都要先解析 {@code net.minecraft.resources.ResourceLocation}，
 * 这在 test 源集里是编译期就找不到符号的。所以：</p>
 *
 * <ul>
 *   <li>构造器的三条规则（{@code item}/{@code tag} 互斥、非空、{@code count} 范围）
 *       <b>不能</b>在这里测；</li>
 *   <li>JSON {@code Codec} 的解析<b>同样不能</b>测（还要额外处理 {@code JsonOps}）。</li>
 * </ul>
 *
 * <p><b>先例</b>：{@code UpgradeNodeCodecTest} 就是因为同一个原因被删除的
 * （理由记录在 {@code docs/design/UPGRADE_COST_DESIGN.md}）。给 test 加 MC 依赖的两条路
 * （{@code neoForge.unitTest} / 挂 {@code run/mods} 的 jar）在 build.gradle
 * 第 36–43 行都已试过并失败，其中一条还会连带拖垮原本能跑的 {@code CoreMathTest}。
 * 因此这里<b>不硬写无法编译的测试</b>，那三条规则的保障责任如实落到下游：</p>
 *
 * <table border="1">
 *   <caption>三条规则的真正落点</caption>
 *   <tr><th>规则</th><th>由谁保证</th></tr>
 *   <tr><td>互斥 / 非空</td><td>{@code CostEntry} 构造器 + {@code CODEC} 的 {@code flatXmap}</td></tr>
 *   <tr><td>{@code count <= 0}</td><td>同上</td></tr>
 *   <tr><td>{@code count > MAX_COUNT}</td><td>同上</td></tr>
 * </table>
 *
 * <p>编译期类型检查覆盖「字段有没有写错」，实机 reload 覆盖「坏 JSON 有没有被拒」。
 * 真正的单元级验证要等 test 源集能拿到 MC classpath（属构建脚本改动，不在本文件范围）。</p>
 */
class CostEntryCodecTest {

    /**
     * {@code MAX_COUNT} 是 {@code public static final int}（编译期常量），
     * 在 test 源集里访问它<b>不需要</b>解析 {@link CostEntry} 的构造器参数类型，
     * 所以这是唯一能在这里安全断言的东西。
     *
     * <p>它的价值是把「数量上限」这个**对整合包作者的契约**钉住：
     * 设计文档 {@code docs/design/UPGRADE_COST_DESIGN.md} §5 第 6 项写的是「建议 ≤ 2304」，
     * 谁要把这个数字改掉（比如放大到 10 万），这条断言会立刻提醒他同步文档与
     * 「超过就换更高级材料」的设计意图。</p>
     */
    @Test
    @DisplayName("MAX_COUNT 锁定为设计文档约定的 2304")
    void maxCountMatchesDesignDocument() {
        assertEquals(2304, CostEntry.MAX_COUNT,
                "MAX_COUNT 变更必须同步 docs/design/UPGRADE_COST_DESIGN.md §5 第 6 项");
    }

    /**
     * 上限必须远小于 {@code Integer.MAX_VALUE}：成本要按「背包里真有几个」来支付，
     * 一个不设上界的数字会让「作者多打几个 0」变成运行期的怪现象，
     * 而不是加载期就能看见的报错（见设计文档 §2 的加载期诊断表）。
     */
    @Test
    @DisplayName("MAX_COUNT 是收敛的上界，不是 int 上限")
    void maxCountIsABoundedBudget() {
        assertTrue(CostEntry.MAX_COUNT > 0, "上限必须是正数");
        assertTrue(CostEntry.MAX_COUNT < Integer.MAX_VALUE,
                "上限必须显著小于 int 上限，否则上界校验形同虚设");
    }
}
