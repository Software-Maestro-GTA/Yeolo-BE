-- API-JOB-1, API-JOB-2. dev·prod 공통으로 적용한다.
-- ddl-auto=update도 RUNNING 조건부 유일 인덱스는 생성하지 않는다.
CREATE TABLE IF NOT EXISTS jobs (
    user_id       UUID NOT NULL,
    job_id        UUID NOT NULL,
    job_type      VARCHAR(255) NOT NULL,
    status        VARCHAR(255) NOT NULL,
    request_hash  VARCHAR(64) NOT NULL,
    last_event    JSONB,
    created_at    TIMESTAMPTZ NOT NULL,
    updated_at    TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (user_id, job_id),
    CHECK (job_type IN ('COURSE_GENERATION', 'TASTE_ANALYSIS')),
    CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_jobs_running_user_type
    ON jobs (user_id, job_type) WHERE status = 'RUNNING';
CREATE INDEX IF NOT EXISTS idx_jobs_status_created ON jobs (status, created_at);
CREATE INDEX IF NOT EXISTS idx_jobs_status_updated ON jobs (status, updated_at);
