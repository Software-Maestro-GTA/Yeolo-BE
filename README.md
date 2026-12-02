# Yeolo-BE
제로터치 초개인화 여행 플랫폼 여로

## 로컬 개발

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

`config/application-local.properties`에 로컬 DB 접속 정보와 32바이트 이상의 JWT 키를 설정합니다. 기존 설정이 `src/main/resources/`에 있다면 내용을 새 경로로 옮깁니다. Gradle 테스트는 테스트 클래스패스의 설정과 H2를 사용합니다. 코스 생성·역지오코딩·환율·프로필 이미지에 스텁을 쓰려면 다음과 같이 실행합니다. 성향 분석 등 실제 연동을 확인하는 기능에는 각 서비스의 로컬 설정이 필요합니다.

```bash
AI_COURSE_PROVIDER=stub EXCHANGE_RATE_PROVIDER=stub PROFILE_IMAGE_PROVIDER=stub \
  ./gradlew bootRun --args='--spring.profiles.active=local --geocode.provider=stub'
```

기본 포트에서 기동한 뒤 `curl -fsS http://localhost:8080/actuator/health/readiness`로 상태를 확인할 수 있습니다.

## 명세 조회

처음 작업할 때 저장소에 고정된 Yeolo-SPEC 버전을 체크아웃합니다. 기능별 문서는 [BE 명세 인덱스](docs/spec-index.md)에서 찾을 수 있습니다.

```bash
git submodule update --init -- .agents/Yeolo-SPEC
```

## 배포 (EKS)

Kubernetes 매니페스트는 Yeolo-Infra에서 관리합니다. [배포 워크플로](.github/workflows/deploy.yml)는 [PR 검증 워크플로](.github/workflows/validate.yml)를 재사용합니다. 검증을 통과하면 이미지를 ECR에 푸시하고, 대상 환경의 `was-secrets`를 동기화한 뒤 배포합니다.

| 브랜치 | GitHub Environment | Kubernetes 네임스페이스 | `JPA_DDL_AUTO` |
| --- | --- | --- | --- |
| `dev` | `dev` | `app-dev` | `update` |
| `main` | `prod` | `app` | `validate` |

환경별 값은 GitHub의 **Settings → Environments → dev 또는 prod**에서 관리합니다. `JWT_SECRET`, `DB_URL` 등은 Secrets에, `JPA_DDL_AUTO`, `AI_BASE_URL` 등은 Variables에 설정합니다. 키 목록과 필수값은 배포 워크플로의 `Sync app secrets (was-secrets)` 단계에 있습니다. `DB_USERNAME`과 `DB_PASSWORD`는 Yeolo-Infra가 ESO로 동기화하는 `db-credentials`에서 가져옵니다. 환경 값만 바꾼 경우에는 해당 브랜치에서 배포 워크플로를 수동 실행해 반영합니다.
