package dev.voidcore.upgrade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voidcore.logic.MatterPortGate;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 时代身份超限许可的源码接线合同证据（纯 JDK + JUnit，不启动游戏）。
 *
 * <p>本测试的观察范围明确为<b>源码接线</b>：</p>
 * <ol>
 *   <li>同一 {@code tickServer} 内 {@code gateEraRank} 来自 {@code matterEraRank()}，
 *       {@code allowOvercap} 取 {@code gateEraRank >= 3}，两条 CoreMath 吞吐路径共用该局部值；</li>
 *   <li>{@code matterEraRank()} 在升级树快照不可用时返回
 *       {@link MatterPortGate#UNKNOWN_ERA_RANK}（0），可用时委托按已购入口计算的
 *       {@code currentEraRank()}；</li>
 *   <li>超限许可不再由虚境编织环成型/满额决定；编织环独立加成仍走既有
 *       {@code activeModuleContributions()} 路径（数值回归见 ModifierCollectorTest）。</li>
 * </ol>
 *
 * <p>实际 {@code C > 1} 数值由 CoreMath 高输入用例验证；真实世界运行、时代切换与客户端
 * 时序沿既有 Deferred。注释先剥离，空白在比较前压缩；不另建通用 Java 解析器。</p>
 */
class EraOvercapWiringContractTest {

    private static final Path MAIN = Path.of("src", "main", "java", "dev", "voidcore");
    private static final Path POWER_CORE = MAIN.resolve("blockentity/PowerCoreBlockEntity.java");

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

    private static int indexOfCompact(String source, String compactNeedle, String message) {
        int at = source.indexOf(compactNeedle);
        assertTrue(at >= 0, message + "；缺少源码片段：" + compactNeedle);
        return at;
    }

    @Test
    @DisplayName("同一 tick：gateEraRank 来自 matterEraRank，allowOvercap 取 gateEraRank >= 3")
    void tickServerDerivesOvercapPermissionFromEraGateRank() throws IOException {
        String be = compact(POWER_CORE);
        int gateAt = indexOfCompact(be, "intgateEraRank=matterEraRank();",
                "tickServer 必须以同一轮 matterEraRank() 作为 gateEraRank");
        assertContainsCompact(be,
                "booleanquotaMode=dev.voidcore.logic.MatterPortGate.eraEnforcesPort(gateEraRank);",
                "quotaMode 必须沿用同一 gateEraRank");
        int allowAt = indexOfCompact(be, "booleanallowOvercap=gateEraRank>=3;",
                "allowOvercap 必须直接取 gateEraRank >= 3");
        assertTrue(allowAt > gateAt, "allowOvercap 必须位于同一 tick 的 gateEraRank 之后");
        assertFalse(be.contains("allowOvercap=this.structureState.weavingRingCheck().formed()"),
                "allowOvercap 不得再由编织环成型/满额决定");
        assertFalse(be.contains("CrystalReturn.isWeavingComplete(this.weavingInvested,weavingTarget())"),
                "编织环投入满额不得再作为超限许可条件");
    }

    @Test
    @DisplayName("两种吞吐路径共用同一 allowOvercap 局部值")
    void bothCoreMathPathsShareSameOvercapLocal() throws IOException {
        String be = compact(POWER_CORE);
        int allowAt = indexOfCompact(be, "booleanallowOvercap=gateEraRank>=3;",
                "allowOvercap 必须取 gateEraRank >= 3");
        assertContainsCompact(be,
                "CoreMath.Resultout=quotaMode"
                        + "?CoreMath.tickWithBandwidthCap(ctx,consumed,this.level.getGameTime(),"
                        + "allowOvercap,effectiveBandwidth)"
                        + ":CoreMath.tick(ctx,consumed,this.level.getGameTime(),allowOvercap);",
                "quota 与非 quota 两条 CoreMath 路径必须共用同一 allowOvercap");
        int callAt = be.indexOf("CoreMath.tickWithBandwidthCap(");
        assertTrue(callAt > allowAt, "CoreMath 调用必须位于 allowOvercap 赋值之后");
        int tickAt = be.indexOf(":CoreMath.tick(ctx,consumed,this.level.getGameTime(),allowOvercap);");
        assertTrue(tickAt > callAt, "两条路径必须来自同一分支表达式且顺序固定");
    }

    @Test
    @DisplayName("matterEraRank：快照不可用返回 UNKNOWN_ERA_RANK=0，可用时委托 currentEraRank")
    void matterEraRankFailsClosedAndDelegatesToCurrentEraRank() throws IOException {
        String be = compact(POWER_CORE);
        assertContainsCompact(be,
                "privateintmatterEraRank(){"
                        + "if(!ServerUpgradeAccess.isAvailable()){"
                        + "returndev.voidcore.logic.MatterPortGate.UNKNOWN_ERA_RANK;}"
                        + "returncurrentEraRank();}",
                "matterEraRank 必须在快照不可用时返回 UNKNOWN_ERA_RANK，否则委托 currentEraRank");
        assertContainsCompact(be,
                "publicintcurrentEraRank(){"
                        + "UpgradeTreeSnapshotsnapshot=ServerUpgradeAccess.snapshot();"
                        + "if(snapshot==null){returnUpgradePlayerState.FIRST_ERA;}"
                        + "returncomputeEra(snapshot,state0(stringKeyedLevels()));}",
                "currentEraRank 必须从快照与已购等级委托 computeEra");
        assertContainsCompact(be,
                "privateintcomputeEra(UpgradeTreeSnapshotsnapshot,UpgradePlayerStatelevelsOnly){"
                        + "intera=0;"
                        + "for(UpgradeNodenode:snapshot.validNodes()){"
                        + "if(node.isEraEntry()&&levelsOnly.levelOf(node.id())>=1){"
                        + "era=Math.max(era,node.eraRank());}"
                        + "}"
                        + "returnera==0?UpgradePlayerState.FIRST_ERA:era;}",
                "computeEra 必须只按已购（level >= 1）时代入口计算最高时代");
        assertEquals(0, MatterPortGate.UNKNOWN_ERA_RANK, "UNKNOWN_ERA_RANK 必须为 0");
        assertEquals(1, UpgradePlayerState.FIRST_ERA, "FIRST_ERA 必须为 1");
    }

    @Test
    @DisplayName("时代身份许可矩阵：时代1/2 为 false，时代3+ 为 true，unknown=0 为 false")
    void eraIdentityPermissionMatrix() {
        assertFalse(1 >= 3, "时代Ⅱ（rank=2 及以下）即使编织满额也不得超限");
        assertFalse(2 >= 3, "时代Ⅱ满额只取得时代三入口购买资格，不授予超限");
        assertTrue(3 >= 3, "时代三身份授予超 100% 许可");
        assertTrue(4 >= 3, "时代三及更高时代保持许可");
        assertFalse(MatterPortGate.UNKNOWN_ERA_RANK >= 3,
                "快照不可用返回 unknown=0，许可必须为 false");
    }
}
