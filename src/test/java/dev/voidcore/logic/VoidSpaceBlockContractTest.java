package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code VoidSpaceBlock} 伤害语义的<b>源码契约</b>（纯 JDK，不碰 Minecraft）。
 *
 * <h2>为什么要用源码断言而不是单元测试</h2>
 *
 * <p>本项目的 test 源集<b>零 Minecraft 依赖</b>（见 {@code build.gradle} 的长注释：
 * 试过 {@code unitTest { enable() }} 与挂 run/mods，两条路都失败）。
 * 所以「每 tick 恰好一次伤害」「没有冷却」「速度每次清零」这几条只能靠
 * <b>读源码断言</b>来钉死 —— 这比不测好得多：它们正是最容易在后续改动里被悄悄破坏的语义
 * （把「相等」写成「差值小于 10」就又变回冷却；把速度清零挪进 if 分支就会漏格）。</p>
 *
 * <p>这些断言刻意写得「结构性」而不是「逐字匹配」：只看关键语义片段是否还在，
 * 不锁死格式，避免正常的注释/换行调整把测试弄红。</p>
 */
class VoidSpaceBlockContractTest {

    private static String source() throws Exception {
        // 测试工作目录是项目根（Gradle test 的默认 cwd）。
        Path path = Path.of("src", "main", "java", "dev", "voidcore", "block", "VoidSpaceBlock.java");
        assertTrue(Files.exists(path), "找不到 VoidSpaceBlock 源码：" + path.toAbsolutePath());
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    /**
     * 去掉注释后的源码。
     *
     * <p>断言必须只看<b>代码</b>：类注释里为了解释「为什么不能用时间差」而写着
     * {@code now - last < 10} 这样的反例文字，直接对全文做包含判断会把解释性注释误判成实现。</p>
     */
    private static String code() throws Exception {
        String source = source();
        // 去掉块注释与行注释（本文件的注释里不含字符串字面量里的 /* 或 //，够用）。
        String withoutBlocks = source.replaceAll("(?s)/\\*.*?\\*/", "");
        return withoutBlocks.replaceAll("(?m)//.*$", "");
    }

    @Test
    @DisplayName("不存在按 tick 间隔的冷却：旧 HURT_INTERVAL 与持久冷却键都已删除")
    void noCooldownInterval() throws Exception {
        String code = code();
        assertFalse(code.contains("HURT_INTERVAL"),
                "HURT_INTERVAL 仍在：那意味着又变回「每 N tick 一次」的冷却语义");
        assertFalse(code.contains("voidcore.void_space_hurt"),
                "旧的冷却时间戳键仍在：高频伤害会被它拦住");
        assertFalse(code.contains("now - last <"),
                "出现了「时间差小于间隔」的写法：这正是被规格禁止的冷却");
        assertFalse(code.contains("HURT_INTERVAL"),
                "不应存在任何按 tick 间隔的伤害节流常量");
    }

    @Test
    @DisplayName("去重按「同一 gameTime 相等」判定，而不是时间差")
    void dedupeIsExactTickMatch() throws Exception {
        String code = code();
        assertTrue(code.contains("LAST_HURT_TICK_KEY"),
                "缺少每实体 gameTime 标记：AABB 覆盖多格会在同 tick 重复扣血");
        assertTrue(code.contains("data.getLong(LAST_HURT_TICK_KEY) == now"),
                "去重必须用「相等」判定（同 tick 重复才跳过），不能用差值比较");
        assertTrue(code.contains("data.putLong(LAST_HURT_TICK_KEY, now)"),
                "缺少写入标记：下一 tick 会一直被判定为「本 tick 已扣过」");
    }

    @Test
    @DisplayName("速度清零与 hurtMarked 在去重之前执行（每次回调都生效）")
    void velocityResetRunsOnEveryCallback() throws Exception {
        String code = code();
        int velocityReset = code.indexOf("entity.setDeltaMovement(Vec3.ZERO)");
        int hurtMarked = code.indexOf("entity.hurtMarked = true");
        int dedupe = code.indexOf("LAST_HURT_TICK_KEY) == now");

        assertTrue(velocityReset > 0, "缺少速度清零");
        assertTrue(hurtMarked > 0, "缺少 hurtMarked（速度变化无法同步到客户端）");
        assertTrue(dedupe > 0, "缺少同 tick 去重判定");
        assertTrue(velocityReset < dedupe,
                "速度清零必须在去重判定之前：否则被去重的那几格回调不会清速度");
        assertTrue(hurtMarked < dedupe,
                "hurtMarked 必须在去重判定之前");
    }

    @Test
    @DisplayName("伤害只结算一次：hurt 调用在去重判定之后，且整个方法里只有一处")
    void singleHurtCall() throws Exception {
        String code = code();
        int dedupe = code.indexOf("LAST_HURT_TICK_KEY) == now");
        int hurt = code.indexOf("living.hurt(source, damage)");
        assertTrue(hurt > 0, "缺少伤害结算");
        assertTrue(hurt > dedupe, "hurt 必须在同 tick 去重之后，否则去重形同虚设");

        long occurrences = List.of(code.split("\\.hurt\\(", -1)).size() - 1L;
        assertEquals(1L, occurrences, "整个类只应有一处 hurt 调用（多处会让「每 tick 一次」失控）");
    }

    @Test
    @DisplayName("AABB 覆盖多格不重复扣血：同 tick 只结算一次，不按覆盖格数累计")
    void multipleCallbacksDoNotStackDamage() throws Exception {
        String code = code();
        // 伤害值必须是常量而不是「每格累加」的变量：出现 *= 或 += 就说明在按格累计。
        assertFalse(code.contains("HURT_DAMAGE *="),
                "伤害被按格累乘：AABB 覆盖多格时会成倍扣血");
        assertFalse(code.contains("HURT_DAMAGE +="),
                "伤害被按格累加：AABB 覆盖多格时会成倍扣血");
        assertTrue(code.contains("living.hurt(source, damage)"));
        assertTrue(code.contains("applyErosion(serverLevel, entity, HURT_DAMAGE)"));
        // 去重标记必须写在 hurt 之前（先占位再结算，防止重入重复扣）。
        int put = code.indexOf("data.putLong(LAST_HURT_TICK_KEY, now)");
        int hurt = code.indexOf("living.hurt(source, damage)");
        assertTrue(put > 0 && put < hurt,
                "标记必须先写入再结算：hurt 内部的监听器可能重入本方法");
    }

    @Test
    @DisplayName("整套虚空装甲完全免疫（在冻结之前就返回）；创造/旁观只豁免伤害、仍被冻结")
    void fullSetImmuneBeforeFreezeOthersStillFrozen() throws Exception {
        String code = code();
        int velocityReset = code.indexOf("entity.setDeltaMovement(Vec3.ZERO)");
        int creative = code.indexOf("player.isCreative()");
        int fullSet = code.indexOf("VoidArmorItem.isFullSet(armored)");
        int hurt = code.indexOf("living.hurt(source, damage)");
        assertTrue(velocityReset > 0, "缺少速度清零");
        assertTrue(creative > 0, "缺少创造模式豁免");
        assertTrue(fullSet > 0, "缺少整套虚空装甲免疫");
        assertTrue(fullSet < velocityReset,
                "整套装甲的判定必须在速度清零之前：领域对穿整套虚空装甲的人应当完全没有影响（不冻结也不伤害）");
        assertTrue(velocityReset < creative,
                "创造/旁观必须在速度清零之后：他们仍被冻结，只是免伤");
        assertTrue(creative < hurt && fullSet < hurt,
                "豁免必须在伤害之前：否则装甲玩家仍会被扣一次血");
    }

    @Test
    @DisplayName("伤害用专用类型（带 bypasses_cooldown 标签），不是 fellOutOfWorld")
    void usesDedicatedDamageType() throws Exception {
        String code = code();
        assertTrue(code.contains("VoidDamageSources.voidErosion(serverLevel)"),
                "必须走专用伤害类型：原版 fellOutOfWorld 没有 bypasses_cooldown 标签，第二 tick 会被无敌帧吃掉");
        assertFalse(code.contains("damageSources().fellOutOfWorld()"),
                "不应再用 fellOutOfWorld：它做不到每 tick 结算");
    }
}
