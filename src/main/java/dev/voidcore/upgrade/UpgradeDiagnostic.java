package dev.voidcore.upgrade;

import java.util.Locale;
import java.util.Objects;

import org.jetbrains.annotations.Nullable;

/**
 * 升级树加载期间产生的一条可操作诊断。
 *
 * <p>纯 JDK 值对象：不依赖 Minecraft / NeoForge / Gson，便于在日志、命令、测试与后续查询接口之间传递。
 * 一条诊断尽量回答配置作者需要的定位信息：</p>
 * <ul>
 *   <li>{@link #resource()}：资源 ID（{@code namespace:path}，例如
 *       {@code voidcore:voidcore/upgrade_node/foo.json}）；资源集为空等非单文件问题为 {@code null}；</li>
 *   <li>{@link #packId()} / {@link #source()}：原始资源包 ID 与分类后的来源
 *       （{@code builtin} / {@code datapack:<packId>}）；</li>
 *   <li>{@link #nodeId()}：由资源路径推导出的节点 ID（可得时）；</li>
 *   <li>{@link #field()}：字段名或 JSON 路径（可得时，例如 {@code schema_version}、{@code costs[0]}）；</li>
 *   <li>{@link #message()}：失败原因；</li>
 *   <li>{@link #quarantinedNode()}：该诊断所属节点是否在本次校验中被隔离。</li>
 * </ul>
 */
public record UpgradeDiagnostic(
        Phase phase,
        String code,
        @Nullable String resource,
        @Nullable String packId,
        @Nullable String source,
        @Nullable String nodeId,
        @Nullable String field,
        String message,
        boolean quarantinedNode) {

    /** 诊断产生的阶段，对应加载过程中的解析、校验与隔离。 */
    public enum Phase {
        PARSE,
        VALIDATION,
        ISOLATION
    }

    public UpgradeDiagnostic {
        Objects.requireNonNull(phase, "phase");
        code = code == null ? "" : code;
        message = message == null ? "" : message;
        resource = blankToNull(resource);
        packId = blankToNull(packId);
        source = blankToNull(source);
        nodeId = blankToNull(nodeId);
        field = blankToNull(field);
    }

    @Nullable
    private static String blankToNull(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 稳定的一行描述，供日志与查询输出使用。
     *
     * <p>字段顺序固定且带标签，配置者/日志检索可以直接按 {@code resource=}、{@code node=}、
     * {@code field=}、{@code cause=} 定位；缺失的可选信息省略而不是打印 {@code null}。</p>
     */
    public String describe() {
        StringBuilder out = new StringBuilder();
        out.append("phase=").append(phase.name().toLowerCase(Locale.ROOT))
                .append(" code=").append(code);
        if (resource != null) {
            out.append(" resource=").append(resource);
        }
        if (source != null) {
            out.append(" source=").append(source);
        }
        if (packId != null) {
            out.append(" pack=").append(packId);
        }
        if (nodeId != null) {
            out.append(" node=").append(nodeId);
        }
        if (field != null) {
            out.append(" field=").append(field);
        }
        out.append(" quarantined=").append(quarantinedNode);
        out.append(" cause=").append(message);
        return out.toString();
    }
}
