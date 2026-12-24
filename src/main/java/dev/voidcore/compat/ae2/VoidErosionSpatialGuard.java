package dev.voidcore.compat.ae2;

import appeng.api.implementations.items.ISpatialStorageCell;
import appeng.spatial.SpatialStoragePlot;
import appeng.spatial.SpatialStoragePlotManager;
import dev.voidcore.VoidCore;
import dev.voidcore.armor.erosion.VoidErosionService;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/**
 * AE2 Spatial 传送的领域放置限制适配：只读重建本次实际写入的源框与目标框。
 *
 * <h2>实际范围来源（AE2 19.2.20 源码核对）</h2>
 *
 * <p>{@code SpatialStorageCellItem.doSpatialTransition} 用
 * {@code targetX/Y/Z = max - min - 1} 作为交换尺寸，最终调用
 * {@code swapRegions(level, min+1, ..., cellLevel, origin, ..., targetX-1, ...)}。
 * 因此源被交换闭区间是 {@code [min+1, max-1]}（各轴），即
 * {@code size = max - min - 1}。目标端 {@code CachedPlane} 的交换内容为
 * {@code [origin, origin+size-1]}，而 {@code swapRegions} 在交换前先用
 * {@code WrapInMatrixFrame} 写 {@code [origin-1, origin+size]} 的矩阵框；
 * 因此目标检查使用保守并集闭区间 {@code [origin-1, origin+size]}，一次覆盖
 * 交换内容与矩阵框。</p>
 *
 * <h2>首次 plot 的只读预测</h2>
 *
 * <p>未分配 plot 时 {@code doSpatialTransition} 才会调用
 * {@code SpatialStoragePlotManager.allocatePlot}。本 helper 绝不能提前分配，
 * 因此按 {@code SpatialStorageWorldData.allocatePlot} 的公开规则自行计算
 * {@code nextId}（从 1 开始，取最大既有 id + 1，无既有则为 1），构造临时
 * {@link SpatialStoragePlot} 只为读取其只依赖 id 的确定性 {@code getOrigin()}。
 * 真正的 {@code allocatePlot} 仍由原版 {@code doSpatialTransition} 在后续执行。</p>
 *
 * <h2>拒绝边界</h2>
 *
 * <p>尺寸非法、目标数据缺失或现有 plot 尺寸与本次交换尺寸不一致时返回
 * {@code true}（整次拒绝）。查询本身只读，不加载区块、不分配 plot、不改世界数据。
 * 自定义 {@link ISpatialStorageCell} 实现、直接调用 {@code swapRegions} 或直接
 * section/NBT 写入不在本 helper 的保证范围，沿最终合同第 12 节登记。</p>
 */
public final class VoidErosionSpatialGuard {

    private VoidErosionSpatialGuard() {}

    /**
     * @param cell        正在执行传送的元件实现（正常路径为 {@code SpatialStorageCellItem}）
     * @param stack       传送元件物品栈
     * @param sourceLevel 源交换区所在的服务端世界
     * @param min         原版 {@code doSpatialTransition} 的 min 参数
     * @param max         原版 {@code doSpatialTransition} 的 max 参数
     * @return {@code true} 表示本次传送任一实际写入框命中活动领域，调用方必须返回 false
     */
    public static boolean blocksTransition(ISpatialStorageCell cell, ItemStack stack, ServerLevel sourceLevel,
            BlockPos min, BlockPos max) {
        if (cell == null || stack == null || sourceLevel == null || min == null || max == null) return true;
        try {
            return blocksTransitionChecked(cell, stack, sourceLevel, min, max);
        } catch (RuntimeException exception) {
            // 目标数据缺失（例如空间存储维度不可用）时按合同保守拒绝整次传送。
            VoidCore.LOGGER.warn("无法只读重建 AE2 Spatial 传送范围，按合同拒绝本次传送", exception);
            return true;
        }
    }

    private static boolean blocksTransitionChecked(ISpatialStorageCell cell, ItemStack stack,
            ServerLevel sourceLevel, BlockPos min, BlockPos max) {
        long sizeX = (long) max.getX() - (long) min.getX() - 1L;
        long sizeY = (long) max.getY() - (long) min.getY() - 1L;
        long sizeZ = (long) max.getZ() - (long) min.getZ() - 1L;
        int maxSize = cell.getMaxStoredDim(stack);
        if (sizeX < 1L || sizeY < 1L || sizeZ < 1L) return true;
        if (sizeX > maxSize || sizeY > maxSize || sizeZ > maxSize) return true;
        if (sizeX > SpatialStoragePlot.MAX_SIZE || sizeY > SpatialStoragePlot.MAX_SIZE
                || sizeZ > SpatialStoragePlot.MAX_SIZE) {
            return true;
        }

        BlockPos sourceMin = min.offset(1, 1, 1);
        BlockPos sourceMax = max.offset(-1, -1, -1);
        if (VoidErosionService.blocksPlacement(sourceLevel, sourceMin, sourceMax)) return true;

        BlockPos targetSize = new BlockPos((int) sizeX, (int) sizeY, (int) sizeZ);
        SpatialStoragePlotManager manager = SpatialStoragePlotManager.INSTANCE;
        SpatialStoragePlot plot = manager.getPlot(cell.getAllocatedPlotId(stack));
        if (plot != null) {
            if (!plot.getSize().equals(targetSize)) return true;
        } else {
            plot = new SpatialStoragePlot(nextPlotId(manager), targetSize, 0);
        }

        ServerLevel targetLevel = manager.getLevel();
        BlockPos origin = plot.getOrigin();
        BlockPos targetMin = origin.offset(-1, -1, -1);
        BlockPos targetMax = origin.offset(plot.getSize().getX(), plot.getSize().getY(), plot.getSize().getZ());
        return VoidErosionService.blocksPlacement(targetLevel, targetMin, targetMax);
    }

    private static int nextPlotId(SpatialStoragePlotManager manager) {
        int nextId = 1;
        List<SpatialStoragePlot> plots = manager.getPlots();
        for (SpatialStoragePlot plot : plots) {
            int id = plot.getId();
            if (id >= nextId) {
                if (id == Integer.MAX_VALUE) {
                    throw new IllegalStateException("Spatial storage plot id space exhausted");
                }
                nextId = id + 1;
            }
        }
        return nextId;
    }
}
