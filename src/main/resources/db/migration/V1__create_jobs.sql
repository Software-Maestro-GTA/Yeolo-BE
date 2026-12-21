-- API-JOB-1/2. Flyway는 Hibernate보다 먼저 실행되므로 새 DB에는 테이블도 필요하다.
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

-- 기존에 중복된 RUNNING 행이 있으면 데이터는 그대로 두고 마이그레이션을 실패시킨다.
CREATE UNIQUE INDEX IF NOT EXISTS uq_jobs_running_user_type
    ON jobs (user_id, job_type) WHERE status = 'RUNNING';

-- IF NOT EXISTS는 이름만 비교한다. 기존 수동 DDL의 동명 인덱스가 다른 제약이면 성공으로 기록하지 않는다.
DO $check$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_index
        WHERE indexrelid = 'uq_jobs_running_user_type'::regclass
          AND indrelid = 'jobs'::regclass
          AND indisvalid AND indisunique AND indnkeyatts = 2
          AND pg_get_indexdef(indexrelid, 1, true) = 'user_id'
          AND pg_get_indexdef(indexrelid, 2, true) = 'job_type'
          AND pg_get_expr(indpred, indrelid, true) IN (
              'status::text = ''RUNNING''::text', 'status = ''RUNNING''::text'
          )
    ) THEN
        RAISE EXCEPTION 'Unexpected definition of uq_jobs_running_user_type';
    END IF;
END $check$;

CREATE INDEX IF NOT EXISTS idx_jobs_status_created ON jobs (status, created_at);
CREATE INDEX IF NOT EXISTS idx_jobs_status_updated ON jobs (status, updated_at);
