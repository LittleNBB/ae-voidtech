package dev.voidcore.logic;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link CoreProgression} 的纯 JDK 单元测试（零 Minecraft 依赖）。
 *
 * <h2>为什么这组断言值得写</h2>
 * <p>结晶返还的账目有三个「看起来对、实际会漏钱」的坑，全部只能在离线环境下穷举：</p>
 * <ol>
 *   <li><b>余数跨批次</b>：1% 下每次只消耗 1 个时，若每批独立取整，玩家永远拿到 0 颗。
 *       要验证的正是「做满 100 次才 +1」。</li>
 *   <li><b>饱和加法</b>：待入库量是 long 且只增不减，靠近上界时不能回绕成负数
 *       （回绕的语义是「倒欠玩家」，比少发严重得多）。</li>
 *   <li><b>缺键</b>：老存档没有 {@code progression} 键，掉落恢复时物品上也可能只有一部分。
 *       {@code fromMap} 必须把它当成「全默认」而不是抛异常。</li>
 * </ol>
 */
@DisplayName("结晶账本 CoreProgression")
class CoreProgressionTest {

    // ---------------------------------------------------------------- 1. 初值与缺键

    @Test
    @DisplayName("initial() 四个值全默认；fromMap(null) 与空 map 等价于 initial")
    void initialAndMissingKeys() {
        CoreProgression init = CoreProgression.initial();
        assertFalse(init.unlocked(), "新核心不该是已解锁");
        assertEquals(0, init.residueHundredths(), "新核心没有余数");
        assertEquals(0L, init.pendingCrystals(), "新核心没有待领结晶");
        assertEquals(0, init.weavingInvested(), "新核心没投过编织进度");

        // 老档没有 progression 键 → 全默认（这两条是「读档不崩」的底线）。
        assertEquals(init, CoreProgression.fromMap(null),
                "fromMap(null) 必须等价于 initial()（老存档没有 progression 键）");
        assertEquals(init, CoreProgression.fromMap(Map.of()),
                "fromMap(空 map) 必须等价于 initial()");
    }

    // ---------------------------------------------------------------- 2. 往返

    @Test
    @DisplayName("toMap → fromMap 逐字段往返，且 unlocked 在 map 里是 1L")
    void roundTripThroughMap() {
        CoreProgression original = new CoreProgression(true, 99, Long.MAX_VALUE, 1000);
        Map<String, Long> map = original.toMap();

        assertEquals(1L, map.get(CoreProgression.KEY_UNLOCKED),
                "unlocked 在 map 里必须是 1L（0/1 是这份中间格式的唯一约定）");
        assertEquals(99L, map.get(CoreProgression.KEY_RESIDUE));
        assertEquals(Long.MAX_VALUE, map.get(CoreProgression.KEY_PENDING));
        assertEquals(1000L, map.get(CoreProgression.KEY_INVESTED));

        CoreProgression back = CoreProgression.fromMap(map);
        assertEquals(original.unlocked(), back.unlocked());
        assertEquals(original.residueHundredths(), back.residueHundredths());
        assertEquals(original.pendingCrystals(), back.pendingCrystals());
        assertEquals(original.weavingInvested(), back.weavingInvested());
    }

    // ---------------------------------------------------------------- 3. 坏值清洗

    @Test
    @DisplayName("fromMap 清洗坏值：余数夹到 99、pending 负数归 0、invested 负数归 0")
    void fromMapSanitizesGarbage() {
        Map<String, Long> bad = new LinkedHashMap<>();
        bad.put(CoreProgression.KEY_UNLOCKED, 1L);
        bad.put(CoreProgression.KEY_RESIDUE, 12345L);   // 远超 [0,99]
        bad.put(CoreProgression.KEY_PENDING, -5L);      // 负数 = 倒欠
        bad.put(CoreProgression.KEY_INVESTED, -1L);

        CoreProgression p = CoreProgression.fromMap(bad);
        assertEquals(99, p.residueHundredths(), "余数必须夹到 [0,99] 的上界");
        assertEquals(0L, p.pendingCrystals(), "负的待入库量必须归 0（不能变成倒欠玩家）");
        assertEquals(0, p.weavingInvested(), "负的投入量必须归 0");
        assertTrue(p.unlocked(), "unlocked 是唯一不该被清洗干掉的位");
    }

    // ---------------------------------------------------------------- 4. 结算的余数推进

    @Test
    @DisplayName("1% 每批 100 单位：每批恰好 +1 颗、余数恒 0")
    void onePercentHundredUnitsPerBatch() {
        CoreProgression p = CoreProgression.initial();
        for (int i = 0; i < 5; i++) {
            p = p.withSettlement(100L, CrystalReturn.PERCENT_NORMAL);
            assertEquals(i + 1L, p.pendingCrystals(), "第 " + (i + 1) + " 批应累计 " + (i + 1) + " 颗");
            assertEquals(0, p.residueHundredths(), "整百单位不会留下余数");
        }
    }

    @Test
    @DisplayName("1% 每批 1 单位连做 100 次：第 100 次才 +1，累计颗数守恒")
    void onePercentUnitBatchesAccumulate() {
        CoreProgression p = CoreProgression.initial();
        for (int i = 1; i <= 99; i++) {
            p = p.withSettlement(1L, CrystalReturn.PERCENT_NORMAL);
            assertEquals(0L, p.pendingCrystals(),
                    "第 " + i + " 次不该发结晶（余数 " + p.residueHundredths() + " 还没攒够）");
        }
        assertEquals(99, p.residueHundredths(), "99 个 1% 单位应刚好攒出 99 个百分之一");

        p = p.withSettlement(1L, CrystalReturn.PERCENT_NORMAL);
        assertEquals(1L, p.pendingCrystals(), "第 100 次必须恰好发出 1 颗（余数推到整数）");
        assertEquals(0, p.residueHundredths(), "发满一颗之后余数归 0");
    }

    @Test
    @DisplayName("10% 每批 10 单位：每批 +1 颗")
    void tenPercentTenUnitsPerBatch() {
        CoreProgression p = CoreProgression.initial();
        for (int i = 0; i < 3; i++) {
            p = p.withSettlement(10L, CrystalReturn.PERCENT_MATTER_RING);
            assertEquals(i + 1L, p.pendingCrystals(), "10% × 10 单位 = 每批 1 颗");
            assertEquals(0, p.residueHundredths());
        }
    }

    // ---------------------------------------------------------------- 5. 饱和加法

    @Test
    @DisplayName("饱和加法：pending 接近上界时结算不得回绕成负数")
    void saturationNeverWraps() {
        CoreProgression p = new CoreProgression(true, 0, Long.MAX_VALUE - 1L, 0);
        CoreProgression after = p.withSettlement(1000L, CrystalReturn.PERCENT_NORMAL);

        // 1% × 1000 = 10 颗，加到 MAX-1 上必然溢出。
        assertFalse(after.pendingCrystals() < 0L,
                "溢出必须夹到上界，绝不能回绕成负数（那等于倒欠玩家一堆结晶）");
        assertTrue(after.pendingCrystals() >= Long.MAX_VALUE - 1L,
                "溢出后应当停在 long 上界附近，而不是被清零或变小。实际="
                        + after.pendingCrystals());
    }

    // ---------------------------------------------------------------- 6. 入库扣减

    @Test
    @DisplayName("withInserted：负数/0/部分/超额四种入参都不产生负数")
    void withInsertedClampsAllDirections() {
        CoreProgression p = new CoreProgression(true, 0, 100L, 0);

        assertEquals(100L, p.withInserted(-1L).pendingCrystals(),
                "负的 accepted 应视为「什么都没收」，账本原样不动");
        assertEquals(100L, p.withInserted(0L).pendingCrystals(),
                "accepted = 0 时账本原样不动（网络满了是常态，不能因此扣账）");
        assertEquals(40L, p.withInserted(60L).pendingCrystals(), "部分接受只扣真正收下的量");
        assertEquals(0L, p.withInserted(1000L).pendingCrystals(),
                "超过待入库量的 accepted 应把 pending 夹到 0，而不是变成负数");
    }

    // ---------------------------------------------------------------- 7. 投入累加

    @Test
    @DisplayName("withInvested：正常累加，加到 Integer.MAX_VALUE 不溢出")
    void withInvestedSaturatesAtIntMax() {
        assertEquals(30, CoreProgression.initial().withInvested(30).weavingInvested());
        assertEquals(0, CoreProgression.initial().withInvested(-5).weavingInvested(),
                "负投入视为 0（进度只能变多）");

        CoreProgression nearMax = new CoreProgression(true, 0, 0L, Integer.MAX_VALUE - 1);
        CoreProgression after = nearMax.withInvested(1000);
        assertEquals(Integer.MAX_VALUE, after.weavingInvested(),
                "溢出必须夹到 Integer.MAX_VALUE，不能绕成负数");
    }

    // ---------------------------------------------------------------- 8. 结算不改别的字段

    @Test
    @DisplayName("withSettlement 只动 pending/residue，unlocked 与 invested 保持输入值")
    void settlementTouchesOnlyItsOwnFields() {
        CoreProgression p = new CoreProgression(true, 50, 7L, 555);
        CoreProgression after = p.withSettlement(10L, CrystalReturn.PERCENT_NORMAL);

        assertTrue(after.unlocked(), "结算不该改动解锁位");
        assertEquals(555, after.weavingInvested(), "结算不该改动编织投入量");
        // 50 + 10×1% = 50 + 10 = 60 个百分之一 → 仍不足一颗，余数 60。
        assertEquals(60, after.residueHundredths());
        assertEquals(7L, after.pendingCrystals(), "不足一颗时待入库量不变");
    }

    @Test
    @DisplayName("withSettlement 在 returnPercent = 0 时保留已解锁，且不发不扣")
    void settlementKeepsUnlockMonotonic() {
        CoreProgression p = new CoreProgression(true, 30, 5L, 0);
        CoreProgression after = p.withSettlement(500L, 0);

        assertTrue(after.unlocked(), "已解锁的账本不能因为 returnPercent 为 0 而回落");
        assertEquals(0L, after.pendingCrystals() - 5L, "返还率为 0 时一颗都不该发");
        assertEquals(30, after.residueHundredths(), "返还率为 0 时余数必须原样带回（空结算不吞零头）");
    }
}
