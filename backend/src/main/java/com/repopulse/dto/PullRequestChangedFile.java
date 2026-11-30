package com.repopulse.dto;

/**
 * Metadata for a single file modified in a Pull Request.
 */
public record PullRequestChangedFile(
        String filename,
        String status,
        int additions,
        int deletions
) {
    public boolean isJavaFile() {
        return filename != null && filename.endsWith(".java");
    }

    public boolean isPythonFile() {
        return filename != null && filename.endsWith(".py");
    }

    public boolean isDeleted() {
        return "removed".equalsIgnoreCase(status) || "DELETE".equalsIgnoreCase(status);
    }
}
