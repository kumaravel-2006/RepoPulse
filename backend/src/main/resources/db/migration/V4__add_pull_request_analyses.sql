ALTER TABLE users
    ADD COLUMN github_access_token VARCHAR(500);

CREATE TABLE pull_request_analyses (
    id BIGSERIAL PRIMARY KEY,
    repository_id BIGINT NOT NULL,
    pr_number INTEGER NOT NULL,
    pr_title VARCHAR(500),
    head_sha VARCHAR(64) NOT NULL,
    base_sha VARCHAR(64),
    head_ref VARCHAR(255),
    base_ref VARCHAR(255),
    status VARCHAR(50) NOT NULL,
    changed_files_count INTEGER NOT NULL DEFAULT 0,
    analyzed_java_files_count INTEGER NOT NULL DEFAULT 0,
    total_additions INTEGER NOT NULL DEFAULT 0,
    total_deletions INTEGER NOT NULL DEFAULT 0,
    total_code_smells INTEGER NOT NULL DEFAULT 0,
    complex_methods_count INTEGER NOT NULL DEFAULT 0,
    max_method_complexity INTEGER NOT NULL DEFAULT 0,
    risk_score DECIMAL(5,2),
    risk_level VARCHAR(20),
    risk_explanation TEXT,
    comment_url VARCHAR(500),
    error_message TEXT,
    started_at TIMESTAMP WITH TIME ZONE,
    completed_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,

    CONSTRAINT fk_pr_analyses_repository
        FOREIGN KEY (repository_id)
        REFERENCES repositories(id)
);

CREATE INDEX idx_pr_analyses_repo_pr_head
    ON pull_request_analyses (repository_id, pr_number, head_sha);
