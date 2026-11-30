package com.repopulse.dto;

/**
 * Resolved code-smell thresholds for a repository or incremental analysis.
 * Size-based thresholds ({@code longMethodThreshold}, {@code largeClassThreshold}) adapt to
 * repository scale and metric distribution, while structural thresholds stay fixed.
 */
public record SmellThresholds(
        int longMethodThreshold,
        int largeClassThreshold,
        int deepNestingThreshold,
        int tooManyParametersThreshold
) {
    public static final int DEFAULT_LONG_METHOD_THRESHOLD = 50;
    public static final int DEFAULT_LARGE_CLASS_THRESHOLD = 300;
    public static final int DEFAULT_DEEP_NESTING_THRESHOLD = 4;
    public static final int DEFAULT_TOO_MANY_PARAMETERS_THRESHOLD = 4;

    public static final SmellThresholds DEFAULT = new SmellThresholds(
            DEFAULT_LONG_METHOD_THRESHOLD,
            DEFAULT_LARGE_CLASS_THRESHOLD,
            DEFAULT_DEEP_NESTING_THRESHOLD,
            DEFAULT_TOO_MANY_PARAMETERS_THRESHOLD
    );
}
