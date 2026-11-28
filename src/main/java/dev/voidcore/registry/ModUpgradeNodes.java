package dev.voidcore.registry;

import dev.voidcore.VoidCore;
import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradeNodeCodec;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.neoforged.neoforge.registries.DataPackRegistryEvent;

/**
 * 升级节点注册表：{@code voidcore:upgrade_node}（{@code UPGRADE_TREE_GRAPH_DESIGN.md} §5.0 /
 * {@code UPGRADE_CONTENT_API.md} §2）。
 *
 * <p><b>这不是 {@code DeferredRegister}</b>。升级节点由<strong>数据包</strong>提供，内容不在
 * 注册表冻结期确定，所以走 NeoForge 的 datapack registry
 * （{@code DataPackRegistryEvent.NewRegistry}）。与 {@link ModDataComponents} 那类
 * "代码里注册、启动即固定"的注册表是两套机制，不要混用。</p>
 *
 * <p>文件位置由注册表键推出：{@code data/<命名空间>/<注册表命名空间>/<注册表路径>/<任意子路径>/<节点>.json}。
 * 本项目即 {@code data/voidcore/voidcore/upgrade_node/} 下的任意 {@code .json}。
 * 节点自身的 {@code id} 形如 {@code voidcore:throughput/batch_1}，<b>由 JSON 里的 {@code id}
 * 字段决定，不由文件路径决定</b> —— 路径只决定"进哪个注册表"。</p>
 *
 * <p>同时提供 {@code networkCodec}：升级树 GUI 在客户端画图需要完整节点定义，而客户端拿不到
 * 服务端的数据包文件，所以节点必须随登录/数据包重载同步一次。</p>
 */
public final class ModUpgradeNodes {

    private ModUpgradeNodes() {
    }

    /** 注册表键：{@code voidcore:upgrade_node}。 */
    public static final ResourceKey<Registry<UpgradeNode>> REGISTRY_KEY =
            ResourceKey.createRegistryKey(VoidCore.id("upgrade_node"));

    /**
     * 挂到 mod 事件总线上（在 {@code VoidCore} 构造函数里
     * {@code modEventBus.addListener(ModUpgradeNodes::register)}）。
     *
     * <p>第三个参数是<b>网络同步</b>用的 Codec：传非 null 即"这个注册表要同步到客户端"。
     * 这里复用存档用的同一份 {@link UpgradeNodeCodec#CODEC} —— 结构简单的数据没必要维护
     * 两条序列化路径，两条就意味着两个会各自跑偏的 bug 面。
     * {@link UpgradeNodeCodec#STREAM_CODEC} 留给"真的按包发节点"的场合（当前不需要）。</p>
     */
    public static void register(DataPackRegistryEvent.NewRegistry event) {
        event.dataPackRegistry(REGISTRY_KEY, UpgradeNodeCodec.CODEC, UpgradeNodeCodec.CODEC);
    }
}
