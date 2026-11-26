package com.repopulse.entity;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "push_events")
public class PushEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "repository_id", nullable = false)
    private GitHubRepository repository;

    @Column(name = "ref_name", nullable = false)
    private String refName;

    @Column(name = "before_sha", length = 64)
    private String beforeSha;

    @Column(name = "after_sha", nullable = false, length = 64)
    private String afterSha;

    @Column(name = "pusher_name")
    private String pusherName;

    @Column(name = "pusher_email")
    private String pusherEmail;

    @Column(name = "commits_count", nullable = false)
    private int commitsCount;

    @Column(name = "head_commit_message")
    private String headCommitMessage;

    @Column(name = "commits_json")
    private String commitsJson;

    @Column(name = "pushed_at")
    private Instant pushedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public PushEvent() {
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

    public String getRefName() {
        return refName;
    }

    public void setRefName(String refName) {
        this.refName = refName;
    }

    public String getBeforeSha() {
        return beforeSha;
    }

    public void setBeforeSha(String beforeSha) {
        this.beforeSha = beforeSha;
    }

    public String getAfterSha() {
        return afterSha;
    }

    public void setAfterSha(String afterSha) {
        this.afterSha = afterSha;
    }

    public String getPusherName() {
        return pusherName;
    }

    public void setPusherName(String pusherName) {
        this.pusherName = pusherName;
    }

    public String getPusherEmail() {
        return pusherEmail;
    }

    public void setPusherEmail(String pusherEmail) {
        this.pusherEmail = pusherEmail;
    }

    public int getCommitsCount() {
        return commitsCount;
    }

    public void setCommitsCount(int commitsCount) {
        this.commitsCount = commitsCount;
    }

    public String getHeadCommitMessage() {
        return headCommitMessage;
    }

    public void setHeadCommitMessage(String headCommitMessage) {
        this.headCommitMessage = headCommitMessage;
    }

    public String getCommitsJson() {
        return commitsJson;
    }

    public void setCommitsJson(String commitsJson) {
        this.commitsJson = commitsJson;
    }

    public Instant getPushedAt() {
        return pushedAt;
    }

    public void setPushedAt(Instant pushedAt) {
        this.pushedAt = pushedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
