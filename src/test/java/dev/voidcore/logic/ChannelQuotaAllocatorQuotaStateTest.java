package dev.voidcore.logic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("通道额度四态分配映射")
class ChannelQuotaAllocatorQuotaStateTest {

    @Test
    @DisplayName("UNSET 与 AUTO 都映射为自动分配额度")
    void unsetAndAutoShareAutomaticAllocatorMapping() throws IOException {
        var unset = allocate(-1);
        var automatic = allocate(ChannelQuotaAllocator.AUTOMATIC_LIMIT);

        assertEquals(unset, automatic);
        assertTrue(unset.item() > 0);

        String source = Files.readString(Path.of("src/main/java/dev/voidcore/blockentity/MatterInputConfiguration.java"));
        assertTrue(source.contains("case UNSET, AUTO -> -1;"));
    }

    @Test
    @DisplayName("OFF 不进入候选且 FIXED 受额度与库存共同限制")
    void offAndFixedRespectAllocatorRules() {
        var off = ChannelQuotaAllocator.allocate(12, 0,
                new ChannelQuotaAllocator.Demand(true, 20, 0),
                new ChannelQuotaAllocator.Demand(false, 20, -1),
                new ChannelQuotaAllocator.Demand(false, 20, -1));
        var fixed = ChannelQuotaAllocator.allocate(12, 0,
                new ChannelQuotaAllocator.Demand(true, 20, 3),
                new ChannelQuotaAllocator.Demand(false, 20, -1),
                new ChannelQuotaAllocator.Demand(false, 20, -1));
        var inventoryLimited = ChannelQuotaAllocator.allocate(12, 0,
                new ChannelQuotaAllocator.Demand(true, 2, 3),
                new ChannelQuotaAllocator.Demand(false, 20, -1),
                new ChannelQuotaAllocator.Demand(false, 20, -1));

        assertEquals(0, off.item());
        assertEquals(3, fixed.item());
        assertEquals(2, inventoryLimited.item());
    }

    private static ChannelQuotaAllocator.Quotas allocate(long limit) {
        return ChannelQuotaAllocator.allocate(12, 0,
                new ChannelQuotaAllocator.Demand(true, 20, limit),
                new ChannelQuotaAllocator.Demand(false, 0, -1),
                new ChannelQuotaAllocator.Demand(false, 0, -1));
    }
}
