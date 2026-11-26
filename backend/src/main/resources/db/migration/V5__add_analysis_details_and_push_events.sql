ALTER TABLE analyses
    ADD COLUMN details_json TEXT;

CREATE TABLE push_events (
    id BIGSERIAL PRIMARY KEY,
    repository_id BIGINT NOT NULL,
    ref_name VARCHAR(255) NOT NULL,
    before_sha VARCHAR(64),
    after_sha VARCHAR(64) NOT NULL,
    pusher_name VARCHAR(255),
    pusher_email VARCHAR(255),
    commits_count INTEGER NOT NULL DEFAULT 0,
    head_commit_message TEXT,
    commits_json TEXT,
    pushed_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,

    CONSTRAINT fk_push_events_repository
        FOREIGN KEY (repository_id)
        REFERENCES repositories(id)
);

CREATE INDEX idx_push_events_repo_created
    ON push_events (repository_id, created_at DESC);
