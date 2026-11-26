package com.repopulse.dto;

import com.repopulse.entity.RiskLevel;

import java.util.List;

/**
 * Incremental analysis and risk evaluation report for a Pull Request.
 */
public record PullRequestRiskReport(
        int changedFilesCount,
        int analyzedJavaFilesCount,
        int totalAdditions,
        int totalDeletions,
        int totalCodeSmells,
        int complexMethodsCount,
        int maxMethodComplexity,
        double averageMethodComplexity,
        int highlyCoupledClassesCount,
        int lowCohesionClassesCount,
        double complexityRisk,
        double codeSmellRisk,
        double couplingCohesionRisk,
        double changeSizeRisk,
        double riskScore,
        RiskLevel riskLevel,
        String explanation,
        List<JavaFileAnalysis> fileAnalyses,
        List<CodeSmell> codeSmells
) {}
