# 명세 인덱스 (BE 관점)

`.agents/Yeolo-SPEC/` 서브모듈에 고정된 BE 관련 명세를 찾기 위한 문서입니다. 코드 작성 전 관련 명세 원문을 읽으세요. 날짜가 붙은 개정 기록은 당시 명세와 구현을 설명합니다.

## API 명세 (`.agents/Yeolo-SPEC/api-specs/`)

### FE ↔ BE (구현 대상)
| API ID | 파일 | Method · Endpoint | 이슈 |
| :--- | :--- | :--- | :--- |
> ID는 SPEC 저장소 재편 후의 **현행 ID**다(옛 `API-FB-*`는 폐기). 경로는 구현과 1:1로 일치한다.

| API ID | 파일 | Method · Endpoint | 이슈 |
| :--- | :--- | :--- | :--- |
| API-AUTH-1 | `API-AUTH-1.md` | `POST /api/auth/google` — Google OAuth 로그인 | #3 |
| API-AUTH-2 | `API-AUTH-2.md` | `POST /api/auth/apple` — Apple OAuth 로그인 | #66 |
| API-AUTH-3 | `API-AUTH-3.md` | `POST /api/auth/refresh` — 토큰 재발급 | #78 |
| API-AUTH-4 | `API-AUTH-4.md` | `POST /api/auth/logout` — 로그아웃 | #26 |
| API-AUTH-5 | [GTA](https://app.notion.com/p/4391d7341cda8160ad97ef3280fc0f75) | `POST /api/auth/logout-all` — 전체 기기 로그아웃 | P1 |
| API-COURSE-1 | `API-COURSE-1.md` | `POST /api/courses` — 여행 코스 생성(SSE) | #6, #54 |
| API-COURSE-2 | `API-COURSE-2.md` | `GET /api/courses/{courseId}` — 여행 코스 조회 | #1 |
| API-COURSE-3 | `API-COURSE-3.md` | `GET /api/courses` — 여행 코스 목록 조회 | #1 |
| API-COURSE-4 | `API-COURSE-4.md` | `DELETE /api/courses/{courseId}` — 여행 코스 삭제 | #52, #78 |
| API-JOB-1 | [GTA](https://app.notion.com/p/4281d7341cda81039d1ac40b47b76b37) | `GET /api/users/me/taste-profile/analysis/{jobId}/events` — 취향 분석 재연결 | P0 |
| API-JOB-2 | [GTA](https://app.notion.com/p/4301d7341cda813283def0c96c7f512b) | `GET /api/courses/generation/{jobId}/events` — 코스 생성 재연결 | P0 |
| API-LOC-1 | `API-LOC-1.md` | `GET /api/locations/countries` — 국가 전체 목록 조회 | #46, #97 |
| API-LOC-2 | `API-LOC-2.md` | `GET /api/locations/cities` — 국가별 도시 전체 목록 조회 | #46, #97 |
| API-LOC-3 | `API-LOC-3.md` | `GET /api/locations/search` — 국가·도시 키워드 검색 | #97 |
| ~~API-PLACE-1~~ | `~~API-PLACE-1~~.md` | ~~`GET /api/places/{placeId}` — 여행 장소 조회~~ **폐기(2026-10)** | #48, #96 |
| API-MRT-1 | `API-MRT-1.md` | `GET /api/myrealtrip/airports` — 공항 검색 | #131 |
| API-MRT-2 | `API-MRT-2.md` | `GET /api/myrealtrip/regions` — 숙박 지역 검색 | #131 |
| API-MRT-3 | `API-MRT-3.md` | `GET /api/myrealtrip/hotels` — 숙소 조회 | #132 |
| API-MRT-4 | `API-MRT-4.md` | `GET /api/myrealtrip/tickets` — 투어·티켓 검색 | #132 |
| API-MRT-5 | `API-MRT-5.md` | `POST /api/myrealtrip/flights/link` — 항공 검색 제휴 링크 생성 | #133 |
| API-MRT-6 | `API-MRT-6.md` | `POST /api/myrealtrip/links` — 상품 제휴 링크 생성 | #133 |
| API-MRT-7 | `API-MRT-7.md` | `GET /api/myrealtrip/coupons` — 쿠폰 목록 | #134 |
| API-PREF-1 | `API-PREF-1.md` | `PATCH /api/users/me/preferences` — 사용자 MBTI 등록/수정 | #51 |
| API-SHARE-1 | `API-SHARE-1.md` | `POST /api/courses/{courseId}/share-links` — 공유 링크 생성 | #49 |
| API-SHARE-2 | `API-SHARE-2.md` | `GET /api/share-links/{shareToken}` — 공유 링크 조회(미리보기) | #49 |
| API-SHARE-3 | `API-SHARE-3.md` | `POST /api/share-links/{shareToken}/accept` — 공유 링크 수락 | #49 |
| API-PREF-2 | `API-PREF-2.md` | `POST /api/users/me/consents/photo` — 사진 데이터 분석 동의 | #50 |
| API-PREF-3 | `API-PREF-3.md` | `POST /api/users/me/taste-profile/analysis` — 취향 분석(SSE) | #2, #55, #78 |
| API-PREF-4 | `API-PREF-4.md` | `GET /api/users/me/taste-profile` — 취향 조회 | #5, #78 |
| API-USER-1 | `API-USER-1.md` | `PATCH /api/users/me/profile` — 사용자 프로필 등록/수정 | #51 |
| API-USER-2 | `API-USER-2.md` | `DELETE /api/users/me` — 회원탈퇴 | #78 |
| API-USER-3 | `API-USER-3.md` | `GET /api/users/me/language` — 내 언어 설정 조회 | #99 |
| API-USER-4 | `API-USER-4.md` | `POST /api/users/me/language` — 내 언어 설정 변경 | #99 |

## 2026-12-17 앱 버전과 인증 오류

[GTA API 명세](https://app.notion.com/p/3911d7341cda808c812deeeb162ac88d)의 FE → BE API 중 공유 미리보기(API-SHARE-2)를 제외한 31개 API에서 지원이 끝난 앱에 HTTP 426을 반환한다.
[API-AUTH-3 확장](https://app.notion.com/p/9f9c5d76f41e4b8f873708cc73fe9738)에 따라 보호 API와 갱신의 HTTP 401에 확인된 세션 오류 코드를 담는다.
[최소 버전과 헤더 호환 규칙](../README.md#앱-최소-지원-버전) 및 [오류 코드](../README.md#세션-종료-사유)를 참고한다.

## 2026-12-17 앱·웹 독립 세션 (API-AUTH-1~5, API-USER-2)

고정 명세 이후 개정된 GTA의 [Google](https://app.notion.com/p/3911d7341cda8031852cc468840dad85)·[Apple](https://app.notion.com/p/c91d4b21118a40c29dca8c4090f88c29) 로그인, [토큰 재발급](https://app.notion.com/p/9f9c5d76f41e4b8f873708cc73fe9738), [현재 로그아웃](https://app.notion.com/p/3296a32f4fc348f1bbd1429b299fbdc4), [전체 로그아웃](https://app.notion.com/p/4391d7341cda8160ad97ef3280fc0f75), [회원탈퇴](https://app.notion.com/p/722e73f1778d4cb6950db02d5c36a973)를 적용한다.

- `X-Client-Platform: {platform}`에 `ios`, `android`, `web` 중 하나를 보낸다. 누락·미지원 400은 두 로그인 API에서 검사한다. 나머지 요청은 검증된 JWT로 계정과 세션을 결정한다.
- 재발급은 본문의 `refreshToken`을 우선하고 값이 없으면 Bearer를 사용한다. 회전은 세션별로 직렬화하고 같은 토큰 재사용은 401로 거절한다.
- 기존 로그아웃의 선택 본문에 `refreshToken`이 있어도 Access Token의 세션만 종료한다. 전체 기기 로그아웃은 본문 없이 호출해도 되며 동일 계정의 모든 세션을 종료한다. 탈퇴 실패 시 계정과 세션 모두 롤백한다.
- [전환 및 설정](../README.md#앱과-웹의-oauth-로그인)과 [세션 저장 및 검증](architecture.md#3-인증-oauth2--jwt)을 참고한다.

## 2026-12-23 SSE 작업 생성 헤더 필수화 (API-COURSE-1, API-PREF-3)

- 코스 생성과 취향 분석 POST에 UUID 형식의 `Idempotency-Key`가 필수다. 누락 또는 형식 오류 시 SSE 연결과 작업 등록 전에 HTTP 400 JSON으로 응답한다.
- 키 없는 단일 연결 지원을 종료했다. API-JOB-1·2 재구독 GET은 기존대로 경로의 `jobId`를 사용한다.

## 2026-12-21 국가별 목적지 검증 (API-LOC-1/2/3, API-COURSE-1, API-AI-1, API-PREF-4)

- [국가·도시 데이터셋](location-dataset.md)을 UN 회원국 193개국, 비회원 옵서버 2개국, 추가 여행 지역 8곳으로 확장했다. 각 국가에 소속 도시가 하나 이상 있고, 도시명은 국가 안에서 한국어·영어로 각각 하나의 도시를 식별해야 한다.
- 도시 목록은 등록된 한국어·영어 국가명의 완전 일치로 조회한다. 키워드 검색은 국가명 완전 일치를 우선하고 그 외에는 국가명과 도시명의 접두어를 검색한다.
- 취향 분석은 AI와 BE에서 국가·도시의 소속을 검증한다. 프로필 조회도 기존 추천을 현재 여행지와 대조해 표시한다.
- 코스 생성은 등록된 국가와 그 나라의 도시를 정규화해 완전 일치로 확인한다. 미등록·불일치·중복은 새 작업을 등록하거나 AI를 호출하기 전에 400으로 거절한다. 기존 작업의 동일 키·동일 요청 재구독은 보존한다.
- AI 응답의 목적지·시작일·일수가 요청과 다르면 저장하지 않는다. 이 검증은 코스 조건을 대상으로 하며 각 방문지의 좌표는 조회하지 않는다.

## 2026-12-17 코스 상세의 일차별 지도 (API-COURSE-2)

- 공항(`AIRPORT`, `공항`)은 일정과 개별 길찾기에 유지한다. 일차별 마커와 대체 경로에서만 제외하고, 방문 번호를 다시 매기지 않는다. 공항만 있는 날은 `mapImageUrl`이 `null`이며 대체 경로도 생략한다.
- 상세 조회 시 일차별 방문 순서에 맞춰 Google Place ID를 `place_id:` 마커로 지정하고 HTTPS 지도 URL을 서명한다. 좌표 조회나 이미지 사전 요청은 하지 않으며 코스에는 이미지와 URL을 저장하지 않는다.
- [정적 지도 설정](../README.md#코스-상세의-일차별-지도-설정-선택)이 빠졌거나 공항을 제외한 장소가 하루 15개를 넘는 등 URL을 만들 수 없으면 해당 일자의 `mapImageUrl`만 `null`로 응답한다. 다음 상세 조회에서 URL을 다시 구성한다. 앱은 일정을 유지하고 표시할 장소가 있으면 Google 지도 링크를 제공한다.

## 2026-12-16 P0 작업과 일정 저장

[GTA API 명세서](https://app.notion.com/p/3911d7341cda808c812deeeb162ac88d)의 최신 계약을 적용한다. 아래 날짜별 기록은 당시의 동작이다.

- API-COURSE-1·PREF-3은 FE가 생성한 UUID를 `Idempotency-Key`에 받는다. 같은 사용자의 동일 키에 요청 종류와 정규화한 본문 해시가 같으면 기존 작업을 구독한다. 키가 충돌하면 409와 `data: null`, 다른 키로 같은 종류를 실행 중이면 409와 `JOB_ALREADY_RUNNING` 및 기존 작업 ID를 반환한다. 당시 지원한 키 없는 단일 연결은 2026-12-23에 종료했다.
- API-JOB-1·2는 작업을 다시 실행하지 않는다. 작업의 최신 진행 상태와 후속 이벤트, 또는 종료 후 24시간 이내의 최종 이벤트를 전달한다. AI 진행 메시지는 실시간 중계하고 결과 저장 후 공개 완료 이벤트에는 결과 ID만 보낸다.
- API-AI-2와 API-COURSE-2의 `place.placeId`는 Google Place ID다. 좌표 조회나 장소 UUID 매핑 없이 일정에 그대로 저장한다. 기존 코스가 없는 출시 전 기준으로 데이터 변환은 없다.
- API-PREF-3은 중복을 제외하고 최대 20건을 선별한 뒤 역지오코딩만 사용한다. API-AI-1에 원본 좌표를 보내지 않고, 유효 사진이 5장 미만이면 사진 부족 오류로 종료한다.

### P0 리뷰 후 적용한 처리 규칙

- 코스 생성의 `totalDays`는 양의 JSON 정수로 받는다. 소수나 문자열은 해시 계산 전에 HTTP 400으로 거절한다. 예산은 소수를 허용한다.
- 같은 작업에서 `step`과 `message`가 모두 같은 진행 정보는 처음 한 번 전송한다. 어느 한쪽이 바뀐 새 조합은 즉시 전송한다. 재구독자는 최신 진행 상태를 한 번 받는다.
- 사진 분석 도중 동의를 철회하거나 탈퇴하면 해당 분석을 종료한다. 추가 역지오코딩과 AI 전송 전, 결과 저장 시에 자격을 다시 확인한다. 재동의해도 기존 작업은 재개하지 않는다.
- 코스의 요청 기간·일차·방문지, 취향의 필수 항목과 조회용 요약을 검증한다. 검증에 실패하면 결과를 저장하지 않고 오류만 기록한다.
- 대기열을 포함한 실행 기한이 지나면 워커와 외부 요청을 중단한다. 구버전 요청에도 같은 제한을 적용한다. PostgreSQL 알림은 작업 커밋 후 별도 스레드에서 발행하고 장애가 나면 DB 재조회로 복구한다.

### 배포 전 확인

1. BE 기동 시 [Flyway V1](../src/main/resources/db/migration/V1__create_jobs.sql)이 `jobs`와 `RUNNING` 전용 유일 인덱스를 자동으로 적용한다. 기존 DB는 대상 스키마와 DDL 권한을 확인하고, 같은 사용자·종류에 실행 중인 작업이 여러 건이면 먼저 상태를 확인한다. [적용 및 검증 방법](../README.md#jobs-테이블과-flyway)을 참고한다.
2. 기본 실행 제한은 코스와 취향 각각 9분이다. `JOBS_COURSE_TIMEOUT`과 `JOBS_TASTE_TIMEOUT`으로 조정한다. 연결 종료만으로 작업이 취소되지는 않는다.
3. PostgreSQL 알림을 위해 인스턴스별 DB 연결 한 개를 유지한다. 세션이 유지되는 연결을 사용한다. 알림 연결이 끊기면 5초마다 최신 상태를 확인한다. 이때 중간 단계 일부는 건너뛸 수 있다. 단일 인스턴스에서 알림을 끄려면 `JOBS_POSTGRES_NOTIFY=false`를 사용한다.

## 2026-12-01 코스 상세 응답 필드 개정

Yeolo-SPEC `123e44d`에 맞춰 API-COURSE-2의 `place.googlePlaceId`를 `place.placeId`로 바꿨다.
응답 값은 Google Maps에 전달하는 Google Place ID이며, 식별자를 확인할 수 없으면 `null`이다.
저장된 일정 JSON의 `placeId`는 내부 UUID다. 조회 시 `places`에서 Google Place ID를 찾아 응답을 구성한다.
기존 일정에 유효한 `googlePlaceId`가 남아 있으면 그 값을 우선 사용한다.

## 2026-11-05 명세 개정 반영 (pin `0bd2d08` → `a816a75`)

SPEC `a816a75`("header app version 및 myrealtrip api 서버 분리 api 추가")는 두 가지다.

**1. 마이리얼트립 제휴 연동이 FE 직접 호출 → BE 프록시로 바뀌었다(API-MRT-1~7 신설).** 2026-08 개정에서
"제휴는 Trip.com 클라이언트 상수 방식, BE 대응 없음"으로 정리했던 결정(아래 2026-08-13 절)을 뒤집는다.
파트너 키를 앱 번들에서 빼고 BE 환경변수(`MY_REAL_TRIP_API_KEY`)로만 두며, BE 가 파트너 API
(`https://partner-ext-api.myrealtrip.com`)를 대신 호출한다. 명세는 파트너 **경로만** 적고 요청·응답 본문은
"현재 FE 어댑터"(Yeolo-FE `packages/common/src/api/myrealtrip.ts`)를 가리키므로, 본문 형식·성공 판정
(`data` 존재, `result.status`가 있으면 200)은 그 파일을 근거로 옮겼다. 구현은 #131~#134 네 이슈로 나눴다.

| 명세 | 내용 | BE 대응 |
| :--- | :--- | :--- |
| API-MRT-1/2 | 공항·숙박 지역 자동완성 | #131 — `myrealtrip` 패키지. 포트 `MyRealTripPartnerClient` ← `HttpMyRealTripPartnerClient`. 실패 매핑: 키 미설정 500, 파트너 401/403·호출 실패·잘못된 응답 502, 응답 시간 초과 504, 파트너 429 → 429(+`Retry-After` 숫자면 전달). 사용자별 고정 창 요청 제한(`MyRealTripRateLimiter`, 기본 60회/1분, 초과 429 + `Retry-After`). 검색 결과 없음은 200 + 빈 배열 |
| API-MRT-3/4 | 숙소·투어 티켓 목록(페이지 20 고정, `totalCount` nullable, `hasMore`) | #132 — 같은 포트·어댑터에 `searchHotels`/`searchTickets` 추가, `MyRealTripProductService`. 숙소 상위 API 는 page 0 시작이라 `page - 1` 로 변환(응답 `page`는 Client 값), 티켓은 1 시작 — 명세는 "상위 계약 확인 후 구현"이라 했는데, 확인 근거는 **운영 중인 FE 어댑터**다(`searchHotels`가 `page ?? 0`을 보내고 `hasMore`를 `(page+1)*size`로 계산, 티켓은 `page=1`). 파트너 문서로 재확인된 것은 아니므로 숙소 2페이지가 1페이지와 같은 상품을 돌려주면 이 변환을 의심한다. 상품명·HTTPS myrealtrip.com(서브도메인) 원본 URL(`MyRealTripUrls` — 스킴·authority 만 엄격히 분해하고 경로·쿼리의 한글·공백은 허용, 제어 문자는 거절. `java.net.URI` 는 공급자 URL 의 비인코딩 문자를 예외로 버려 쓰지 않는다)·0 이상 숫자 가격이 없는 항목은 제외하되 `hasMore`는 필터링 전 원본 수 기준. 상위 `totalCount`가 0 이상 정수가 아니면 null + 원본 20개면 `hasMore: true`. `items` 배열이 없으면 502. 과거 체크인 판정은 Asia/Seoul. 파트너 항목은 `JsonNode`가 아니라 `Object`(Map)로 받는다 — RestClient 변환기는 Jackson 3, 프로젝트 `JsonNode`는 Jackson 2 라 트리 모델로 역직렬화할 수 없다 |
| API-MRT-5/6 | 항공 검색·상품 제휴 링크(mylink) 생성, URL 파서 검증 | #133 — `MyRealTripLinkService`, 포트에 `createFlightLink`/`createProductLink`. 항공은 랜딩 URL(`/v1/products/flight/fare-query-landing-url`, 서버가 `tripTypeCd: RT` 추가, 응답 `data`는 URL 문자열) → `/v1/mylink` 2단계이며 랜딩 URL 도 HTTPS myrealtrip.com 검증을 통과해야 다음 단계 본문에 싣는다. 결과는 HTTPS 의 `myrealt.rip` 호스트(서브도메인 불허, `MyRealTripUrls.isShortLink`)만 돌려주고 그 밖은 502. 입력 `targetUrl`은 URL 파서로 HTTPS myrealtrip.com(서브도메인 포함)만 400 통과. **공급자가 조건·노선을 거절한 400·422 는 랜딩 URL 단계에서만 `UNSUPPORTED_FLIGHT_SEARCH`(400 "지원하지 않는 항공 검색 조건입니다.")**, 404(경로·호스트 설정 문제 가능)와 mylink 단계의 4xx 는 502. 요청 제한은 BE 요청 단위라 항공 링크(파트너 호출 2회)도 1회로 센다. 본문 필드는 문자열로 받아 `MyRealTripRequests`가 해석(JSON 숫자 `adult: 2`는 Jackson 스칼라 강제 변환으로 `"2"`) — 본문 누락은 서비스가, 깨진 JSON·비스칼라 필드는 컨트롤러 안의 `HttpMessageNotReadableException` 핸들러가 같은 명세 400 문구로 낸다(전역 핸들러의 "요청이 유효하지 않습니다."가 아니다). JSON 문자열 `"2"`는 통과한다. 과거 출국일은 Asia/Seoul, 당일 왕복 허용 |
| API-MRT-7 | 쿠폰 목록(파트너 호출 없음, BE 관리 데이터) | #134 — 저장 방식은 명세에 없어 **DB 테이블 `myrealtrip_coupons`**(사용자 결정 2026-11-05, 설정 파일 안 대신). 컬럼 `code`(UNIQUE)·`minimum_price`·`discount`·`active`·`starts_on`/`ends_on`(날짜, 양 끝 포함, NULL=무제한)·`display_order`. 포트 `CouponRepository` ← `CouponRepositoryImpl`(DB 실패를 명세 500 문구 `MYREALTRIP_COUPON_LOAD_FAILED`로 번역), 저장소가 `active` 를 거르고 `MyRealTripCouponService`가 Asia/Seoul 기준일로 기간 필터. 규칙을 깨는 행(DDL CHECK 가 1차 방어)은 그 행만 빼고 WARN. 등록·수정 API 는 명세에 없어 운영이 SQL 로 관리(`docs/ddl/myrealtrip_coupons.sql` — CREATE + 앱 상수 3개의 INSERT, **`active=FALSE`로 넣고 운영 확인 후 UPDATE**). 사용자별 요청 제한은 다른 MRT API 와 같이 건다(명세 공통 문구). **해소된 명세 모순(2026-11-05):** API-MRT-7 §작성 상태는 "사용자별 요청 제한을 적용한다"인데 §Error Codes 에는 429 가 없었다. 명세 담당이 Notion 원본 MRT-7 Error Codes 에 429 를 추가해 "쿠폰도 공유 한도 적용"으로 확정했다 — 쿠폰 조회가 파트너 보호용 한도를 1씩 쓰는 것은 이 결정의 수용된 비용이다. GitHub Yeolo-SPEC 동기화 후 pin 을 올린다. `docs/ddl/*.sql` 은 `.gitignore` 의 `docs` 때문에 **`git add -f`** 로만 추적된다 |

**BE 가 정한 것(명세 미규정):** 429·500·502·504 의 응답 문구(`ErrorCode.MYREALTRIP_*`), 요청 제한 수치
(설정 `myrealtrip.rate-limit-*`), `isDomestic`은 `true`/`false` 문자열만 허용(스프링 Boolean 변환의 `1`/`on`은 400).
MRT-3/4 의 `reviewScore`는 명세가 "string, number 또는 null — 현재 Client 타입 유지"라 공급자 값을 타입 그대로 넘긴다
(`Object`, String 또는 Number 만). 모든 쿼리 파라미터는 문자열로 받아 `MyRealTripRequests`가 엄격히 해석한다(정수는
소수·문자열 거부, 날짜는 `YYYY-MM-DD` 만). `imageUrl`·`totalCount` 미제공은 생략이 아니라 명시적 `null` 이다.
MRT 보호 요청도 공통 인증 정책을 따른다. 세션 사유는 `data.code`로 구분한다.

**선행 조건:** 파트너 API 는 등록된 공인 IP 에서만 호출을 받는다. BE 송신 IP(NAT) 등록은 인프라 담당이며
미등록이면 파트너 401/403 → BE 502 로 드러난다.

**2. 앱 버전 헤더 도입(#130).** 당시 접근 로그에 기록했던 `X-App-Version`은 2026-12-17부터 앱 최소 버전 검사에도 사용한다.

## 2026-10-25 명세 개정 반영 (pin `5a3d421` → `0bd2d08`)

SPEC `0bd2d08`("fix: placeId 이름 변경", 2026-10-25)은 **stop `place`의 식별자 필드명**을 바꿨다. Yeolo-AI 는
같은 날 `4066b4b`("fix!: API-AI-2 장소 ID 응답 필드명 변경")로 먼저 배포됐고, BE 가 옛 키를 읽는 동안
prod 의 모든 장소가 이름 조회 폴백을 탔다(2026-11-04 확인). 상세 근거는 각 코드의 주석에 남겼다.

| 명세 | 변경 | BE 대응 |
| :--- | :--- | :--- |
| API-AI-2 | stop `place.placeId` → **`place.googlePlaceId`** (AI → BE) | `ItineraryPlaceNormalizer`가 `googlePlaceId`를 읽는다. 개정 전 키 `placeId`로만 오면 **경고 로그 후 같은 값으로 받는다**(코스당 1회 WARN). 이는 CLAUDE.md의 "제거된 옛 값은 거부된다" 규칙과 **의도적으로 반대**다 — 키 하나 때문에 검증된 식별자를 버리면 장소가 식별자 없이 저장되는데, 그 실패는 로그로만 드러나므로 거부보다 수용+경고가 낫다고 판단했다. 대신 `개정_전_키_placeId로만_온_식별자도_받는다` 테스트가 그 결정을 고정한다. 두 키 모두 저장 전에 지운다 |
| API-COURSE-2 | stop `place.placeId` → **`place.googlePlaceId`** (BE → FE) | `Itinerary.Place.googlePlaceId`로 응답. **저장 JSON 의 키는 `placeId`(내부 UUID, DOM-3) 그대로** — `ItineraryStorageJson`이 트리에서 옮겨 읽고 `ItineraryGooglePlaceIdMapper`가 Google Place ID 로 되돌린다. 저장 키를 바꾸지 않아 기존 코스에 마이그레이션이 없다. 전환기(10/25~)에 저장된 코스에는 AI 가 검증한 `googlePlaceId`가 남아 있고(옛 정규화기는 `placeId`만 지웠다) 폴백이 붙인 `placeId`는 동명의 다른 장소일 수 있으므로, 읽을 때 **AI 값을 우선**해 데이터 수선 없이 복구한다(`ItineraryStorageJsonTest`·`CourseQueryServiceTest`의 전환기 테스트). **단 좌표는 복구하지 못한다** — 옛 정규화기가 폴백 장소의 좌표로 덮어썼고 AI 원래 좌표는 남아 있지 않다. 폴백이 동명의 다른 장소를 골랐다면 마커(좌표)와 링크(식별자)가 어긋날 수 있고, 바로잡으려면 오프라인 데이터 수선이 필요하다. 옛 이름이 응답에 나가지 않는 것은 `ItineraryStorageJsonTest`가 고정한다 |
| DOM-4 / DOM-5 | AI 내부 동작 기술 개정(DOM-4 머리말 삭제, DOM-5 재편) | 대응 없음. DOM-3 의 "Google Place ID 는 앱에 노출하지 않는다"·"`placeId`: 서버 내부 장소 ID"는 API-COURSE-2 와 여전히 상충한다 — **DOM-3 개정은 명세 담당 몫**(2026-10-25 결정 당시부터 미결) |

**BE 결정(2026-11-04) — 코스 생성에서 외부 지도 API 호출 제거.** AI 가 식별자·좌표를 빠뜨린 stop 을 장소명으로
provider(Google Text Search / OSM / stub)에 조회하던 폴백(`PlaceRegistry.resolve`·`PlaceLookupClient`·`PlaceQuery`·
`place.*` 설정·`PLACE_PROVIDER` 배포 변수)을 삭제했다. 그런 stop 은 식별자 없이(이름·좌표는 AI 값) 남는다.
Google Maps API 는 취향 분석의 역지오코딩(`geocode.*`)에서만 쓴다. 이유: API-AI-2 가 Google Place ID 를 보장하고,
그 Text Search 가 Places 과금의 주범이었다(#121). `osm:`·`stub:` 접두사 행은 폴백 시절 데이터라 그대로 두고,
`Place.toGooglePlaceId`가 계속 걸러낸다.

## 2026-10-14 명세 개정 반영 (pin `c0f1b29` → `3d7b0f9`)

SPEC 커밋 `3d7b0f9`("UI/UX 변경에 따른 API 수정")의 변경과 BE 대응 이슈다. 모든 API 헤더에
`Accept-Language`가 추가됐고(언어 정책은 #99에서 한 번에 처리), 아래는 그 외의 계약 변경이다.
#94(코스 캐싱)는 이 개정으로 코스 계약 자체가 바뀌어 **머지 없이 폐기**했다(#95).

| 명세 | 변경 | BE 대응 |
| :--- | :--- | :--- |
| API-COURSE-1 / API-AI-2 | 요청 `budgetType` → `budget: number` | #96 — `BudgetType` 제거, 옛 값 거부 테스트 |
| API-AI-2 / API-COURSE-2 | `totalCost` 추가. `coverImageUrl`·`recommendationReason`·day `memo`·`arrivalTime`·`transportToNext.cost`·장소 상세(주소·평점·사진·운영시간) 삭제 | #96 — `courses.total_cost` 추가, DTO 재구성, 장소 정규화 축소 |
| API-COURSE-2 | `totalCostExRate`·`exRateIcon` 추가 | #100 — 현지 통화 기호 + 언어 설정 연동 기준 통화로 환산 |
| API-COURSE-3 | `recommendationReason` 삭제. `인증 필요: N`으로 바뀌었으나 내 코스 목록이므로 **오타로 보고 인증 유지** | #96 |
| API-PLACE-1 | 폐기(파일명 취소선) | #96 — 엔드포인트 삭제, `places` 테이블·등록은 정규화용으로 유지 |
| API-LOC-1/2/3 | 자동완성 2개 → 전체 목록 2개 + 접두어 검색 1개. `limit`·초성 검색 없음, LOC-2는 **페이지네이션 없이 전체**. 응답은 `countryName`·`cityName`만 | #97 |
| API-AI-1 / API-PREF-4 | AI complete에 `summary`(intro·hashtags·types·recommendCity) 추가, PREF-4 응답이 `tasteProfile` 래퍼 대신 summary 객체. `recommendCity.imageUrl`은 AI가 주지 않아 **BE가 채운다** | #98 (사진 데이터셋은 #97) |
| API-USER-3/4 | 신설 — 언어 설정 조회·변경, AI-1/2 요청에 `language` 필드 | #99 |
| DOM-6 | BE가 작성한 딥링크 계획(`docs/share-link-deeplink-plan.md`)이 그대로 편입 | 대응 없음 |
| API-SHARE-2 | 미리보기 `course`에 `coverImageUrl` 추가 (SPEC `5a3d421`) | #109 — 목록(API-COURSE-3)과 같은 규칙(저장값 → 목적지 사진 → 공통 여행 표지)을 `CourseCoverImageResolver`로 공용화 |
| DOM-4 / DOM-5 | 취향 분석·코스 생성의 **AI 내부 동작** 기술 개정(LLM 2회 호출, 항공·숙박 견적 합산 등, SPEC `5a3d421`). BE가 따르는 API-AI-1/2·API-PREF-3·API-COURSE-2 계약은 그대로 | 대응 없음 (#109에서 대조) |
| DOM-7 | 서식 정리만 | 대응 없음 |

**명세 모순과 BE 판단:**
- **API-AI-2 §3 vs §4** — §4(2026-10-02)는 `photoAttribution`·`coverImageAttribution`을 BE가 보존해
  FE에 전달하라고 하지만, §3 스키마에는 사진 관련 필드가 전부 없다. 내부 저장은 무손실 JSON이라
  보존되고, **FE 응답은 §3 스키마를 따른다.**
- **DOM-5 vs API-AI-2** — DOM-5(AI 구현 기록, 2026-10-06)는 AI가 아직 `budgetType`을 받는다고 적는다.
  BE가 `budget`을 먼저 보내면 AI 400이 난다. #96 머지 전 Postman `07. Internal AI`로 dev AI의 계약을
  확인한다.
- **API-LOC-1/2/3 JSON vs 본문** — 본문은 `countryId`·`cityId`·`country`·`city`를 언급하지만 JSON
  스키마는 `countryName`·`cityName`만 있다. 기존 관례대로 **JSON 스키마를 계약**으로 본다.
- **`profileImageUrl` 제공 방식(API-USER-1, API-SHARE-2)** — 직접 업로드한 프로필 사진은 비공개 Cloudflare R2 버킷에 저장한다.
  로그인 전 공유 미리보기를 위해 BE의 `GET /api/profile-images/{userId}/{fileName}`에서 현재 사진만 제공한다.
  교체·탈퇴로 무효가 된 URL은 404다. 제공자 사진 URL에는 이 경로를 적용하지 않는다.
- **`recommendCity.imageUrl` 출처(명세 미규정)** — 배포된 공개 이미지의 경로를 도시별로 관리한다.
  Wikidata P18은 84%가 저작자 표시 필수라 출처 필드 없이는 쓸 수 없어 기각했다. 출처 필드는 API에
  두지 않는다(사용자 결정). 상세는 #97.
- **`totalCost`의 통화(명세 미규정)** — AI 는 목적지와 무관하게 **원화**로 준다(AI 팀 확인, 2026-10-14).
  설정 `exchange-rate.source-currency=KRW`로 드러내 두었다.
- **`exRateIcon`·`totalCostExRate`(명세 미규정)** — 원화 `totalCost`를 목적지 **현지 통화**로 환산한 금액이
  `totalCostExRate`, 그 현지 통화의 기호(CLDR 좁은 기호 우선: ¥·$·฿)가 `exRateIcon`이다. FE 가 "₩424,894
  (¥50,000)" 처럼 나란히 보여준다. 국내 코스는 환산값이 원화 금액 그대로. 기호·코드·수도는 #97에서
  `countries.tsv`에 적재했다(`docs/location-dataset.md`). 환율은 fawazahmed0/currency-api(jsDelivr CDN,
  Cloudflare Pages 폴백, 키·출처 표시 불필요, 통화 340개)에서 통화별로 받아 12시간 캐시하고, 갱신 실패 시
  지난 값을 쓰며 실패 후 1분은 재시도하지 않는다(ECB 기반은 VND·TWD 등이 없고, open.er-api 는 출처 링크를
  요구). 환산은 조회 시점에 반올림 정수로 한다. **명세는 `totalCostExRate`를 `number`로만 적지만 BE는
  `number|null`로 내린다** — 제공처 장애·미지원 통화·개정 전 코스(총비용 없음)에 정해진 값이 없고, 0 같은
  가짜 값은 더 해롭다. FE가 null 을 다뤄야 하며 명세에 `number|null` 반영을 요청한다. 언어 설정은 환산에
  관여하지 않는다(처음 계획했던 "언어별 기준 통화"는 AI 가 원화로 준다는 확인으로 철회). #100
- **API-PREF-4의 요약 없는 프로필(명세 미규정)** — 개정 전 AI 응답으로 저장된 프로필에는 `summary`가 없어
  보여줄 본문이 없다. 명세의 404(`저장된 성향 프로필이 없습니다.`)로 응답해 FE가 재분석을 유도하게 한다.
  AI가 `summary`를 빼고 보내도 분석 자체는 실패시키지 않는다(지표만으로 코스 생성은 되므로). #98
- **지원 언어(API-USER-3/4, 명세 "별도 확정")** — 설정값 `language.supported`(기본 `ko`, 2026-10-19부터 `ko,en`)·`language.fallback`
  (기본 `ko`)로 두고 코드 변경 없이 넓힌다. 요청 `language`는 대소문자·지역 코드를 정리해 받고(`ko-KR`→`ko`),
  미지원이면 400. 지역 코드 매칭(`ko-KR`)은 명세가 "별도 확정"이라 받지 않는다(400). 응답
  `Content-Language`는 BE가 실제로 메시지를 낼 수 있는 언어(`language.message-languages`, 지금은 `ko`)
  중에서만 고른다 — 저장 가능 언어를 넓혀도 번역 리소스가 없으면 헤더가 거짓이 되기 때문. 저장값 단계는
  두 번째 메시지 언어를 열 때 추가한다. AI 요청(API-AI-1/2)에는 저장된 선호 언어를 `language`와
  `Accept-Language`로 싣는다. **깨진 JSON의 400 문구**는 명세 예시(`지원하는 언어 코드를 입력해주세요.`)가
  아니라 공통 문구(`요청이 유효하지 않습니다.`)다 — 본문 파싱 실패는 엔드포인트를 알기 전에 일어나
  전역 핸들러가 처리한다. #99
- **지역 API 의 표시명 언어와 데이터셋 범위(API-LOC-1/2/3 §언어 정책, 명세 "지원 언어 별도 확정")** — 2026-10-19
  결정으로 지원 언어는 **한국어·영어**(`language.supported` 기본 `ko,en`). 응답 표시명 언어는 **저장된 언어
  설정(API-USER-4) → `Accept-Language` → 기본 언어** 순이고(토큰이 오면 공개 API 에서도 사용자가 식별된다), 입력(`countryName`·`keyword`)은 언어와 무관하게 두 언어의 정식명을 모두 찾는다.
  명세 JSON 스키마는 바꾸지 않았다(`countryName`·`cityName`만, `cityId` 없음). 데이터셋은
  **인구 5만 이상 + 한국어명 있는 도시**로 좁혔고(6,513개) 한국어명은 행정 접미사를 뗐다(`서울`·`부산`) —
  영문 표기가 한글 목록에 섞여 나가던 문제의 해소(6,367개, 구역·중복 제거 후). 저장된 설정을 헤더보다 앞세우는
  것은 USER-3/4 의 메시지 언어 순서(헤더 → 저장값)와 다르다 — 앱 설정이 사용자가 고른 언어라는 요구(2026-10-19)
  를 따른 것이며 LOC 명세는 저장값을 언급하지 않는다. AI 쪽은 이미 같은 값을 받는다 — API-AI-1/2 본문
  `language`·`Accept-Language`, DOM-4 §출력 언어(본문 → 헤더 → `ko`), DOM-5(ko 외 언어 번역·추천 도시명은 영어
  고유명사). 응답에 `Vary: Accept-Language`를 붙인다. `Content-Language`는 메시지 언어(`ko`)를 그대로 말한다 — 영어 표시명을
  내려도 `message`는 한국어이기 때문(API-USER-3/4 "실제 메시지에 적용한 언어"). 명세 담당에 "표시명 언어와
  메시지 언어가 다를 수 있다"는 확인 요청 필요. 상세는 `docs/location-dataset.md`. (이슈 번호 미정)
- **API-COURSE-3 / API-SHARE-2 `coverImageUrl`** — 저장된 대표 이미지 URL이 비어 있으면
  목적지 도시 사진을 조회하고 해당 사진이 없으면 공통 여행 표지를 사용한다.
  공개 사진 주소가 없는 환경에서 저장값도 없으면 두 응답 모두 null이다.
  API-PREF-4의 추천 도시 사진은 기존 수도·최대 인구 도시 폴백을 유지한다.

**`API-BOOKING-1`(예약 제휴 링크)은 명세에서 삭제됐다.** 제휴처가 아고다 → Trip.com으로 바뀌면서
연동 방식이 **앱 클라이언트에 고정 제휴 URL을 상수로 심는 방식**으로 정해져(DOM-7 개정) 서버 역할이
사라졌다 — BE는 이 API를 구현한 적이 없으므로 지울 코드도 없다. 개정된 DOM-7의 `TRIP_HOTEL_URL`·
`TRIP_FLIGHT_URL`은 FE 몫이다.

#### 미해소 명세 모순 — API-SHARE-3의 400 vs DOM-6의 "코스 상세로 이동" (#49)

`API-SHARE-3`은 **이미 수락한 링크·자기 자신의 코스**를 모두 `400: 수락할 수 없는 공유 링크입니다.`로
규정한다. 반면 `DOM-6`은 같은 두 상황에서 "중복 추가 없이 **기존 코스 상세 화면 또는 목록으로
이동**"하는 것이 자연스럽다고 적는다. 그런데 미리보기(API-SHARE-2)는 `courseId`를 내려주지 않으므로
(DOM-6 §보안 및 운영 정책), 400을 받은 FE에는 이동할 코스 식별자가 없다 — 두 문서를 동시에 만족시킬
수 없다.

**API 명세(400)를 따랐다.** Error Code와 실패 응답 예시가 명시된 쪽이 FE 계약이고, DOM-6의 문장은
화면 흐름에 대한 권고(“~하는 것이 자연스럽다”)이기 때문이다. 중복 추가 금지라는 실질 요건은 400으로도
지켜진다. **Notion 원본 확인이 필요하다** — 만약 이동 UX를 살리기로 하면 수락을 멱등 200
(`data.courseId` 반환)으로 바꾸는 한 줄 변경이며, 그때 이 절을 정리한다.

#### 해소된 명세 모순 — API-LOC-2 인증 (#46, #78)

원래 명세는 자기모순이었다: 기본 정보는 `인증 필요: N`인데 Request Header에 `Authorization`이 있고
Error Codes에 `401: 인증 실패`가 있었다.

**공개(인증 불필요)로 확정**했다. 근거는 — 같은 공개 기준 데이터를 주는 형제 API(API-LOC-1)에는
401이 없어 둘을 같게 다루는 편이 FE에 단순하고, 응답이 사용자별로 달라지지 않으며, 토큰을 붙여
보내도 그대로 200이라 FE가 어느 쪽으로 구현했든 깨지지 않는다. 반대로 인증 필수로 만들면 로그인
전 화면에서 지역을 훑어볼 수 없다. (구현 근거는 `SecurityConfig`의 `/api/locations/**` 주석)

**Notion 원본에도 반영 완료**되어 모순은 해소됐다. `.agents/Yeolo-SPEC/api-specs/API-LOC-2.md`에서도
`Authorization` 헤더와 `401`이 빠져 있어(SPEC 저장소 PR #1) 원본·명세·구현 셋이 일치한다.

> **주의 — pin 선택 시:** Yeolo-SPEC 명세는 `sync_notion_specs.py`가 Notion에서 생성한다.
> 과거 동기화 커밋 `eedd7ba`(2026-08-03)는 **Notion의 LOC-2 수정보다 이전**이라 401이 남아 있었다.
> 따라서 "동기화 커밋 = 최신 Notion"이 항상 성립하지는 않는다. `3d7b0f9`(2026-10-14)에는 LOC-2 수정이 반영됐다.

## 2026-08-13 명세 개정 반영 (pin `7d5d6b4` → `e54d9bb`)

이번 갱신에서 바뀐 것과 BE 대응은 아래와 같다. 상세 근거는 각 코드의 주석에 남겼다.

| 명세 | 변경 | BE 대응 |
| :--- | :--- | :--- |
| API-AI-2 | stop이 `place`·`transportToNext` **객체**로 재구성되고, AI가 장소 정보를 통째로 준다(provider 식별자·주소·평점·사진·운영시간). 코스에 `coverImageUrl` 추가 | `ItineraryPlaceNormalizer`가 provider 재조회 대신 **AI가 준 장소를 등록**하고 `place.placeId`만 내부 UUID로 치환. 정보가 부족하면 예전 장소명 조회로 폴백 |
| API-COURSE-2 | stop 구조 동일 변경 + `coverImageUrl` | `Itinerary` DTO 재구성, `courses.cover_image_url` 컬럼 추가 |
| API-COURSE-3 | `coverImageUrl` 추가 | 목록 요약에 필드 추가 |
| API-AUTH-1/2 | `recentCourseId` 추가 | `RecentCourseReader` 포트로 최근 코스 1건 조회(소유+공유, 목록 최상단과 같은 코스) |
| API-LOC-2 | `country` 선택 쿼리 파라미터 추가 | 국가로 좁힌 질의 2종 추가. `country`는 ISO alpha-2와 국가 한국어명을 모두 받는다(명세 미규정 → BE 결정) |
| API-PLACE-1(현재 폐기) | `placeEngName` 추가, `photoUrls[]` → `photoUrl` | 장소 도메인·엔티티·응답 반영(`docs/ddl/places.sql`) |
| API-USER-1 | 요청에서 `email` 삭제 | 프로필 수정에서 이메일 제거. 이메일은 이제 OAuth 제공자 값만 따른다 |
| API-BOOKING-1 / DOM-7 | 예약 API 삭제, 제휴가 Trip.com **클라이언트 상수** 방식으로 변경 | BE 대응 없음(구현한 적 없음). **2026-11 개정으로 뒤집혔다** — 제휴처가 마이리얼트립이고 BE 프록시(API-MRT-1~7)다(위 2026-11-05 절) |

**남은 명세 모순:** API-USER-1의 Error Codes에는 `409: 이미 사용 중인 이메일`이 그대로 있으나,
요청에서 `email`이 빠져 **발생시킬 입력이 없다**. 구현하지 않았고 `ErrorCode`에서도 지웠다.

### BE ↔ AI 내부 API (BE가 호출)
| API ID | 파일 | Method · Endpoint | 이슈 |
| :--- | :--- | :--- | :--- |
| API-AI-1 | `API-AI-1.md` | `POST /internal/ai/taste-profile/analysis` — 취향 분석(SSE) | #2, #55, #78 |
| API-AI-2 | `API-AI-2.md` | `POST /internal/ai/courses` — 여행 코스 생성(SSE) | #4, #54 |

### ID 재편 대응표 (옛 → 현행)
SPEC 저장소 갱신으로 ID 체계가 바뀌었다. 옛 문서·이슈에서 마주칠 ID는 아래로 읽는다.

| 옛 ID | 현행 ID |
| :--- | :--- |
| API-FB-1 | API-AUTH-1 |
| API-FB-2 | API-PREF-3 |
| API-FB-4 | API-COURSE-1 |
| API-FB-7 | API-COURSE-2 |
| API-FB-8 | API-PREF-4 |
| API-FB-10 | API-COURSE-3 |
| API-FB-11 | API-AUTH-4 |
| API-FB-12 | API-USER-2 |
| API-BA-1 | API-AI-2 |
| API-BA-6 | API-AI-1 |

`API-FB-3`(설문 성향분석)은 현행 명세에 대응 문서가 없다 — 스코프 밖.

## 도메인 명세 (`.agents/Yeolo-SPEC/domain-specs/`)
| DOM ID | 파일 | 도메인 | 쓰이는 작업 |
| :--- | :--- | :--- | :--- |
| DOM-1 | [DOM-1.md](../.agents/Yeolo-SPEC/domain-specs/DOM-1.md) | 사용자 정보 | #3, #5, #2 |
| DOM-2 | [DOM-2.md](../.agents/Yeolo-SPEC/domain-specs/DOM-2.md) | 취향 정보 | #5 |
| DOM-3 | [DOM-3.md](../.agents/Yeolo-SPEC/domain-specs/DOM-3.md) | 코스 정보 | #6, #4, #1 |
| DOM-4 | [DOM-4.md](../.agents/Yeolo-SPEC/domain-specs/DOM-4.md) | 취향 분석 프로세스 | #2 |
| DOM-5 | [DOM-5.md](../.agents/Yeolo-SPEC/domain-specs/DOM-5.md) | 코스 생성 프로세스 | #6 |
| DOM-6 | [DOM-6.md](../.agents/Yeolo-SPEC/domain-specs/DOM-6.md) | 여행 코스 친구 초대 프로세스 | #49 |

## 기능 명세 (`.agents/Yeolo-SPEC/functional-specs/`)
| FUN ID | 파일 | 기능 |
| :--- | :--- | :--- |
| FUN-1 | [FUN-1.md](../.agents/Yeolo-SPEC/functional-specs/FUN-1.md) | OAuth 로그인 및 세션 진입 처리 |
| FUN-3 | [FUN-3.md](../.agents/Yeolo-SPEC/functional-specs/FUN-3.md) | 사진 데이터 분석 동의 관리 |
| FUN-4 | [FUN-4.md](../.agents/Yeolo-SPEC/functional-specs/FUN-4.md) | 사진 기반 개인 취향 분석 |
| FUN-5 | [FUN-5.md](../.agents/Yeolo-SPEC/functional-specs/FUN-5.md) | 취향 기반 여행 코스 생성 |
| FUN-6 | [FUN-6.md](../.agents/Yeolo-SPEC/functional-specs/FUN-6.md) | 여행 코스 상세 타임라인 표시 |
| FUN-7 | [FUN-7.md](../.agents/Yeolo-SPEC/functional-specs/FUN-7.md) | 코스 확인 화면 친구 초대 |
| FUN-8 | [FUN-8.md](../.agents/Yeolo-SPEC/functional-specs/FUN-8.md) | MBTI 기반 여행 코스 생성 |
| FUN-9 | [FUN-9.md](../.agents/Yeolo-SPEC/functional-specs/FUN-9.md) | 여행 코스 목록 조회 및 관리 |

## 요구사항 (`.agents/Yeolo-SPEC/requirement-specs/`)
| REQ ID | 파일 | 요구사항 | 인수 기준 위치 |
| :--- | :--- | :--- | :--- |
| REQ-3 | [REQ-3.md](../.agents/Yeolo-SPEC/requirement-specs/REQ-3.md) | 개인 취향 분석 | 각 파일 내 인수 기준 |
| REQ-4 | [REQ-4.md](../.agents/Yeolo-SPEC/requirement-specs/REQ-4.md) | 취향 기반 여행 코스 생성 | 각 파일 내 인수 기준 |
| REQ-7 | [REQ-7.md](../.agents/Yeolo-SPEC/requirement-specs/REQ-7.md) | 여행 코스 목록 및 관리 | 각 파일 내 인수 기준 |
| REQ-11 | [REQ-11.md](../.agents/Yeolo-SPEC/requirement-specs/REQ-11.md) | 마이페이지 | 각 파일 내 인수 기준 |

## 인덱스 원문

- [API 전체 목록](../.agents/Yeolo-SPEC/api-specs/api.md)
- [도메인 전체 목록](../.agents/Yeolo-SPEC/domain-specs/domain.md)
- [기능 전체 목록](../.agents/Yeolo-SPEC/functional-specs/functional.md)
- [요구사항 전체 목록](../.agents/Yeolo-SPEC/requirement-specs/requirement.md)
