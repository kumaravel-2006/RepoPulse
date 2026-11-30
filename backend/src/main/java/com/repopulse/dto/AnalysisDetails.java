package com.repopulse.dto;

import com.repopulse.analysis.git.FileOwnership;

import java.util.List;

/**
 * Detailed breakdown of code smells, dependencies, architecture violations, and Git history
 * persisted as JSON alongside scalar Analysis metrics.
 */
public record AnalysisDetails(
        List<CodeSmell> codeSmells,
        List<CircularDependency> circularDependencies,
        List<ArchitectureViolation> architectureViolations,
        GitCommitAnalysis gitCommitAnalysis,
        List<FileChurn> fileChurn,
        List<ContributorAnalysis> contributors,
        List<HotspotAnalysis> hotspots,
        List<FileOwnership> ownership,
        DependencyGraph dependencyGraph,
        PackageDependencyGraph packageDependencyGraph
) {
    public static AnalysisDetails from(JavaRepositoryAnalysis result) {
        return new AnalysisDetails(
                result.codeSmells(),
                result.circularDependencies(),
                result.architectureViolations(),
                result.gitCommitAnalysis(),
                result.fileChurn(),
                result.contributors(),
                result.hotspots(),
                result.ownership(),
                result.dependencyGraph(),
                result.packageDependencyGraph()
        );
    }
}
