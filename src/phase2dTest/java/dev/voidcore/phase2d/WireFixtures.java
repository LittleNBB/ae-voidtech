package dev.voidcore.phase2d;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.network.connection.ConnectionType;

/**
 * Phase 2D 测试专用 ByteBuf fixture。
 *
 * <p>只放在独立 {@code phase2dTest} 源集内，不污染现有零 Minecraft 依赖的 {@code test} 源集。</p>
 */
final class WireFixtures {

    private WireFixtures() {
    }

    static FriendlyByteBuf friendlyByteBuf() {
        return new FriendlyByteBuf(Unpooled.buffer());
    }

    /**
     * 测试用 {@link RegistryFriendlyByteBuf}。
     *
     * <p>成本 wire adapters 只读写纯值和 resource id，不查询注册表，
     * 所以这里用 {@code RegistryAccess = null} + {@link ConnectionType#OTHER} 作为最小桩。</p>
     */
    static RegistryFriendlyByteBuf registryFriendlyByteBuf() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), null, ConnectionType.OTHER);
    }

    /** 复制当前可读字节，便于在测试里观察线格式而不推进 readerIndex。 */
    static byte[] snapshotReadableBytes(ByteBuf buf) {
        byte[] out = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), out);
        return out;
    }

    static void release(ByteBuf buf) {
        if (buf != null && buf.refCnt() > 0) {
            buf.release();
        }
    }
}
