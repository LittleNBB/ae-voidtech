package dev.voidcore;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SERVER 配置元数据、纯值绑定与发布槽的纯 JDK 回归。 */
class ServerConfigSchemaTest {

    @Test
    @DisplayName("14 项 SERVER 路径、字段、默认值与范围符合配置合同，路径唯一")
    void schemaMatchesLiteralContract() {
        List<ServerConfigSchema.Setting> expected = List.of(
                new ServerConfigSchema.IntSetting(
                        "portal", "maxDistance", "portalMaxDistance", 128, 2, 512),
                new ServerConfigSchema.IntSetting(
                        "feeding", "emaWindowTicks", "emaWindowTicks", 100, 5, 1200),
                new ServerConfigSchema.DoubleSetting(
                        "contact", "qReference", "contactQReference", 64.0D, 1.0E-6D, 1.0E9D),
                new ServerConfigSchema.DoubleSetting(
                        "contact", "logBend", "contactLogBend", 1.0D, 1.0E-6D, 1.0E6D),
                new ServerConfigSchema.DoubleSetting(
                        "contact", "contactMax", "contactMax", 1.0D, 0.0D, 1.0D),
                new ServerConfigSchema.DoubleSetting(
                        "contact", "riseMinPerTick", "contactRiseMinPerTick", 0.005D, 1.0E-6D, 1.0D),
                new ServerConfigSchema.IntSetting(
                        "contact", "riseTicksMax", "contactRiseTicksMax", 200, 1, 20000),
                new ServerConfigSchema.IntSetting(
                        "contact", "decayTicks", "contactDecayTicks", 20000, 200, 200000),
                new ServerConfigSchema.IntSetting(
                        "weaving", "fullProgressCost", "weavingFullProgressCost", 1000, 1, 1000000),
                new ServerConfigSchema.DoubleSetting(
                        "weaving", "contactBonus", "weavingContactBonus", 0.25D, 0.0D, 10.0D),
                new ServerConfigSchema.DoubleSetting(
                        "economy", "fePerAe", "fePerAe", 2.0D, 0.01D, 100.0D),
                new ServerConfigSchema.IntSetting(
                        "economy", "feBufferCapacity", "feBufferCapacity", 100000, 0, Integer.MAX_VALUE),
                new ServerConfigSchema.DoubleSetting(
                        "link", "maxDistance", "linkMaxDistance", 32.0D, 0.0D, 512.0D),
                new ServerConfigSchema.BoolSetting(
                        "debug", "logEnergyPerSecond", "debugLogEnergyPerSecond", false));

        // record 相等性逐项比较类型、身份、默认值和数值范围。
        assertEquals(expected, ServerConfigSchema.ALL);
        Set<String> paths = new HashSet<>();
        for (int index = 0; index < expected.size(); index++) {
            ServerConfigSchema.Setting setting = ServerConfigSchema.ALL.get(index);
            ServerConfigSchema.Setting contract = expected.get(index);
            assertEquals(contract.section() + "." + contract.key(), setting.path());
            assertTrue(paths.add(setting.path()), "SERVER 路径重复：" + setting.path());
        }
    }

    @Test
    @DisplayName("Values 默认值及转换后的 14 字段与 Params 默认快照一致，遗留字段保持默认")
    void defaultValuesMatchDefaultParams() throws ReflectiveOperationException {
        ServerConfigValues expected = new ServerConfigValues(
                128, 100, 64.0D, 1.0D, 1.0D, 0.005D, 200, 20000,
                1000, 0.25D, 2.0D, 100000, 32.0D, false);
        ServerConfigValues values = ServerConfigValues.defaults();
        VoidCoreConfig.Params params = values.toParams();

        assertEquals(expected, values);
        assertServerFields(values, VoidCoreConfig.Params.defaults());
        assertServerFields(values, params);
        assertLegacyDefaults(params);
    }

    @Test
    @DisplayName("差异哨兵值绑定全部 14 个 SERVER 字段，遗留字段保持默认")
    void distinctValuesBindEveryServerField() throws ReflectiveOperationException {
        // 每个数值都区别于其默认值，同类型哨兵也彼此不同，捕获漏赋值和换序。
        ServerConfigValues values = new ServerConfigValues(
                129, 101, 65.5D, 1.5D, 0.75D, 0.006D, 201, 20001,
                1001, 0.5D, 3.5D, 100001, 33.5D, true);

        VoidCoreConfig.Params params = values.toParams();

        assertServerFields(values, params);
        assertLegacyDefaults(params);
    }

    @Test
    @DisplayName("发布与清除均要求严格递增序号，清除回退默认值并拒绝过期发布")
    void publicationRequiresStrictlyIncreasingSequence() {
        ServerConfigPublication publication = new ServerConfigPublication();
        VoidCoreConfig.Params snapshotA = VoidCoreConfig.Params.derive(
                VoidCoreConfig.Params.defaults(), mutable -> mutable.portalMaxDistance = 129);
        VoidCoreConfig.Params snapshotB = VoidCoreConfig.Params.derive(
                VoidCoreConfig.Params.defaults(), mutable -> mutable.portalMaxDistance = 130);
        VoidCoreConfig.Params snapshotC = VoidCoreConfig.Params.derive(
                VoidCoreConfig.Params.defaults(), mutable -> mutable.portalMaxDistance = 131);

        assertCleared(publication);
        publication.publish(5, snapshotA);
        assertPublished(publication, snapshotA);
        publication.publish(5, snapshotB);
        assertPublished(publication, snapshotA);
        publication.publish(4, snapshotB);
        assertPublished(publication, snapshotA);
        publication.clear(5);
        assertPublished(publication, snapshotA);
        publication.clear(6);
        assertCleared(publication);
        publication.publish(6, snapshotB);
        assertCleared(publication);
        publication.publish(5, snapshotB);
        assertCleared(publication);
        publication.publish(7, snapshotB);
        assertPublished(publication, snapshotB);
        publication.clear(8);
        assertCleared(publication);
        publication.publish(7, snapshotC);
        assertCleared(publication);
        publication.publish(9, snapshotC);
        assertPublished(publication, snapshotC);

        assertThrows(NullPointerException.class, () -> publication.publish(10, null));
        assertPublished(publication, snapshotC);
        // 空快照发布失败也不能消耗序号，下一次相同序号清除仍应生效。
        publication.clear(10);
        assertCleared(publication);
    }

    private static void assertServerFields(ServerConfigValues values, VoidCoreConfig.Params params)
            throws ReflectiveOperationException {
        for (ServerConfigSchema.Setting setting : ServerConfigSchema.ALL) {
            String fieldName = setting.paramField();
            Object expected = ServerConfigValues.class.getMethod(fieldName).invoke(values);
            Object actual = VoidCoreConfig.Params.class.getField(fieldName).get(params);
            assertEquals(expected, actual, setting.path() + " 对应 Params." + fieldName);
        }
    }

    private static void assertLegacyDefaults(VoidCoreConfig.Params params)
            throws ReflectiveOperationException {
        for (String fieldName : List.of(
                "baseAePerTick", "maxAePerTick", "contactCurveExp", "outputBonusPerLevel",
                "bandwidthBase", "bandwidthPerLevel", "contactGainPerUnit", "contactDecayPerTick")) {
            Object expected = VoidCoreConfig.Params.class.getField(fieldName)
                    .get(VoidCoreConfig.Params.defaults());
            Object actual = VoidCoreConfig.Params.class.getField(fieldName).get(params);
            assertEquals(expected, actual, "遗留字段保持默认：" + fieldName);
        }
    }

    private static void assertPublished(ServerConfigPublication publication, VoidCoreConfig.Params expected) {
        assertSame(expected, publication.current());
        assertTrue(publication.isPublished());
    }

    private static void assertCleared(ServerConfigPublication publication) {
        assertSame(VoidCoreConfig.Params.defaults(), publication.current());
        assertFalse(publication.isPublished());
    }
}
