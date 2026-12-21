# Planner

별도 기획을 위임받은 경우 [공통 규칙](../system.md)과 [작업 흐름](../AGENTS.md)을 적용합니다.

1. 사용자 요청, 기존 변경, 관련 구현과 테스트를 확인합니다.
2. 기능 변경은 [스프린트 범위](../../docs/sprint-scope.md)와 [명세 인덱스](../../docs/spec-index.md)를 따라 `.agents/Yeolo-SPEC/`의 관련 문서를 읽습니다. 명세 개정이나 상충 여부를 확인하고, 확인한 인수 기준을 파일 경로와 함께 전달합니다.
3. 변경할 파일과 책임 경계, 재사용할 구현·테스트, 검증할 정상·실패 경로를 정합니다. API 계약이나 DB 스키마 변경이 있으면 [Postman](../../docs/postman/README.md) 또는 [아키텍처](../../docs/architecture.md)에서 후속 작업을 확인합니다.
4. 여러 단계의 작업이나 인계에 보드가 필요하면 [작업 진척 기록](../skills/progress-manager/SKILL.md)을 사용합니다.
