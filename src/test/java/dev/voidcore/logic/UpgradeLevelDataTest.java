package dev.voidcore.logic;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link UpgradeLevelData} 的单元测试（M2-006 存档迁移）。
 *
 * <p><b>为什么测的是 {@code UpgradeLevelData} 而不是 {@code UpgradeLevels}</b>：
 * 后者要碰 {@code CompoundTag} / {@code ResourceLocation}，测试环境加载它们需要
 * NeoForge 测试运行时（连带起 FML、要求 AE2 硬依赖、还有类加载器隔离）。
 * 而**迁移正确性是本次改动最需要锁死的部分**，所以把它放在零 MC 依赖的纯数据层，
 * 用 JDK + JUnit 直接验。</p>
 *
 * <p>NBT 编解码本身（{@code UpgradeLevels.save/load}）的逻辑已经被压到最薄：
 * 只是把 {@code CompoundTag} 的键值搬进 {@code Map<String,Integer>}，再交给本层。
 * 那层薄的转接由编译期类型检查 + 实机存档验证覆盖。</p>
 */
class UpgradeLevelDataTest {

    /**
     * 旧格式下标 → ID 的**冻结快照**。
     *
     * <p><b>刻意不从 {@link UpgradeLevelData#LEGACY_ORDER} 反过来生成</b>：
     * 那样测的是「实现等于实现」，任何下标错位都会被两边同步犯的同一个错掩盖。
     * 这里用字面量独立写一遍，与被测代码形成交叉验证。</p>
     */
    private static final String[] EXPECTED = {
            "voidcore:bandwidth",
            "voidcore:contact",
            "voidcore:output",
            "voidcore:idle",
            "voidcore:module",
            "voidcore:ae_extract",
            "voidcore:fluid_input",
            "voidcore:chemical_input",
            "voidcore:nuclear_input"
    };

    /** 断言整表内容恰好是期望的那几项（防止多迁/错迁被逐项检查放过）。 */
    private static void assertTable(UpgradeLevelData d, Map<String, Integer> expected) {
        assertEquals(expected, d.asMap());
    }

    // ---------------------------------------------------------------------------------------

    @Nested
    @DisplayName("1. 空表")
    class Empty {

        @Test
        @DisplayName("empty() 时任意 ID 都是 0 级、未解锁、表为空")
        void emptyIsZero() {
            UpgradeLevelData d = UpgradeLevelData.empty();
            assertEquals(0, d.levelOf("voidcore:bandwidth"));
            assertEquals(0, d.levelOf("anything:else"));
            assertFalse(d.isUnlocked("voidcore:bandwidth"));
            assertTrue(d.isEmpty());
            assertEquals(0, d.size());
        }

        @Test
        @DisplayName("levelOf(null) 回 0 而不是抛（读路径容错）")
        void nullIdReadsZero() {
            assertEquals(0, UpgradeLevelData.empty().levelOf(null));
        }
    }

    @Nested
    @DisplayName("2. setLevel / levelOf")
    class SetAndQuery {

        @Test
        @DisplayName("设置后能读回；不同 ID 互不干扰")
        void setAndRead() {
            UpgradeLevelData d = UpgradeLevelData.empty();
            d.setLevel("voidcore:bandwidth", 3);
            d.setLevel("voidcore:contact", 1);

            assertEquals(3, d.levelOf("voidcore:bandwidth"));
            assertEquals(1, d.levelOf("voidcore:contact"));
            assertEquals(0, d.levelOf("voidcore:output"));
            assertTrue(d.isUnlocked("voidcore:bandwidth"));
        }

        @Test
        @DisplayName("覆盖写：同一 ID 再设一次会更新而不是累加")
        void overwrite() {
            UpgradeLevelData d = UpgradeLevelData.empty();
            d.setLevel("voidcore:bandwidth", 1);
            d.setLevel("voidcore:bandwidth", 5);
            assertEquals(5, d.levelOf("voidcore:bandwidth"));
        }

        @Test
        @DisplayName("setLevel 空 ID 抛 IllegalArgumentException（写路径不能静默）")
        void emptyIdThrows() {
            assertThrows(IllegalArgumentException.class,
                    () -> UpgradeLevelData.empty().setLevel("", 1));
            assertThrows(IllegalArgumentException.class,
                    () -> UpgradeLevelData.empty().setLevel(null, 1));
        }
    }

    @Nested
    @DisplayName("3. 移除语义：level <= 0 即移除")
    class Removal {

        @Test
        @DisplayName("设 0 后条目消失（不是存一个 0）")
        void zeroRemoves() {
            UpgradeLevelData d = UpgradeLevelData.empty();
            d.setLevel("voidcore:bandwidth", 2);
            d.setLevel("voidcore:bandwidth", 0);

            assertEquals(0, d.levelOf("voidcore:bandwidth"));
            assertTrue(d.isEmpty(), "表里不该留 0 级条目");
            assertFalse(d.asMap().containsKey("voidcore:bandwidth"));
        }

        @Test
        @DisplayName("设负数同样移除，且不会把 -1 读出来")
        void negativeRemoves() {
            UpgradeLevelData d = UpgradeLevelData.empty();
            d.setLevel("voidcore:bandwidth", 2);
            d.setLevel("voidcore:bandwidth", -5);

            assertEquals(0, d.levelOf("voidcore:bandwidth"));
            assertTrue(d.isEmpty());
        }
    }

    @Nested
    @DisplayName("4. 旧格式迁移（契约 §2.4）")
    class LegacyMigration {

        @Test
        @DisplayName("契约向量 {3,1,0,0,0,1,1,0,0}：逐下标验到每一格")
        void contractVector() {
            int[] legacy = {3, 1, 0, 0, 0, 1, 1, 0, 0};
            UpgradeLevelData d = UpgradeLevelData.migrateLegacy(legacy);

            // 逐项断言（不只验总数）
            assertEquals(3, d.levelOf("voidcore:bandwidth"), "下标 0");
            assertEquals(1, d.levelOf("voidcore:contact"), "下标 1");
            assertEquals(0, d.levelOf("voidcore:output"), "下标 2");
            assertEquals(0, d.levelOf("voidcore:idle"), "下标 3");
            assertEquals(0, d.levelOf("voidcore:module"), "下标 4");
            assertEquals(1, d.levelOf("voidcore:ae_extract"), "下标 5");
            assertEquals(1, d.levelOf("voidcore:fluid_input"), "下标 6");
            assertEquals(0, d.levelOf("voidcore:chemical_input"), "下标 7");
            assertEquals(0, d.levelOf("voidcore:nuclear_input"), "下标 8");

            // 整表内容（防多迁/错迁）
            assertTable(d, Map.of(
                    "voidcore:bandwidth", 3,
                    "voidcore:contact", 1,
                    "voidcore:ae_extract", 1,
                    "voidcore:fluid_input", 1));
        }

        @Test
        @DisplayName("每个下标单独迁移一次：下标 i 的等级必须落到 EXPECTED[i]")
        void eachIndexIndividually() {
            for (int i = 0; i < EXPECTED.length; i++) {
                int[] legacy = new int[EXPECTED.length];
                legacy[i] = 7;
                UpgradeLevelData d = UpgradeLevelData.migrateLegacy(legacy);

                assertEquals(7, d.levelOf(EXPECTED[i]),
                        "下标 " + i + " 应落到 " + EXPECTED[i]);
                assertTable(d, Map.of(EXPECTED[i], 7));
            }
        }

        @Test
        @DisplayName("短数组：{2} → 只有 bandwidth=2，其余 0")
        void shortArray() {
            UpgradeLevelData d = UpgradeLevelData.migrateLegacy(new int[]{2});
            assertEquals(2, d.levelOf("voidcore:bandwidth"));
            assertEquals(0, d.levelOf("voidcore:contact"));
            assertTable(d, Map.of("voidcore:bandwidth", 2));
        }

        @Test
        @DisplayName("长数组：多出的部分忽略，不崩")
        void longArrayIgnored() {
            int[] legacy = {1, 0, 0, 0, 0, 0, 0, 0, 0, 99, 99};
            UpgradeLevelData d = UpgradeLevelData.migrateLegacy(legacy);
            assertTable(d, Map.of("voidcore:bandwidth", 1));
        }

        @Test
        @DisplayName("负等级被丢弃（损坏存档不得把 -1 带进公式）")
        void negativeDropped() {
            UpgradeLevelData d = UpgradeLevelData.migrateLegacy(new int[]{-1, 2, 0, 0, 0, -3});
            assertEquals(0, d.levelOf("voidcore:bandwidth"));
            assertEquals(2, d.levelOf("voidcore:contact"));
            assertEquals(0, d.levelOf("voidcore:ae_extract"));
            assertTable(d, Map.of("voidcore:contact", 2));
        }

        @Test
        @DisplayName("空数组 / null 都回空表")
        void emptyOrNull() {
            assertTrue(UpgradeLevelData.migrateLegacy(new int[0]).isEmpty());
            assertTrue(UpgradeLevelData.migrateLegacy(null).isEmpty());
        }

        @Test
        @DisplayName("LEGACY_ORDER 与冻结快照逐项一致（防止有人「顺手排序」）")
        void legacyOrderMatchesSnapshot() {
            assertEquals(EXPECTED.length, UpgradeLevelData.LEGACY_ORDER.length);
            for (int i = 0; i < EXPECTED.length; i++) {
                assertEquals(EXPECTED[i], UpgradeLevelData.LEGACY_ORDER[i],
                        "下标 " + i + " 的映射被改动了");
            }
        }
    }

    @Nested
    @DisplayName("5. fromRawMap 的清洗")
    class RawMapSanitizing {

        @Test
        @DisplayName("非法键被丢弃：null / 空串 / 无冒号")
        void invalidKeysDropped() {
            Map<String, Integer> raw = new LinkedHashMap<>();
            raw.put("voidcore:bandwidth", 2);
            raw.put("", 3);
            raw.put("nocolon", 4);
            raw.put(null, 5);

            UpgradeLevelData d = UpgradeLevelData.fromRawMap(raw);
            assertTable(d, Map.of("voidcore:bandwidth", 2));
        }

        @Test
        @DisplayName("非正等级被丢弃；null 值被丢弃")
        void invalidLevelsDropped() {
            Map<String, Integer> raw = new LinkedHashMap<>();
            raw.put("voidcore:bandwidth", 0);
            raw.put("voidcore:contact", -2);
            raw.put("voidcore:output", null);
            raw.put("voidcore:idle", 1);

            UpgradeLevelData d = UpgradeLevelData.fromRawMap(raw);
            assertTable(d, Map.of("voidcore:idle", 1));
        }

        @Test
        @DisplayName("null 映射回空表")
        void nullMap() {
            assertTrue(UpgradeLevelData.fromRawMap(null).isEmpty());
        }
    }

    @Nested
    @DisplayName("6. copy() 独立性")
    class CopyIndependence {

        @Test
        @DisplayName("copy 后改原表，copy 不受影响（反之亦然）")
        void independent() {
            UpgradeLevelData a = UpgradeLevelData.empty();
            a.setLevel("voidcore:bandwidth", 3);

            UpgradeLevelData b = a.copy();
            assertNotSame(a, b);
            assertEquals(3, b.levelOf("voidcore:bandwidth"));

            a.setLevel("voidcore:contact", 1);
            assertEquals(0, b.levelOf("voidcore:contact"),
                    "copy 不该看到原表后加的条目");

            b.setLevel("voidcore:bandwidth", 9);
            assertEquals(3, a.levelOf("voidcore:bandwidth"),
                    "改 copy 不该影响原表");
        }
    }

    @Nested
    @DisplayName("7. asMap 只读")
    class AsMapReadOnly {

        @Test
        @DisplayName("asMap() 返回不可变视图，修改抛 UnsupportedOperationException")
        void immutable() {
            UpgradeLevelData d = UpgradeLevelData.empty();
            d.setLevel("voidcore:bandwidth", 1);
            assertThrows(UnsupportedOperationException.class,
                    () -> d.asMap().put("voidcore:contact", 2));
        }

        @Test
        @DisplayName("asMap 内容与 levelOf 一致")
        void consistent() {
            UpgradeLevelData d = UpgradeLevelData.empty();
            d.setLevel("voidcore:bandwidth", 2);
            d.setLevel("voidcore:contact", 1);
            assertEquals(Map.of("voidcore:bandwidth", 2, "voidcore:contact", 1), d.asMap());
        }
    }
}
