package com.repopulse.service;

import com.repopulse.dto.JavaFileAnalysis;
import com.repopulse.dto.PullRequestChangedFile;
import com.repopulse.dto.PullRequestRiskReport;
import com.repopulse.entity.RiskLevel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IncrementalPullRequestAnalysisTest {

    @Test
    void incrementalAnalysisShouldAnalyzeOnlyChangedNonDeletedJavaFiles(@TempDir Path repoRoot) throws Exception {
        Path srcDir = repoRoot.resolve("src/main/java/com/example");
        Files.createDirectories(srcDir);

        Files.writeString(srcDir.resolve("ChangedService.java"), """
                package com.example;

                public class ChangedService {
                    private Helper helper;

                    public int compute(int a, int b, int c, int d, int e) {
                        if (a > 0) {
                            if (b > 0) {
                                if (c > 0) {
                                    if (d > 0) {
                                        if (e > 0) {
                                            return 1;
                                        }
                                    }
                                }
                            }
                        }
                        try {
                            return 0;
                        } catch (Exception ignored) {
                        }
                        return -1;
                    }
                }
                """);

        Files.writeString(srcDir.resolve("Helper.java"), """
                package com.example;

                public class Helper {
                    public void help() {}
                }
                """);

        Files.writeString(srcDir.resolve("Untouched.java"), """
                package com.example;

                public class Untouched {
                    public void noop() {}
                }
                """);

        Files.writeString(repoRoot.resolve("README.md"), "# RepoPulse");

        JavaAnalysisService javaAnalysisService = new JavaAnalysisService(
                new ComplexityMetricService(),
                new CodeSmellService()
        );
        IncrementalAnalysisService incrementalService =
                new IncrementalAnalysisService(javaAnalysisService);

        List<PullRequestChangedFile> changedFiles = List.of(
                new PullRequestChangedFile("src/main/java/com/example/ChangedService.java", "modified", 25, 3),
                new PullRequestChangedFile("src/main/java/com/example/DeletedOld.java", "removed", 0, 15),
                new PullRequestChangedFile("README.md", "modified", 2, 1)
        );

        List<JavaFileAnalysis> analyses = incrementalService.analyzeChangedFiles(repoRoot, changedFiles);

        assertThat(analyses).hasSize(1);
        JavaFileAnalysis changed = analyses.get(0);
        assertThat(changed.file()).isEqualTo("src/main/java/com/example/ChangedService.java");
        assertThat(changed.classes()).containsExactly("ChangedService");
        assertThat(changed.classMetrics().get(0).dependencies()).contains("Helper");
        assertThat(changed.codeSmells()).isNotEmpty();

        PullRequestRiskService riskService = new PullRequestRiskService();
        PullRequestRiskReport report = riskService.calculateRisk(changedFiles, analyses);

        assertThat(report.changedFilesCount()).isEqualTo(3);
        assertThat(report.analyzedJavaFilesCount()).isEqualTo(1);
        assertThat(report.totalAdditions()).isEqualTo(27);
        assertThat(report.totalDeletions()).isEqualTo(19);
        assertThat(report.totalCodeSmells()).isGreaterThanOrEqualTo(2);
        assertThat(report.complexMethodsCount()).isEqualTo(1);
        assertThat(report.riskScore()).isGreaterThan(0.0);
        assertThat(report.riskLevel()).isIn(RiskLevel.LOW, RiskLevel.MEDIUM, RiskLevel.HIGH);

        PullRequestCommentFormatter formatter = new PullRequestCommentFormatter();
        String markdown = formatter.format("owner/repopulse", 17, "abc123456789", report);

        assertThat(markdown).contains(PullRequestCommentFormatter.COMMENT_MARKER);
        assertThat(markdown).contains("RepoPulse Pull Request Intelligence");
        assertThat(markdown).contains("src/main/java/com/example/ChangedService.java");
        assertThat(markdown).contains("PR #17");
    }
}
