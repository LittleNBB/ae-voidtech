package dev.voidcore.armor.erosion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import dev.voidcore.logic.VoidErosionRules;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 收回期侵蚀效果抑制的接线契约（纯 JDK + JUnit，不碰 Minecraft）。
 *
 * <p>本项目的 test 源集零 Minecraft 依赖，无法直接实例化 {@code ServerLevel} /
 * {@code BlockPos} / {@code VoidErosionPulse}。因此本类分两层验证：</p>
 * <ol>
 *   <li>可执行的纯规则真值表：直接调用 {@link VoidErosionRules#suppressEffect}；</li>
 *   <li>源码结构契约：断言 {@code VoidErosionService} 的生产谓词确实组合了
 *       同维度、pulse 覆盖、owned 与收回状态并复用 {@code suppressEffect}，
 *       且 {@code VoidSpaceBlock.entityInside} 已把它接入侵蚀效果的跳过判定。</li>
 * </ol>
 *
 * <p>结构断言只锁定关键语义与接线顺序，不逐字锁死缩进或注释。</p>
 */
class VoidErosionEffectOwnershipContractTest {

    private static final Path SERVICE = Path.of("src", "main", "java", "dev", "voidcore",
            "armor", "erosion", "VoidErosionService.java");
    private static final Path BLOCK = Path.of("src", "main", "java", "dev", "voidcore",
            "block", "VoidSpaceBlock.java");

    private static String code(Path path) throws IOException {
        assertTrue(Files.exists(path), "找不到源码：" + path.toAbsolutePath());
        String source = Files.readString(path, StandardCharsets.UTF_8);
        String withoutBlocks = source.replaceAll("(?s)/\\*.*?\\*/", "");
        return withoutBlocks.replaceAll("(?m)//.*$", "");
    }

    private static String normalized(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }

    private static String methodBody(String code, String signature) {
        int signatureAt = code.indexOf(signature);
        assertTrue(signatureAt >= 0, "找不到方法：" + signature);
        int open = code.indexOf('{', signatureAt);
        assertTrue(open >= 0, "方法缺少方法体：" + signature);
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return code.substring(open + 1, i);
                }
            }
        }
        fail("方法大括号不配对：" + signature);
        return "";
    }

    @Test
    @DisplayName("生产谓词 suppressesEffect：同维度 + pulse 覆盖 + pulse 拥有该格 + 收回状态交给规则判定")
    void servicePredicateWiresOwnershipAndRetractingState() throws IOException {
        String service = code(SERVICE);
        String body = normalized(methodBody(service,
                "public static boolean suppressesEffect(ServerLevel level, BlockPos pos)"));

        assertTrue(body.contains("boolean sameDimension = pulse.dimension().equals(level.dimension());"),
                "生产谓词必须显式计算同维度标志，避免跨维度同坐标串味");
        assertTrue(body.contains("if (!pulse.covers(pos)) continue;"),
                "生产谓词必须要求该格仍在 pulse 覆盖范围内");
        assertTrue(body.contains("BlockPos relative = pos.subtract(pulse.center());"),
                "owned 判定必须使用相对 pulse 中心的坐标");
        assertTrue(body.contains(
                        "boolean owned = pulse.state().owns(relative.getX(), relative.getY(), relative.getZ());"),
                "生产谓词必须使用领域既有的 owned 归属判定");
        assertTrue(body.contains(
                        "if (VoidErosionRules.suppressEffect(pulse.state().retracting(), sameDimension, owned)) return true;"),
                "生产谓词必须复用 VoidErosionRules.suppressEffect（收回中 + 同维度 + owned）");
        assertFalse(body.contains("paying()"),
                "suppressEffect 不依赖 paying：收回期 paying=false 正是本次要覆盖的缺口");
    }

    @Test
    @DisplayName("原有 affects 语义保持不变：仍只在 paying + 同维度 + covers 时返回 true")
    void affectsContractUnchanged() throws IOException {
        String service = code(SERVICE);
        String body = normalized(methodBody(service,
                "public static boolean affects(ServerLevel level, BlockPos pos)"));

        assertTrue(body.contains(
                        "if (pulse.dimension().equals(level.dimension()) && pulse.state().paying() && pulse.covers(pos)) return true;"),
                "不得改变 affects 既有调用语义（仅 paying 期抑制）");
        assertFalse(body.contains("suppressEffect"),
                "收回期抑制必须走新谓词，不得偷偷改变 affects 的行为");
    }

    @Test
    @DisplayName("VoidSpaceBlock 接线：affects 或 suppressesEffect 为真时跳过侵蚀，否则仍走 applyErosion")
    void blockSkipsErosionWhenEitherPredicateSuppresses() throws IOException {
        String block = code(BLOCK);
        String body = normalized(methodBody(block,
                "protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity)"));

        assertTrue(body.contains("BlockPos entityPos = entity.blockPosition();"),
                "entityInside 应以同一格坐标同时查询两个谓词");
        int affects = body.indexOf("VoidErosionService.affects(serverLevel, entityPos)");
        int suppresses = body.indexOf("VoidErosionService.suppressesEffect(serverLevel, entityPos)");
        int apply = body.indexOf("applyErosion(serverLevel, entity, HURT_DAMAGE)");

        assertTrue(affects >= 0, "必须保留既有 affects 调用");
        assertTrue(suppresses > affects, "suppressesEffect 必须作为既有跳过条件的并列分支接入");
        assertTrue(body.contains("VoidErosionService.affects(serverLevel, entityPos) || VoidErosionService.suppressesEffect(serverLevel, entityPos)"),
                "两个谓词应以 || 组成同一跳过条件");
        assertTrue(apply > suppresses, "applyErosion 必须在跳过判定之后");
        assertTrue(body.substring(suppresses, apply).contains("return;"),
                "谓词命中后必须提前返回，不能落入 applyErosion");
        assertFalse(body.contains("suppressesEffect(serverLevel, entityPos) &&"),
                "不得把收回期抑制写成只对某类实体生效的额外条件");
    }

    @Test
    @DisplayName("真值表：仅收回中 + 同维度 + owned 为真时抑制；其余组合保持原效果")
    void suppressionTruthTable() {
        assertTrue(VoidErosionRules.suppressEffect(true, true, true),
                "收回中 + 同维度 + 本领域 owned → 抑制冻结/伤害");

        assertFalse(VoidErosionRules.suppressEffect(true, true, false),
                "非 owned（手杖或他人领域的格）→ 不抑制，走原效果");
        assertFalse(VoidErosionRules.suppressEffect(true, false, true),
                "异维度同坐标 → 不抑制，走原效果");
        assertFalse(VoidErosionRules.suppressEffect(false, true, true),
                "非收回（扩张/维持期）→ 不抑制，走原效果");

        for (boolean retracting : new boolean[] {true, false}) {
            for (boolean sameDimension : new boolean[] {true, false}) {
                for (boolean owned : new boolean[] {true, false}) {
                    boolean expected = retracting && sameDimension && owned;
                    assertEquals(expected,
                            VoidErosionRules.suppressEffect(retracting, sameDimension, owned),
                            "组合 (retracting=" + retracting + ", sameDimension=" + sameDimension
                                    + ", owned=" + owned + ") 判定不符");
                }
            }
        }
    }
}
