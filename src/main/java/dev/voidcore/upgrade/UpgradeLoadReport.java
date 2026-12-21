package dev.voidcore.upgrade;

import java.util.List;
import java.util.Objects;

/**
 * 一次升级树重载尝试的结果与完整诊断快照。
 *
 * <p>失败候选不会进入 {@link UpgradeTreeHolder}，因此需要一份独立、可查询的记录保留
 * 「这次为什么没发布、当时保留的是哪一代、哪些节点被隔离」。{@link UpgradeNodeLoader#lastAttempt()}
 * 与 {@link UpgradeNodeLoader#describeCurrent()} 暴露最近一次尝试。</p>
 *
 * @param outcome             本次尝试结果
 * @param previousGeneration  尝试前当前快照的 generation；没有快照时为 0
 * @param previousAvailable   尝试前是否存在当前有效快照
 * @param publishedGeneration 成功发布后的 generation；未发布时为 0
 * @param diagnostics         解析/校验/隔离错误诊断（按产生顺序）
 * @param warnings            校验警告诊断
 * @param summary             人类可读摘要，包含保留/发布的 generation
 */
public record UpgradeLoadReport(
        Outcome outcome,
        int previousGeneration,
        boolean previousAvailable,
        int publishedGeneration,
        List<UpgradeDiagnostic> diagnostics,
        List<UpgradeDiagnostic> warnings,
        String summary) {

    /** 本次重载尝试的最终结果。 */
    public enum Outcome {
        PUBLISHED,
        REJECTED
    }

    public UpgradeLoadReport {
        Objects.requireNonNull(outcome, "outcome");
        diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        summary = summary == null ? "" : summary;
    }

    public boolean published() {
        return outcome == Outcome.PUBLISHED;
    }

    public boolean rejected() {
        return outcome == Outcome.REJECTED;
    }

    /** 完整、可检索的多行诊断文本（摘要 + 每条诊断）。 */
    public String describe() {
        StringBuilder out = new StringBuilder(summary);
        for (UpgradeDiagnostic diagnostic : diagnostics) {
            out.append("\n  ").append(diagnostic.describe());
        }
        for (UpgradeDiagnostic warning : warnings) {
            out.append("\n  [warning] ").append(warning.describe());
        }
        return out.toString();
    }
}
