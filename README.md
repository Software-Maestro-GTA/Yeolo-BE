# Yeolo-BE
제로터치 초개인화 여행 플랫폼 여로

## Docker로 BE, AI, PostgreSQL 함께 실행

`Yeolo-BE`와 `Yeolo-AI`를 같은 상위 폴더에 두고 Docker Desktop을 시작합니다.
Docker Compose v2.24 이상과 OpenSSL이 필요합니다. `Yeolo-BE`에서 아래 한 줄을 실행합니다.

```bash
bash scripts/dev.sh
```

처음 실행하면 Git에서 제외한 `Yeolo-BE/.env`에 개발용 DB 비밀번호, JWT 서명 키, BE와 AI의
공통 내부 키를 만듭니다. 기존 DB에 다시 접속할 때 필요하므로 이 파일을 보관하세요.
DB와 AI가 준비되면 BE가 시작되고 세 서비스의 상태 검사가 끝날 때까지 기다립니다.
소스가 바뀌면 같은 명령으로 다시 빌드합니다.

| 서비스 | 이 컴퓨터에서 접속 | 상태 확인 |
| --- | --- | --- |
| BE | `http://127.0.0.1:8080` | [헬스체크](http://127.0.0.1:8080/actuator/health) · [국가 목록](http://127.0.0.1:8080/api/locations/countries) |
| AI | [Swagger UI](http://127.0.0.1:8000/docs) | [헬스체크](http://127.0.0.1:8000/healthz) |
| PostgreSQL 17 | `127.0.0.1:5432` (DB와 사용자 모두 `yeolo`) | `docker compose exec db psql -U yeolo -d yeolo` |

모든 포트는 이 컴퓨터에만 열립니다. 충돌하는 포트는 BE의 `.env`에서 `YEOLO_BE_PORT`,
`YEOLO_AI_PORT`, `YEOLO_DB_PORT`로 변경할 수 있습니다. 컨테이너끼리는 `ai:8000`과
`db:5432`를 그대로 사용합니다.

- AI 컨테이너는 `../Yeolo-AI/.env`가 있으면 읽습니다. 실제 코스 생성에는 `GEMINI_API_KEY`,
  `ABTO_CALLING_KEY`, `GOOGLE_MAPS_API_KEY`가 필요하며 외부 API 비용이 발생할 수 있습니다.
  내부 인증 키는 Compose에서 양쪽에 같은 값으로 지정하고 LangSmith 추적은 끕니다.
- 역지오코딩, 환율과 프로필 이미지는 기본적으로 스텁입니다. [로그인 설정](#앱과-웹의-oauth-로그인)과 파트너 키
  (`MY_REAL_TRIP_API_KEY`)는 필요한 경우 BE의 `.env`에 추가합니다. 파트너 API에는 송신 IP 등록도 필요합니다.
- `docker compose ps`로 상태를 확인하고 `docker compose logs -f be ai`로 로그를 봅니다.
- `docker compose stop`으로 중지하고 `docker compose up -d --wait`로 다시 시작합니다.
  PostgreSQL과 AI 코스 이력은 각각 Docker 볼륨에 남습니다. `down -v`는 이 데이터를 삭제합니다.

## Lightsail 운영 환경

[compose.prod.yaml](compose.prod.yaml)은 `yeolo-prod` 전용이다. 로컬은 계속 `bash scripts/dev.sh`를
사용한다. 두 환경의 컨테이너, 네트워크, 데이터 볼륨과 키는 분리된다. 같은 호스트에서 함께
시험할 때는 운영 설정에 `YEOLO_PROD_BE_PORT=18089`처럼 비어 있는 포트를 지정한다.

### 최초 준비

최초 한 번만 관리자가 이 저장소의 운영 Compose와 수신 스크립트를 설치한다. 서버에는 Docker Compose
2.30 이상, SSM 하이브리드 등록과 Parameter Store 읽기 권한이 필요하다. 다음은 세 파일을 같은 구조로
옮긴 뒤 서버의 임시 디렉터리에서 실행한다. 이후 이 파일들을 바꿀 때에도 관리자가 검토 후 갱신한다.

```bash
sudo apt-get install -y --no-install-recommends python3-boto3
sudo install -d -m 0750 /opt/yeolo /opt/yeolo/scripts
sudo install -d -m 0700 /opt/yeolo/env
sudo install -m 0640 compose.prod.yaml /opt/yeolo/
sudo install -m 0640 scripts/deploy.py /opt/yeolo/scripts/
sudo install -m 0750 scripts/deploy.sh /opt/yeolo/scripts/
```

1. 두 저장소에서 [배포 워크플로](#ci와-배포)의 최초 준비가 성공했는지 확인한다.
   자동 준비가 없었다면 각 저장소에서 `prepare`를 실행한다. 두 서비스가 모두 준비돼야 Compose를 실행할 수 있다.
2. 각 저장소의 GitHub `production` 설정을 바탕으로 서버가 환경 파일을 자동 생성한다.
   BE 배포는 공통 키와 BE 설정을, AI 배포는 AI 설정을 관리한다. 이미지 주소는 각 배포가 `env/prod.env`에 갱신한다.
   서버의 `env/*.env`는 root만 읽는다. 서비스별 파일은 raw 형식이므로 값에 따옴표를 덧붙이지 않는다.
   공통 키는 각각 32바이트 난수의 hex 문자열을 권장한다. DB 비밀번호와 내부 키 변경은 DB·두 앱을 함께 조정해야 하므로 자동 교체가 차단된다.
3. 아래 최초 기동 절차에서 DB 복원 여부에 맞는 방법을 선택한다. 이후 자동 배포는 `--no-deps`로 대상만 교체한다.
   기동 실패 시 이전 이미지와 설정으로 해당 서비스만 복구를 시도한다. DB 마이그레이션과 볼륨은 되돌리지 않는다.
   정리할 때 복구용 이미지를 보존한다. 동시 배포는 서버 파일 잠금으로 직렬화된다.

`scripts/release.py`는 두 저장소에 동일하게 유지한다. 각 서비스의 환경 설정과 BE 공통 설정은 각각
4,096바이트 이하의 표준 SecureString이다. SSM 문서의 `Digest`는 이미지 다이제스트, 설정과 단기 자격 증명을 포함한
전체 요청의 SHA-256이다. 요청이 덮어써지면 설치를 중단한다. `docker compose config`는 비밀값을 출력하므로
검증 시 `config --quiet`만 사용한다.

### 실행

스키마가 준비된 서버에서는 다음 한 줄로 세 서비스를 실행한다.

```bash
sudo docker compose --env-file /opt/yeolo/env/prod.env -f /opt/yeolo/compose.prod.yaml up -d --no-build --wait
```

**신규 빈 DB만** 최초 한 번 아래 명령으로 누락된 테이블을 생성한다. 완료되면 위의 일반 실행
명령을 다시 실행해 `validate`로 전환한다. [Flyway](#jobs-테이블과-flyway)는 전체 스키마를 생성하지 않는다.

```bash
sudo env YEOLO_PROD_DDL_AUTO=update docker compose --env-file /opt/yeolo/env/prod.env -f /opt/yeolo/compose.prod.yaml up -d --no-build --wait
```

소스에서 직접 빌드할 때는 `Yeolo-BE`와 `Yeolo-AI`를 나란히 두고 BE 루트에 `env/`를 만든다.
아래 세 파일에 테스트용 값을 `이름=값` 형식으로 적는다. 이미지 이름은 기본값을 사용한다.

| 파일 | 설정 |
| --- | --- |
| `env/prod.env` | `YEOLO_PROD_POSTGRES_PASSWORD`, `YEOLO_PROD_DB_PASSWORD`, `YEOLO_PROD_JWT_SECRET`, `YEOLO_PROD_INTERNAL_KEY` |
| `env/be.env` | [BE 배포 워크플로](.github/workflows/deploy-production.yml)의 `APP_` 항목에서 맨 앞 `APP_`만 제거한 이름 |
| `env/ai.env` | Yeolo-AI의 `.github/workflows/deploy-production.yml`에서 같은 방식으로 확인한 이름 |

예를 들어 `APP_GOOGLE_MAPS_API_KEY`는 `GOOGLE_MAPS_API_KEY`로 작성한다. BE 루트에서 아래 명령을 실행한다.
이 경우에도 빈 DB 최초 기동에만 명령 앞에 `YEOLO_PROD_DDL_AUTO=update`를 붙인다.

```bash
docker compose --env-file env/prod.env -f compose.prod.yaml up -d --build --wait
```

기존 데이터 이전 시에는 백업 후 `up -d --wait db`로 DB만 먼저 띄우고 앱 역할 `yeolo`가
테이블을 소유하도록 복원한다. 이전 DB에 `update`를 적용하지 않는다. 초기 역할 생성과 암호
설정은 빈 PostgreSQL 볼륨에서만 실행되므로 비밀번호 변경 시 DB 역할도 함께 갱신한다.

### 확인 및 중지

```bash
sudo docker compose --env-file /opt/yeolo/env/prod.env -f /opt/yeolo/compose.prod.yaml ps
curl -fsS http://127.0.0.1:8080/actuator/health
```

세 서비스가 모두 `healthy`이고 BE가 `UP`인지 확인한다. Cloudflare Tunnel은 호스트의
`127.0.0.1:8080`으로 연결하고 AI와 DB의 포트는 공개하지 않는다.

서비스를 중지할 때만 아래 명령을 사용한다. `down -v`는 PostgreSQL과 AI 코스 이력 볼륨까지 삭제한다.

```bash
sudo docker compose --env-file /opt/yeolo/env/prod.env -f /opt/yeolo/compose.prod.yaml stop
```

## Docker 없이 BE만 로컬 실행

JDK 25 LTS의 최신 보안 패치 버전(최소 25.0.5.1)을 설치하고 `JAVA_HOME` 또는 `PATH`에 설정합니다. Gradle은 저장소의 Wrapper를 사용하며 첫 실행에서 필요한 배포본과 의존성을 내려받습니다. 작업 지침과 검증 범위는 [개발 하네스](.agents/AGENTS.md)를 참고합니다.

macOS에서 Homebrew로 설치한 JDK를 사용한다면 `export JAVA_HOME="$(brew --prefix openjdk@25)/libexec/openjdk.jdk/Contents/Home"`을 실행합니다.

```bash
bash .agents/hooks/preflight.sh
bash .agents/hooks/test.sh
bash .agents/hooks/test.sh --tests 'com.soma.yeolo.YeoloApplicationTests'
```

테스트에는 PostgreSQL 서버나 외부 API 자격 증명이 필요하지 않습니다. 로컬 앱을 실행할 때는 PostgreSQL에 `yeolo` 데이터베이스를 준비하고, 다음 명령으로 기존 설정을 보존하면서 로컬 프로파일을 준비합니다.

```bash
mkdir -p config
cp -n src/main/resources/application-local.properties.example config/application-local.properties
```

`config/application-local.properties`에 로컬 DB 접속 정보와 32바이트 이상의 JWT 키를 설정합니다. 기존 설정이 `src/main/resources/`에 있다면 내용을 새 경로로 옮깁니다. Gradle 테스트는 테스트 클래스패스의 설정과 H2를 사용합니다. 역지오코딩·환율·프로필 이미지에 스텁을 쓰려면 다음과 같이 실행합니다. 코스 생성과 취향 분석에는 AI 서버가 필요합니다.

```bash
EXCHANGE_RATE_PROVIDER=stub PROFILE_IMAGE_PROVIDER=stub \
  ./gradlew bootRun --args='--spring.profiles.active=local --geocode.provider=stub'
```

기본 포트에서 기동한 뒤 `curl -fsS http://localhost:8080/actuator/health/readiness`로 상태를 확인할 수 있습니다.

## 앱 최소 지원 버전

BE 환경변수로 플랫폼별 최소 버전을 설정합니다. 기본값은 두 플랫폼 모두 `1.3.0`입니다.

```dotenv
APP_MIN_VERSION_IOS=1.3.0
APP_MIN_VERSION_ANDROID=1.3.0
```

각 스토어에서 새 버전을 설치할 수 있게 된 뒤 해당 플랫폼의 기준을 올리고 BE를 재시작하세요.
Docker Compose는 환경변수를 반영하도록 BE 컨테이너를 다시 생성합니다. 설정에 잘못된 버전 형식을 쓰면 기동에 실패합니다.

- 앱은 `X-Client-Platform`에 `ios` 또는 `android`, `X-App-Version`에 설치된 버전을 보냅니다. 세 부분을 숫자로 비교합니다. 기본 설정에서 `1.2.1`은 차단하고 `1.3.0`과 `1.10.0`은 허용합니다.
- 앱 버전이 누락되거나 `숫자.숫자.숫자` 형식이 아니거나 기준보다 낮으면 인증, 갱신 및 SSE 연결 전에 HTTP 426과 `{"status":426,"message":"최신 버전으로 업데이트해주세요.","data":null}`을 반환합니다. 세션은 유지합니다.
- 웹, 공개 공유 링크 미리보기, 프로필 이미지 조회, OPTIONS 요청은 제외합니다. 공유 링크 수락은 검사합니다.
- 플랫폼 없이 버전만 보내는 이전 앱에는 두 기준 중 낮은 버전을 적용합니다. 두 헤더가 모두 없으면 버전 검사를 생략합니다. 로그인에는 플랫폼 헤더가 필요합니다. 버전 헤더는 클라이언트가 제공하므로 인증이나 권한 확인에 사용하지 않습니다.

## 세션 종료 사유

보호 요청과 토큰 재발급의 HTTP 401은 확인 가능한 사유를 `data.code`에 담습니다.

| 코드 | 조건 | 클라이언트 처리 |
| --- | --- | --- |
| `ACCESS_TOKEN_EXPIRED` | 서명과 용도를 확인한 Access Token 만료 | 세션별 한 번만 갱신하고 원래 요청을 재시도 |
| `SESSION_REVOKED` | 유효한 토큰의 로그인 세션이 종료됨 | 해당 세션 종료 |
| `ACCOUNT_WITHDRAWN` | 검증한 토큰의 소유자가 탈퇴함 | 해당 세션 종료 |
| `INVALID_REFRESH_TOKEN` | 갱신 토큰 누락, 만료, 무효 또는 재사용 | 해당 세션 종료 |

보호 요청에서 토큰이 없거나 서명·용도·종료 사유를 확인하지 못하면 `data`는 `null`입니다.
로그인에서 발생한 OAuth 오류에도 계정 상태를 표시하지 않습니다.

## 앱과 웹의 OAuth 로그인

[Notion GTA 인증 명세](https://app.notion.com/p/3911d7341cda808c812deeeb162ac88d)에 맞춰 Google·Apple 로그인에
`X-Client-Platform`을 보냅니다. 허용 값은 소문자 `ios`, `android`, `web`입니다. 모바일 브라우저도 `web`입니다.
로그인 요청에 값이 없거나 올바르지 않으면 400입니다. 앱만 `X-App-Version`을 전송합니다.

BE의 환경변수 또는 [로컬 설정 예시](src/main/resources/application-local.properties.example)를 사용하세요.
허용 목록에는 플랫폼별로 요청의 `redirectUri` 전체를 등록합니다. 여러 주소는 쉼표로 구분합니다.
경로나 끝의 슬래시까지 일치해야 하며 목록이 비어 있거나 불일치하면 외부 호출 전에 400으로 거절합니다.

| 제공자 | 앱 | 웹 |
| --- | --- | --- |
| Google | `GOOGLE_IOS_REDIRECT_URIS`, `GOOGLE_ANDROID_REDIRECT_URIS` | `GOOGLE_WEB_REDIRECT_URIS` |
| Apple | `APPLE_IOS_REDIRECT_URIS`, `APPLE_ANDROID_REDIRECT_URIS` | `APPLE_WEB_REDIRECT_URIS` |

- Google은 공통 서버용 `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`을 사용합니다. 개별 앱 목록을 설정하지 않은 경우에만 기존 `GOOGLE_REDIRECT_URI`를 앱에 사용합니다.
- Apple은 앱에 `APPLE_CLIENT_ID`(App ID), 웹에 연결된 `APPLE_SERVICES_ID`를 사용합니다. 인가 코드 교환에는 `APPLE_TEAM_ID`, `APPLE_KEY_ID`, `APPLE_PRIVATE_KEY`(.p8)도 필요합니다. 앱의 `EXPO_PUBLIC_REDIRECT_URI`가 Google과 같아도 Apple 목록에 따로 등록하세요.
- 웹은 Google에 `https://<웹 도메인>/api/session/google/callback`, Apple에 `https://<웹 도메인>/api/session/apple/callback`을 등록하고 BE 목록에도 같은 값을 넣습니다. Google 로컬 개발은 `http://localhost:3000/api/session/google/callback`도 허용 목록에 넣을 수 있습니다. Next.js에서 콜백의 `state`를 검증한 뒤 인가 코드와 리디렉션 URI를 BE에 보냅니다.

**전환 순서** — FE의 플랫폼 헤더와 제공자별 설정을 먼저 준비하고, 기존 BE 인스턴스를 모두 중지한 뒤 새 BE를 시작합니다.
[Flyway V2](src/main/resources/db/migration/V2__independent_login_sessions.sql)가 사용자별 단일 세션 제약을 해제하고
플랫폼 정보가 없는 기존 세션을 폐기합니다. 이전 토큰에는 `sid`가 없어 사용자는 한 번 다시 로그인해야 합니다.
구버전 BE는 세션 폐기를 확인하지 않으므로 신구 버전을 동시에 운영하지 마세요.

## jobs 테이블과 Flyway

PostgreSQL에서 BE를 기동하면 Hibernate 초기화 전에 [Flyway V1](src/main/resources/db/migration/V1__create_jobs.sql)이
`jobs` 테이블과 인덱스를 준비합니다. `uq_jobs_running_user_type`은 `RUNNING` 행에만 적용됩니다.
한 사용자가 코스 생성과 취향 분석을 한 건씩 동시에 실행할 수 있고, 종료된 작업은 새 작업을 막지 않습니다.

- 빈 DB에서는 V1부터 실행합니다. 기존 테이블이 있고 Flyway 이력이 없는 DB는 버전 0을 기록한 뒤 V1과 V2를 순서대로 적용합니다.
  최초 기동 전 연결할 DB·스키마와 테이블 및 인덱스 생성 권한을 확인하세요.
- 재기동 시에는 `flyway_schema_history`의 적용 이력과 체크섬을 검사합니다. 적용한 SQL은 유지하고 후속 변경은 V3부터 새 파일에 작성합니다.
- V1은 `jobs`, V2는 `refresh_tokens`를 관리합니다. 다른 테이블은 로컬에서는 Hibernate `update`로 생성합니다.
  `JPA_DDL_AUTO=validate`인 환경은 나머지 테이블을 미리 준비해야 합니다.

기존에 같은 사용자와 작업 종류에 `RUNNING` 행이 여러 건이거나 동명 인덱스의 정의가 다르면 기동이 중단됩니다.
마이그레이션은 작업을 삭제하거나 상태를 바꾸지 않습니다. 아래 쿼리로 충돌을 확인하고 실제 작업 상태와 인덱스 정의를 점검한 뒤 재시작합니다.

```sql
SELECT user_id, job_type, count(*)
FROM jobs WHERE status = 'RUNNING'
GROUP BY user_id, job_type HAVING count(*) > 1;

SELECT indexdef FROM pg_indexes
WHERE schemaname = current_schema() AND tablename = 'jobs' AND indexname = 'uq_jobs_running_user_type';
```

H2 단위 테스트에서는 PostgreSQL 전용 SQL을 실행하지 않습니다. 다음 통합 검사는 네트워크가 격리된 일회용
PostgreSQL 17과 BE 컨테이너로 신규 생성, 재기동, 기존 작업 보존, 중복 거절, 인덱스 충돌과 다중 세션 전환을 확인합니다.

```bash
docker build -t yeolo-be-jobs-test .
bash scripts/test-jobs-migration.sh yeolo-be-jobs-test
```

## 프로필 사진용 OCI Object Storage

기본값 `PROFILE_IMAGE_PROVIDER=stub`은 가상 URL만 반환하므로 실제 사진은 열리지 않습니다.
실제 저장에는 도시 사진과 분리된 **비공개 Standard 버킷**을 준비합니다. [객체 버전 관리](https://docs.oracle.com/en-us/iaas/Content/Object/Tasks/usingversioning.htm)는
`Disabled`로 두고 삭제를 제한하는 보존 규칙과 현재 사진까지 삭제하는 일괄 만료 규칙은 두지 않습니다.
BE는 기동 시와 탈퇴 처리 시 공개 여부 및 버전 관리 상태를 검사합니다.

OCI Compute에서는 인스턴스를 동적 그룹에 등록합니다. 해당 버킷에만
[`BUCKET_READ`, `OBJECT_INSPECT`, `OBJECT_CREATE`, `OBJECT_READ`, `OBJECT_DELETE` 권한](https://docs.oracle.com/en-us/iaas/Content/Identity/Reference/objectstoragepolicyreference.htm)을 부여합니다.
다음 예시에서 네임스페이스, 버킷, 리전, BE 외부 주소를 환경에 맞게 바꿉니다.

```dotenv
PROFILE_IMAGE_PROVIDER=oci
PROFILE_IMAGE_OCI_AUTH=instance-principal
PROFILE_IMAGE_OCI_NAMESPACE=your-namespace
PROFILE_IMAGE_OCI_BUCKET=yeolo-profiles
PROFILE_IMAGE_OCI_REGION=ap-seoul-1
PROFILE_IMAGE_BASE_URL=https://api.example.com
PROFILE_IMAGE_KEY_PREFIX=profile-images
```

- `PROFILE_IMAGE_BASE_URL`은 앱에서 접근 가능한 BE 주소입니다. 경로와 쿼리는 제외합니다.
  사진당 기본 한도는 5 MiB이고 JPEG, PNG, WebP를 받습니다.
- OCI에는 `profile-images/{userId}/{uuid}.{확장자}`로 저장합니다. DB에는 BE가 제공하는
  `/api/profile-images/{userId}/{파일명}`의 전체 URL을 저장합니다. 서비스 시작 후 주소, 버킷 또는 접두사를
  바꿀 때는 기존 URL과 객체도 함께 이전해야 합니다. 기존 외부 URL은 자동 변환되지 않습니다.
- 로그인 전 초대 미리보기를 위해 현재 사진은 URL을 아는 사람이 조회할 수 있습니다.
  교체된 사진은 즉시 조회가 차단되며 회원 탈퇴 시 해당 사용자의 이전 사진까지 삭제합니다.
  삭제 실패 시 탈퇴도 실패합니다. 도시 사진의 `LOCATION_IMAGE_BASE_URL`은 별개입니다.

### 로컬에서 실제 OCI 연동 확인

테스트 전용 버킷과 API 키를 사용합니다. 직접 실행 시 `PROFILE_IMAGE_OCI_AUTH=config-file`로 바꾸고
기본 `~/.oci/config` 또는 `PROFILE_IMAGE_OCI_CONFIG_FILE` 경로를 사용합니다.
`PROFILE_IMAGE_OCI_CONFIG_PROFILE`은 기본 `DEFAULT`입니다.

Docker에서는 위 버킷 정보와 외부 주소를 `.env`에 설정하고 저장소 밖에 전용 디렉터리를 만듭니다.
이 디렉터리에는 테스트용 `config`와 `key.pem`만 두고 `config`의 `key_file`을
`/run/yeolo-oci/key.pem`으로 지정합니다. 아래 설정은 해당 디렉터리를 읽기 전용으로 연결하고
`config-file` 인증을 선택합니다. 개인 키 내용은 환경 변수나 이미지에 넣지 않습니다.

```bash
YEOLO_OCI_CONFIG_DIR="$HOME/.yeolo-oci" docker compose -f compose.yaml -f compose.oci.yaml up -d --build --wait be
```

## 코스 상세의 일차별 지도 설정 (선택)

Google Cloud에서 [Maps Static API](https://developers.google.com/maps/documentation/maps-static/start)를 활성화합니다.
Docker는 `Yeolo-BE/.env`에, 직접 실행할 때는 BE 환경변수에, 배포할 때는 GitHub의 `production` 환경 Secrets에 두 값을 설정합니다.

- `GOOGLE_STATIC_MAPS_API_KEY`는 지도 URL에 공개됩니다. Maps Static API만 허용하는 전용 키를 발급하고
  서명 없는 요청 할당량을 0으로 설정합니다. 역지오코딩용 `GOOGLE_MAPS_API_KEY`는 재사용하지 않습니다.
- `GOOGLE_STATIC_MAPS_SIGNING_SECRET`은 같은 프로젝트의 [URL 서명 비밀키](https://developers.google.com/maps/documentation/maps-static/digital-signature)입니다.
  BE에서만 사용하고 앱, 저장소, 응답, 로그에 노출하지 않습니다.

설정을 바꾸면 Docker는 `bash scripts/dev.sh`로 다시 시작하고, 직접 실행 중인 BE는 재시작합니다.
기존 코스도 다시 조회하면 지도가 적용됩니다. 일차별 지도에서 공항(`AIRPORT`, `공항`)은 제외하고 나머지 장소는 일정의 방문 번호를 유지합니다.
공항만 있는 날은 지도를 생략합니다. BE는 공항을 제외한 최대 15개 장소의 `placeId`로 URL을 만들고
이미지와 URL은 코스에 저장하지 않습니다. 설정이 누락되거나 URL을 구성할 수 없는 날은 `mapImageUrl`이 `null`입니다.
앱에서 이미지 요청에 실패해도 일정은 유지되고 Google 지도 링크를 사용할 수 있습니다. 이미지 요청 시 비용이 발생할 수 있습니다.

## 명세 조회

처음 작업할 때 저장소에 고정된 Yeolo-SPEC 버전을 체크아웃합니다. 기능별 문서는 [BE 명세 인덱스](docs/spec-index.md)에서 찾을 수 있습니다.

```bash
git submodule update --init -- .agents/Yeolo-SPEC
```

## CI와 배포

[Validate](.github/workflows/validate.yml)는 PR을 열거나 업데이트할 때, `dev` 또는 `main`에 푸시할 때 실행됩니다. GitHub Actions에서 수동으로 검증할 수도 있습니다.

[Deploy production](.github/workflows/deploy-production.yml)은 `main` 푸시에서 실행됩니다.
GitHub API로 해당 커밋이 같은 저장소의 `dev` → `main` PR 머지 결과인지 확인합니다.
일치할 때만 병합 결과를 다시 검증하고 Linux amd64 이미지를 GHCR에 올립니다. 서울 Lightsail의 `be`만 이미지
다이제스트로 교체합니다. dev 푸시, main 직접 푸시, 다른 브랜치의 PR과 미병합 종료는 자동 배포하지 않습니다.

GitHub **Actions → Deploy production → Run workflow**에서 `main`을 선택합니다.

- `check`는 OIDC와 SSM 문서의 Docker·터널 상태를 확인합니다. 이미지와 설정은 변경하지 않습니다.
- `prepare`는 해당 컨테이너가 없는 최초 설치에서 이미지와 환경 파일만 준비합니다. 자동 배포에서도 DB와 대상 컨테이너가 모두 없으면 준비만 하고 안내를 남깁니다.
- `deploy`는 현재 main을 다시 빌드하고 GitHub `production` 변경값을 반영합니다. DB가 healthy여야 하고 BE는 AI 상태도 확인합니다. 환경 변수만 바꿔도 이 모드로 반영할 수 있습니다.

환경별 AWS 역할과 전용 SSM 문서는 GitHub `production`에서 관리합니다. 이미지 게시와 배포 권한은 분리됩니다.
GHCR 패키지 생성과 해당 저장소의 Actions 읽기·쓰기가 허용돼야 합니다. 배포 작업의 단기 읽기 토큰과
설정은 SSM SecureString으로 전달합니다. 개인 토큰이나 AWS 장기 액세스 키를 등록할 필요가 없습니다.
실행 실패 시 Actions에 표시된 명령 ID로 서울 리전의 Systems Manager → Run Command에서 확인합니다.
