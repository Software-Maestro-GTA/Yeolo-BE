-- API-AUTH-1~5. 로그인마다 세션을 하나 만들고 id를 Access/Refresh Token의 sid로 쓴다.
CREATE TABLE IF NOT EXISTS refresh_tokens (
    id          UUID PRIMARY KEY,
    user_id     UUID NOT NULL,
    token_hash  VARCHAR(255) NOT NULL,
    expires_at  TIMESTAMPTZ NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL,
    updated_at  TIMESTAMPTZ NOT NULL
);

-- 기존 토큰은 sid가 없고 발급 플랫폼도 복구할 수 없어 전환 시 한 번 재로그인한다.
ALTER TABLE refresh_tokens ADD COLUMN IF NOT EXISTS platform VARCHAR(16);
DELETE FROM refresh_tokens WHERE platform IS NULL;
ALTER TABLE refresh_tokens
    ALTER COLUMN platform SET NOT NULL,
    ADD CONSTRAINT ck_refresh_tokens_platform CHECK (platform IN ('ios', 'android', 'web'));

-- Hibernate의 uk_refresh_tokens_user_id와 수동 생성한 동등한 유일 인덱스를 모두 지원한다.
-- 이름이 달라도 이 테이블의 user_id 단일 키에 걸린 전체 행 유일성만 해제한다.
DO $sessions$
DECLARE
    legacy RECORD;
BEGIN
    FOR legacy IN
        SELECT i.indexrelid::regclass AS index_name, c.conname
        FROM pg_index i
        JOIN pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = i.indkey[0]
        LEFT JOIN pg_constraint c ON c.conindid = i.indexrelid AND c.conrelid = i.indrelid AND c.contype = 'u'
        WHERE i.indrelid = 'refresh_tokens'::regclass
          AND i.indisunique AND NOT i.indisprimary AND i.indpred IS NULL
          AND i.indnkeyatts = 1 AND a.attname = 'user_id'
    LOOP
        IF legacy.conname IS NULL THEN
            EXECUTE format('DROP INDEX %s', legacy.index_name);
        ELSE
            EXECUTE format('ALTER TABLE refresh_tokens DROP CONSTRAINT %I', legacy.conname);
        END IF;
    END LOOP;
END $sessions$;

CREATE INDEX IF NOT EXISTS idx_refresh_tokens_user_id ON refresh_tokens (user_id);
CREATE INDEX IF NOT EXISTS idx_refresh_tokens_expires_at ON refresh_tokens (expires_at);
