package com.repopulse.service;

import com.repopulse.dto.CodeSmell;
import com.repopulse.dto.JavaFileAnalysis;
import com.repopulse.dto.PullRequestRiskReport;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Formats incremental Pull Request analysis results into a Markdown report for GitHub PR comments.
 */
@Component
public class PullRequestCommentFormatter {

    public static final String COMMENT_MARKER = "<!-- repopulse-pr-intelligence -->";

    private static final int MAX_SMELLS_IN_COMMENT = 10;

    public String format(
            String repositoryFullName,
            int prNumber,
            String headSha,
            PullRequestRiskReport report) {

        String shortSha = headSha != null && headSha.length() > 7
                ? headSha.substring(0, 7)
                : headSha;

        StringBuilder sb = new StringBuilder();
        sb.append(COMMENT_MARKER).append("\n");
        sb.append("## RepoPulse Pull Request Intelligence\n\n");
        sb.append("**Risk Level:** `").append(report.riskLevel()).append("`")
                .append(" (**").append(String.format("%.2f", report.riskScore())).append(" / 100**)\n\n");
        sb.append(report.explanation()).append("\n\n");

        sb.append("| Metric | Value |\n");
        sb.append("| --- | ---: |\n");
        sb.append("| Changed files | ").append(report.changedFilesCount()).append(" |\n");
        sb.append("| Analyzed Java files | ").append(report.analyzedJavaFilesCount()).append(" |\n");
        sb.append("| Lines changed | +").append(report.totalAdditions())
                .append(" / -").append(report.totalDeletions()).append(" |\n");
        sb.append("| Complex methods (CC >= 6) | ").append(report.complexMethodsCount()).append(" |\n");
        sb.append("| Max method complexity | ").append(report.maxMethodComplexity()).append(" |\n");
        sb.append("| Code smells | ").append(report.totalCodeSmells()).append(" |\n\n");

        List<JavaFileAnalysis> files = report.fileAnalyses();
        if (files != null && !files.isEmpty()) {
            sb.append("### Analyzed Changed Java Files\n\n");
            sb.append("| File | LOC | Classes | Methods | Code Smells |\n");
            sb.append("| --- | ---: | ---: | ---: | ---: |\n");
            for (JavaFileAnalysis file : files) {
                sb.append("| `").append(file.file()).append("` | ")
                        .append(file.loc()).append(" | ")
                        .append(file.classes().size()).append(" | ")
                        .append(file.methods().size()).append(" | ")
                        .append(file.codeSmells().size()).append(" |\n");
            }
            sb.append("\n");
        }

        List<CodeSmell> smells = report.codeSmells();
        if (smells != null && !smells.isEmpty()) {
            sb.append("### Detected Code Smells\n\n");
            int limit = Math.min(smells.size(), MAX_SMELLS_IN_COMMENT);
            for (int i = 0; i < limit; i++) {
                CodeSmell smell = smells.get(i);
                sb.append("- **").append(smell.smellType()).append("** in `")
                        .append(smell.className());
                if (smell.methodName() != null && !smell.methodName().isBlank()) {
                    sb.append(".").append(smell.methodName());
                }
                sb.append("`");
                if (smell.lineNumber() > 0) {
                    sb.append(" (line ").append(smell.lineNumber()).append(")");
                }
                sb.append(": ").append(smell.message()).append("\n");
            }
            if (smells.size() > MAX_SMELLS_IN_COMMENT) {
                sb.append("\n_...and ").append(smells.size() - MAX_SMELLS_IN_COMMENT)
                        .append(" more code smell(s)._\n");
            }
            sb.append("\n");
        }

        sb.append("---\n");
        sb.append("_Repository: `").append(repositoryFullName)
                .append("` • PR #").append(prNumber)
                .append(" • Commit `").append(shortSha).append("`_\n");

        return sb.toString();
    }
}
