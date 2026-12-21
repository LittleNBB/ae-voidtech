package dev.voidcore;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 服务器线程发布的配置快照槽。
 *
 * <p><b>为什么需要序列号</b>：FML 的 {@code ModConfigEvent.Reloading} 可能来自后台文件
 * watcher 线程，也可能来自客户端设置页线程；它们都要先排队到服务器线程
 * （{@code MinecraftServer.execute}）再发布。若后台事件先捕获快照 A 并排队、随后服务器
 * 线程上的保存立即发布快照 B，排在后面的 A 不能覆盖更新的 B。因此每个事件在捕获时
 * 取递增序列号，发布/清除都只接受更大的序列号。</p>
 *
 * <p>快照本身不可变；读路径无锁。尚未加载或已卸载时返回 {@link VoidCoreConfig.Params#defaults()}
 * 的默认快照，绝不保留上一个世界的旧值。</p>
 */
public final class ServerConfigPublication {

    private record Published(long sequence, VoidCoreConfig.Params params) {
    }

    private final AtomicReference<Published> current = new AtomicReference<>();

    /** 当前已发布的完整快照；未发布/已卸载时返回默认快照。 */
    public VoidCoreConfig.Params current() {
        Published published = this.current.get();
        return published != null && published.params() != null
                ? published.params()
                : VoidCoreConfig.Params.defaults();
    }

    /** 是否有已发布的快照（未加载、已卸载为 {@code false}）。 */
    public boolean isPublished() {
        Published published = this.current.get();
        return published != null && published.params() != null;
    }

    /** 发布一份完整快照；只接受比当前已应用序列号更大的发布。 */
    public void publish(long sequence, VoidCoreConfig.Params snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        synchronized (this) {
            Published published = this.current.get();
            if (published != null && sequence <= published.sequence()) {
                return;
            }
            this.current.set(new Published(sequence, snapshot));
        }
    }

    /** 清除已发布快照（卸载）；只接受比当前已应用序列号更大的清除。 */
    public void clear(long sequence) {
        synchronized (this) {
            Published published = this.current.get();
            if (published != null && sequence <= published.sequence()) {
                return;
            }
            this.current.set(new Published(sequence, null));
        }
    }
}
