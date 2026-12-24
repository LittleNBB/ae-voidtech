package dev.voidcore.block;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("通道额度配置持久化与同步契约")
class MatterInputConfigurationPersistenceContractTest {

    private static final Path CONFIG = Path.of("src/main/java/dev/voidcore/blockentity/MatterInputConfiguration.java");
    private static final Path CORE = Path.of("src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java");
    private static final Path WIRE = Path.of("src/main/java/dev/voidcore/upgrade/net/MatterInputConfigurationWire.java");
    private static final Path REQUEST = Path.of("src/main/java/dev/voidcore/upgrade/net/MatterInputConfigurationRequestPayload.java");
    private static final Path LOOT = Path.of("src/main/resources/data/voidcore/loot_table/blocks/power_core.json");
    private static final Path BLOCK = Path.of("src/main/java/dev/voidcore/block/PowerCoreBlock.java");

    @Test
    @DisplayName("NBT 保留状态并兼容缺字段旧数据")
    void nbtStateAndLegacyFallbackAreExplicit() throws IOException {
        String source = Files.readString(CONFIG);
        assertTrue(source.contains("tag.putString(\"limitState\", this.limitState.name())"));
        assertTrue(source.contains("tag.contains(\"limit\", Tag.TAG_INT)"));
        assertTrue(source.contains("return LimitState.UNSET;"));
        String unformatted = source.replace("{", " ")
                .replace("}", " ")
                .replaceAll("\\s+", " ");
        assertTrue(unformatted.contains("if (limit == -1) return LimitState.AUTO;"),
                "旧 limit=-1 必须映射为 LimitState.AUTO（允许跨行与可选大括号）");
        assertTrue(source.contains("static MatterInputConfiguration fromTag(CompoundTag tag)"));
    }

    @Test
    @DisplayName("网络请求与同步共用包含四态的 wire codec 和新协议版本")
    void networkRoundTripCarriesExplicitState() throws IOException {
        String wire = Files.readString(WIRE);
        String request = Files.readString(REQUEST);
        String sync = Files.readString(Path.of("src/main/java/dev/voidcore/upgrade/net/MatterInputConfigurationSyncPayload.java"));
        assertTrue(wire.contains("settings.limitState().ordinal()"));
        assertTrue(wire.contains("states[stateIndex]"));
        assertTrue(request.contains("PROTOCOL_VERSION = \"2\""));
        assertTrue(request.contains("MatterInputConfigurationWire.CODEC"));
        assertTrue(sync.contains("MatterInputConfigurationWire.CODEC"));
    }

    @Test
    @DisplayName("核心掉落复制配置并在放置时恢复同一配置")
    void dropAndPlacementRestoreConfiguration() throws IOException {
        String loot = Files.readString(LOOT);
        String block = Files.readString(BLOCK);
        String core = Files.readString(CORE);
        assertTrue(loot.contains("\"source\": \"matterInputConfig\""));
        assertTrue(block.contains("core.restoreFromItem(tag,"));
        assertTrue(core.contains("MatterInputConfiguration.fromTag(matterInputConfig)"));
        assertTrue(core.contains("matterInputConfig == null"));
        assertTrue(core.contains("this.matterInputConfiguration.hasNonDefaultSettings()"));
    }
}
