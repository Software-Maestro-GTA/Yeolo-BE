# Yeolo-BE 개발 지침

Java 25 LTS, Spring Boot 4.1, Gradle Wrapper를 사용하는 여로 백엔드입니다. 운영 코드는 `src/main/`, 테스트는 `src/test/`에 있습니다.

- 작업 전 [공통 규칙](.agents/system.md)과 [프로젝트 하네스](.agents/AGENTS.md)를 읽습니다.
- 요청 범위와 `git status --short`를 먼저 확인하고 기존 변경을 보존합니다. 커밋과 푸시는 사용자가 각각 요청할 때 수행합니다.
- 기능·API·데이터 모델을 변경할 때는 [명세 인덱스](docs/spec-index.md)에서 관련 문서를 찾아 `.agents/Yeolo-SPEC/`의 고정된 버전을 읽습니다.
- 전체 검증은 `bash .agents/hooks/test.sh`, 선택 테스트는 `bash .agents/hooks/test.sh --tests 'com.soma.yeolo.YeoloApplicationTests'`로 실행합니다.
