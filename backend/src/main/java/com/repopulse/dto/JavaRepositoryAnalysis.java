package com.repopulse.dto;

import com.repopulse.analysis.git.FileOwnership;

import java.util.List;

public record JavaRepositoryAnalysis(

        // ============================================================
        // Repository Information
        // ============================================================

        String repositoryName,


        // ============================================================
        // File Metrics
        // ============================================================

        int totalFiles,
        int analyzedFiles,
        int failedFiles,
        int totalLinesOfCode,


        // ============================================================
        // Class / Method Metrics
        // ============================================================

        int totalClasses,
        int totalMethods,

        double averageMethodComplexity,
        int maxMethodComplexity,
        int complexMethods,

        int totalClassMethods,
        int totalClassFields,
        int maxClassLoc,


        // ============================================================
        // Coupling Metrics
        // ============================================================

        int totalDependencies,
        double averageClassDependencies,
        int maxClassDependencies,
        int highlyCoupledClasses,


        // ============================================================
        // Cohesion Metrics
        // ============================================================

        int totalSharedFieldPairs,
        double averageClassCohesion,
        int lowCohesionClasses,


        // ============================================================
        // Repository-Level Metrics
        // ============================================================

        double averageClassLoc,
        double averageMethodLoc,
        double complexMethodPercentage,
        double highlyCoupledClassPercentage,
        double lowCohesionClassPercentage,


        // ============================================================
        // Phase 7 — Code Smells
        // ============================================================

        List<CodeSmell> codeSmells,


        // ============================================================
        // Phase 8 — Dependency Analysis
        // ============================================================

        List<CircularDependency> circularDependencies,
        List<ArchitectureViolation> architectureViolations,


        // ============================================================
        // Phase 9 — Git History
        // ============================================================

        GitCommitAnalysis gitCommitAnalysis,
        List<FileChurn> fileChurn,
        List<ContributorAnalysis> contributors,
        List<HotspotAnalysis> hotspots,
        List<FileOwnership> ownership,


        // ============================================================
        // Risk
        // ============================================================

        RiskScore riskScore,

        // ============================================================
        // Dependency Graphs
        // ============================================================

        DependencyGraph dependencyGraph,
        PackageDependencyGraph packageDependencyGraph

) {
    public JavaRepositoryAnalysis(
            String repositoryName,
            int totalFiles,
            int analyzedFiles,
            int failedFiles,
            int totalLinesOfCode,
            int totalClasses,
            int totalMethods,
            double averageMethodComplexity,
            int maxMethodComplexity,
            int complexMethods,
            int totalClassMethods,
            int totalClassFields,
            int maxClassLoc,
            int totalDependencies,
            double averageClassDependencies,
            int maxClassDependencies,
            int highlyCoupledClasses,
            int totalSharedFieldPairs,
            double averageClassCohesion,
            int lowCohesionClasses,
            double averageClassLoc,
            double averageMethodLoc,
            double complexMethodPercentage,
            double highlyCoupledClassPercentage,
            double lowCohesionClassPercentage,
            List<CodeSmell> codeSmells,
            List<CircularDependency> circularDependencies,
            List<ArchitectureViolation> architectureViolations,
            GitCommitAnalysis gitCommitAnalysis,
            List<FileChurn> fileChurn,
            List<ContributorAnalysis> contributors,
            List<HotspotAnalysis> hotspots,
            List<FileOwnership> ownership,
            RiskScore riskScore) {
        this(
                repositoryName,
                totalFiles,
                analyzedFiles,
                failedFiles,
                totalLinesOfCode,
                totalClasses,
                totalMethods,
                averageMethodComplexity,
                maxMethodComplexity,
                complexMethods,
                totalClassMethods,
                totalClassFields,
                maxClassLoc,
                totalDependencies,
                averageClassDependencies,
                maxClassDependencies,
                highlyCoupledClasses,
                totalSharedFieldPairs,
                averageClassCohesion,
                lowCohesionClasses,
                averageClassLoc,
                averageMethodLoc,
                complexMethodPercentage,
                highlyCoupledClassPercentage,
                lowCohesionClassPercentage,
                codeSmells,
                circularDependencies,
                architectureViolations,
                gitCommitAnalysis,
                fileChurn,
                contributors,
                hotspots,
                ownership,
                riskScore,
                null,
                null
        );
    }
}