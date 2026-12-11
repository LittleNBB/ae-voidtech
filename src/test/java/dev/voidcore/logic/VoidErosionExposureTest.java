package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@link VoidErosionExposure} 的分类契约（纯 JDK）。
 *
 * <p>需求变更后（2026-12）：<b>所有方块都变成虚空，只是地表那一层能站住</b>。
 * 三分类 {@code STANDABLE / VOID / SKIP} 的全部语义就压在这个纯函数上，
 * 所以这里把每条判据单独钉死，并穷举关键组合。</p>
 */
class VoidErosionExposureTest {

    /** 一个「球内、未转化、所在格实心」的典型内部格。 */
    private static VoidErosionExposure.Kind internal() {
        // 内部层：上下都是实心，上方看不到天空。
        return VoidErosionExposure.classify(true, false, false, true, true, true);
    }

    @Test
    @DisplayName("★ 地表层：上方空气 + 下方实心 → 可站立")
    void surfaceIsStandable() {
        assertEquals(VoidErosionExposure.Kind.STANDABLE,
                VoidErosionExposure.classify(true, false, false, true, false, true),
                "脚下是草方块、头顶是天空 → 应该变成可站立虚空，玩家站得住");
    }

    @Test
    @DisplayName("★ 内部层：上下都实心 → 普通虚空（无碰撞，能掉下去）")
    void internalIsVoid() {
        assertEquals(VoidErosionExposure.Kind.VOID, internal(),
                "地下的实心格应该被挖空成普通虚空");
    }

    @Test
    @DisplayName("球外一律不碰")
    void outsideSphereIsSkip() {
        assertEquals(VoidErosionExposure.Kind.SKIP,
                VoidErosionExposure.classify(false, false, false, true, false, true),
                "球外的地表格也不能碰 —— 否则领域会无限向外吃");
    }

    @Test
    @DisplayName("已是虚空 / 已归本领域 → 跳过（绝不重复转化）")
    void alreadyVoidIsSkip() {
        // 关键：重复 convert 会把虚空本身写进快照，那格永久不可还原。
        assertEquals(VoidErosionExposure.Kind.SKIP,
                VoidErosionExposure.classify(true, true, false, true, false, true));
        assertEquals(VoidErosionExposure.Kind.SKIP,
                VoidErosionExposure.classify(true, false, true, true, false, true));
        assertEquals(VoidErosionExposure.Kind.SKIP,
                VoidErosionExposure.classify(true, true, true, true, false, true));
    }

    @Test
    @DisplayName("非实心格（空气/水/火把）→ 跳过，没有可转化的实体")
    void nonSolidIsSkip() {
        assertEquals(VoidErosionExposure.Kind.SKIP,
                VoidErosionExposure.classify(true, false, false, false, false, true),
                "空气格本身不需要处理 —— 它已经是空的了");
    }

    @ParameterizedTest
    @CsvSource({
        // aboveSolid, belowSolid, 期望
        "false, true,  STANDABLE",   // 地表：头顶天空、脚下实心
        "true,  true,  VOID",        // 地下：上下都是实心
        "false, false, VOID",        // 悬空（树叶/花）→ 普通虚空，不做成浮空地板
        "true,  false, VOID",        // 天花板下方 → 普通虚空
    })
    @DisplayName("★ 上下实心度的四种组合")
    void aboveBelowMatrix(boolean aboveSolid, boolean belowSolid, String expected) {
        assertEquals(VoidErosionExposure.Kind.valueOf(expected),
                VoidErosionExposure.classify(true, false, false, true, aboveSolid, belowSolid),
                "above=" + aboveSolid + " below=" + belowSolid);
    }

    @Test
    @DisplayName("★ 悬空方块不做成可站立（否则球内会出现一片浮空地板）")
    void floatingBlocksAreNotStandable() {
        // 树叶、花、草：上方是空气，但下方也是空气 —— 没有支撑。
        assertEquals(VoidErosionExposure.Kind.VOID,
                VoidErosionExposure.classify(true, false, false, true, false, false),
                "下方没有支撑的格不该变成站立层");
    }

    @Test
    @DisplayName("needsWrite：只有 STANDABLE 与 VOID 要写方块")
    void needsWrite() {
        assertTrue(VoidErosionExposure.needsWrite(VoidErosionExposure.Kind.STANDABLE));
        assertTrue(VoidErosionExposure.needsWrite(VoidErosionExposure.Kind.VOID));
        assertFalse(VoidErosionExposure.needsWrite(VoidErosionExposure.Kind.SKIP));
    }

    @Test
    @DisplayName("★ 穷举球内所有组合：只有「未转化 + 实心」才会被写")
    void exhaustiveInsideCombinations() {
        for (int mask = 0; mask < 32; mask++) {
            boolean alreadyVoid = (mask & 1) != 0;
            boolean owned = (mask & 2) != 0;
            boolean selfSolid = (mask & 4) != 0;
            boolean aboveSolid = (mask & 8) != 0;
            boolean belowSolid = (mask & 16) != 0;

            VoidErosionExposure.Kind kind = VoidErosionExposure.classify(
                    true, alreadyVoid, owned, selfSolid, aboveSolid, belowSolid);

            // 不变量：已虚空 / 已归属 / 非实心 三种情况必须跳过。
            if (alreadyVoid || owned || !selfSolid) {
                assertEquals(VoidErosionExposure.Kind.SKIP, kind,
                        "mask=" + mask + " 该跳过却没跳过");
                continue;
            }
            // 其余一律写方块，且只有「上方空气 + 下方实心」才是站立层。
            boolean standable = !aboveSolid && belowSolid;
            assertEquals(standable ? VoidErosionExposure.Kind.STANDABLE
                            : VoidErosionExposure.Kind.VOID,
                    kind, "mask=" + mask + " 分类不符");
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("球外恒为 SKIP（无论其它条件如何）")
    void outsideAlwaysSkip(boolean anySolid) {
        for (int mask = 0; mask < 32; mask++) {
            assertEquals(VoidErosionExposure.Kind.SKIP,
                    VoidErosionExposure.classify(false,
                            (mask & 1) != 0, (mask & 2) != 0, anySolid,
                            (mask & 8) != 0, (mask & 16) != 0),
                    "球外必须一律跳过");
        }
    }

    @Test
    @DisplayName("地表层的判定与「上方」而不是「整体包裹」有关（旧判据已废弃）")
    void surfaceJudgementIsAboutAbove() {
        // 旧实现要求「六邻域全实心」才转化，于是地表永远被保留、领域看不见。
        // 新判据：地表（上方空气+下方实心）要转化，只是转成可站立的变体。
        assertEquals(VoidErosionExposure.Kind.STANDABLE,
                VoidErosionExposure.classify(true, false, false, true, false, true),
                "地表必须转化（变成可站立虚空），不能再原样保留");
    }
}
