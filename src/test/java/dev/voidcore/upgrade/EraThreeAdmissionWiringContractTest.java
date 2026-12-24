package dev.voidcore.upgrade;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 时代三实际联系度准入的<b>源码合同证据</b>（纯 JDK + JUnit，不启动游戏）。
 *
 * <p>本测试只核验三类接线：</p>
 * <ol>
 *   <li>三处权威状态注入（BE 自动研究、BE 手动购买、CoreQueueContext 求值）都读取核心
 *       实际 {@code getContact()}；</li>
 *   <li>CoreQueueContext 直接识别 evaluator 的新原因 {@code ActualContactTooLow}，并把该门槛
 *       纳入 {@code prerequisitesStillSatisfied} 的异步复核结论；</li>
 *   <li>异步复核既有链路保持为 PowerCoreCraftEnvironment 委托 CoreQueueContext、
 *       CoreCraftingRequester 将结果送入 CraftSubmitGate，失败映射到既有
 *       {@code PREREQUISITE_LOST}。</li>
 * </ol>
 *
 * <p>采用简单明确的当前源码片段断言，不另建通用解析器；注释先剥离，空白在比较前压缩。
 * 真实平台支付、自动填充、计算完成与玩家界面时序由后续运行验收接续（Deferred）。</p>
 */
class EraThreeAdmissionWiringContractTest {

    private static final Path MAIN = Path.of("src", "main", "java", "dev", "voidcore");
    private static final Path POWER_CORE = MAIN.resolve("blockentity/PowerCoreBlockEntity.java");
    private static final Path CORE_QUEUE_CONTEXT = MAIN.resolve("upgrade/queue/CoreQueueContext.java");
    private static final Path QUEUE_CONTEXT = MAIN.resolve("upgrade/queue/QueueContext.java");
    private static final Path CRAFT_ENV = MAIN.resolve("blockentity/PowerCoreCraftEnvironment.java");
    private static final Path CRAFT_REQUESTER =
            MAIN.resolve("upgrade/queue/craft/CoreCraftingRequester.java");
    private static final Path SUBMIT_GATE =
            MAIN.resolve("upgrade/queue/craft/CraftSubmitGate.java");

    private static String code(Path path) throws IOException {
        assertTrue(Files.exists(path), "找不到源码：" + path.toAbsolutePath());
        String source = Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n");
        String withoutBlocks = source.replaceAll("(?s)/\\*.*?\\*/", "");
        return withoutBlocks.replaceAll("(?m)//.*$", "");
    }

    private static String compact(Path path) throws IOException {
        return code(path).replaceAll("\\s+", "");
    }

    private static void assertContainsCompact(String source, String compactNeedle, String message) {
        assertTrue(source.contains(compactNeedle), message + "；缺少源码片段：" + compactNeedle);
    }

    @Test
    void clientStateAndDetailsReadSameMenuFact() throws IOException {
        String screen = compact(MAIN.resolve("client/UpgradeTreeScreen.java"));
        assertContainsCompact(screen, "TreeNodeState.stateOf(node,this::levelOfSlotOf,approximateEra(),"
                + "this.menu.getCoreStatus().eraThreeContactAdmitted())", "节点状态读取菜单事实");
        assertContainsCompact(screen, "UpgradeNodeDetails.describe(node,approximateEra(),this::levelOfSlotOf,"
                + "this::nodeById,this.menu.getCoreStatus().eraThreeContactAdmitted())", "详情读取同一菜单事实");
        assertContainsCompact(screen, "!stateOf(node).isBuyable()", "点击复用节点状态");
        String state = compact(MAIN.resolve("upgrade/client/TreeNodeState.java"));
        assertContainsCompact(state, "UpgradeUnlockEvaluator.requiresEraThreeContact(node)&&!eraThreeContactAdmitted",
                "客户端只消费确认事实");
        String details = compact(MAIN.resolve("client/UpgradeNodeDetails.java"));
        assertContainsCompact(details, "UpgradeUnlockEvaluator.requiresEraThreeContact(node)", "详情适用范围同源");
        assertContainsCompact(details, "eraThreeContactAdmitted?Tone.MET:Tone.MISSING", "详情标记刷新");
        assertTrue(details.contains("gui.voidcore.tree.ui.contact_admission"));
        for (String lang : new String[] {"zh_cn", "en_us"}) {
            assertTrue(Files.readString(Path.of("src/main/resources/assets/voidcore/lang/" + lang + ".json"))
                    .contains("gui.voidcore.tree.ui.contact_admission"));
        }
    }

    @Test
    @DisplayName("三处权威状态注入：自动研究、手动购买与队列求值都传核心实际联系度")
    void threeStateEntriesPassActualContactFromCore() throws IOException {
        String be = compact(POWER_CORE);
        assertContainsCompact(be,
                "dev.voidcore.upgrade.UpgradePlayerState.of(stringKeyedLevels(),"
                        + "computeEra(snapshot,state0(stringKeyedLevels())),getContact());",
                "tickAutoResearch 必须把核心实际 getContact() 注入 evaluator 状态");
        assertContainsCompact(be,
                "UpgradePlayerState.of(levels,computeEra(snapshot,state0(levels)),getContact());",
                "tryUpgrade 必须把核心实际 getContact() 注入 PurchaseGate 状态");

        String coreContext = compact(CORE_QUEUE_CONTEXT);
        assertContainsCompact(coreContext,
                "privateUpgradePlayerStatestateForEvaluator(){returnUpgradePlayerState.of("
                        + "this.levels,this.core.currentEraRank(),this.core.getContact());}",
                "CoreQueueContext.stateForEvaluator 必须读取核心实时 getContact()");
    }

    @Test
    @DisplayName("CoreQueueContext 门槛映射：直接识别 evaluator 的 ActualContactTooLow 并纳入复核")
    void coreQueueContextMapsEvaluatorGateAndIncludesInPrerequisiteRecheck() throws IOException {
        String contextInterface = compact(QUEUE_CONTEXT);
        assertContainsCompact(contextInterface,
                "booleanactualContactTooLow(StringnodeId);",
                "QueueContext 必须增加抽象实际联系度门槛查询");

        String coreContext = compact(CORE_QUEUE_CONTEXT);
        assertContainsCompact(coreContext,
                "publicbooleanactualContactTooLow(StringnodeId){"
                        + "if(this.snapshot==null||nodeId==null){returnfalse;}"
                        + "UpgradeUnlockEvaluator.UnlockResultresult="
                        + "UpgradeUnlockEvaluator.evaluate(this.snapshot,stateForEvaluator(),nodeId);"
                        + "returnresult.blockedBy()instanceof"
                        + "UpgradeUnlockEvaluator.BlockReason.ActualContactTooLow;}",
                "CoreQueueContext.actualContactTooLow 必须直接识别 evaluator 的新原因");
        assertTrue(coreContext.contains(
                        "instanceofUpgradeUnlockEvaluator.BlockReason.ActualContactTooLow"),
                "门槛映射不得退化成手工阈值比较，必须识别 evaluator 原因");
        assertFalse(coreContext.contains("actualContact()"),
                "CoreQueueContext 不应自行读取/比较实际 double 阈值");

        assertContainsCompact(coreContext,
                "publicbooleanprerequisitesStillSatisfied(StringnodeId){"
                        + "if(nodeId==null){returnfalse;}"
                        + "if(permanentlyBlocked(nodeId)){returnfalse;}"
                        + "if(firstUnmetPrerequisite(nodeId)!=null){returnfalse;}"
                        + "return!actualContactTooLow(nodeId);}",
                "prerequisitesStillSatisfied 必须在 not/前置之后纳入实际联系度门槛");
    }

    @Test
    @DisplayName("异步复核接线：环境委托、requester 送入 CraftSubmitGate，失败走既有 PREREQUISITE_LOST")
    void asyncCompletionRecheckUsesSharedPrerequisiteResult() throws IOException {
        String env = compact(CRAFT_ENV);
        assertContainsCompact(env,
                "returnctx.prerequisitesStillSatisfied(nodeId);",
                "PowerCoreCraftEnvironment.prerequisitesStillSatisfied 必须委托 CoreQueueContext");

        String requester = compact(CRAFT_REQUESTER);
        assertContainsCompact(requester,
                "booleanprereqOk=prerequisitesStillSatisfied(attempt.nodeId());",
                "CoreCraftingRequester 计算完成复核必须取共享前置结果");
        assertContainsCompact(requester,
                "registry.isRecoveryCompleted(),prereqOk,ingestBuffer.isEmpty(),",
                "CoreCraftingRequester 必须把 prereqOk 送入 CraftSubmitGate.check");
        int prereqAt = requester.indexOf(
                "booleanprereqOk=prerequisitesStillSatisfied(attempt.nodeId());");
        int gateAt = requester.indexOf("CraftSubmitGate.check(");
        assertTrue(prereqAt >= 0 && gateAt > prereqAt,
                "前置/联系度复核结果必须在提交判定之前计算");
        assertContainsCompact(requester,
                "returnenv.prerequisitesStillSatisfied(nodeId);",
                "CoreCraftingRequester 的前置复核必须委托环境读取当下事实");

        String gate = compact(SUBMIT_GATE);
        assertContainsCompact(gate,
                "if(!prerequisitesOk){returndenied(Reject.PREREQUISITE_LOST);}",
                "CraftSubmitGate 必须把复核失败映射到既有 PREREQUISITE_LOST");
    }
}
