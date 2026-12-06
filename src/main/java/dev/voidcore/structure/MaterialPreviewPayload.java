package dev.voidcore.structure;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import dev.voidcore.VoidCore;
import dev.voidcore.menu.UpgradeTreeMenu;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 服务端按需把材料清单发回请求者的终端菜单。 */
public record MaterialPreviewPayload(int containerId,
                                     StructureConstruction.MaterialPreview preview)
        implements CustomPacketPayload {

    /** 结构蓝图只使用固定种类的结构方块。 */
    public static final int MAX_MATERIALS = 64;

    /** Payload 类型：{@code voidcore:structure_material_preview}。 */
    public static final CustomPacketPayload.Type<MaterialPreviewPayload> TYPE =
            new CustomPacketPayload.Type<>(VoidCore.id("structure_material_preview"));

    /**
     * 目标编码：{@code 1} = 球体，{@code 2} = 物质转换环，{@code 3} = 虚境编织环
     * （与菜单数据槽的目标编码同一套，见 {@code UpgradeTreeMenu#targetCode}）。
     */
    private static final int TARGET_SPHERE = 1;
    private static final int TARGET_RING = 2;
    private static final int TARGET_WEAVING_RING = 3;

    public static final StreamCodec<ByteBuf, MaterialPreviewPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public MaterialPreviewPayload decode(ByteBuf buf) {
                    int containerId = ByteBufCodecs.VAR_INT.decode(buf);
                    int targetCode = ByteBufCodecs.VAR_INT.decode(buf);
                    StructureConstruction.Target target = switch (targetCode) {
                        case TARGET_SPHERE -> StructureConstruction.Target.SPHERE;
                        case TARGET_RING -> StructureConstruction.Target.RING;
                        case TARGET_WEAVING_RING -> StructureConstruction.Target.WEAVING_RING;
                        // 未知目标不再退回球体：那会把「编织环的材料清单」画在球体标题与
                        // 球体的按钮语义下，玩家以为球体缺这些料。坏包直接断开连接。
                        default -> throw new DecoderException(
                                "voidcore: 材料预演包目标编码非法：" + targetCode);
                    };
                    int phaseOrdinal = ByteBufCodecs.VAR_INT.decode(buf);
                    StructureConstruction.Phase[] phases = StructureConstruction.Phase.values();
                    // 越界 -> IDLE：一个坏包不该让界面崩，退化成「还没开始」。
                    StructureConstruction.Phase phase = phaseOrdinal < 0 || phaseOrdinal >= phases.length
                            ? StructureConstruction.Phase.IDLE
                            : phases[phaseOrdinal];
                    BlockPos corePos = BlockPos.STREAM_CODEC.decode(buf);
                    ResourceLocation dimension = ResourceLocation.STREAM_CODEC.decode(buf);
                    int completed = Math.max(0, ByteBufCodecs.VAR_INT.decode(buf));
                    int total = Math.max(0, ByteBufCodecs.VAR_INT.decode(buf));
                    completed = Math.min(completed, total);

                    BlockState expected = null;
                    BlockPos position = null;
                    if (buf.readBoolean()) {
                        int stateId = ByteBufCodecs.VAR_INT.decode(buf);
                        BlockPos decodedPosition = BlockPos.STREAM_CODEC.decode(buf);
                        BlockState decoded = Block.stateById(stateId);
                        if (!decoded.isAir()) {
                            expected = decoded;
                            position = decodedPosition;
                        }
                    }

                    int materialCount = ByteBufCodecs.VAR_INT.decode(buf);
                    if (materialCount < 0 || materialCount > MAX_MATERIALS) {
                        throw new IllegalArgumentException(
                                "材料预演包材料行数非法：" + materialCount + "（上限 " + MAX_MATERIALS + "）");
                    }
                    List<StructureConstruction.Material> materials = new ArrayList<>(materialCount);
                    for (int i = 0; i < materialCount; i++) {
                        ResourceLocation itemId = ResourceLocation.STREAM_CODEC.decode(buf);
                        int required = Math.max(0, ByteBufCodecs.VAR_INT.decode(buf));
                        int missing = Math.clamp(ByteBufCodecs.VAR_INT.decode(buf), 0, required);
                        Item item = BuiltInRegistries.ITEM.get(itemId);
                        if (item == Items.AIR || required == 0) {
                            continue;
                        }
                        materials.add(new StructureConstruction.Material(item, required, missing));
                    }

                    return new MaterialPreviewPayload(containerId,
                            new StructureConstruction.MaterialPreview(target, phase, corePos, dimension,
                                    completed, total, position, expected, materials));
                }

                @Override
                public void encode(ByteBuf buf, MaterialPreviewPayload payload) {
                    // ⚠ 必须与 decode 逐字节同序
                    ByteBufCodecs.VAR_INT.encode(buf, payload.containerId());
                    StructureConstruction.MaterialPreview preview = payload.preview();
                    ByteBufCodecs.VAR_INT.encode(buf, targetCode(preview.target()));
                    ByteBufCodecs.VAR_INT.encode(buf, preview.phase().ordinal());
                    BlockPos.STREAM_CODEC.encode(buf, preview.corePos());
                    ResourceLocation.STREAM_CODEC.encode(buf, preview.dimension());
                    ByteBufCodecs.VAR_INT.encode(buf, preview.completed());
                    ByteBufCodecs.VAR_INT.encode(buf, preview.total());

                    List<StructureConstruction.Material> materials = preview.materials();
                    BlockState expected = preview.expected();
                    BlockPos position = preview.position();
                    // 坐标与状态必须成对出现：只有 id 没有坐标的报告在界面上无法定位。
                    boolean blocker = expected != null && position != null;
                    buf.writeBoolean(blocker);
                    if (blocker) {
                        ByteBufCodecs.VAR_INT.encode(buf, Block.getId(expected));
                        BlockPos.STREAM_CODEC.encode(buf, position);
                    }

                    if (materials.size() > MAX_MATERIALS) {
                        // 编码侧也拦一次：宁可日志里报错，也不要发出对端一定解不开的包
                        throw new IllegalArgumentException(
                                "材料预演包材料行数超限：" + materials.size() + "（上限 " + MAX_MATERIALS + "）");
                    }
                    ByteBufCodecs.VAR_INT.encode(buf, materials.size());
                    for (StructureConstruction.Material material : materials) {
                        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(material.item());
                        ResourceLocation.STREAM_CODEC.encode(buf, itemId);
                        ByteBufCodecs.VAR_INT.encode(buf, material.required());
                        ByteBufCodecs.VAR_INT.encode(buf, material.missing());
                    }
                }
            };

    public MaterialPreviewPayload {
        Objects.requireNonNull(preview, "preview");
    }

    private static int targetCode(StructureConstruction.Target target) {
        return switch (target) {
            case SPHERE -> TARGET_SPHERE;
            case RING -> TARGET_RING;
            case WEAVING_RING -> TARGET_WEAVING_RING;
        };
    }

    @Override
    public CustomPacketPayload.Type<MaterialPreviewPayload> type() {
        return TYPE;
    }

    public static void handle(MaterialPreviewPayload payload, IPayloadContext context) {
        if (context.player().containerMenu instanceof UpgradeTreeMenu menu) {
            menu.acceptConstructionPreview(payload.containerId(), payload.preview());
        }
    }
}
