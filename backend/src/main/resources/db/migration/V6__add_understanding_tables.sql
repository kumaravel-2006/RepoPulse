CREATE TABLE understanding_job (
    id BIGSERIAL PRIMARY KEY,
    analysis_id BIGINT NOT NULL REFERENCES analyses(id) ON DELETE CASCADE,
    status VARCHAR(12) NOT NULL,
    error_code VARCHAR(40),
    error_message VARCHAR(500),
    stats JSONB,
    warnings JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at TIMESTAMPTZ
);

CREATE INDEX idx_uj_analysis ON understanding_job(analysis_id);

CREATE TABLE code_node (
    id BIGSERIAL PRIMARY KEY,
    analysis_id BIGINT NOT NULL REFERENCES analyses(id) ON DELETE CASCADE,
    kind VARCHAR(12) NOT NULL,
    fqn VARCHAR(600) NOT NULL,
    simple_name VARCHAR(200) NOT NULL,
    layer VARCHAR(12),
    module VARCHAR(200),
    owner_id BIGINT REFERENCES code_node(id) ON DELETE CASCADE,
    file_path VARCHAR(600),
    http_method VARCHAR(8),
    http_path VARCHAR(500),
    external_ref VARCHAR(300),
    synthetic BOOLEAN NOT NULL DEFAULT FALSE,
    risk_score NUMERIC(6,2),
    risk_level VARCHAR(8)
);

CREATE UNIQUE INDEX uq_code_node ON code_node(analysis_id, kind, fqn);
CREATE INDEX idx_code_node_analysis ON code_node(analysis_id, kind);

CREATE TABLE code_edge (
    id BIGSERIAL PRIMARY KEY,
    analysis_id BIGINT NOT NULL REFERENCES analyses(id) ON DELETE CASCADE,
    from_id BIGINT NOT NULL REFERENCES code_node(id) ON DELETE CASCADE,
    to_id BIGINT NOT NULL REFERENCES code_node(id) ON DELETE CASCADE,
    type VARCHAR(14) NOT NULL,
    call_order INT,
    label VARCHAR(40)
);

CREATE UNIQUE INDEX uq_code_edge
    ON code_edge(analysis_id, from_id, to_id, type, COALESCE(call_order, -1));
CREATE INDEX idx_code_edge_from ON code_edge(from_id);
CREATE INDEX idx_code_edge_to ON code_edge(to_id);

CREATE TABLE understanding_view (
    id BIGSERIAL PRIMARY KEY,
    analysis_id BIGINT NOT NULL REFERENCES analyses(id) ON DELETE CASCADE,
    view_type VARCHAR(12) NOT NULL,
    view_key VARCHAR(300) NOT NULL,
    payload JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (analysis_id, view_type, view_key)
);
