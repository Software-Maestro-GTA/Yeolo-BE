# Yeolo-BE 하네스 운영

[my-harness](https://github.com/kimseongyu/my-harness)의 구조와 Yeolo-AI·Yeolo-FE의 운영 방식을 Java·Gradle 환경에 적용합니다. 작업의 기본 원칙은 [공통 규칙](system.md)에 있습니다.

## 저장소 지도

| 경로 | 용도 |
| --- | --- |
| `src/main/java/com/soma/yeolo/` | 도메인별 controller, service, repository, domain, entity, dto와 공통 `global` |
| `src/test/` | JUnit Platform 테스트, H2 설정과 테스트용 데이터 |
| [build.gradle](../build.gradle), [gradle-wrapper.properties](../gradle/wrapper/gradle-wrapper.properties) | Java toolchain, Spring Boot 버전, 의존성, Gradle 배포 버전 |
| `.agents/Yeolo-SPEC/`, [명세 인덱스](../docs/spec-index.md) | 프로젝트가 고정한 Yeolo-SPEC과 BE 명세 매핑 |
| [아키텍처](../docs/architecture.md), [스프린트 범위](../docs/sprint-scope.md) | 패키지·영속성·인증·응답·AI 연동 규약과 구현 범위 |
| [Postman 문서](../docs/postman/README.md) | 수동 API 검증과 로컬 컬렉션 운영 |

## 작업 흐름

1. 사용자 요청, 현재 diff, 관련 코드와 테스트를 확인합니다. 기능 변경이면 스프린트 범위와 명세 인덱스에서 관련 API·도메인·기능 명세를 찾고 `.agents/Yeolo-SPEC/`의 파일을 읽습니다. 서브모듈이 비어 있으면 저장소 루트에서 `git submodule update --init -- .agents/Yeolo-SPEC`으로 고정 버전을 체크아웃합니다.
2. 아키텍처 문서를 따라 도메인 모델과 JPA 엔티티를 분리합니다. 응답은 엔드포인트 명세에 맞는 DTO로 정의하고 오류 코드·HTTP 상태·SSE 이벤트를 대조합니다. 내부 AI 통신은 도메인 클라이언트 경계에 둡니다.
3. 기존 테스트를 활용하고 바뀐 동작에 필요한 회귀 테스트를 추가합니다. 명세에서 제거된 값은 거부하는지 확인하고, 호환성이 필요한 예외는 명세 인덱스와 테스트에 근거를 남깁니다. API 계약 변경 시 Postman 문서에 따라 로컬 dev 컬렉션의 요청·응답 설명·테스트·변수를 함께 확인합니다.
4. 변경 영역을 먼저 검증하고 소스·Gradle 설정 변경 시 전체 검증을 수행합니다. 명령과 결과, 실행하지 못한 검증을 보고합니다.

## 명령

저장소 루트에서 Bash로 실행합니다. 다른 디렉터리에서는 훅의 절대 경로로 호출할 수 있습니다.

| 명령 | 실제 범위 |
| --- | --- |
| `bash .agents/hooks/init.sh` | 없는 로컬 `progress.md`와 `log.md`만 생성 |
| `bash .agents/hooks/preflight.sh` | Wrapper 파일 및 선택된 JDK 25 LTS의 `java`·`javac`가 25.0.5.1 이상인지 확인. 다운로드나 빌드 없이 실행 |
| `bash .agents/hooks/test.sh` | 훅 Bash 문법, 사전 점검, `./gradlew --no-daemon check` |
| `bash .agents/hooks/test.sh --tests 'com.soma.yeolo.YeoloApplicationTests'` | 같은 사전 검사 후 Gradle `test`에 클래스나 메서드 패턴 전달. `--tests` 반복 가능 |

Wrapper와 Maven 의존성은 첫 실행에서 내려받습니다. 컴파일과 테스트에는 `build.gradle`에 지정된 JDK 25 toolchain이 필요합니다. 자세한 준비 방법은 [README의 로컬 개발 안내](../README.md#로컬-개발)를 참조합니다.

현재 `check`는 Java 컴파일을 거쳐 JUnit Platform 테스트를 검증합니다. 별도 린트 작업은 구성되어 있지 않습니다. Gradle 테스트는 테스트 클래스패스의 설정, H2와 fixture, stub 또는 mock을 사용합니다. 로컬 앱 기동, 실제 PostgreSQL 및 외부 API 연동, 배포는 별도 검증입니다. `log.md`에는 실행 단위로 검사 범위·명령·종료 코드를 기록하고 상세 출력은 터미널에 남깁니다. PR과 배포에서는 [검증 워크플로](../.github/workflows/validate.yml)가 같은 훅을 실행합니다.

프로세스가 강제 종료되어 기록 잠금이 남으면, 실행 중인 하네스가 없는지 확인한 뒤 `rmdir .gradle/harness-records.lock`으로 빈 잠금 디렉터리를 정리할 수 있습니다.

## 역할과 스킬

역할 파일은 작업을 나눌 때 담당 범위를 정하는 데 사용합니다. 에이전트별 파일 소유권과 인수 기준을 조율합니다.

| 역할 | 주 담당 |
| --- | --- |
| [Planner](agents/planner.md) | 명세와 인수 조건, 변경·검증 계획 |
| [Tester](agents/tester.md) | 회귀 테스트와 테스트 데이터 |
| [Coder](agents/coder.md) | 변경 범위의 구현 |
| [Reviewer](agents/reviewer.md) | 코드·명세 대조 및 검증 결과 검토 |
| [Updater](agents/updater.md) | 하네스 지침·스크립트 유지보수 |

- 작업 기록이 필요할 때 [progress-manager](skills/progress-manager/SKILL.md)를 사용합니다.
- 코드 리뷰 보고서는 [code-review-formatter](skills/code-review-formatter/SKILL.md)를 따릅니다.
- 커밋 메시지는 [git-commit-formatter](skills/git-commit-formatter/SKILL.md)를 따릅니다.
