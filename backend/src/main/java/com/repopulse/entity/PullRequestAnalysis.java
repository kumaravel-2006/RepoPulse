package com.repopulse.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "pull_request_analyses")
public class PullRequestAnalysis {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "repository_id", nullable = false)
    private GitHubRepository repository;

    @Column(name = "pr_number", nullable = false)
    private int prNumber;

    @Column(name = "pr_title", length = 500)
    private String prTitle;

    @Column(name = "head_sha", nullable = false, length = 64)
    private String headSha;

    @Column(name = "base_sha", length = 64)
    private String baseSha;

    @Column(name = "head_ref")
    private String headRef;

    @Column(name = "base_ref")
    private String baseRef;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AnalysisStatus status;

    @Column(name = "changed_files_count", nullable = false)
    private int changedFilesCount;

    @Column(name = "analyzed_java_files_count", nullable = false)
    private int analyzedJavaFilesCount;

    @Column(name = "total_additions", nullable = false)
    private int totalAdditions;

    @Column(name = "total_deletions", nullable = false)
    private int totalDeletions;

    @Column(name = "total_code_smells", nullable = false)
    private int totalCodeSmells;

    @Column(name = "complex_methods_count", nullable = false)
    private int complexMethodsCount;

    @Column(name = "max_method_complexity", nullable = false)
    private int maxMethodComplexity;

    @Column(name = "risk_score", precision = 5, scale = 2)
    private BigDecimal riskScore;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level")
    private RiskLevel riskLevel;

    @Column(name = "risk_explanation")
    private String riskExplanation;

    @Column(name = "comment_url", length = 500)
    private String commentUrl;

    @Column(name = "error_message")
    private String errorMessage;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public PullRequestAnalysis() {
    }

    public Long getId() {
        return id;
    }

    public GitHubRepository getRepository() {
        return repository;
    }

    public void setRepository(GitHubRepository repository) {
        this.repository = repository;
    }

    public int getPrNumber() {
        return prNumber;
    }

    public void setPrNumber(int prNumber) {
        this.prNumber = prNumber;
    }

    public String getPrTitle() {
        return prTitle;
    }

    public void setPrTitle(String prTitle) {
        this.prTitle = prTitle;
    }

    public String getHeadSha() {
        return headSha;
    }

    public void setHeadSha(String headSha) {
        this.headSha = headSha;
    }

    public String getBaseSha() {
        return baseSha;
    }

    public void setBaseSha(String baseSha) {
        this.baseSha = baseSha;
    }

    public String getHeadRef() {
        return headRef;
    }

    public void setHeadRef(String headRef) {
        this.headRef = headRef;
    }

    public String getBaseRef() {
        return baseRef;
    }

    public void setBaseRef(String baseRef) {
        this.baseRef = baseRef;
    }

    public AnalysisStatus getStatus() {
        return status;
    }

    public void setStatus(AnalysisStatus status) {
        this.status = status;
    }

    public int getChangedFilesCount() {
        return changedFilesCount;
    }

    public void setChangedFilesCount(int changedFilesCount) {
        this.changedFilesCount = changedFilesCount;
    }

    public int getAnalyzedJavaFilesCount() {
        return analyzedJavaFilesCount;
    }

    public void setAnalyzedJavaFilesCount(int analyzedJavaFilesCount) {
        this.analyzedJavaFilesCount = analyzedJavaFilesCount;
    }

    public int getTotalAdditions() {
        return totalAdditions;
    }

    public void setTotalAdditions(int totalAdditions) {
        this.totalAdditions = totalAdditions;
    }

    public int getTotalDeletions() {
        return totalDeletions;
    }

    public void setTotalDeletions(int totalDeletions) {
        this.totalDeletions = totalDeletions;
    }

    public int getTotalCodeSmells() {
        return totalCodeSmells;
    }

    public void setTotalCodeSmells(int totalCodeSmells) {
        this.totalCodeSmells = totalCodeSmells;
    }

    public int getComplexMethodsCount() {
        return complexMethodsCount;
    }

    public void setComplexMethodsCount(int complexMethodsCount) {
        this.complexMethodsCount = complexMethodsCount;
    }

    public int getMaxMethodComplexity() {
        return maxMethodComplexity;
    }

    public void setMaxMethodComplexity(int maxMethodComplexity) {
        this.maxMethodComplexity = maxMethodComplexity;
    }

    public BigDecimal getRiskScore() {
        return riskScore;
    }

    public void setRiskScore(BigDecimal riskScore) {
        this.riskScore = riskScore;
    }

    public RiskLevel getRiskLevel() {
        return riskLevel;
    }

    public void setRiskLevel(RiskLevel riskLevel) {
        this.riskLevel = riskLevel;
    }

    public String getRiskExplanation() {
        return riskExplanation;
    }

    public void setRiskExplanation(String riskExplanation) {
        this.riskExplanation = riskExplanation;
    }

    public String getCommentUrl() {
        return commentUrl;
    }

    public void setCommentUrl(String commentUrl) {
        this.commentUrl = commentUrl;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(Instant startedAt) {
        this.startedAt = startedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
