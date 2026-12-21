#!/usr/bin/env bash
# docker compose build be 후 실행. 로컬 DB와 포트를 공유하지 않는 일회용 PostgreSQL에서 실제 앱을 기동한다.
set -euo pipefail

image=${1:-yeolo-local-be}
db=
be=
stop_be() {
  if [[ -n "$be" ]]; then
    docker rm -f "$be" >/dev/null
    be=
  fi
}
cleanup() {
  stop_be || true
  if [[ -n "$db" ]]; then docker rm -fv "$db" >/dev/null; fi
}
trap cleanup EXIT
trap 'exit 130' INT TERM

sql() {
  docker exec -i "$db" psql -XqAt -v ON_ERROR_STOP=1 -U postgres -d "$@"
}

start_be() {
  local database=$1 expected=${2:-ready} ddl=${3:-update} state=
  be=$(docker run -d --pull=never --network "container:$db" \
    -e DB_URL="jdbc:postgresql://127.0.0.1:5432/$database" -e DB_USERNAME=postgres \
    -e JWT_SECRET=isolated-jobs-migration-test-only-000000 -e INTERNAL_API_KEY=test \
    -e LOCATION_SEED_ENABLED=true -e JOBS_POSTGRES_NOTIFY=false -e JPA_DDL_AUTO="$ddl" \
    -e GEOCODE_PROVIDER=stub -e EXCHANGE_RATE_PROVIDER=stub "$image")
  for ((i=0; i<90; i++)); do
    if [[ $(docker inspect -f '{{.State.Running}}' "$be") == false ]]; then
      if [[ $(docker inspect -f '{{.State.ExitCode}}' "$be") != 0 ]]; then
        if docker logs "$be" 2>&1 | grep -F '23505' >/dev/null; then
          state=duplicate
        elif docker logs "$be" 2>&1 | grep -F 'Unexpected definition of uq_jobs_running_user_type' >/dev/null; then
          state=wrong_index
        fi
      fi
      break
    fi
    if docker exec "$be" bash -ec '
      exec 3<>/dev/tcp/127.0.0.1/8080
      printf "GET /actuator/health/readiness HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n" >&3
      grep -q "^HTTP/1[.]1 200 " <&3
    ' 2>/dev/null; then
      state=ready
      break
    fi
    sleep 1
  done
  if [[ "$state" != "$expected" ]]; then
    echo "Unexpected startup result for $database (expected $expected)" >&2
    docker logs --tail 80 "$be" >&2
    exit 1
  fi
  stop_be
}

verify_migrations() {
  sql "$1" <<'SQL'
BEGIN;
DO $test$
DECLARE
    owner_id uuid := gen_random_uuid();
    failed_index text;
BEGIN
    IF (SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success) <> 1 THEN
        RAISE EXCEPTION 'Expected a single successful V1 migration';
    END IF;
    IF (SELECT count(*) FROM flyway_schema_history WHERE version = '2' AND success) <> 1 THEN
        RAISE EXCEPTION 'Expected a single successful V2 migration';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM countries n JOIN cities c ON c.country_id = n.country_id
        WHERE n.country_id = 'TW' AND n.name_ko = '대만' AND c.name_ko = '타이베이'
    ) THEN
        RAISE EXCEPTION 'Expected Taiwan and Taipei after seeding';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_index WHERE indrelid = 'refresh_tokens'::regclass
          AND indisvalid AND NOT indisunique AND indnkeyatts = 1 AND indpred IS NULL
          AND pg_get_indexdef(indexrelid, 1, true) = 'user_id'
    ) THEN
        RAISE EXCEPTION 'Missing non-unique index on refresh_tokens.user_id';
    END IF;
    INSERT INTO refresh_tokens (id, user_id, platform, token_hash, expires_at, created_at, updated_at)
    SELECT gen_random_uuid(), owner_id, platform, repeat(digit, 64), now() + interval '14 days', now(), now()
    FROM (VALUES ('ios', 'a'), ('ios', 'b'), ('android', 'c'), ('web', 'd')) AS sessions(platform, digit);
    IF (SELECT count(*) FROM refresh_tokens WHERE user_id = owner_id) <> 4 THEN
        RAISE EXCEPTION 'Expected independent sessions for one user';
    END IF;
    BEGIN
        UPDATE refresh_tokens SET platform = 'unknown' WHERE user_id = owner_id;
        RAISE EXCEPTION 'Invalid platform accepted';
    EXCEPTION WHEN check_violation THEN NULL;
    END;
    BEGIN
        UPDATE refresh_tokens SET platform = NULL WHERE user_id = owner_id;
        RAISE EXCEPTION 'Missing platform accepted';
    EXCEPTION WHEN not_null_violation THEN NULL;
    END;
    INSERT INTO jobs (user_id, job_id, job_type, status, request_hash, created_at, updated_at)
    SELECT uid, gen_random_uuid(), kind, state, repeat('a', 64), now(), now()
    FROM (VALUES
        (owner_id, 'COURSE_GENERATION', 'RUNNING'),
        (owner_id, 'TASTE_ANALYSIS', 'RUNNING'),
        (gen_random_uuid(), 'COURSE_GENERATION', 'RUNNING'),
        (owner_id, 'COURSE_GENERATION', 'COMPLETED'),
        (owner_id, 'COURSE_GENERATION', 'FAILED')
    ) AS cases(uid, kind, state);
    BEGIN
        INSERT INTO jobs (user_id, job_id, job_type, status, request_hash, created_at, updated_at)
        VALUES (owner_id, gen_random_uuid(), 'COURSE_GENERATION', 'RUNNING', repeat('b', 64), now(), now());
        RAISE EXCEPTION 'A second RUNNING course job was accepted';
    EXCEPTION WHEN SQLSTATE '23505' THEN
        GET STACKED DIAGNOSTICS failed_index = CONSTRAINT_NAME;
        IF failed_index IS DISTINCT FROM 'uq_jobs_running_user_type' THEN RAISE; END IF;
    END;
END $test$;
ROLLBACK;
SQL
}

# 신뢰 인증은 외부 네트워크가 없는 이 컨테이너와 테스트 앱 사이에서만 사용한다.
docker image inspect "$image" >/dev/null
db=$(docker run -d --network none -e POSTGRES_HOST_AUTH_METHOD=trust postgres:17-bookworm)
for ((i=0; i<45; i++)); do
  if docker exec "$db" pg_isready -q -h 127.0.0.1 -U postgres; then break; fi
  sleep 1
done

start_be postgres
verify_migrations postgres
sql postgres <<'SQL'
INSERT INTO refresh_tokens (id, user_id, platform, token_hash, expires_at, created_at, updated_at)
VALUES (gen_random_uuid(), gen_random_uuid(), 'web', repeat('e', 64), now() + interval '14 days', now(), now());
SQL
installed=$(sql postgres -c "SELECT installed_on FROM flyway_schema_history WHERE version IN ('1','2') ORDER BY version")
start_be postgres ready validate
verify_migrations postgres
[[ $(sql postgres -c "SELECT installed_on FROM flyway_schema_history WHERE version IN ('1','2') ORDER BY version") == "$installed" ]]
[[ $(sql postgres -c "SELECT count(*) FROM refresh_tokens WHERE platform='web' AND token_hash=repeat('e',64)") == 1 ]]
echo 'PASS fresh schema, validation and session preservation on restart'

# Hibernate가 이미 만든 jobs 테이블에 Flyway 이력과 부분 인덱스가 없는 상황.
sql postgres -c 'CREATE DATABASE legacy'
sql legacy <<'SQL'
CREATE TABLE jobs (
    user_id uuid NOT NULL, job_id uuid NOT NULL, job_type varchar(255) NOT NULL,
    status varchar(255) NOT NULL, request_hash varchar(64) NOT NULL, last_event jsonb,
    created_at timestamptz NOT NULL, updated_at timestamptz NOT NULL, PRIMARY KEY (user_id, job_id)
);
INSERT INTO jobs VALUES (gen_random_uuid(), gen_random_uuid(), 'TASTE_ANALYSIS', 'RUNNING',
    repeat('c', 64), NULL, now(), now());
CREATE TABLE refresh_tokens (
    id uuid PRIMARY KEY, user_id uuid NOT NULL, token_hash varchar(255) NOT NULL,
    expires_at timestamptz NOT NULL, created_at timestamptz NOT NULL, updated_at timestamptz NOT NULL,
    CONSTRAINT uk_refresh_tokens_user_id UNIQUE (user_id)
);
INSERT INTO refresh_tokens VALUES (gen_random_uuid(), gen_random_uuid(), repeat('f', 64),
    now() + interval '14 days', now(), now());
SQL
sql postgres -c 'CREATE DATABASE duplicates TEMPLATE legacy'
sql postgres -c 'CREATE DATABASE manual TEMPLATE legacy'
start_be legacy
verify_migrations legacy
[[ $(sql legacy -c "SELECT count(*) FROM flyway_schema_history WHERE type='BASELINE' AND version='0' AND success") == 1 ]]
[[ $(sql legacy -c "SELECT count(*) FROM jobs WHERE status='RUNNING' AND request_hash=repeat('c', 64)") == 1 ]]
[[ $(sql legacy -c 'SELECT count(*) FROM refresh_tokens') == 0 ]]
echo 'PASS existing jobs preserved, pre-sid sessions revoked and legacy constraint removed'

sql duplicates -c 'INSERT INTO jobs SELECT user_id, gen_random_uuid(), job_type, status, request_hash, last_event, created_at, updated_at FROM jobs'
start_be duplicates duplicate
[[ $(sql duplicates -c "SELECT count(*) FROM jobs WHERE status='RUNNING'") == 2 ]]
echo 'PASS duplicate jobs blocked migration without data loss'

# 같은 이름만 가진 인덱스는 거부하고, 기존에 올바른 제약을 수동 적용한 DB는 그대로 수용한다.
sql manual <<'SQL'
CREATE INDEX uq_jobs_running_user_type ON jobs (user_id, job_type);
ALTER TABLE refresh_tokens DROP CONSTRAINT uk_refresh_tokens_user_id;
CREATE UNIQUE INDEX manual_unique_user ON refresh_tokens (user_id);
SQL
start_be manual wrong_index
sql manual <<'SQL'
DROP INDEX uq_jobs_running_user_type;
CREATE UNIQUE INDEX uq_jobs_running_user_type ON jobs (user_id, job_type) WHERE status = 'RUNNING';
SQL
start_be manual
verify_migrations manual
echo 'PASS conflicting jobs index rejected, valid index accepted and standalone unique user index removed'
