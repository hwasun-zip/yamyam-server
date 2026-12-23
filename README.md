# yamyam-server

날씨 기반 강남구 맛집 추천 **API 서버**.
데이터 분석에서 검증한 "날씨로 음식 수요 예측(Hit@1 58.8%)" 로직을,
실시간 외부 날씨 연동·캐싱·동시성 제어를 갖춘 REST API로 구현했다.
(분석 원본: https://github.com/hwasun-zip/yamyam)

## 기술 스택
Java 25 · Spring Boot 4 · Spring MVC · JPA/Hibernate · H2 · Caffeine Cache · Open-Meteo API · k6

## 실행
```bash
./gradlew bootRun     # 서버 실행 (Gradle 설치 불필요, wrapper가 9.4.0을 받아 사용)
./gradlew test        # 동시성 · 제휴사 API · 호출 제한 테스트
```

Docker로 실행:
```bash
docker build -t yamyam-server .
docker run --rm -p 8080:8080 -e YAMYAM_USER_KEY_SALT=change-me yamyam-server
curl localhost:8080/api/v1/health
```

## CI/CD
`main`에 push하거나 PR을 열면 GitHub Actions(`.github/workflows/ci.yml`)가 아래 순서로 실행된다.

```
테스트 ──▶ 이미지 빌드 ──▶ 스모크 테스트 ──▶ GHCR 푸시 (main만)
(gradlew test)  (멀티스테이지)   (컨테이너 실제 기동)   (ghcr.io/hwasun-zip/yamyam-server)
```

- **테스트 실패 시 이미지를 만들지 않는다.** 동시성 테스트(요청 300건, 스레드 50개)와 제휴사 API 테스트가 배포의 관문이다.
- **쿠폰 동시성 테스트는 MySQL 8.4에서도 돌린다.** H2는 잠금 방식이 MySQL과 달라, 같은 테스트를 접속 정보만 바꿔 한 번 더 실행한다. 두 테스트를 모두 통과해야 이미지 빌드로 넘어간다.
- **"빌드된 이미지"가 아니라 "실제로 뜨는 이미지"만 배포한다.** 컨테이너를 띄워 헬스체크, 추천 API 응답, API 키 없을 때 401인지까지 확인한 뒤 푸시한다.
- **이미지**: JDK로 빌드하고 JRE만 담은 멀티스테이지 이미지, 비루트 사용자 실행. 의존성 레이어를 분리해 소스만 바뀌면 의존성 다운로드를 건너뛴다.
- **비밀값은 이미지에 넣지 않는다.** 해시 salt와 제휴사 키 목록은 실행 시 환경변수(`YAMYAM_USER_KEY_SALT`, `YAMYAM_API_KEYS`)로 주입한다.
- **태그**: 커밋 SHA(`sha-xxxxxxx`)와 `latest`. 어떤 커밋이 배포됐는지 이미지에서 바로 추적할 수 있다.

## 배포 (Render)
`render.yaml`에 배포 설정을 코드로 둔다. Render 무료 서버(메모리 512MB, CPU 0.1개, 싱가포르)에서 돌고, **CI를 통과한 커밋만 자동 배포**한다 (`autoDeployTrigger: checksPass`).

- **웹과 연결**: [yamyam-web](https://github.com/hwasun-zip/yamyam-web)이 `GET /api/v1/web/today`로 오늘 날씨와 음식 점수를 받는다. 서버가 늦거나 잠들어 있으면 웹이 브라우저 안 계산으로 대신해, 사용자는 기다리지 않는다.
- **키 없는 웹 경로를 어떻게 막나**: 브라우저 코드에는 API 키를 숨길 수 없어서, 웹 경로는 키 대신 **IP별 분당 30회 + 서버 전체 분당 600회** 호출 제한과 **허용 도메인(CORS)**으로 보호한다. CORS는 브라우저만 지키므로 실제 방어선은 호출 제한이다.
- **작은 서버에 맞추기**: 추천에 쓰이지 않는 '기타' 분류 음식점(10,738곳)은 적재하지 않고(`YAMYAM_SKIP_UNCATEGORIZED`), 힙 비율과 GC를 `JAVA_OPTS`로 낮췄다.
- **운영 지표**: `GET /api/v1/stats`에서 실제 트래픽의 날씨 캐시 적중률과 외부 API 호출 수를 본다. 로그에는 약 1km 격자로 반올림한 좌표만 남기고 개인정보는 남기지 않는다.

## 관련 저장소
- 분석: [yamyam](https://github.com/hwasun-zip/yamyam) — 날씨↔음식 검색량 검증, 예측 모델
- 서비스: [yamyam-web](https://github.com/hwasun-zip/yamyam-web) — 웹 배포, 사용자 피드백 30건으로 v2·v3 개선

## 주요 API
- `GET /api/v1/recommendations?lat=37.4979&lng=127.0276` — 실시간 날씨 기반 맛집 추천
  - 위치만 주면 실제 날씨 조회 (더운 날 → 냉면·팥빙수 / 비 → 파전), `&temp=32&precip=20`로 수동 테스트 가능
  - 제휴사 공개 API: 헤더 `X-API-Key` 필수. 로컬 시연용 키는 `yk_test_local_demo` (분당 30회)
  - 명세와 운영 매뉴얼: [`docs/api-spec.md`](docs/api-spec.md)
- `GET /api/v1/web/today?lat=37.4979&lng=127.0276` — 자체 웹 전용. 오늘 날씨(하루 기준)와 다섯 음식의 점수. API 키 대신 호출 제한과 CORS로 보호
- `GET /api/v1/stats` — 운영 지표 (날씨 캐시 요청 수, 적중률, 실제 외부 호출 수)
- `GET /api/v1/coupons/{id}` — 맛집 선착순 할인 쿠폰 조회
- `POST /api/v1/coupons/{id}/issue` — 쿠폰 발급 (동시성 안전, 1인 1매)
  - 헤더 `X-User-Identity` 필수 (본인확인 식별값을 대신함). 없으면 401, 이미 받았거나 품절이면 409

## 동작 원리
1. 위치로 오늘 날씨 조회 (Open-Meteo, 좌표를 1km 격자로 캐싱). 모델이 일 단위 날씨로 학습되어, 오늘 시간별 예보를 하루 평균(기온, 습도, 풍속)과 하루 합계(강수량)로 묶어 쓴다. 하루 예보를 못 받으면(예: 하루 한도 초과 429) 예비 API인 MET Norway의 24시간 예보, 그다음 지금 날씨, 모두 실패하면 기본값을 쓰고 `weather.basis`로 구분한다
2. 날씨값으로 음식별 예측 검색량 계산 후 z-점수 순위화 (학습은 오프라인, 서버는 예측만)
3. 상위 음식 카테고리 음식점을 haversine 거리순으로 반환

## 성능 최적화 (실측)
매 요청의 외부 날씨 API 호출이 병목이었다. 좌표를 약 1km 격자로 양자화한 캐싱(Caffeine, TTL 10분)으로 해결했다.

| 항목 | 결과 |
| --- | --- |
| 단건 응답 (캐시 미스, 외부 호출 포함) | **1,125 ms** |
| 단건 응답 (캐시 히트) | **9.6 ms** (약 117배 개선) |
| 부하 테스트 (k6, 동시 50, 20초) | **706 req/s**, 총 14,148건 |
| 실패율 | **0%** |
| 응답시간 | p50 52 ms · p95 177 ms |

## 동시성 제어
맛집 선착순 할인 쿠폰(한도 100장) 발급에서 정합성을 보장했다.

- **문제 재현**: 락 없이 구현 시 300개 동시 요청이 한도를 초과 발급하고, 갱신 손실로 카운터가 붕괴(예: 6)
- **해결**: 조건 포함 원자적 UPDATE(`... WHERE issued_count < total`)로 DB 행 단위 직렬화에 위임 → 정확히 100장만 발급
- **검증**: 통합 테스트(CountDownLatch, 요청 300건을 스레드 50개로 동시 실행) + 실제 API 동시 요청, 두 방식으로 확인
- 계좌 잔액 차감·이체와 동형의 정합성 문제

## 1인 1매 (인증 연계)
수량 정합성은 지켰지만, 발급 API가 요청자를 받지 않아 **한 사람이 100장을 모두 가져갈 수 있는** 구멍이 남아 있었다.
인증 설계(`docs/auth-design.md`)에 따라 쿠폰은 "같은 계정"이 아니라 "같은 사람" 기준으로 1매만 발급한다.

- 요청자 식별값(설계상 본인확인 CI)은 서비스 비밀키 기반 **HMAC-SHA256**으로 변환해서만 저장한다. 원문은 저장하지 않고, 저장된 값은 다른 서비스의 CI와 대조할 수 없다 (`UserKeyHasher`, 표준 검증값 테스트 포함 `UserKeyHasherTest` 3건).
- HMAC 값도 서비스 안에서는 같은 사람을 알아볼 수 있으므로 개인정보로 다룬다. 처리 목적, 보유 기간, 접근 통제 기준은 `docs/auth-design.md` 4장에 정리했다.
- 수량 차감(조건부 원자적 UPDATE)과 발급 이력 저장((쿠폰, 사용자) 유일 제약)을 한 트랜잭션으로 묶었다. 중복이면 이력 저장에서 실패하고, 차감한 수량까지 함께 롤백된다.
- 검증 (`CouponOnePerPersonTest`): 같은 사람 동시 50회 → 1장 / 서로 다른 300명 → 정확히 100장 / 150명이 2번씩 동시 요청 → 100장, 이력도 서로 다른 100명

## 제휴사 API (인증 · 호출 제한 · 오류 규격)
**왜 만들었나**: 웹 첫날 서술형 의견 18건 중 8건이 강남구 밖도 추천해 달라는 내용이었다. 그날 밤 추천 음식으로 지도 앱의 주변 검색을 여는 링크를 붙이자, 강남구 밖 접속 10회와 주변 검색 클릭 9회가 쌓였다. 사용자는 얌얌에서 먹을 음식을 정하고, 가게는 지도 앱에서 찾고 있었다. 그래서 가게 정보를 이미 가진 서비스(지도 앱, 배달 앱 등)에는 "오늘 날씨에 무엇을 먹을지"라는 판단만 제공하는 편이 낫다고 보고, 추천 기능을 제휴사용 API로 분리했다. 실제 제휴사는 없으며, 명세(`docs/api-spec.md`)를 먼저 쓴 뒤 그대로 구현했다. 판단만 필요하면 `limit=0`으로 음식점 목록 없이 받을 수 있다.

- **API 키 인증**: 키 원문은 저장하지 않고 SHA-256 해시로만 비교한다. 테스트 키로 운영 서버를 부르면 거절한다 (`KEY_SCOPE_DENIED`).
- **키별 분당 호출 제한**: 응답마다 `X-RateLimit-Limit`, `X-RateLimit-Remaining`을, 초과 시 429와 `Retry-After`를 돌려준다.
- **공통 오류 형식** `{code, message, field}`: 제휴사가 `code`만 보고 재시도 여부를 판단할 수 있다. 범위 검증을 추가해, 이전에 500으로 떨어지던 잘못된 입력(예: 음수 `limit`)을 400으로 바로잡았다.
- **날씨 출처 표시** `weather.source`: 날씨 API 장애로 기본값을 쓴 추천인지 제휴사가 구분할 수 있다. 기본값은 캐시하지 않아 장애가 풀리면 바로 복구된다.
- **쿠폰 API는 제휴사에 열지 않는다**: 쿠폰은 본인확인 식별값이 필요한데, 이를 제휴사와 주고받는 것은 개인정보 제3자 제공이 되기 때문이다.
- 검증: `PartnerApiTest`(인증, 오류 규격, 쿠폰 분리 9건), `PartnerRateLimitTest`(고정 시계로 한도, 429, 다음 분 복구 3건), `WebApiTest`(웹 경로, CORS 허용과 거절 6건), `WebClientRateLimiterTest`(IP별, 전체 한도 4건), `WeatherDayAggregationTest`(하루 기준 날씨 3건)

## 데이터
음식점 10,932곳 + 음식별 회귀계수는 분석 노트북 산출물이며, `data-prep/export_data.py`로 추출해 `src/main/resources`에 적재한다.

## 로드맵
- [x] M1 실행되는 스타터 서버
- [x] M2 실제 데이터 적재 + 추천 로직
- [x] M5 실시간 날씨 API 연동 + 캐싱
- [x] M6 k6 부하 테스트 (성능 실측)
- [x] M7 선착순 쿠폰 동시성 제어
- [x] M8 인증 설계 + 쿠폰 1인 1매 (본인확인 연동은 설계만)
- [x] M9 제휴사 API 명세 + API 키 인증 · 호출 제한 · 오류 규격
- [x] M10 Docker 이미지 + GitHub Actions CI (테스트 → 빌드 → 스모크 테스트 → GHCR)
- [x] M11 Render 배포 + 웹 연결 (웹 전용 경로, 호출 제한, CORS, 하루 기준 날씨, 운영 지표)
- [ ] k6 부하 테스트를 CI에 연결 (성능 회귀 감지)
- [ ] docker-compose로 MySQL 전환
- [ ] Kubernetes(kind) + Helm 차트 배포, ArgoCD로 GitOps
- [ ] 위경도 반경 검색 최적화 (공간 인덱스)
- [ ] MySQL 전환 · Redis 분산락으로 다중 서버 대응
