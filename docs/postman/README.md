# Postman 컬렉션 — Yeolo BE

서버의 API를 손으로 찔러보기 위한 Postman 컬렉션입니다. **dev용과 prod용 두 개**가 있습니다.

> ## 세 가지 전제
>
> **① 환경(Environment) 파일은 만들지 않습니다.** 변수는 **컬렉션 변수**(Variables 탭)에 들어 있어
> 임포트만 하면 바로 동작합니다. 환경 파일은 애초에 요청을 담지 못해(`_postman_variable_scope`)
> 컬렉션과 짝을 맞춰 관리해야 하는 부담만 늘립니다.
>
> **② 컬렉션은 환경별로 하나씩입니다.** `dev`와 `main`은 배포 시점이 달라 **API 계약이 서로 다를 수
> 있습니다** — dev가 앞서 나간 기간에는 dev 컬렉션의 요청이 prod에 없습니다. 한 파일에 `baseUrl`만
> 바꿔 쓰면 그 차이가 드러나지 않고 "prod에서 왜 404가 나지?"가 됩니다. 그래서 **파일을 나누되,
> prod 파일은 dev 파일에서 생성**합니다(아래 10절) — 손으로 두 벌을 맞추지 않기 위해서입니다.
>
> **③ 대상은 배포된 서버입니다.** 로컬(`localhost:8080`)을 대상으로는 테스트하지 않습니다.
> 그래서 아래 2절(서버 띄우기)·6절(stub provider)은 **평소에는 쓰지 않는 참고용**입니다.

| 파일 | 용도 |
| :--- | :--- |
| `Yeolo-BE-Dev.postman_collection.json` | **dev 대상.** `baseUrl = https://api-dev.yeolo.app`. 여기가 원본이며, 새 엔드포인트는 이 파일에 추가합니다 |
| `Yeolo-BE-Prod.postman_collection.json` | **prod 대상.** `baseUrl = https://api.yeolo.app`. dev 파일에서 **생성**되므로 직접 고치지 않습니다(10절) |
| `make-prod-collection.py` | 위 prod 파일 생성기. 릴리스(dev→main) 때 돌립니다 |
| `test-account.sql` | dev DB에 조회용 계정 행 하나를 넣는 SQL. 로그인 토큰은 나오지 않습니다(아래 주의) |

> ## ⚠️ prod 컬렉션을 쓸 때
>
> **실사용자 데이터를 건드립니다.** 쓰기 API(프로필 수정·MBTI·동의 저장·코스 생성)는 즉시 영구
> 반영됩니다. 파괴적 요청 둘(회원탈퇴·코스 삭제)은 prod 컬렉션에서 **기본 차단**돼 있습니다 —
> 컬렉션 변수 `allowDestructive`가 `yes`가 아니면 pre-request 스크립트가 **세 겹으로** 막습니다 —
> 요청 목적지를 도달 불가 주소(`blocked.invalid`)로 바꾸고, 러너에서는 `skipRequest()`로
> 건너뛰며, 마지막에 오류를 던져 이유를 보여줍니다. 스크립트 중단이 전송을 막지 못하는 Postman
> 버전에서도 요청이 prod 에 닿지 않습니다. 정말 필요할 때만 `yes`로 바꾸고 **끝나면 반드시
> `no`로 되돌리세요.**
>
> 가드는 실수를 막는 장치일 뿐 권한 통제가 아닙니다. 스크립트를 지우거나 `yes`로 둔 채 잊으면
> 그대로 나갑니다.

### 시크릿은 파일에 넣지 않습니다

서버의 JWT 서명 키는 Postman에 입력하지 않습니다. Postman에서 `internalApiKey`를 채울 때는 반드시
**`Current value` 칸에만** 입력하세요 — `Initial value` 에 넣으면 export 시 파일에 박혀 커밋됩니다.
`baseUrl` · `googleClientId` · `googleRedirectUri` 는 비밀이 아니라 값이 채워진 채로 관리합니다
(client_id 는 어차피 브라우저 주소창까지 노출되는 값입니다).

> 컬렉션 JSON 두 개는 **커밋하지 않습니다**(2026-10-18부터, `.gitignore` 의
> `docs/postman/*.postman_collection.json`). 로컬에 두고 Postman 과 export/import 로 맞춥니다.

> **파일은 위 표의 것들로 유지합니다.** 로컬을 찔러야 할 일이 생기더라도 새 컬렉션이나 환경을
> 만들지 말고 dev 컬렉션의 `baseUrl` 만 `http://localhost:8080` 으로 바꿔 쓰고 되돌리세요.
> 환경별 컬렉션을 늘리는 것은 **배포 대상이 실제로 다른 계약을 서빙할 때**만입니다(dev·prod).

## 1. 임포트

Postman → **Import** → `Yeolo-BE-Dev.postman_collection.json` 드래그. 환경 선택은 필요 없습니다
(변수가 컬렉션 안에 있습니다). 같은 이름의 컬렉션이 이미 있으면 Postman 이 교체할지 물어봅니다.

prod 도 쓰려면 `Yeolo-BE-Prod.postman_collection.json` 을 같은 방식으로 임포트합니다. 사이드바에
**`Yeolo BE`(dev)** 와 **`Yeolo BE (prod)`** 두 개가 뜹니다 — 이름으로 구분하세요. 두 컬렉션의
`accessToken` 은 서로 다른 변수라 **환경별로 각각 로그인**해야 합니다(계정 DB가 다릅니다).

## 2. 서버 띄우기 (로컬을 쓸 때만 — 평소엔 불필요)

평소에는 dev 서버를 그대로 부르므로 이 절을 건너뜁니다. 로컬을 대상으로 바꿨을 때만:

```bash
./gradlew bootRun
```

`00. Health`의 `GET /actuator/health`가 `{"status":"UP"}`이면 준비 완료.

## 3. 토큰 얻기 — 로그인만 씁니다 (`tokenMode = login`)

> **`tokenMode = mint`는 쓰지 않기로 했습니다.** 컬렉션에 기능은 남아 있지만 사용하지 않습니다.
> 이유는 mint가 **실제 인증 경로를 건너뛰기** 때문입니다 — `jwtSecret`으로 토큰을 직접 서명하므로
> 로그인·토큰 발급·Refresh Token 저장이 한 번도 실행되지 않고, 그래서 `POST /api/auth/refresh`나
> 로그아웃처럼 **DB의 세션 행에 의존하는 API를 테스트할 수 없습니다.** 서버 키가 바뀌면 원인이
> 불분명한 401만 남는 것도 겪었습니다. 앞으로 `tokenMode`는 항상 `login`으로 둡니다.

`01. Auth`의 Google/Apple 로그인을 실제로 호출합니다. 성공하면 테스트 스크립트가
`accessToken` · `refreshToken` · `userId`를 환경변수에 자동 저장하고, 이후 모든 요청이
컬렉션 레벨 Bearer Auth로 그 토큰을 씁니다.

- `googleAuthCode`에 넣을 값은 FE OAuth 리다이렉트에서 받은 **1회용 인가 코드**입니다.
  한 번 쓰면 소모되므로 재실행할 때마다 새로 받아야 합니다. 받는 절차는 7절.
- [OAuth 설정](../../README.md#앱과-웹의-oauth-로그인)을 확인하세요. 로그인 시 플랫폼과 등록된 `redirectUri`가 일치해야 합니다.
- Access Token은 **1시간**입니다. 만료되면 로그인을 반복하지 말고 `01. Auth`의
  `POST /api/auth/refresh`를 보내세요(Refresh Token 2주).

### 세션별 검증

FE → BE 요청에 `X-Client-Platform: {{platform}}`을 추가합니다.
앱 요청에만 `X-App-Version: {{appVersion}}`을 보냅니다. 기본 설정에서 앱으로 `GET /api/locations/countries`를 호출해 `1.2.1`은 426, `1.3.0`은 200인지 확인합니다.
426 응답에서는 저장된 토큰을 유지합니다. 아래 검증에는 전용 테스트 계정을 사용하세요.

1. 두 번 로그인해 세션 A와 B의 토큰 쌍을 따로 보관합니다. 같은 플랫폼에서도 두 세션이 모두 유효해야 합니다.
2. A의 Refresh Token을 재발급하면 A의 이전 Refresh Token은 401과 `data.code=INVALID_REFRESH_TOKEN`을 반환하고, B의 기존 Access Token은 계속 사용할 수 있습니다.
3. A의 Access Token으로 `POST {{baseUrl}}/api/auth/logout`을 호출하면 A의 갱신 전후 Access Token과 최신 Refresh Token이 모두 401과 `data.code=SESSION_REVOKED`를 반환해야 합니다.
4. 한 번 더 로그인한 뒤 B의 Access Token으로 `POST {{baseUrl}}/api/auth/logout-all`을 호출합니다. 본문은 생략합니다. HTTP 200과 `{"status":200,"message":"전체 기기 로그아웃 성공","data":null}`을 확인합니다.
5. B와 마지막 세션 모두 `GET /api/users/me/language` 및 토큰 재발급에서 401과 `data.code=SESSION_REVOKED`를 반환해야 합니다. 확인 후 로컬 토큰을 비웁니다.

## 4. 실행 순서

폴더 번호 순서대로 하면 ID를 손으로 복사할 일이 없습니다.

```
00. Health          서버 확인
01. Auth            로그인 → accessToken·refreshToken·userId 자동 저장
03. User            MBTI 등록 → 사진 분석 동의     ← 04·05의 전제조건
04. Taste Profile   성향 분석(SSE) → 조회
05. Course          코스 생성(SSE) → 목록 → 상세   ← courseId 자동 저장
08. Share           공유 링크 생성 → 조회 → 수락    ← 저장된 courseId 사용, shareToken 자동 저장
09. MyRealTrip      공항 → 숙박 지역 → 숙소 → 티켓 → 항공 링크 → 상품 링크 → 쿠폰   ← 지역 검색이 mrtRegionId, 티켓 검색이 mrtProductUrl 자동 저장
```

- `03`의 **사진 분석 동의**를 안 하면 `04`의 성향 분석이 403으로 막힙니다.
- `05` 코스 생성은 MBTI 또는 성향 프로필 중 하나만 있어도 됩니다.
- `02. Location`의 국가 목록 195개와 각국 도시 목록에서 고른 이름을 `05`의 목적지로 사용합니다.
  새 작업에 `일본 / 서울` 또는 `일본 / 도쿄역`을 보내면 SSE 연결과 AI 호출 전에 HTTP 400으로 거절됩니다.
- `05` 코스 상세(API-COURSE-2)의 `data.course.itinerary.days[]`에서 `stops[].place.placeId`가 AI가 제공한 Google Place ID인지 확인합니다.
  [정적 지도 설정](../../README.md#코스-상세의-일차별-지도-설정-선택) 후 공항을 제외한 유효한 장소가 1~15개인 날은 `mapImageUrl`에 서명된 HTTPS URL이 있고 마커가 원래 방문 번호를 유지하는지 확인합니다.
  공항만 있는 날은 `mapImageUrl`이 `null`이고 `stops`에는 공항이 남아 있어야 합니다.
  설정이 빠지거나 URL을 만들 수 없는 날은 `null`이고 일정은 그대로 조회됩니다. 응답 예시나 공유 변수에 실제 지도 URL과 키를 저장하지 마세요.
- `08`은 `05`가 저장한 `courseId`가 있어야 합니다. `05` 끝의 코스 삭제를 이미 돌렸다면 코스를
  다시 만들어야 합니다.
- `02. Location`은 인증이 필요 없어 아무 때나 호출 가능합니다.
- `09. MyRealTrip`(API-MRT-1~7, #131~#134)은 BE 가 마이리얼트립 파트너 API 를 대신 부릅니다. 로그인만 있으면
  되지만 **dev 서버에 `MY_REAL_TRIP_API_KEY` 가 있고 송신 IP 가 파트너에 등록돼 있어야** 200 이 납니다 —
  키가 없으면 500, IP 미등록이면 502 입니다(로그인 만료 401 이 아닙니다). 숙소 조회는 `mrtCheckIn`
  이 **서울 기준 오늘 이후**여야 하므로 날짜가 지나면 변수 값을 올려 줍니다. 앱 요청에는 최소 지원 버전 이상의 `X-App-Version`을 사용하세요.
  쿠폰 목록(API-MRT-7)은 파트너 호출 없이 `myrealtrip_coupons` 테이블을 읽습니다 — 행은 운영이
  `docs/ddl/myrealtrip_coupons.sql`로 넣고 `active`를 켜야 보이며, 켜기 전에는 200 + 빈 배열이 정상입니다.

### 프로필 사진 확인 (API-USER-1)

[R2 프로필 저장소](../../README.md#프로필-사진용-cloudflare-r2)를 설정한 테스트 서버에서
로그인 후 `PATCH /api/users/me/profile`의 multipart `profileImage`에 사진을 첨부합니다.
`data.user.profileImageUrl`을 인증 없이 GET하면 현재 사진의 바이트와 이미지 Content-Type이 반환됩니다.
다시 업로드하면 URL이 바뀌며 이전 URL은 404입니다. 기본 로컬 스텁은 이미지를 저장하지 않습니다.

### `08. Share` — 친구 초대 공유 링크 (API-SHARE-1/2/3)

| # | 요청 | 메모 |
| :-- | :--- | :--- |
| 1 | `POST {{baseUrl}}/api/courses/{{courseId}}/share-links` | 소유자만 가능. Test 스크립트가 응답의 `data.shareToken`을 환경변수 `shareToken`에 저장 |
| 2 | `GET {{baseUrl}}/api/share-links/{{shareToken}}` | **인증 불필요.** 이 요청만 Auth 를 `No Auth`로 두세요(컬렉션 상속을 끊음) — 토큰을 붙여도 200이지만, 비로그인 흐름을 그대로 재현하려면 끄는 편이 낫습니다 |
| 3 | `POST {{baseUrl}}/api/share-links/{{shareToken}}/accept` | 인증 필요. **자기 코스는 400입니다** — 아래 참고 |

세 요청 모두 **Body 없음**(명세상 `{}`)이라 `Content-Type`을 붙이지 않아도 됩니다.

#### 수락(3번)을 성공시키려면 다른 사용자가 필요합니다

공유는 "남에게 보내는" 기능이라, 링크를 만든 계정 그대로 수락하면 명세대로 **400
`수락할 수 없는 공유 링크입니다.`** 가 납니다(자기 자신의 코스). 정상 동작이며, 200을 보려면
수락만 다른 사용자로 보내야 합니다.

로그인 방식에서는 **다른 계정으로 한 번 더 로그인**해서 받은 `accessToken`으로 3번만 보내면
됩니다. 두 계정을 오갈 일이 많으면 로그인 응답의 토큰을 각각 메모해 두고 `accessToken`만
바꿔 끼우세요.

```sql
-- 수락용으로 쓸 다른 사용자 하나 꺼내기 (코스 소유자가 아닌 계정)
-- dev DB 접속은 SSM으로 bastion 경유 (Yeolo-Infra docs/dev-environment.md)
SELECT id, email, display_name FROM users WHERE id <> '<코스 소유자 userId>' LIMIT 5;
```

수락에 성공하면 그 사용자의 `GET /api/courses`(05 폴더) 목록에 공유받은 코스가 함께 나옵니다.
같은 사용자로 3번을 한 번 더 보내면 **400**(이미 수락) 입니다 — 중복 추가되지 않습니다.

#### 실패 응답이 명세대로 나오는지 보기

| 만들어 보는 법 | 기대 |
| :--- | :--- |
| `shareToken`을 아무 문자열로 바꾸고 2번 Send | `404 유효하지 않은 공유 링크입니다.` |
| 링크를 만든 뒤 `05`에서 그 코스를 삭제하고 2번 Send | `404 여행 코스를 찾을 수 없습니다.` (링크가 회수돼도 "코스 없음"이 먼저) |
| (410 만료는 dev에서 재현하기 어렵습니다 — TTL이 7일이라 `SHARE_LINK_TTL`을 짧게 바꿔 재배포해야 합니다. 만료·회수 규칙 자체는 `SavedShareLinkTest`·`ShareLinkServiceTest`가 검증합니다) | `410 만료되었거나 회수된 공유 링크입니다.` |
| 남의 코스 `courseId`로 1번 Send | `403 해당 여행 코스를 공유할 권한이 없습니다.` |

#### 링크는 매번 새로 발급됩니다

1번을 두 번 누르면 `shareToken`이 서로 다르게 나오고 **둘 다 유효합니다.** 서버가 토큰을
해시로만 저장해(Refresh Token과 같은 정책) 기존 링크의 평문을 돌려줄 수 없기 때문입니다.
`shareUrl`의 도메인(`share-link.base-url`, 기본 `https://yeolo.app/share`)은 아직 FE 딥링크
도메인이 확정되지 않은 자리표시자라, 브라우저로 열어도 페이지가 없습니다 — 정상입니다.

### 폴더를 통째로 실행할 때 조심할 것 — 파괴적 요청 2개

Postman **Run folder**는 폴더 안 요청을 위에서부터 전부 보냅니다. 아래 둘은 각 폴더 **맨 끝**에
있으니, 데이터를 남겨야 하면 실행 전에 체크를 끄세요.

| 요청 | 영향 |
| :--- | :--- |
| `05` 끝의 `DELETE /api/courses/:courseId` | 방금 목록 조회가 저장한 코스를 지웁니다. **`08. Share`가 쓸 코스도 함께 사라지고**, 그 코스로 발급한 공유 링크는 회수됩니다 |
| `03` 끝의 `DELETE /api/users/me` | **되돌릴 수 없는 회원탈퇴.** 토큰이 무효가 되고 이후 요청이 전부 401 |

`POST /api/auth/refresh`(`01` 폴더)는 저장된 `refreshToken`으로 토큰을 재발급받아 환경변수를
갱신합니다. **로그인으로 받은 Refresh Token에서만 동작합니다** — 서버가 DB에 저장된 해시와
대조하기 때문에, 직접 서명해 만든 토큰은 서명이 맞아도 거부됩니다(`RefreshTokenService.rotate`).

## 5. SSE 엔드포인트

`POST /api/courses`와 `POST /api/users/me/taste-profile/analysis`는 `text/event-stream`입니다.
Postman 버전에 따라 이벤트가 실시간으로 흐르지 않고 **스트림이 끝난 뒤 전체 본문이 한 번에**
보일 수 있습니다. 단계별 진행을 눈으로 확인하려면 curl을 쓰세요 (`-N` = 버퍼 끄기):

```bash
TOKEN=<accessToken>
JOB_ID=$(uuidgen)
curl -N -X POST http://localhost:8080/api/courses \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -H 'Accept: text/event-stream' \
  -H "Idempotency-Key: $JOB_ID" \
  -d '{"destinationCountry":"일본","destinationCity":"도쿄","startDate":"2026-09-01","totalDays":3,"budget":500000}'
```

또한 LLM 분석이 실측 80초대라 Postman 기본 요청 타임아웃에 걸릴 수 있습니다 —
**Settings → General → Request timeout**을 `0`(무제한)으로 두세요.

### 작업 복구 확인

- 코스 `totalDays`는 `3`처럼 양의 정수로 보냅니다. `3.0`, `3.5`, `"3"`은 작업을 시작하기 전에 HTTP 400으로 거절합니다. `budget`은 소수를 허용합니다.
- 한 작업에서 같은 `step`과 같은 `message`의 조합은 한 번만 표시됩니다. 재구독 시에는 최신 진행 상태부터 받습니다. `:keepalive` 주석은 유휴 타이머만 갱신합니다.
- 코스 생성과 취향 분석 모두 새 작업마다 UUID를 한 번 만들고 POST의 `Idempotency-Key` 헤더에 넣습니다. 누락하거나 UUID 형식이 잘못되면 스트림을 열기 전에 HTTP 400 JSON을 반환합니다.
- 같은 키와 같은 요청을 다시 보내면 새 작업을 만들지 않습니다. 본문을 바꾸면 HTTP 409와 `data: null`을 반환합니다.
- 같은 작업 종류에 다른 키를 보내면 진행 중인 작업이 있는 경우 HTTP 409와 `data.code = JOB_ALREADY_RUNNING`을 반환합니다. 이때 받은 `data.jobId`로 아래 GET을 구독합니다.
- 코스는 `GET /api/courses/generation/{jobId}/events`, 취향 분석은 `GET /api/users/me/taste-profile/analysis/{jobId}/events`로 연결합니다. 시작할 때와 같은 계정의 인증 헤더와 `Accept: text/event-stream`을 사용합니다.
- 완료·실패 후 24시간 동안 최종 이벤트 한 건을 재조회할 수 있습니다. 404일 때는 POST를 자동 반복하지 않습니다.
- 취향 분석은 서로 다른 사진 ID를 보내세요. 역지오코딩 전 최대 20건을 선별하고, 유효한 사진이 5건 미만이면 SSE `error`로 `status: 400`을 받습니다. 원본 사진과 위치 메타데이터는 작업에 저장하지 않습니다.

## 6. 외부 의존 없이 돌려보기 (로컬을 쓸 때만 — 평소엔 불필요)

dev 서버는 provider가 이미 설정돼 있어 이 절은 로컬로 바꿨을 때만 씁니다.
지도 API 없이 사진 전처리를 확인하려면 역지오코딩 스텁으로 띄웁니다.

```bash
GEOCODE_PROVIDER=stub \
PROFILE_IMAGE_PROVIDER=stub \
./gradlew bootRun
```

역지오코딩 스텁은 고정된 주소를 사용합니다. AI 서버는 별도로 준비해야 합니다.

## 7. dev 서버 대상으로 테스트

dev 컬렉션은 `baseUrl = https://api-dev.yeolo.app` 로 이미 채워져 있어, 임포트하면 요청 전부가
dev를 가리킵니다. prod 컬렉션은 같은 자리에 `https://api.yeolo.app` 이 들어 있습니다.

### 환경 변수 현재 상태

값은 컬렉션의 **Variables** 탭에서 봅니다. 서버 JWT 서명 키는 필요하지 않습니다.

| 변수 | 채워진 값 |
| :--- | :--- |
| `tokenMode` | `login` — 로그인으로 받은 `accessToken`을 씁니다. `mint`는 사용하지 않습니다(3절) |
| `platform` | `ios`, `android`, `web` 중 하나. 모바일 브라우저는 `web` |
| `userId` | 로그인 성공 시 자동 저장 |
| `accessToken` | 로그인 성공 시 자동 저장 (1시간). curl에 그대로 복붙용 |
| `refreshToken` | 로그인 성공 시 자동 저장 (2주). **로그인으로만 생깁니다** — 직접 서명해 넣을 수 없습니다 |
| `internalApiKey` | BE↔AI 공유 키 — 8절 |
| `shareToken` | 비어 있음. `08. Share`의 링크 생성 요청이 자동으로 채웁니다 |
| `appVersion` | `1.3.0`. 앱 요청의 `X-App-Version` 헤더 값. 실제 앱 버전으로 바꿔 써도 됩니다 |
| `mrtRegionId` | 비어 있음. `09. MyRealTrip`의 숙박 지역 검색이 첫 결과로 자동으로 채웁니다 |
| `mrtCheckIn` · `mrtCheckOut` | 숙소 조회 날짜. 체크인은 서울 기준 오늘 이후, 체크아웃은 체크인 이후. 항공 링크의 출국·귀국일로도 쓴다 |
| `mrtProductUrl` | 비어 있음. 투어·티켓 검색이 첫 상품의 `productUrl`을 채우고, 상품 제휴 링크 생성이 그것을 `targetUrl`로 보낸다 |

#### 인증 오류 확인

- 보호 API가 401이면 해당 세션의 최신 Refresh Token을 사용해 한 번 갱신합니다. 성공하면 두 토큰을 함께 교체합니다.
- 갱신도 401이면 만료·세션 종료·기존 토큰 재사용 여부를 확인하고 다시 로그인합니다. 서버는 세션별로 저장한 해시를 검증합니다. 본문의 `refreshToken`이 Bearer 헤더보다 우선합니다.
- 구버전의 `sid` 없는 토큰, 비활성 계정이나 존재하지 않는 세션의 토큰은 사용할 수 없습니다.

### 토큰 — Postman에서 Google 로그인하기

1. `platform`을 `web`으로 지정하고, 서버와 같은 `googleClientId` 및 Google과 BE에 모두 등록된 `googleRedirectUri`를 설정합니다. 로컬 예시는 `http://localhost:3000/api/session/google/callback`입니다.
2. 직접 교환을 시험할 때는 테스트용 콜백에서만 1회용 코드를 받습니다. Next.js가 이미 교환한 코드는 재사용할 수 없습니다. 앱에서는 네이티브 SDK가 서버용 클라이언트로 받은 `serverAuthCode`를 사용합니다.
3. `POST {{baseUrl}}/api/auth/google`에 `X-Client-Platform: {{platform}}`과 JSON 본문을 보냅니다.

```json
{"code":"{{googleAuthCode}}","redirectUri":"{{googleRedirectUri}}"}
```

4. 200 응답의 `data.accessToken`, `data.refreshToken`, `data.user.userId`를 저장합니다. 400이면 플랫폼·등록 URI·코드의 만료 및 재사용 여부를 확인합니다.

### 대안 — FE에서 받은 accessToken 붙여넣기

위 과정이 번거로우면, FE에서 Google 로그인 후 받은 `accessToken`을 환경의 `accessToken`에
붙여넣기만 해도 됩니다. `userId`는 서버가 토큰에서 꺼내 쓰므로 채울 필요 없습니다.

### ⚠️ dev 와 prod 가 같은 클러스터·같은 ALB 를 공유한다

`yeolo-dev` EKS 클러스터 하나에 두 환경이 있고, ALB 리스너가 CloudFront 가 붙이는 커스텀 헤더
`X-Yeolo-Env` 로 갈라 보냅니다. **네임스페이스 이름에 `dev` 가 안 붙은 쪽이 prod 라 헷갈립니다.**

| | dev | prod |
| :--- | :--- | :--- |
| CloudFront | `d1eicq4gephyts.cloudfront.net` | `d2hs98q0chb81r.cloudfront.net` |
| k8s 네임스페이스 | `app-dev` | **`app`** |
| DB (같은 RDS) | `yeolo_dev` | `yeolo` |
| 배포 브랜치 | `dev` | `main` |

- `kubectl` 은 **`-n app-dev`** 가 dev 입니다. `-n app` 은 prod 입니다.
- ALB 주소로 직접 호출하면 헤더가 없어 기본 규칙 → **prod** 로 갑니다. 오리진을 직접 찌를 때는
  `-H 'X-Yeolo-Env: dev'` 를 반드시 붙이세요.

### 로컬과 달라지는 점

**(1) provider를 마음대로 못 바꿉니다.** 로컬에서는 `AI_COURSE_PROVIDER=stub` 같은 걸 실행할 때
붙일 수 있지만, dev는 배포된 `was-secrets` 값을 따릅니다. 현재 값 확인:

```bash
kubectl -n app-dev get secret was-secrets \
  -o go-template='{{range $k,$v := .data}}{{$k}}={{$v | base64decode}}{{"\n"}}{{end}}'
```

`AI_COURSE_PROVIDER`가 `stub`이면 코스 생성 결과는 합성 데이터입니다 — API 계약 확인에는 쓸 수
있어도 AI 품질 검증에는 못 씁니다.

**(2) 쓰기 API는 실제 dev DB를 바꿉니다.** 프로필 수정·MBTI 등록·동의 저장·코스 생성은 모두
영구 반영됩니다. FE가 함께 보고 있는 데이터라면 본인 계정으로만 쓰세요. **코스 삭제와 회원탈퇴는
dev에서 되돌릴 수 없습니다** — 4절의 경고를 dev에서는 더 무겁게 받아들이세요.

**(3) 앞단이 CloudFront입니다.** 캐시는 꺼져 있고(`Managed-CachingDisabled`) 헤더는 전부
전달됩니다(`Managed-AllViewerExceptHostHeader`) — 확인했습니다. 남은 미지수는 SSE 하나입니다.

앱은 15초 간격 heartbeat(`SseHeartbeat`)로 프록시 idle 차단을 막고 있어 ALB 기본 60초는 넘깁니다.
CloudFront 오리진 응답 타임아웃도 60초로 잡혀 있어 heartbeat 간격보다 길지만, 코스 생성(80초대)이
실제로 CloudFront를 통과하는지는 **한 번 돌려봐야 압니다.** 504가 나면 앱이 아니라 배포 구성
쪽이니 인프라 담당에게 넘기세요.

## 8. AI 내부 API 직접 호출 — BE인지 AI인지 가르기

`07. Internal AI` 폴더는 **BE를 거치지 않고** AI 내부 API를 직접 부릅니다. `/api/...`가
500 `"성향 분석 처리 중 오류가 발생했습니다."`로 끝날 때 원인을 한 번에 가릅니다 —
여기서 정상이면 AI는 멀쩡한 것이고, 여기서도 깨지면 BE는 결백합니다.

### 준비 (2단계)

AI 서비스는 ClusterIP 전용이라(ingress 없음) 바깥에서 못 부릅니다. 터널부터 엽니다.

```bash
kubectl -n app-dev port-forward deploy/ai 8000:8000   # dev
kubectl -n app     port-forward deploy/ai 8000:8000   # prod (읽기만)
```

그다음 환경변수 `internalApiKey`에 WAS가 실제로 쓰는 값을 넣습니다.

```bash
kubectl -n app-dev get secret was-secrets -o jsonpath='{.data.INTERNAL_API_KEY}' | base64 -d; echo
```

`aiBaseUrl`은 기본값 `http://localhost:8000` 그대로 두면 됩니다. 로컬 AI를 직접 띄웠다면
포트포워딩 없이 그대로 붙습니다.

### 읽는 법

폴더의 **"인증만 확인 (빈 items → 400 기대)"** 요청이 제일 빠릅니다. `items`가 비어 있어
AI는 인증을 통과한 뒤 400을 돌려주므로, **400이 성공 신호**입니다.

| 응답 | 뜻 |
| :--- | :--- |
| `400 분석 가능한 전처리 메타데이터가 부족합니다.` | 키 정상 (인증 통과) |
| `401 내부 인증 실패` | `internalApiKey`가 AI가 기대하는 값과 다름 |
| 연결 거부 | 포트포워딩이 안 떠 있음 |

**단, 이 400은 "인증 통과" 신호로만 쓰세요 — 페이로드가 유효한지는 알 수 없습니다.** AI의
`RequestValidationError` 핸들러(`app/main.py`)가 `/taste-profile` 경로면 **스키마 검증 실패도
똑같은 문구의 400**으로 바꿔 내보내기 때문입니다. 즉 `items`를 아무리 채워 보내도 필드 하나가
어긋나면 이 요청과 구분되지 않는 응답이 옵니다. 그래서 **"유효 항목 9건·3그룹 (200 기대)"** 요청을
같이 둡니다 — 이쪽이 200 + `complete` 이벤트면 스키마까지 정상입니다.
9건인 이유는 5절의 근거 기준(3그룹 × 3방문 × 2일) 때문입니다 — 1건만 보내면 스키마가 맞아도
같은 400 문구가 아니라 "분석 가능한 기록이 부족해요"로 거절됩니다.

어느 필드가 걸렸는지는 AI 로그에 그대로 남습니다:

```bash
kubectl -n app-dev logs deploy/ai --since=1h | grep "Validation Error"
# ... [{'type': 'string_type', 'loc': ('body','items',1,'location','city'), 'input': None}, ...]
```

> **`location`은 `placeTypes`를 뺀 전 필드가 AI 쪽에서 non-nullable입니다.** 한 항목이라도
> `null`이면 요청 **전체**가 반려되므로, 좌표 한 장 때문에 수십 장의 분석이 통째로 죽습니다.
> 실제로 2026-08-18 dev에서 그렇게 터졌습니다 — Google Geocoding이 서울·부산 등 특별시·광역시에
> `locality`도 `administrative_area_level_2`도 안 내려주는 탓에 `city`가 91장 중 90장 비었습니다.
> 지금은 `GoogleReverseGeocodeClient`가 `sublocality_level_1`(구)까지 폴백하고,
> `ImageMetadataPreprocessor`가 그래도 빈 항목은 빼고 보냅니다.

취향 분석 요청의 본문은 `ImageMetadataPreprocessor`가 역지오코딩·시간맥락 파생까지 끝낸
**전처리 결과**입니다. FE가 올리는 EXIF 원본(`latitude`/`longitude`)이 아니라서 `04` 폴더와
본문 모양이 다른 게 정상입니다.

> ⚠️ `INTERNAL_API_KEY`는 **BE와 AI가 공유하는 대칭 키**입니다. JWT_SECRET·DB_URL과 달리
> 환경별로 새로 발급하면 안 됩니다 — 한쪽만 바꾸는 순간 그 환경의 BE→AI 호출이 전부 401이
> 됩니다. 실제로 2026-08-06 dev Environment를 만들면서 이 키만 새로 발급돼 dev의 취향 분석·
> 코스 생성이 전부 401로 죽은 적이 있습니다.

## 9. 컬렉션을 고쳤을 때

**고치는 대상은 언제나 dev 컬렉션입니다.** Postman에서 수정한 뒤 **Export**해서
`Yeolo-BE-Dev.postman_collection.json` 을 덮어쓰세요. 새 이름으로 만들지 않습니다.

| 파일 | 커밋 | 주의 |
| :--- | :--- | :--- |
| `Yeolo-BE-Dev.postman_collection.json` | **X (미추적, gitignore)** | 시크릿 변수는 `Current value` 에만 |
| `Yeolo-BE-Prod.postman_collection.json` | **X (미추적, gitignore)** | **직접 고치지 않습니다** — 10절대로 생성 |

Postman 에서 prod 컬렉션을 만졌다면 export 하지 말고 버리세요. 다음 생성 때 덮어쓰여집니다.

## 10. prod 컬렉션 생성 — 릴리스(dev→main) 때 돌립니다

prod 컬렉션은 dev 파일에서 기계적으로 만듭니다. 두 벌을 손으로 맞추면 반드시 어긋나기 때문입니다.

```bash
python3 docs/postman/make-prod-collection.py   # 생성물은 로컬에만 남는다(미추적)
```

스크립트가 하는 일은 여섯입니다 — `baseUrl` 을 prod 로 교체, 컬렉션 이름·`_postman_id` 를 별개로
변경(같으면 Postman 이 한 컬렉션으로 취급해 덮어씁니다), 컬렉션 설명을 prod 경고문으로 교체,
세션값·시크릿 변수 비우기, 설명문의 dev 전용 문구 치환(`-n app-dev`→`-n app` 등), 파괴적 요청
둘에 `allowDestructive` 가드 삽입.

**돌리는 시점은 dev→main 릴리스 직후입니다.** dev 에만 있는 기능이 prod 컬렉션에 들어가면
"있는데 404" 가 되어 파일을 나눈 의미가 없어집니다. dev 컬렉션만 고치는 평소 작업에서는
돌리지 않습니다.

### prod 에서 값을 따로 확인해야 하는 변수

생성기는 dev 값을 그대로 가져오므로, prod 서버 설정이 다르면 아래 둘은 손으로 맞춰야 합니다.

**생성물(JSON)을 손으로 고치지 마세요** — 다음 재생성에서 조용히 되돌아갑니다. 값이 달라야 하면
`make-prod-collection.py` 의 `PROD_OVERRIDES` 에 적습니다.

| 변수 | 확인 |
| :--- | :--- |
| `googleClientId` | prod 값이 dev와 다르면 `PROD_OVERRIDES` 에 넣습니다 (확인 명령은 아래) |
| `googleRedirectUri` | Google Cloud Console과 해당 플랫폼의 BE 허용 목록에 모두 등록한 주소를 사용합니다. |

```bash
# prod / dev 의 GOOGLE_CLIENT_ID 비교 (한 줄씩 실행)
kubectl -n app     get secret was-secrets -o go-template='{{.data.GOOGLE_CLIENT_ID | base64decode}}{{"\n"}}'
kubectl -n app-dev get secret was-secrets -o go-template='{{.data.GOOGLE_CLIENT_ID | base64decode}}{{"\n"}}'
```

내부 API 테스트에 쓰는 `internalApiKey`는 8절을 참고하세요.
