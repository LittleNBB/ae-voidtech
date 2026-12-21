package dev.voidcore.wand;

import dev.voidcore.logic.VoidSlashGesture.Aim;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 客户端斩击波状态 owner。
 *
 * <p>网络接收、{@link VoidSlashClient} 的 tick/清理和 {@link VoidSlashRenderer} 的
 * 读取都经过本类，不再直接读写网络类里的列表。列表项是两端都能加载的
 * {@link VoidSlashPath}；本类不引用任何 {@code net.minecraft.client.*} 类型，
 * 因此专用服务器在注册网络载荷时加载本类也不会触发客户端类加载边界问题。
 * 真正的客户端渲染入口仍只由 {@link VoidSlashClient} / {@link VoidSlashRenderer} 访问。</p>
 *
 * <p>推进顺序保持原实现：先移除已完成的波，再推进仍然存活的波。{@link WaveList}
 * 是不依赖 Minecraft 的列表算法，便于 test 源集直接回归。</p>
 */
public final class VoidSlashClientState {

    private static final WaveList<VoidSlashPath> WAVES = new WaveList<>();

    private VoidSlashClientState() {
    }

    /** 网络 {@code Flight} 到达入口：只接受当前客户端维度对应的波。 */
    public static void acceptFlight(ResourceKey<Level> dimension, Level level, Vec3 origin, Aim aim, double stop) {
        if (level.dimension() == dimension) {
            WAVES.add(new VoidSlashPath(origin, aim, stop));
        }
    }

    /** 客户端 tick：移除已完成波并推进其余波。 */
    public static void tick(Level level) {
        WAVES.tick(VoidSlashPath::finished, path -> path.advance(level));
    }

    /** 当前波列表的只读视图，供渲染器读取。 */
    public static List<VoidSlashPath> waves() {
        return WAVES.waves();
    }

    /** 是否没有任何可见波。 */
    public static boolean isEmpty() {
        return WAVES.isEmpty();
    }

    /** 卸载世界/断开连接时清空。 */
    public static void clear() {
        WAVES.clear();
    }

    /**
     * 纯 JDK 的波列表算法。
     *
     * <p>泛型参数让 test 源集可以用简单记录对象验证「先淘汰、后推进」的时序，
     * 生产侧固定使用 {@link VoidSlashPath}。</p>
     */
    public static final class WaveList<W> {
        private final List<W> waves = new ArrayList<>();

        public WaveList() {
        }

        public void add(W wave) {
            this.waves.add(wave);
        }

        /**
         * 先移除 {@code finished} 为真的元素，再按原顺序推进剩余元素。
         * 推进过程中才变成完成的波要等到下一次 tick 才移除，保持原实现语义。
         */
        public void tick(Predicate<W> finished, Consumer<W> advance) {
            this.waves.removeIf(finished);
            for (W wave : this.waves) {
                advance.accept(wave);
            }
        }

        public List<W> waves() {
            return Collections.unmodifiableList(this.waves);
        }

        public boolean isEmpty() {
            return this.waves.isEmpty();
        }

        public int size() {
            return this.waves.size();
        }

        public void clear() {
            this.waves.clear();
        }
    }
}
