package com.repopulse.service;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.stmt.CatchClause;
import com.repopulse.dto.CodeSmell;
import com.repopulse.dto.JavaClassAnalysis;
import com.repopulse.dto.JavaFileAnalysis;
import com.repopulse.dto.JavaMethodAnalysis;
import com.repopulse.dto.SmellThresholds;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

@Service
public class CodeSmellService {

    private static final int MIN_LONG_METHOD_THRESHOLD = 30;
    private static final int MAX_LONG_METHOD_THRESHOLD = 100;
    private static final int MIN_METHOD_SAMPLE_SIZE = 10;

    private static final int MIN_LARGE_CLASS_THRESHOLD = 150;
    private static final int MAX_LARGE_CLASS_THRESHOLD = 600;
    private static final int MIN_CLASS_SAMPLE_SIZE = 5;

    private static final long SMALL_REPO_MAX_LOC = 1_500L;
    private static final long MEDIUM_REPO_MAX_LOC = 15_000L;

    private static final Set<String> THRESHOLD_CONTROLLED_SMELLS = Set.of(
            "LONG_METHOD",
            "LARGE_CLASS",
            "DEEP_NESTING",
            "TOO_MANY_PARAMETERS"
    );

    /**
     * Computes repository-adaptive size thresholds using a clamped Tukey upper fence
     * ({@code Q3 + 1.5 * IQR}) with a size-tiered fallback when sample counts are small.
     */
    public SmellThresholds calculateAdaptiveThresholds(List<JavaFileAnalysis> fileAnalyses) {
        if (fileAnalyses == null || fileAnalyses.isEmpty()) {
            return SmellThresholds.DEFAULT;
        }

        long totalLoc = fileAnalyses.stream()
                .filter(file -> file.error() == null)
                .mapToLong(JavaFileAnalysis::loc)
                .sum();

        SmellThresholds tierFallback = estimateThresholdsByRepoSize(totalLoc);

        List<Integer> methodLocs = fileAnalyses.stream()
                .filter(file -> file.error() == null)
                .flatMap(file -> file.methods().stream())
                .map(JavaMethodAnalysis::loc)
                .filter(loc -> loc > 0)
                .sorted()
                .toList();

        List<Integer> classLocs = fileAnalyses.stream()
                .filter(file -> file.error() == null)
                .flatMap(file -> file.classMetrics().stream())
                .map(JavaClassAnalysis::loc)
                .filter(loc -> loc > 0)
                .sorted()
                .toList();

        int longMethodThreshold = methodLocs.size() >= MIN_METHOD_SAMPLE_SIZE
                ? computeClampedUpperFence(methodLocs, MIN_LONG_METHOD_THRESHOLD, MAX_LONG_METHOD_THRESHOLD)
                : tierFallback.longMethodThreshold();

        int largeClassThreshold = classLocs.size() >= MIN_CLASS_SAMPLE_SIZE
                ? computeClampedUpperFence(classLocs, MIN_LARGE_CLASS_THRESHOLD, MAX_LARGE_CLASS_THRESHOLD)
                : tierFallback.largeClassThreshold();

        return new SmellThresholds(
                longMethodThreshold,
                largeClassThreshold,
                SmellThresholds.DEFAULT_DEEP_NESTING_THRESHOLD,
                SmellThresholds.DEFAULT_TOO_MANY_PARAMETERS_THRESHOLD
        );
    }

    /**
     * Returns size-tiered fallback thresholds when full repository AST distributions are not
     * available (e.g., tiny sample size or incremental PR analysis).
     */
    public SmellThresholds estimateThresholdsByRepoSize(long totalLinesOfCode) {
        if (totalLinesOfCode <= 0) {
            return SmellThresholds.DEFAULT;
        }
        if (totalLinesOfCode < SMALL_REPO_MAX_LOC) {
            return new SmellThresholds(
                    MIN_LONG_METHOD_THRESHOLD,
                    MIN_LARGE_CLASS_THRESHOLD,
                    SmellThresholds.DEFAULT_DEEP_NESTING_THRESHOLD,
                    SmellThresholds.DEFAULT_TOO_MANY_PARAMETERS_THRESHOLD
            );
        }
        if (totalLinesOfCode <= MEDIUM_REPO_MAX_LOC) {
            return SmellThresholds.DEFAULT;
        }
        return new SmellThresholds(
                75,
                450,
                SmellThresholds.DEFAULT_DEEP_NESTING_THRESHOLD,
                SmellThresholds.DEFAULT_TOO_MANY_PARAMETERS_THRESHOLD
        );
    }

    /**
     * Re-evaluates threshold-controlled smells across all analyzed files using the given
     * thresholds, preserving AST-only smells such as {@code EMPTY_CATCH} and {@code DUPLICATE_CODE}.
     */
    public List<JavaFileAnalysis> applyThresholds(
            List<JavaFileAnalysis> fileAnalyses,
            SmellThresholds thresholds) {

        if (fileAnalyses == null || fileAnalyses.isEmpty()) {
            return List.of();
        }
        SmellThresholds effective = thresholds != null ? thresholds : SmellThresholds.DEFAULT;

        List<JavaFileAnalysis> updated = new ArrayList<>(fileAnalyses.size());
        for (JavaFileAnalysis file : fileAnalyses) {
            if (file.error() != null) {
                updated.add(file);
                continue;
            }

            List<CodeSmell> recomputed = new ArrayList<>();
            recomputed.addAll(detectLongMethods(file.methods(), effective.longMethodThreshold()));
            recomputed.addAll(detectLargeClasses(file.classMetrics(), effective.largeClassThreshold()));
            recomputed.addAll(detectDeepNesting(file.methods(), effective.deepNestingThreshold()));
            recomputed.addAll(detectTooManyParameters(file.methods(), effective.tooManyParametersThreshold()));

            for (CodeSmell existing : file.codeSmells()) {
                if (!THRESHOLD_CONTROLLED_SMELLS.contains(existing.smellType())) {
                    recomputed.add(existing);
                }
            }

            updated.add(new JavaFileAnalysis(
                    file.file(),
                    file.loc(),
                    file.classes(),
                    file.methods(),
                    file.classMetrics(),
                    Collections.unmodifiableList(recomputed),
                    null
            ));
        }
        return updated;
    }

    private int computeClampedUpperFence(List<Integer> sortedValues, int minFloor, int maxCeiling) {
        double q1 = percentile(sortedValues, 0.25);
        double q3 = percentile(sortedValues, 0.75);
        double iqr = q3 - q1;
        int fence = (int) Math.round(q3 + 1.5 * iqr);
        return Math.max(minFloor, Math.min(maxCeiling, fence));
    }

    private double percentile(List<Integer> sortedValues, double p) {
        int n = sortedValues.size();
        if (n == 1) {
            return sortedValues.get(0);
        }
        double index = p * (n - 1);
        int lower = (int) Math.floor(index);
        int upper = (int) Math.ceil(index);
        if (lower == upper) {
            return sortedValues.get(lower);
        }
        double fraction = index - lower;
        return sortedValues.get(lower) + fraction * (sortedValues.get(upper) - sortedValues.get(lower));
    }

    public List<CodeSmell> detectLongMethods(List<JavaMethodAnalysis> methods) {
        return detectLongMethods(methods, SmellThresholds.DEFAULT_LONG_METHOD_THRESHOLD);
    }

    public List<CodeSmell> detectLongMethods(
            List<JavaMethodAnalysis> methods,
            int threshold) {

        List<CodeSmell> smells = new ArrayList<>();

        for (JavaMethodAnalysis method : methods) {

            if (method.loc() > threshold) {

                smells.add(
                        new CodeSmell(
                                "LONG_METHOD",
                                method.className(),
                                method.name(),
                                method.lineNumber(),
                                method.loc(),
                                threshold,
                                "Method has "
                                        + method.loc()
                                        + " lines; threshold is "
                                        + threshold
                                        + "."
                        )
                );
            }
        }

        return smells;
    }

    public List<CodeSmell> detectLargeClasses(List<JavaClassAnalysis> classes) {
        return detectLargeClasses(classes, SmellThresholds.DEFAULT_LARGE_CLASS_THRESHOLD);
    }

    public List<CodeSmell> detectLargeClasses(
            List<JavaClassAnalysis> classes,
            int threshold) {

        List<CodeSmell> smells = new ArrayList<>();

        for (JavaClassAnalysis classAnalysis : classes) {

            if (classAnalysis.loc() > threshold) {

                smells.add(
                        new CodeSmell(
                                "LARGE_CLASS",
                                classAnalysis.name(),
                                null,
                                0,
                                classAnalysis.loc(),
                                threshold,
                                "Class has "
                                        + classAnalysis.loc()
                                        + " lines; threshold is "
                                        + threshold
                                        + "."
                        )
                );
            }
        }

        return smells;
    }

    public List<CodeSmell> detectDeepNesting(List<JavaMethodAnalysis> methods) {
        return detectDeepNesting(methods, SmellThresholds.DEFAULT_DEEP_NESTING_THRESHOLD);
    }

    public List<CodeSmell> detectDeepNesting(
            List<JavaMethodAnalysis> methods,
            int threshold) {
        List<CodeSmell> smells = new ArrayList<>();

        for (JavaMethodAnalysis method : methods) {
            if (method.maxNestingDepth() > threshold) {
                smells.add(new CodeSmell(
                        "DEEP_NESTING",
                        method.className(),
                        method.name(),
                        method.lineNumber(),
                        method.maxNestingDepth(),
                        threshold,
                        "Method has maximum nesting depth of "
                                + method.maxNestingDepth()
                                + "; threshold is "
                                + threshold
                                + "."
                ));
            }
        }

        return smells;
    }

    public List<CodeSmell> detectTooManyParameters(List<JavaMethodAnalysis> methods) {
        return detectTooManyParameters(methods, SmellThresholds.DEFAULT_TOO_MANY_PARAMETERS_THRESHOLD);
    }

    public List<CodeSmell> detectTooManyParameters(
            List<JavaMethodAnalysis> methods,
            int threshold) {

        List<CodeSmell> smells = new ArrayList<>();

        for (JavaMethodAnalysis method : methods) {
            if (method.parameterCount() > threshold) {
                smells.add(new CodeSmell(
                        "TOO_MANY_PARAMETERS",
                        method.className(),
                        method.name(),
                        method.lineNumber(),
                        method.parameterCount(),
                        threshold,
                        "Method has "
                                + method.parameterCount()
                                + " parameters; threshold is "
                                + threshold
                                + "."
                ));
            }
        }

        return smells;
    }
    public List<CodeSmell> detectEmptyCatchBlocks(
            CompilationUnit compilationUnit) {

        List<CodeSmell> smells = new ArrayList<>();

        for (CatchClause catchClause :
                compilationUnit.findAll(CatchClause.class)) {

            if (!catchClause.getBody().getStatements().isEmpty()) {
                continue;
            }

            String className = catchClause
                    .findAncestor(com.github.javaparser.ast.body.ClassOrInterfaceDeclaration.class)
                    .map(com.github.javaparser.ast.body.ClassOrInterfaceDeclaration::getNameAsString)
                    .orElse("Unknown");

            String methodName = catchClause
                    .findAncestor(MethodDeclaration.class)
                    .map(MethodDeclaration::getNameAsString)
                    .orElse("Unknown");

            int lineNumber = catchClause
                    .getRange()
                    .map(range -> range.begin.line)
                    .orElse(0);

            smells.add(new CodeSmell(
                    "EMPTY_CATCH",
                    className,
                    methodName,
                    lineNumber,
                    0,
                    0,
                    "Catch block is empty."
            ));
        }

        return smells;
    }
    public List<CodeSmell> detectDuplicateCode(
            List<JavaMethodAnalysis> methods) {

        List<CodeSmell> smells = new ArrayList<>();

        for (int i = 0; i < methods.size(); i++) {

            JavaMethodAnalysis first = methods.get(i);

            if (first.normalizedBody().isEmpty()) {
                continue;
            }

            for (int j = i + 1; j < methods.size(); j++) {

                JavaMethodAnalysis second = methods.get(j);

                if (second.normalizedBody().isEmpty()) {
                    continue;
                }

                if (first.normalizedBody().equals(
                        second.normalizedBody())) {

                    smells.add(new CodeSmell(
                            "DUPLICATE_CODE",
                            first.className(),
                            first.name(),
                            first.lineNumber(),
                            first.loc(),
                            second.loc(),
                            "Method has duplicate code with "
                                    + second.className()
                                    + "."
                                    + second.name()
                                    + "."
                    ));

                    smells.add(new CodeSmell(
                            "DUPLICATE_CODE",
                            second.className(),
                            second.name(),
                            second.lineNumber(),
                            second.loc(),
                            first.loc(),
                            "Method has duplicate code with "
                                    + first.className()
                                    + "."
                                    + first.name()
                                    + "."
                    ));
                }
            }
        }

        return smells;
    }
}