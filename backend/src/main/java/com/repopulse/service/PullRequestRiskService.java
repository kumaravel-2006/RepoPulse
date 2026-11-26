package com.repopulse.service;

import com.repopulse.dto.CodeSmell;
import com.repopulse.dto.JavaClassAnalysis;
import com.repopulse.dto.JavaFileAnalysis;
import com.repopulse.dto.JavaMethodAnalysis;
import com.repopulse.dto.PullRequestChangedFile;
import com.repopulse.dto.PullRequestRiskReport;
import com.repopulse.entity.RiskLevel;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Computes an explainable Pull Request risk score from incremental file analysis and diff size.
 */
@Service
public class PullRequestRiskService {

    private static final int COMPLEX_METHOD_THRESHOLD = 6;

    public PullRequestRiskReport calculateRisk(
            List<PullRequestChangedFile> changedFiles,
            List<JavaFileAnalysis> fileAnalyses) {

        List<PullRequestChangedFile> safeChangedFiles =
                changedFiles != null ? changedFiles : List.of();
        List<JavaFileAnalysis> safeAnalyses =
                fileAnalyses != null ? fileAnalyses : List.of();

        int changedFilesCount = safeChangedFiles.size();
        int analyzedJavaFilesCount = (int) safeAnalyses.stream()
                .filter(file -> file.error() == null)
                .count();

        int totalAdditions = safeChangedFiles.stream()
                .mapToInt(PullRequestChangedFile::additions)
                .sum();
        int totalDeletions = safeChangedFiles.stream()
                .mapToInt(PullRequestChangedFile::deletions)
                .sum();

        List<CodeSmell> allSmells = safeAnalyses.stream()
                .flatMap(file -> file.codeSmells().stream())
                .toList();

        List<JavaMethodAnalysis> allMethods = safeAnalyses.stream()
                .flatMap(file -> file.methods().stream())
                .toList();

        List<JavaClassAnalysis> allClasses = safeAnalyses.stream()
                .flatMap(file -> file.classMetrics().stream())
                .toList();

        int complexMethodsCount = (int) allMethods.stream()
                .filter(method -> method.complexity() >= COMPLEX_METHOD_THRESHOLD)
                .count();

        int maxMethodComplexity = allMethods.stream()
                .mapToInt(JavaMethodAnalysis::complexity)
                .max()
                .orElse(0);

        double averageMethodComplexity = allMethods.isEmpty()
                ? 0.0
                : allMethods.stream()
                .mapToInt(JavaMethodAnalysis::complexity)
                .average()
                .orElse(0.0);

        int highlyCoupledClassesCount = (int) allClasses.stream()
                .filter(c -> c.dependencyCount() >= 5)
                .count();

        int lowCohesionClassesCount = (int) allClasses.stream()
                .filter(c -> c.cohesion() < 0.5)
                .count();

        double complexMethodPercentage = allMethods.isEmpty()
                ? 0.0
                : (complexMethodsCount * 100.0) / allMethods.size();

        double complexityRisk = round(
                (normalize(maxMethodComplexity, 1, 15)
                        + normalize(complexMethodPercentage, 0, 30)) / 2.0
        );

        double codeSmellRisk = round(normalize(allSmells.size(), 0, 10));

        double couplingCohesionPercentage = allClasses.isEmpty()
                ? 0.0
                : ((highlyCoupledClassesCount + lowCohesionClassesCount) * 100.0)
                / (allClasses.size() * 2.0);
        double couplingCohesionRisk = round(normalize(couplingCohesionPercentage, 0, 100));

        int totalLinesChanged = totalAdditions + totalDeletions;
        double changeSizeRisk = round(
                (normalize(totalLinesChanged, 0, 500)
                        + normalize(changedFilesCount, 0, 20)) / 2.0
        );

        double riskScore = round(
                complexityRisk * 0.35
                        + codeSmellRisk * 0.30
                        + couplingCohesionRisk * 0.20
                        + changeSizeRisk * 0.15
        );

        RiskLevel riskLevel = determineRiskLevel(riskScore);
        String explanation = buildExplanation(
                riskScore,
                riskLevel,
                changedFilesCount,
                analyzedJavaFilesCount,
                allSmells.size(),
                complexMethodsCount,
                maxMethodComplexity
        );

        return new PullRequestRiskReport(
                changedFilesCount,
                analyzedJavaFilesCount,
                totalAdditions,
                totalDeletions,
                allSmells.size(),
                complexMethodsCount,
                maxMethodComplexity,
                round(averageMethodComplexity),
                highlyCoupledClassesCount,
                lowCohesionClassesCount,
                complexityRisk,
                codeSmellRisk,
                couplingCohesionRisk,
                changeSizeRisk,
                riskScore,
                riskLevel,
                explanation,
                safeAnalyses,
                allSmells
        );
    }

    private String buildExplanation(
            double riskScore,
            RiskLevel riskLevel,
            int changedFilesCount,
            int analyzedJavaFilesCount,
            int codeSmellsCount,
            int complexMethodsCount,
            int maxMethodComplexity) {

        return String.format(
                "PR risk is %s (%.2f/100) across %d changed file(s) (%d Java file(s) analyzed): "
                        + "%d code smell(s), %d complex method(s), max cyclomatic complexity %d.",
                riskLevel,
                riskScore,
                changedFilesCount,
                analyzedJavaFilesCount,
                codeSmellsCount,
                complexMethodsCount,
                maxMethodComplexity
        );
    }

    private RiskLevel determineRiskLevel(double score) {
        if (score < 33.33) {
            return RiskLevel.LOW;
        }
        if (score < 66.67) {
            return RiskLevel.MEDIUM;
        }
        return RiskLevel.HIGH;
    }

    private double normalize(double value, double low, double high) {
        if (value <= low) {
            return 0.0;
        }
        if (value >= high) {
            return 100.0;
        }
        return ((value - low) / (high - low)) * 100.0;
    }

    private double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
