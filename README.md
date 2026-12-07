# ZIPFIT — Backend (`zipfit`)

> **같이 집 찾고, 비교하고, 투표하고, 실시간으로 둘러보기.** 친구·룸메이트 그룹이 하나의 Workspace에서 대화 → AI 분석 → 입지 검증(경사도·진입성) → 비교 → 투표 → 매물 검색 → 실시간 룸투어까지 이어서 처리하는 서비스의 백엔드 저장소.

2026 계명대학교 컴퓨터공학전공 **캡스톤 디자인(1)** 프로젝트 · 팀 **목데이터**

![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1.1-6DB33F?logo=springboot&logoColor=white)
![Java](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-4169E1?logo=postgresql&logoColor=white)

> 📄 이 README는 Notion [ZIPFIT PRD](https://app.notion.com/p/3ffb90513fa081478a30fd5e21aa6743) v0.8 · [ZIPFIT 기능명세서](https://app.notion.com/p/3ffb90513fa08135b7d9e3e1e0cbe012) v0.9 기준으로 작성되었습니다. Notion 게스트 권한만 있어 Claude 연동이 안 되는 팀원을 위해 **[`PRD.md`](./PRD.md) / [`기능명세서.md`](./기능명세서.md)** 로 전문을 이 저장소에도 미러링해 두었습니다. 원본은 Notion이며, 더 최신일 수 있습니다.

---

## 목차

1. [Overview](#overview)
2. [Core Features](#core-features)
3. [서비스 흐름](#서비스-흐름)
4. [Tech Stack](#tech-stack)
5. [Getting Started](#getting-started)
6. [환경 변수](#환경-변수)
7. [Folder Structure](#folder-structure)
8. [API 개요](#api-개요)
9. [데이터베이스](#데이터베이스)
10. [외부 API 사용 정책 및 법적 고려사항](#외부-api-사용-정책-및-법적-고려사항)
11. [Collaboration Rules](#collaboration-rules)
12. [Team — 목데이터](#team--목데이터)
13. [Schedule](#schedule)
14. [관련 문서](#관련-문서)

---

## Overview

집을 혼자 구할 때는 조건만 맞으면 되지만, **여럿이 함께 구할 때는 합의 과정 자체가 일**이 된다.

| # | 문제 | 설명 |
|---|---|---|
| P1 | 의견 조율의 어려움 | 채팅방에서 나온 의견이 정리되지 않고 흩어져, 어디가 최적의 입지인지 합의하기 어렵다. |
| P2 | 파편화된 입지 정보 | 경사도·일조량·소음 같은 입지 정보가 여러 사이트에 흩어져 있어 후보지끼리 객관적으로 비교하기 어렵다. |
| P3 | 다 같이 방문하기 어려움 | 그룹 전원이 매물을 직접 방문하기엔 시간·비용 부담이 크고 일정을 맞추기 어렵다. |
| P4 | 협업 결과와 매물 검색의 단절 | 논의·비교·투표를 마쳐도 매물을 찾으려면 조건을 다시 입력해 여러 사이트를 따로 검색해야 한다. |

**ZIPFIT은 이 문제를 하나의 Workspace 안으로 가져온다.** 그룹 대화를 로컬 LLM이 분석해 조건을 추출하고, 추천 위치를 공유 지도에 표시하고, 후보지까지 가는 길의 경사도·차량 진입 가능 여부를 공공데이터 + 촬영 이미지 VLM으로 검증한다. 멤버들은 비교표와 찬/반 투표로 합의한 뒤 확정 조건으로 매물 검색 링크를 받고, 방문자 1명이 송출하는 WebRTC 실시간 투어로 함께 집을 둘러본다.

### 목표 (PRD 3장)

- **G1. 협업 의사결정 지원** — 그룹 대화에서 집 조건을 추출하고 추천 위치를 공유 지도에 표시
- **G2. 데이터 기반 입지 검증** — 경사도·차량 진입 가능 여부를 근거·신뢰도와 함께 제공
- **G3. 합의 과정 가시화** — 비교표 + 찬/반 투표로 의견이 갈리는 지점을 표시
- **G4. 검색 연결** — 확정 지역·조건으로 매물 검색 사이트 딥링크 자동 생성
- **G5. 비대면 실사** — 방문자 1명의 모바일 영상을 나머지 멤버가 실시간 시청

### 비목표

매물 크롤링·저장, 상용 거리뷰(카카오·네이버·구글) 이미지 분석, 계약·결제·중개, 녹화 영상 가공(얼굴 블러 등), 자동(비요청) AI 분석, 전국 서비스(대구 시범 지역 한정), 관리자 기능, 배리어프리(휠체어 접근성) 분석은 **하지 않는다**. 지역 커뮤니티·SFU 대규모 투어·모델 재학습은 **캡스톤(2) 범위**다.

**1차 개발 범위(캡스톤(1) MVP)는 PRD 7장의 P0 요구사항 전체**다. 상세는 [`PRD.md`](./PRD.md), [`기능명세서.md`](./기능명세서.md) 참고.

---

## Core Features

> 기능 ID·CRUD·우선순위·예외 규칙의 전체 목록은 [`기능명세서.md`](./기능명세서.md) 3~5장 참고. 여기서는 핵심 흐름(PRD 6장, 0~7단계) 기준으로 요약한다.

| 단계 | 기능 ID | 설명 | 우선순위 |
|---|---|---|---|
| **0. 회원·Workspace** | `AUTH-01~09` | 카카오 로그인(P0) · 자체 회원가입/로그인/비밀번호 재설정(P1) · 내 정보 관리 · 토큰 재발급 | P0 (일부 P1) |
| | `WS-01~04` | Workspace 생성·조회·수정·삭제 | P0 |
| | `MEM-01~06` | 초대 링크 발급(7일 만료)·참여, 멤버 조회, 호스트 위임·내보내기·나가기 | P0 |
| **1. 채팅** | `CHAT-01~02` | 실시간 채팅 전송(WebSocket)·대화 기록 조회. 대화 원본은 AI 분석의 입력. 집보기 화면에서 보낸 메시지는 투어 태그를 붙여 같은 대화에 저장 | P0 |
| **2. AI 위치 추천** | `REC-01~03` | 로컬 LLM이 대화에서 **8가지 조건**(지역·보증금·월세·면적·편의시설·목적지·경사 조건·차량 조건) 추출 → 카카오 로컬 API로 후보 검증 → 추천 이유 생성 → **조건 제안**(대화에 없던 조건도 입지 분석 근거와 함께 제안) | P0 |
| **3. 입지 분석** | `LOC-01~05` | 목적지까지 도보 경로 **경사도**(수치지형도 표고/DEM), **차량 진입성**(건물 외곽선으로 계산한 골목 폭 + 촬영 지점 VLM, 판정이 없으면 프론트가 로드뷰 유무로 1차 판단), 일조(브이월드 건물정보 + 동지 태양 위치)·소음(주변 소음원 거리) 추정(P1), 로드뷰 직접 확인(P1) | P0 (일부 P1) |
| **4. 후보지·비교** | `CAND-01~04`, `CMP-01` | 후보지 추가/조회/제외/이름 수정(좌표·이름만 저장), 경사도·진입성 비교표(요청 시 생성, 미저장) | P0 |
| **5. 투표** | `VOTE-01~03` | 후보지별 찬성/반대 1표(변경 가능), 멤버별 기록·집계, "의견 갈림" 표시 | P0 |
| **6. 조건 확정·매물 연동** | `COND-01~03`, `LINK-01~02` | LLM 추출 조건을 초기값으로 조건 확정(Workspace당 1건), 네이버부동산·다방 검색결과 **딥링크 생성**(크롤링 없음) | P0 |
| **7. 실시간 투어** | `TOUR-01~06·10·11`, `SIG-01~05·07` | 그룹 멤버 누구나 볼 후보지를 골라 시작 → 모바일 웹 송출(지금 호스트, 다른 참여자에게 넘기기 가능) → P2P 우선, 불가 시 TURN 중계, 참여자 모두 목소리 연결 → 끊김 시 자동 재연결·재참여. **최대 6인**(4인부터 검증), **10분 이상 끊김 없이 유지** | P0 (이력 조회는 P1) |
| | `GAME-01~06`, `SIG-06` | 미니게임. 2026-12-07부터 화면에서 새로 시작하지 않는다(지난 결과 화면과 서버 API는 남아 있고 발표 뒤 삭제) | 사용 안 함 |
| | `TOUR-07~09` | 투어 녹화: **투어 시작 때 자동 녹화**(참여자는 참여할 때 동의, 참여자 목소리 포함), 다시보기 때 그 집보기 대화 표시, 녹화 중 표시, **AES-256-GCM 암호화 저장**, 그룹 멤버만 다시 보기, **30일 뒤 자동 삭제** | P1 |
| **공통. 알림** | `NOTI-01~05` | 새 멤버 입장·새 메시지·AI 분석 완료·투표·투어 시작 — 앱 내 알림(P1) → 알림함 → 웹 푸시(P2) | P1 (웹 푸시는 P2) |

> ⚠️ **기존 F-01~F-09 체계는 폐기되었다.** 위 도메인 기능 ID(`AUTH`/`WS`/`MEM`/`CHAT`/`REC`/`LOC`/`CAND`/`CMP`/`VOTE`/`COND`/`LINK`/`GAME`/`TOUR`/`SIG`/`NOTI`)가 PRD FR-xxx 요구사항을 구현 단위로 쪼갠 최신 기준이다.

---

## 서비스 흐름

```mermaid
flowchart TD
    A["0 · 로그인 · Workspace 초대<br/>AUTH · WS · MEM"] --> B["1 · 그룹 채팅<br/>CHAT (대화 원본 저장)"]
    B --> C["2 · AI 분석 요청<br/>REC · 로컬 LLM 8종 조건 추출 → 카카오 로컬 API 검증"]
    C --> D["3 · 입지 분석 확인<br/>LOC · 경사도(표고/DEM) · 진입성(도로폭+VLM)"]
    D --> E["4 · 후보지 추가 · 비교표<br/>CAND · CMP"]
    E --> F["5 · 찬/반 투표<br/>VOTE (멤버당 1표)"]
    F --> G["6 · 조건 확정 · 매물 딥링크<br/>COND · LINK"]
    G --> H["7 · 볼 후보지 선택 → 실시간 투어<br/>TOUR · SIG (P2P/TURN)"]
    N["공통 · 알림<br/>NOTI"] -.-> B
    N -.-> C
    N -.-> F
    N -.-> H
```

---

## Tech Stack

### 적용 (`build.gradle`·`deploy/` 기준, 2026-11-30)

| 계층 | 기술 |
|---|---|
| **Language / Build** | Java 21, Gradle (Groovy DSL), Lombok |
| **Framework** | Spring Boot 4.1.1 (Web MVC, WebSocket, Validation, Mail) |
| **인증** | Spring Security, BCrypt, JWT (jjwt 0.12, 접근 토큰 30분 + 재발급 토큰 14일 httpOnly 쿠키), 카카오·구글 OAuth 2.0 |
| **DB** | Spring Data JPA + PostgreSQL (배포: AWS RDS 서울, 개발: 로컬 PostgreSQL), 구조는 Flyway 마이그레이션. 혼자 빠르게 돌릴 때는 H2(PostgreSQL 모드)도 된다 |
| **실시간** | 순수 WebSocket 3종 (`/ws/workspaces`, `/ws/signaling`, `/ws/notifications`). STOMP는 쓰지 않는다 |
| **WebRTC** | 브라우저 내장 WebRTC + STUN(구글 공개) + TURN(coturn, 시간 제한 자격증명) |
| **외부 연동** | 카카오 로컬 장소 검색(소음 추정), 브이월드 GIS건물통합정보(일조 추정), Gmail SMTP(비밀번호 재설정 메일) |
| **AI 서버** | 자체 GPU 서버의 AI 서버를 HTTP로 호출 (`AI_BASE_URL`, 아래 "AI 서버 연동"). 비우면 `FakeAiClient` 가짜 응답 |
| **인프라** | AWS EC2 서울(t4g.small, Docker Compose: 백엔드 + Caddy HTTPS + coturn) + RDS PostgreSQL, 도메인 `zipfitland.com` (`www`·예전 `zipfit.duckdns.org`는 넘김) |
| **CI/CD** | GitHub Actions(테스트 → ARM 이미지를 GHCR에 푸시) → 서버 타이머가 2분마다 `main` 이미지를 받아 교체 ([`deploy/README.md`](./deploy/README.md)) |

### 아직 적용하지 않은 것

| 계층 | 기술 | 지금 상태 |
|---|---|---|
| **공간 데이터** | PostGIS | 미도입. `latitude`/`longitude` 컬럼에 저장한다 |
| **파일 저장** | S3 | 미도입. 프로필 이미지는 서버 디스크(Docker 볼륨)에 저장한다 |
| **웹 푸시** | Web Push (VAPID) | 구독 저장까지만. 실제 발송은 로그만 남긴다 (NOTI-04/05, P2) |

> 로컬 LLM(대화 → 조건 추출·추천 이유)과 VLM(촬영 지점 차량 진입 판정)은 이 저장소가 아니라 AI 서버에서 돈다. 백엔드는 대화를 익명화해 AI 서버로 보내고 결과만 저장한다 (NFR-016).

---

## Getting Started

### 사전 요구사항

| 항목 | 버전 | 비고 |
|---|---|---|
| JDK | **21** | `build.gradle`의 toolchain 요구사항 |
| PostgreSQL | 14 이상 권장 | 로컬 또는 Docker |
| Git | - | - |

> ⚠️ **JDK 21 관련 주의**
> `build.gradle`이 **Java 21 toolchain**을 요구한다. 로컬에 JDK 21이 없으면
> `./gradlew build` 실행 시 **toolchain 다운로드 저장소 미설정**으로 실패한다.
>
> 해결 방법 **둘 중 하나**:
> 1. JDK 21 직접 설치 (권장 — 예: Temurin 21)
> 2. `settings.gradle`에 Foojay toolchain resolver 플러그인 추가
>    ```groovy
>    plugins {
>        id 'org.gradle.toolchains.foojay-resolver-convention' version '0.8.0'
>    }
>    ```

### 로컬 실행

```bash
# 1. 클론
git clone https://github.com/MockData-Capstone/Backend.git
cd Backend

# 2. PostgreSQL 실행 (Docker 예시)
docker run -d --name zipfit-db \
  -e POSTGRES_DB=zipfit \
  -e POSTGRES_USER=zipfit \
  -e POSTGRES_PASSWORD=zipfit \
  -p 5432:5432 postgres:16

# 3. 비밀값 설정: Backend/.env 를 만들고 KEY=VALUE 로 적는다 (아래 '환경 변수' 섹션 참고)
#    필요한 키 목록은 src/main/resources/application.properties 맨 위 주석에 있다.
#    PostgreSQL 없이 H2로 혼자 돌릴 때: DB_URL=jdbc:h2:mem:zipfit;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1, DB_USERNAME=sa,
#    DB_MIGRATE=false, DB_DDL_AUTO=create-drop (H2는 Flyway 마이그레이션 SQL을 못 돌린다)

# 4. 실행
./gradlew bootRun
```

기본 포트: `http://localhost:8080`

### 빌드 / 테스트

```bash
./gradlew build          # 컴파일 + 테스트 + 패키징
./gradlew test           # 테스트만
./gradlew bootJar        # 실행 가능한 JAR 생성
java -jar build/libs/*.jar
```

테스트는 배포 DB(RDS)와 같은 **PostgreSQL**에서 돈다. 설정은 `application.properties`를 그대로 쓰고, DB만 테스트 전용 DB로 바꾼다(`build.gradle`의 `test` 태스크).

> ⚠️ 테스트는 끝날 때마다 **모든 테이블을 비운다**(`AuthTestSupport.cleanUp()`). 앱 DB(`DB_URL`)로 돌리면 데이터가 지워지므로, `TEST_DB_URL`이 `DB_URL`과 같으면 빌드가 멈춘다.

| 변수 (`.env` 또는 환경 변수) | 기본값 |
|---|---|
| `TEST_DB_URL` | `jdbc:postgresql://localhost:5432/zipfit_test` |
| `TEST_DB_USERNAME` | `postgres` |
| `TEST_DB_PASSWORD` | `postgres` |

- 배포(AWS EC2 + Docker): [`deploy/README.md`](./deploy/README.md) 참고
- CI(GitHub Actions): PR과 `develop`·`main` 푸시마다 PostgreSQL 컨테이너를 새로 띄워 전체 테스트를 돌린다. 설정할 것이 없다.
- 로컬(선택): `TEST_DB_URL`이 없으면 테스트를 건너뛴다(경고만 나오고 빌드는 통과). 로컬에서도 돌리려면 내 PostgreSQL에 빈 DB `zipfit_test`를 만들어 그 주소를 `TEST_DB_URL`에 넣는다. 테스트가 테이블을 비우므로 여러 사람이 같은 테스트 DB를 동시에 쓰지 않는다.

---

## 환경 변수

> 🔐 **API 키는 절대 저장소에 커밋하지 않는다.**
> 설정은 `application.properties` 하나에 있고, 비밀값만 `Backend/.env`(`.gitignore` 대상)에 둔다. 서버가 시작할 때 `.env`를 자동으로 읽는다.
> 운영 환경에서는 환경 변수 또는 AWS Parameter Store / Secrets Manager 사용.

| 변수 | 설명 | 예시 | 필수 |
|---|---|---|---|
| `DB_URL` | PostgreSQL 접속 URL (H2로 혼자 돌릴 때는 `jdbc:h2:mem:...`) | `jdbc:postgresql://localhost:5432/zipfit` | ✅ |
| `DB_USERNAME` / `DB_PASSWORD` | DB 계정 | `zipfit` / - | ✅ |
| `DB_POOL_SIZE` / `DB_CONNECTION_TIMEOUT` | 커넥션 풀 크기 / 연결 대기(ms) | `5` / `30000` (기본값) | ⬜ |
| `JWT_SECRET` | JWT 서명 키 (32바이트 이상) | `openssl rand -base64 48` | ✅ |
| `JWT_ACCESS_EXPIRE` / `JWT_REFRESH_EXPIRE` | 접근 / 재발급 토큰 만료 (Duration) | `30m` / `14d` (기본값) | ⬜ |
| `AUTH_COOKIE_SECURE` / `AUTH_COOKIE_SAME_SITE` / `AUTH_COOKIE_DOMAIN` | 재발급 토큰 쿠키 속성. 프론트·백엔드 도메인이 다르면 `true` / `None` | `false` / `Lax` / 비움 (기본값) | ⬜ |
| `CORS_ALLOWED_ORIGINS` | 프론트 origin (쉼표 구분) | `http://localhost:5173` | ⬜ |
| `FRONTEND_URL` | 비밀번호 재설정 메일 링크의 프론트 주소 | `http://localhost:5173` | ⬜ (AUTH-07) |
| `KAKAO_REST_API_KEY` | 카카오 REST API 키 (로그인, 소음 추정용 장소 검색) | - | ✅ (AUTH-02, LOC-04) |
| `KAKAO_CLIENT_SECRET` | 카카오 로그인 Client Secret (켰을 때만) | - | ⬜ (AUTH-02) |
| `KAKAO_REDIRECT_URI` | 카카오 로그인 콜백 URI (프론트 콜백 페이지) | `http://localhost:5173/oauth/kakao/callback` | ⬜ (AUTH-02) |
| `KAKAO_ADMIN_KEY` | 탈퇴 시 카카오 연결 끊기용 어드민 키 | - | ⬜ (AUTH-06, 없으면 연결 끊기 생략) |
| `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` | 구글 OAuth 2.0 클라이언트 | - | ⬜ (AUTH-02) |
| `GOOGLE_REDIRECT_URI` | 구글 로그인 콜백 URI | `http://localhost:5173/oauth/google/callback` | ⬜ (AUTH-02) |
| `MAIL_USERNAME` / `MAIL_PASSWORD` | 메일 발송용 Gmail 주소 / 앱 비밀번호 16자리 | - | ✅ (AUTH-07, 없이 돌리려면 `spring.mail.*` 주석 처리 → 링크를 서버 로그에 출력) |
| `MAIL_FROM` | 보내는 주소 | `MAIL_USERNAME`과 같음 (기본값) | ⬜ |
| `INVITATION_EXPIRATION` | 초대 링크 만료 (Duration) | `7d` (기본값) | ⬜ (MEM-01) |
| `STORAGE_LOCAL_DIR` / `PUBLIC_BASE_URL` | 업로드 파일 저장 폴더 / 이미지 URL 앞부분 | `uploads` / `http://localhost:8080` | ⬜ (AUTH-05) |
| `RECORDING_DIR` | 2026-12-06 전에 디스크에 저장한 투어 녹화(암호화한 조각)를 읽는 폴더. 새 녹화는 DB에 저장한다. `/uploads`처럼 공개로 서빙하지 않는다 | `recordings` (기본값) | ⬜ (TOUR-07) |
| `RECORDING_ENCRYPTION_KEY` | 녹화 암호화 키 (Base64 32바이트, `openssl rand -base64 32`). 비우면 `JWT_SECRET`에서 만든다(개발용). 바꾸면 기존 녹화를 열 수 없다 | - | ✅ (배포, TOUR-07) |
| `RECORDING_RETENTION` | 녹화 보관 기간 (Duration). 동의 팝업에 그대로 보인다 | `30d` (기본값) | ⬜ (TOUR-09) |
| `WITHDRAWN_RETENTION` | 탈퇴한 회원의 최소 정보(이메일·로그인 방식·가입일·탈퇴일) 보관 기간 (Duration). 개인정보 처리방침과 같아야 한다 | `365d` (기본값) | ⬜ (AUTH-06) |
| `RECORDING_MAX_SIZE` | 녹화 1개 최대 크기, 모든 구간 합계 (넘으면 녹화를 끝낸다) | `4GB` (기본값, 4GiB) | ⬜ (TOUR-07) |
| `RECORDING_TOTAL_LIMIT` | 남아 있는 녹화 전체 크기 상한. 넘으면 새 투어는 녹화 없이 시작한다(`recordingSkipped: true`). 최악은 이 값 + 녹화 1개 최대 크기 | `10GB` (기본값, 10GiB) | ⬜ (TOUR-07) |
| `AI_BASE_URL` | AI 서버 주소. 비우면 `FakeAiClient` 가짜 응답 | - | ⬜ (REC, LOC-01·02) |
| `AI_READ_TIMEOUT` | AI 서버 응답 대기 | `30s` (기본값) | ⬜ |
| `VWORLD_API_KEY` | 브이월드 인증키 (일조 추정용 GIS건물통합정보). 없으면 일조는 "정보 없음" | - | ⬜ (LOC-04) |
| `VWORLD_DOMAIN` | 그 인증키에 등록한 서비스 URL. 로컬에서도 같은 값을 보낸다 | `zipfit.duckdns.org` | ⬜ (LOC-04) |
| `DATA_GO_KR_SERVICE_KEY` | 공공데이터포털 인증키. 국토교통부 **연립다세대 전월세 실거래가 자료**(15126473), **오피스텔 전월세 실거래가 자료**(15126475), **단독/다가구 전월세 실거래가 자료**(15126472)를 활용신청한 키(일반 인증키, Encoding·Decoding 어느 쪽이든 된다). 없으면 실거래가 없이 매물 사이트 링크만 준다 | - | ⬜ (REC-02) |
| `WEBRTC_STUN_URLS` | STUN 서버 (쉼표 구분) | `stun:stun.l.google.com:19302` (기본값) | ⬜ (TOUR) |
| `WEBRTC_TURN_URLS` / `WEBRTC_TURN_SECRET` | TURN 서버 주소 / coturn `static-auth-secret`과 같은 값. 비우면 STUN만 준다 | - | ⬜ (TOUR, SIG) |
| `WEBPUSH_VAPID_PUBLIC_KEY` | 웹 푸시 VAPID 공개키. 비우면 웹 푸시 미사용 | - | ⬜ (NOTI-04, P2) |

설정값 중 환경 변수로 바꾸지 않는 것(`application.properties`에 고정): 투어 최대 인원 6명(`tour.max-participants`), 호스트 재참여 대기 3분, 가위바위보 라운드 10초, AI 분석에 넣는 최근 메시지 300개·분석 제한 5분, 비밀번호 재설정 링크 30분. 배포 서버의 값은 `deploy/.env`([`deploy/README.md`](./deploy/README.md))에서 정한다.

> ⚠️ OpenAI 등 **외부 LLM API 키는 두지 않는다.** 대화 분석은 반드시 자체 GPU 서버의 로컬 LLM에서만 처리한다(NFR-016).

---

## Folder Structure

도메인별 패키지 구조를 사용한다. 루트 패키지는 `com.mockdata.zipfit`이며, 패키지명은 [`기능명세서.md`](./기능명세서.md) 3장의 기능 ID 접두사와 1:1로 맞춘다.

```
src/main/java/com/mockdata/zipfit/
├── ZipfitApplication.java    # 엔트리포인트
│
├── auth/                      # AUTH-01~09: 회원가입, 카카오/구글/자체 로그인, 토큰 재발급, 내 정보 (oauth/: 공급자 연동)
├── workspace/                 # WS-01~04, MEM-01~06: Workspace, 멤버, 초대 링크
├── chat/                      # CHAT-01~02: 채팅 메시지, Workspace 소켓(/ws/workspaces)
├── ai/                        # AI 서버 클라이언트 (HttpAiClient / AI_BASE_URL이 없으면 FakeAiClient), 요청·응답 DTO
├── recommendation/            # REC-01~02: AI 분석 요청·상태, 추천 위치
├── location/                  # LOC-04: 일조(sunlight/, building/ 브이월드)·소음(noise/, place/ 카카오 장소 검색) 추정
├── candidate/                 # CAND-01~04: 후보지 CRUD, 입지 정보(LocationInfo: 경사도·진입성·골목 폭·일조·소음) 저장
├── comparison/                # CMP-01: 비교표 생성 (요청 시, 미저장)
├── vote/                      # VOTE-01~03: 후보지 투표
├── condition/                 # COND-01~03: 확정 조건, REC-03: 조건 제안
├── listinglink/               # LINK-01~02: 매물 검색 딥링크 생성 (ListingSites)
├── minigame/                  # GAME-01~06: 방문자 선정 미니게임
├── tour/                      # TOUR-01~09: 실시간 투어 세션 관리, ICE 서버 자격증명, 녹화(동의·암호화 저장·자동 삭제)
├── signaling/                 # SIG-01~06: WebRTC 시그널링 소켓 (SDP/ICE 중계)
├── notification/              # NOTI-01~05: 알림 발송, 알림함, 웹 푸시 구독
└── common/
    ├── config/                # SecurityConfig, WebSocketConfig
    ├── dto/, entity/          # 공통 응답·기반 엔티티
    ├── event/                 # 도메인 간 이벤트 (Workspace 삭제·회원 탈퇴 정리, 실시간 통지)
    ├── exception/             # GlobalExceptionHandler
    ├── mail/                  # 비밀번호 재설정 메일
    ├── security/              # JwtAuthenticationFilter, CurrentUser
    ├── storage/               # 업로드 파일 저장 (로컬 디스크)
    └── websocket/             # WebSocket 인증·연결 관리·메시지 형식
```

### 도메인 패키지 내부 규칙

```
<domain>/
├── controller/    # REST 엔드포인트 (요청/응답 DTO 변환만)
├── service/       # 비즈니스 로직
├── repository/    # JPA Repository
├── entity/        # JPA 엔티티
└── dto/           # Request / Response DTO
```

- **Controller는 로직을 갖지 않는다.** 검증 후 Service 호출까지만.
- **엔티티를 API 응답으로 직접 반환하지 않는다.** 반드시 DTO 변환.
- 도메인 간 호출은 **Service 레이어를 통해서만** 한다 (Repository 직접 참조 금지).
- 비교표(`comparison`)·매물 검색 링크(`listinglink`)·시그널링 메시지는 **영속화하지 않는다** — 요청 시 계산/중계만 한다([`기능명세서.md`](./기능명세서.md) 4장 CRUD 매트릭스 참고).

---

## API 개요

> 경로·메서드는 [`API명세서.md`](./API명세서.md)(노션 미러)를 따르고, 동작이 [`기능명세서.md`](./기능명세서.md)·[`PRD.md`](./PRD.md)와 다르면 기능명세서·PRD를 따른다. 저장소 미러는 2026-12-03에 구현 기준으로 고쳤고, 노션 원본과 다른 점은 아래 "노션 API명세서와 다른 점"에 모은다.

### 공통 규약

**요청**
- JSON 본문, 필드는 camelCase. 로그인이 필요한 API는 `Authorization: Bearer {accessToken}` 헤더를 붙인다.
- 로그인 유지: 접근 토큰(30분)은 응답 본문으로 받아 메모리에 두고, 재발급 토큰(14일)은 httpOnly 쿠키(`refresh_token`, 경로 `/api/auth`)로만 주고받는다. 자바스크립트로는 읽을 수 없다. 프론트는 axios에 `withCredentials: true`를 켜고, 새로고침 직후 `POST /api/auth/token/refresh`(본문 없음)로 접근 토큰을 다시 받는다.
- 수정(`PATCH`)은 보낸 필드만 바꾼다. 보내지 않은 필드는 그대로다.

**응답**
- 데이터를 감싸지 않고 바로 준다(`{ success, data }` 같은 껍데기 없음). ID는 숫자, 시간은 ISO 8601 UTC 문자열(`"2026-11-01T05:30:00Z"`)이다.
- 값이 없는 필드는 `null`이거나 응답에서 빠진다.

| 상황 | 상태 코드 | 본문 |
|---|---|---|
| 조회·수정 성공 | 200 | 리소스 |
| 생성 성공 | 201 | 만든 리소스 |
| 삭제 성공 | 204 | 없음 |
| 목록 | 200 | `{ "items": [...] }` (비어 있으면 `[]`) |
| 커서 목록 | 200 | `{ "items": [...], "nextCursor": "123", "hasNext": true }`. 다음 페이지는 `nextCursor`를 그대로 넘긴다 |
| "없음" 상태 (현재 초대 링크·진행 중 게임·투어) | 200 | 해당 키가 `null`. 예: `{ "invitation": null }` |

**에러** — `{ "code": "NOT_WORKSPACE_MEMBER", "message": "Workspace 멤버만 이용할 수 있습니다." }`
- 400 입력 오류: `INVALID_INPUT`이면 `errors: [{ "field", "message" }]`로 잘못된 필드를 모두 알려준다 (COM-10).
- 401 로그인 필요 (`AUTH_TOKEN_EXPIRED`면 `/api/auth/token/refresh`로 재발급 후 다시 요청), 403 권한 없음, 404 없음, 409 중복·상태 충돌, 410 만료된 초대 링크.
- 화면에 보여줄 문구는 `message`를 그대로 쓰면 된다. 분기는 `code`로 한다.

**WebSocket**
- 접속: `ws://{host}/ws/...?token={accessToken}` (브라우저 WebSocket은 헤더를 붙일 수 없어 쿼리로 받는다).
- 메시지: `{ "type": "CHAT_MESSAGE", "data": {...}, "sentAt": "..." }`. 클라이언트가 보낼 때는 `{ "type", "data" }`만 보낸다.
- 처리하지 못한 요청은 보낸 연결에만 `{ "type": "ERROR", "data": { "code", "message", "requestId" } }`로 알린다.
- 서버가 연결을 닫는 사유(close code):

| code | 뜻 | 클라이언트 처리 |
|---|---|---|
| 4400 | 접속 주소의 파라미터가 잘못됨 | 주소 확인 |
| 4401 | 토큰이 없거나 유효하지 않음 | 다시 로그인 |
| 4402 | 접근 토큰 만료 (연결 중 만료돼도 닫힌다) | 재발급 후 다시 접속 |
| 4403 | 멤버·참여자가 아님, 나감, 내보내짐 | 목록 화면으로 |
| 4404 | Workspace가 없거나 삭제됨, 투어가 끝남 | 목록 화면으로 |
| 4409 | 같은 회원이 다른 탭에서 시그널링에 새로 접속함 | 이 연결로는 다시 접속하지 않는다 |

### 구현된 API

| Method | Endpoint | 설명 | 기능 ID |
|---|---|---|---|
| `POST` | `/api/auth/signup` | 자체 회원가입 (가입 즉시 토큰 발급, `privacyAgreed` 필수) | AUTH-01 |
| `GET` | `/api/auth/email-availability?email=` | 이메일 중복 확인 | AUTH-01 |
| `GET` | `/api/users/nickname-availability?nickname=` | 닉네임 중복 확인 (로그인 불필요) | AUTH-01·05 |
| `GET` | `/api/auth/{kakao\|google}/authorize-url` | 소셜 인가 URL (앱 키는 서버에만) | AUTH-02 |
| `POST` | `/api/auth/{kakao\|google}` | 소셜 로그인 → `LOGIN` / `SIGNUP_REQUIRED`, 같은 이메일 자체 계정이 있으면 409 + `linkToken` | AUTH-02 |
| `POST` | `/api/auth/signup/social` | 소셜 최초 가입 (가입 토큰 + 개인정보 동의 + 닉네임) | AUTH-02 |
| `POST` | `/api/auth/{kakao\|google}/link` | 소셜 로그인 중 같은 이메일 계정 연동 (linkToken + 비밀번호) | AUTH-08 |
| `POST` | `/api/auth/login` | 자체 로그인 | AUTH-03 |
| `POST` | `/api/auth/token/refresh`, `/api/auth/logout` | 토큰 재발급 / 로그아웃 (재발급 토큰은 쿠키로 주고받음, 본문 없음) | AUTH-09 |
| `POST` | `/api/auth/password-reset/request`, `/confirm` | 비밀번호 재설정 메일 요청 / 새 비밀번호 설정 | AUTH-07 |
| `GET` | `/api/users/me` | 내 정보 조회 (`hasPassword` 포함) | AUTH-04 |
| `PATCH` | `/api/users/me` | 내 정보 수정: `nickname`, `currentPassword` + `newPassword` 중 보낸 것만 | AUTH-05 |
| `PATCH` | `/api/users/me/profile-image` | 프로필 이미지 변경 (multipart `image`, jpg·png·webp 5MB). `image`를 비우면 기본 이미지 | AUTH-05 |
| `POST` | `/api/users/me/social/{kakao\|google}` | 내 정보 화면에서 소셜 계정 연동 (인가 코드 + 비밀번호) | AUTH-08 |
| `DELETE` | `/api/users/me` | 회원 탈퇴 (다른 멤버가 있는 Workspace의 호스트면 409). 이메일·로그인 방식·가입일·탈퇴일만 1년 보관 | AUTH-06 |
| `POST` | `/api/workspaces` | Workspace 생성 (이름 30자, 설명 200자) | WS-01 |
| `GET` | `/api/workspaces` | 내 Workspace 목록 (최근 활동순) | WS-02 |
| `GET` | `/api/workspaces/{workspaceId}` | Workspace 상세 (`myRole` 포함) | WS-02 |
| `PATCH` | `/api/workspaces/{workspaceId}` | Workspace 수정 (호스트) | WS-03 |
| `DELETE` | `/api/workspaces/{workspaceId}` | Workspace 삭제 (호스트) | WS-04 |
| `POST` | `/api/workspaces/{workspaceId}/invitations` | 초대 링크 발급 (호스트, 7일, 다시 발급하면 이전 링크 무효) | MEM-01 |
| `GET` | `/api/workspaces/{workspaceId}/invitations/current` | 현재 초대 링크 (없으면 `invitation: null`) | MEM-01 |
| `GET` | `/api/invitations/{token}` | 초대 정보 (로그인 불필요, 만료면 410) | MEM-02 |
| `POST` | `/api/invitations/{token}/accept` | 초대 수락 → `{ workspaceId, alreadyMember }` | MEM-02 |
| `GET` | `/api/workspaces/{workspaceId}/members` | 멤버 목록 (참여순) | MEM-03 |
| `PATCH` | `/api/workspaces/{workspaceId}/host` | 호스트 위임 `{ userId }` | MEM-04 |
| `DELETE` | `/api/workspaces/{workspaceId}/members/{userId}` | 멤버 내보내기 (호스트) | MEM-05 |
| `DELETE` | `/api/workspaces/{workspaceId}/members/me` | Workspace 나가기 | MEM-06 |
| `GET` | `/api/workspaces/{workspaceId}/messages?before=&after=&size=` | 대화 기록 (시간순, 기본 50·최대 100개). 집보기 화면에서 보낸 메시지는 `tour`가 있다(`CHAT_MESSAGE`와 같음) | CHAT-02 |
| `WS` | `/ws/workspaces?workspaceId=&token=` | Workspace 소켓: 채팅과 실시간 동기화 | CHAT-01 |
| `POST` | `/api/workspaces/{workspaceId}/recommendations` | AI 분석 요청 → 202 (대화 없음·분석 중이면 409) | REC-01 |
| `GET` | `/api/workspaces/{workspaceId}/recommendations` | 최근 분석 상태 + 최근 완료된 분석의 추천 위치 (`addedAsCandidate`, 범위 반경 `radiusMeters` 포함). 직전 완료 분석의 추출 조건 `previousConditions`(첫 분석이면 null) | REC-02 |
| `POST` | `/api/workspaces/{workspaceId}/candidates` | 추천 위치를 후보지로 추가 `{ recommendationId }`, 입지 정보 산출 | CAND-01, LOC-01·02 |
| `GET` | `/api/workspaces/{workspaceId}/candidates` | 후보지 목록 (입지 정보·투표 집계 요약) | CAND-02 |
| `GET` | `/api/candidates/{candidateId}` | 후보지 상세 (입지 정보) | CAND-02, LOC-03 |
| `PATCH` | `/api/candidates/{candidateId}` | 후보지 이름 수정 `{ name }` | CAND-04 |
| `DELETE` | `/api/candidates/{candidateId}` | 후보지 제외 (멤버 누구나, 연관 투표 삭제) | CAND-03 |
| `POST` | `/api/candidates/{candidateId}/votes` | 투표 `{ choice: AGREE \| DISAGREE }` | VOTE-01 |
| `PATCH` | `/api/candidates/{candidateId}/votes/me` | 내 투표 변경 | VOTE-03 |
| `GET` | `/api/workspaces/{workspaceId}/votes` | 후보지별 찬성·반대, 의견 갈림(`split`), 멤버별 선택 | VOTE-02 |
| `GET`, `POST` | `/api/workspaces/{workspaceId}/comparisons?candidateIds=` | 비교표 (요청 시 생성, 저장 안 함, 2개 미만이면 409) | CMP-01 |
| `GET` | `/api/workspaces/{workspaceId}/condition-suggestions` | 조건 제안 (근거 후보지 포함, 없으면 빈 목록) | REC-03 |
| `POST` | `/api/workspaces/{workspaceId}/condition-suggestions/{SLOPE\|VEHICLE_ACCESS}/accept` | 제안 받아들이기 → 조건 초기값(확정했으면 확정 조건)에 반영 | REC-03 |
| `GET` | `/api/workspaces/{workspaceId}/condition` | 확정 조건 + 초기값 `{ condition, draft }` (확정 전 `condition: null`) | COND-02 |
| `POST` | `/api/workspaces/{workspaceId}/condition` | 조건 확정 (Workspace당 1건) | COND-01 |
| `PUT` | `/api/workspaces/{workspaceId}/condition` | 확정 조건 수정 (화면 값 전체, 마지막 수정자 기록) | COND-03 |
| `GET` | `/api/workspaces/{workspaceId}/listing-links?candidateId=` | 매물 검색 링크 (사이트별 url, 반영·제외한 조건) | LINK-01·02 |
| `GET` | `/api/workspaces/{workspaceId}/rent-deals?latitude=&longitude=&radiusMeters=500` | 추천 범위(원) 안 최근 6개월 전월세 실거래가(연립다세대·오피스텔, 지번 위치)와 네이버 부동산·다방 링크. 각 거래에 그룹 조건(확정 조건, 없으면 분석 초안) 범위 안인지 `matchesCondition`. 지번이 없는 단독·다가구는 법정동 단위 통계 `dongStats`(동 중심 좌표, 계약·전세·조건 맞는 수, 월세 전체와 원룸(33㎡ 이하) 보증금·월세 중간값). 키가 없으면 `available: false`와 링크만 | REC-02, LINK-01 |
| `POST` | `/api/workspaces/{workspaceId}/minigames` | 미니게임 시작 `{ type: ROULETTE \| ROCK_PAPER_SCISSORS, participantUserIds, visitorRule: WINNER \| LOSER }` | GAME-01 |
| `GET` | `/api/workspaces/{workspaceId}/minigames/current` | 진행 중인 게임 (없으면 `game: null`) | GAME-05 |
| `GET` | `/api/workspaces/{workspaceId}/minigames` | 끝나거나 중단된 게임 이력 | GAME-06 |
| `GET` | `/api/minigames/{gameId}` | 게임 결과 (확정 전 `visitor: null`, 진행 중 라운드의 선택은 비공개) | GAME-03 |
| `POST` | `/api/minigames/{gameId}/draw` | 룰렛 추첨 | GAME-02 |
| `POST` | `/api/minigames/{gameId}/rounds/{roundNo}/choices` | 가위바위보 선택 `{ choice: ROCK \| PAPER \| SCISSORS }` (10초 안에 안 내면 서버가 무작위) | GAME-02 |
| `DELETE` | `/api/minigames/{gameId}` | 게임 중단 (시작한 멤버). 지우지 않고 `ABORTED`가 된 게임을 200으로 돌려준다 | GAME-04 |
| `POST` | `/api/workspaces/{workspaceId}/tours` | 투어 시작 (그룹 멤버 누구나, 시작한 멤버가 방문자이자 처음 호스트) → `{ tour, signalingPath, ice }`. 녹화도 함께 시작한다(녹화 합계가 상한 이상이면 녹화 없이, `recordingSkipped: true`) | TOUR-01, TOUR-07 |
| `GET` | `/api/workspaces/{workspaceId}/tours/current` | 투어 상태·참여자·연결 상태 (없으면 `tour: null`) | TOUR-03 |
| `GET` | `/api/workspaces/{workspaceId}/tours` | 종료된 투어 이력 | TOUR-06 |
| `POST` | `/api/tours/{tourId}/participants?recordingConsent=` | 투어 참여 (호스트 포함 최대 6명) → `{ tour, signalingPath, ice }`. 녹화 중이면 `recordingConsent=true`로 동의해야 한다(아니면 409 `RECORDING_CONSENT_REQUIRED`) | TOUR-02, TOUR-07 |
| `DELETE` | `/api/tours/{tourId}/participants/me` | 투어 나가기 (호스트가 아닌 참여자. 호스트를 넘긴 사람도 나갈 수 있다) | TOUR-04 |
| `DELETE` | `/api/tours/{tourId}` | 투어 종료 (지금 호스트) | TOUR-04 |
| `POST` | `/api/tours/{tourId}/rejoin` | 지금 호스트 재참여 (3분 안에 돌아오지 않으면 자동 종료) | TOUR-05 |
| `POST` | `/api/tours/{tourId}/host-handoff` | 호스트 넘기기 요청 (지금 호스트) `{ targetUserId }` → 201 `{ tourId, from, target, expiresAt }`. 대상은 지금 연결된(`CONNECTED`) 다른 참여자(아니면 409 `HOST_HANDOFF_TARGET_UNAVAILABLE`). 요청은 투어당 1건, 60초 유효, 새 요청이 이전 요청을 대신한다 | TOUR-11 |
| `POST` | `/api/tours/{tourId}/host-handoff/accept` | 호스트 넘기기 수락 (요청받은 참여자) → 바뀐 투어 상태. 호스트와 역할이 서로 바뀌고 넘긴 사람의 열린 녹화 구간이 닫힌다. 요청이 없거나 60초가 지났으면 409 `NO_HOST_HANDOFF_REQUEST` | TOUR-11 |
| `POST` | `/api/tours/{tourId}/host-handoff/reject` | 호스트 넘기기 거절 (요청받은 참여자) → 204 | TOUR-11 |
| `GET` | `/api/tours/{tourId}/ice-servers` | STUN·TURN 서버와 시간 제한 자격증명 (`expiresAt` 전에 다시 받기) | TOUR-02 |
| `POST` | `/api/recordings/{recordingId}/segments` | 녹화 구간 열기 (지금 호스트, 화면이 녹화를 시작할 때마다. 호스트를 넘기면 새 호스트가 다음 구간을 연다) `{ mimeType }` → `{ segmentNo }`. 열려 있던 구간은 닫힌다 | TOUR-07 |
| `PUT` | `/api/recordings/{recordingId}/segments/{segmentNo}/chunks/{seq}` | 녹화 조각 올리기 (그 구간을 연 사람, `application/octet-stream`, 구간마다 0부터 순서대로, 조각 10MB, 닫힌 뒤 2분까지 받음) → `{ chunkCount, sizeBytes }` | TOUR-07 |
| `GET` | `/api/workspaces/{workspaceId}/recordings` | 다시 볼 수 있는 녹화 (최신순, 그룹 멤버, 구간 목록 `segments` 포함. 구간 `endedAt`은 닫힌 시각과 마지막 조각을 받은 시각 중 이른 쪽. 본 후보지 `candidate: { candidateId, name }`, 후보지 없이 시작했으면 `null`) | TOUR-08 |
| `POST` | `/api/recordings/{recordingId}/tickets` | 재생 티켓 (그룹 멤버) → `{ ticket, expiresAt }`. 녹화 1건·받은 회원에 묶이고 30분 동안 여러 번 쓴다 | TOUR-08 |
| `GET` | `/api/recordings/{recordingId}/messages` | 다시보기 대화 (그룹 멤버, 끝난 녹화만). 녹화한 집보기에서 보낸 메시지를 시간순으로 → `{ items: [{ messageId, sender, content, deleted, createdAt, offsetMs }] }`. `offsetMs`는 녹화 시작 시각(투어 시작 시각과 같다)부터 보낸 시각까지(밀리초), 구간이 여러 개여도 이어서 센다 | TOUR-08 |
| `GET` | `/api/recordings/{recordingId}/segments/{segmentNo}/video?ticket=` | 구간 영상 (로그인 토큰 대신 티켓, `Range` 한 범위면 206, 범위가 틀리면 416, `Cache-Control: no-store`) | TOUR-08 |
| `DELETE` | `/api/recordings/{recordingId}` | 녹화 삭제 (녹화를 시작한 집보기 호스트·동의한 참여자·그룹 호스트, 녹화 중에는 불가. 조각·구간·동의 기록을 함께 지운다) | TOUR-09 |
| `WS` | `/ws/signaling?tourId=&token=` | WebRTC 시그널링, 호스트 넘기기 알림, 캠·마이크 상태 | SIG-01~05, SIG-07, TOUR-11 |
| `GET` | `/api/notifications?cursor=&size=&unreadOnly=` | 알림함 (최신순, 2주 보관) → `{ items, nextCursor, hasNext, unreadCount }` | NOTI-02 |
| `GET` | `/api/notifications/unread-count` | 읽지 않은 개수 | NOTI-02 |
| `PATCH` | `/api/notifications/{notificationId}/read` | 한 건 읽음 → `{ notificationId, unreadCount }` | NOTI-03 |
| `PATCH` | `/api/notifications/read-all` | 전체 읽음 → `{ updatedCount, unreadCount }` | NOTI-03 |
| `GET` | `/api/push-subscriptions/vapid-public-key` | VAPID 공개키 (`enabled: false`면 웹 푸시 미사용) | NOTI-04 |
| `POST` | `/api/push-subscriptions` | 웹 푸시 구독 (`PushSubscription.toJSON()` 그대로) | NOTI-04 (P2) |
| `DELETE` | `/api/push-subscriptions?endpoint=` | 웹 푸시 구독 해제 | NOTI-05 (P2) |
| `WS` | `/ws/notifications?token=` | 알림 소켓 | NOTI-01 |

**Workspace 소켓 메시지** (`/ws/workspaces`)

| 방향 | type | data |
|---|---|---|
| 클라이언트 → 서버 | `CHAT_SEND` | `{ clientMessageId, content, tourId }` (내용 1~1,000자, 같은 clientMessageId는 다시 저장하지 않음). `tourId`는 집보기 화면에서 보낼 때만 넣는다. 그 집보기가 이 그룹에서 진행 중이고 보낸 사람이 지금 참여자여야 한다(아니면 `TOUR_NOT_FOUND`·`TOUR_NOT_IN_PROGRESS`·`NOT_TOUR_PARTICIPANT`) |
| 서버 → 전원 | `CHAT_MESSAGE` | `{ messageId, workspaceId, clientMessageId, sender, content, deleted, createdAt, tour }`. `tour`는 집보기 화면에서 보낸 메시지면 `{ tourId, visitor: { userId, nickname }, candidate: { candidateId, name } }`, 아니면 `null`. `visitor`는 집보기를 시작한 사람(호스트를 넘겨도 그대로), `candidate`는 후보지 없이 시작했으면 `null` |
| 서버 → 전원 | `MEMBER_JOINED` | 멤버 목록 항목과 같음 |
| 서버 → 전원 | `MEMBER_LEFT`, `MEMBER_KICKED` | `{ userId }` (당사자는 받은 뒤 4403으로 닫힘) |
| 서버 → 전원 | `MEMBER_ONLINE`, `MEMBER_OFFLINE` | `{ userId }` (같은 회원이 여러 탭이면 첫 연결·마지막 해제 때만 보낸다) |
| 서버 → 전원 | `HOST_CHANGED` | `{ previousHostUserId, newHostUserId }` |
| 서버 → 전원 | `WORKSPACE_UPDATED` | `{ workspaceId, name, description }` |
| 서버 → 전원 | `WORKSPACE_DELETED` | `{ workspaceId }` (받은 뒤 4404로 닫힘) |
| 서버 → 전원 | `RECOMMENDATION_STARTED` | `{ analysisId }` |
| 서버 → 전원 | `RECOMMENDATION_COMPLETED` | `{ analysisId, recommendationCount }` → 추천 위치 조회로 결과를 받는다 |
| 서버 → 전원 | `RECOMMENDATION_FAILED` | `{ analysisId, reason, message }` (`NO_CONDITIONS` 대화 보충, `AI_ERROR`·`TIMEOUT` 재요청) |
| 서버 → 전원 | `CANDIDATE_ADDED` | 후보지 목록 항목과 같음 |
| 서버 → 전원 | `CANDIDATE_UPDATED` | `{ candidateId, name }` |
| 서버 → 전원 | `CANDIDATE_REMOVED` | `{ candidateId }` |
| 서버 → 전원 | `VOTE_UPDATED` | 투표 결과 항목과 같음 (`myChoice`는 null, `votes`에서 내 표를 찾는다) |
| 서버 → 전원 | `GAME_STARTED` | 게임 결과 조회와 같음 |
| 서버 → 전원 | `ROUND_OPENED` | `{ gameId, roundNo, playerUserIds, deadline }` |
| 서버 → 전원 | `ROUND_CHOICE_SUBMITTED` | `{ gameId, roundNo, userId }` (누가 냈는지만 알리고, 무엇을 냈는지는 라운드가 끝나야 공개한다) |
| 서버 → 전원 | `ROUND_RESULT` | `{ gameId, round: { roundNo, draw, choices, eliminatedUserIds }, remainingUserIds }` |
| 서버 → 전원 | `GAME_PLAYER_LEFT` | `{ gameId, userId, nickname }` (나가거나 10초 넘게 연결이 끊긴 참가자) |
| 서버 → 전원 | `GAME_FINISHED` | `{ gameId, visitor: { userId, nickname } }` (방문자는 이때 처음 공개) |
| 서버 → 전원 | `GAME_ABORTED` | `{ gameId, reason: STOPPED_BY_STARTER \| NOT_ENOUGH_PLAYERS }` |
| 서버 → 전원 | `CONDITION_UPDATED` | 확정 조건과 같음 (`lastModifiedBy`로 덮어쓴 멤버 표시) |
| 서버 → 전원 | `CONDITION_SUGGESTION_ACCEPTED` | `{ type }` → 조건 제안을 다시 조회한다 |
| 서버 → 전원 | `TOUR_STARTED` | 투어 상태와 같음 |
| 서버 → 전원 | `TOUR_ENDED` | `{ tourId, reason }` |
| 서버 → 전원 | `TOUR_HOST_CHANGED` | 투어 상태와 같음 (호스트를 넘겼을 때, TOUR-11) |

> 미니게임 참가자는 Workspace 소켓에 접속 중인 멤버만 고를 수 있다. 게임 화면에서도 Workspace 소켓을 연결해 두어야 한다.

**알림 소켓 메시지** (`/ws/notifications`) — 로그인한 동안 열어 둔다. 서버가 보내기만 한다.

| type | data |
|---|---|
| `NOTIFICATION_CREATED` | `{ notification, unreadCount }` (알림 항목은 알림함과 같음) |
| `NOTIFICATION_READ` | `{ notificationIds, unreadCount }` (다른 탭·기기에서 읽음 처리했을 때 배지를 맞춘다) |

- 알림 유형(`type`)과 이동할 화면: `MEMBER_JOINED` 멤버 목록, `NEW_MESSAGE` 채팅, `ANALYSIS_COMPLETED` 추천 위치, `VOTE_NEEDED` 후보지(`targetId`), `TOUR_STARTED` 투어(`targetId`).
- 새 메시지 알림은 Workspace별로 읽지 않은 1건에 묶이고 `count`가 늘어난다. Workspace 소켓에 접속해 그 화면을 보고 있으면 오지 않는다.
- 새 메시지 알림의 웹 푸시만 묶어 보낸다 (`ChatNotificationScheduler`). 그룹 대화가 2분 조용해지거나 첫 대기 뒤 10분이 지나면 1번, 같은 회원·같은 그룹에는 5분에 최대 1번이다. 그 사이 그룹 화면을 열었거나 알림을 읽었으면 보내지 않는다. 시간 값은 `notification.chat.*` 설정이다.
- 집보기 대화(`tour`가 있는 메시지)는 지금 그 집보기에 참여 중인 사람에게 알림을 남기지 않고, 묶음 푸시에도 넣지 않는다. 집보기가 끝나면 한 번도 참여하지 않았고 그룹 화면을 보고 있지 않은 멤버에게 "지민님의 집보기 대화가 n개 있습니다." 푸시를 1번 보낸다. 묶음 푸시와 같이 새 메시지 알림을 이미 읽었거나 앱(알림 소켓)에 접속해 있으면 보내지 않는다.

**시그널링 소켓 메시지** (`/ws/signaling`) — 투어 시작·참여 응답의 `signalingPath`에 `&token=`을 붙여 접속한다.

| 방향 | type | data |
|---|---|---|
| 클라이언트 → 서버 | `JOIN` | 없음. 접속 직후 보낸다 (보내기 전에는 중계하지 않는다) |
| 서버 → 나 | `JOINED` | `{ tourId, selfUserId, hostUserId, visitorUserId, peers: [{ userId, nickname, role, connectionState }], mediaStates: [{ userId, camera, mic, device }] }`. `visitorUserId`는 `hostUserId`와 같다(옛 화면용). `mediaStates`는 peers가 마지막으로 알린 캠·마이크 상태 |
| 서버 → 다른 참여자 | `PEER_JOINED` | `{ userId, nickname, role }` (새로 들어온 참여자가 `JOINED`의 기존 참여자 모두에게 offer를 보내므로, 기존 참여자는 받은 offer에 답만 한다) |
| 클라이언트 → 서버 → 상대 | `OFFER`, `ANSWER`, `ICE_CANDIDATE` | 보낼 때 `{ targetUserId, sdp \| candidate }`, 받을 때 `fromUserId`가 붙는다 |
| 클라이언트 → 서버 | `CONNECTION_STATE` | `{ state: CONNECTING \| CONNECTED \| DISCONNECTED }` |
| 서버 → 다른 참여자 | `PEER_STATE` | `{ userId, state }` ("호스트 연결 끊김" 표시) |
| 클라이언트 → 서버 → 다른 참여자 | `MEDIA_STATE` | 보낼 때 `{ camera, mic, device: PC \| MOBILE }`, 받을 때 `userId`가 붙는다. 서버는 연결이 끝날 때까지 마지막 값을 기억해 나중에 들어온 사람의 `JOINED`에 넣는다 (SIG-07) |
| 서버 → 대상 | `HOST_HANDOFF_REQUESTED` | 호스트 넘기기 요청 응답과 같음 `{ tourId, from, target, expiresAt }`. 요청받은 참여자에게만 간다 (TOUR-11) |
| 서버 → 요청한 호스트 | `HOST_HANDOFF_REJECTED` | 요청 응답과 같음. 대상이 거절했을 때 요청한 호스트에게만 간다 (TOUR-11) |
| 서버 → 전원 | `HOST_CHANGED` | `{ tourId, previousHostUserId, hostUserId, hostNickname }` (TOUR-11) |
| 서버 → 다른 참여자 | `PEER_LEFT` | `{ userId }` (그 상대와의 RTCPeerConnection을 정리) |
| 서버 → 전원 | `RECORDING_UPDATED` | 녹화 응답과 같음 (`status: RECORDING \| COMPLETED`, `consents`, `segments`, `endReason`). 녹화 중에 누가 동의하고 들어올 때와 녹화가 끝날 때(투어 종료, 최대 크기) 보낸다. `PENDING_CONSENT`·`CANCELLED`는 2026-12-06 전 녹화에만 있다 (TOUR-07) |
| 서버 → 전원 | `TOUR_ENDED` | `{ tourId, reason }` 뒤 4404로 닫힘 |

> 투어 상태(`tour`)에는 진행 중인 녹화가 `recording`으로 붙는다(없으면 null). 녹화 합계 상한 때문에 녹화 없이 진행 중이면 `recordingSkipped`가 true다. 녹화 영상은 시그널링 소켓을 거치지 않고 지금 호스트 기기가 녹화 API로 올린다. `visitor`는 시작한 멤버이고 넘겨도 바뀌지 않는다. 지금 호스트는 `host`, 연결 여부는 `hostConnected`다(`visitorConnected`는 같은 값, 옛 화면용). 참여자 `role`은 `VISITOR`가 지금 호스트, `VIEWER`가 나머지이고 넘기면 서로 바뀐다. 종료 사유 `VISITOR_*`도 지금 호스트 기준이다(값 이름은 DB 제약 때문에 그대로 둔다).

### AI 서버 연동 (`/api/ai/*`)

백엔드가 자체 GPU 서버의 AI 서버를 호출한다. `AI_BASE_URL`이 없으면 가짜 응답(`FakeAiClient`)으로 동작하므로, AI 서버 없이도 프론트 개발과 테스트를 할 수 있다(추천·입지 결과는 실제 값이 아니다). 요청·응답 형식은 `ai/dto` 패키지가 기준이다.

| Endpoint | 요청 | 응답 |
|---|---|---|
| `POST /api/ai/recommendations` | `{ workspaceId, messages: [{ speaker: "멤버1", content, sentAt }] }` | `{ conditions: { region, depositMin/Max, monthlyRentMin/Max, roomType, areaMin/Max, facilities, destinations, avoidSlope, needVehicleAccess }, places: [{ placeName, latitude, longitude, radiusMeters, reason, kakaoPlaceId }] }` (`radiusMeters`: 추천 범위 반경 m, 없으면 핀만 표시) |
| `POST /api/ai/slope` | `{ latitude, longitude, destinations }` | `{ averagePercent, maxPercent, grade: GENTLE\|MODERATE\|STEEP, destination, source, confidence: HIGH\|LOW }` |
| `POST /api/ai/vehicle-access` | `{ latitude, longitude }` | `{ access: POSSIBLE\|LIMITED\|IMPOSSIBLE\|UNKNOWN, reason, source, confidence, widthMeters }` |

- 금액은 만원, 면적은 ㎡ 단위다. 대화에 없던 조건은 null이다.
- `widthMeters`는 큰길에서 후보지까지 가는 길의 가장 좁은 폭(m)이다. AI 서버가 건물 외곽선으로 계산했을 때만 있고, 팀 촬영 사진으로 판정했거나 자료 밖이면 null이다. 후보지 응답에는 `location.vehicleAccess.widthMeters`로 나간다 (LOC-02). 모르는 응답 필드는 무시한다.
- 경사도·진입성은 후보지를 추가할 때 한 번 받아 `location_info`에 저장한다. 일조·소음도 그때 백엔드가 직접 계산해 함께 저장하고, 실패해 비어 있으면 서버가 다시 시작할 때 채운다 (LOC-04).
- 대화는 회원 ID 대신 "멤버1"처럼 익명으로 보내고, 탈퇴한 회원의 메시지는 보내지 않는다 (NFR-016).

### 구현 예정

- 매물 검색 링크의 사이트별 가격·면적·방 구조 파라미터 (PRD Q6): 네이버 부동산과 다방은 위치·보증금·월세·방 구조·면적을 모두 주소로 받는다. 직방은 주소로 위치만 받고 가격 필터를 무시해서(2026-12 확인) 다방으로 바꿨다. 사이트가 못 받는 조건은 `excludedConditions`로 안내한다.
- 편의시설 조건 제안(REC-03): 후보 주변 시설 정보(지도 API)를 백엔드가 아직 조회하지 않아 경사·차량 제안만 한다.
- 웹 푸시 실제 발송(P2): 구독 저장까지만 하고 발송은 로그만 남긴다(`LoggingWebPushSender`). VAPID 키 발급 후 구현한다.

### 노션 API명세서와 다른 점

기능명세서·PRD를 따른 부분이다. 저장소의 [`API명세서.md`](./API명세서.md)는 2026-12-03에 구현 기준으로 고쳤고, 노션 원본에는 아래 내용을 반영해야 한다.

| API | 노션 API명세서 | 구현 (근거) |
|---|---|---|
| 카카오 로그인 `POST /api/auth/kakao` | 없는 회원은 자동 생성, 이메일 미동의 시 403 | 동의·닉네임을 받은 뒤 가입(`SIGNUP_REQUIRED` → `/signup/social`), 이메일은 선택 (기능명세서 AUTH-02, 7장 #3) |
| 회원가입 `POST /api/auth/signup` | 이메일·비밀번호·닉네임 | 개인정보 동의 `privacyAgreed`도 받는다 (AUTH-01, COM-07) |
| 회원 탈퇴 `DELETE /api/users/me` | 채팅은 '탈퇴한 사용자'로 유지 | 내용을 지우고 `deleted: true`로 남긴다 (AUTH-06, NFR-016) |
| 내 정보 화면 카카오 연동 | 행 없음 | `POST /api/users/me/social/kakao` (AUTH-08) |
| 구글 로그인 | 행 없음 | `/api/auth/google/...` 구현됨 (팀 결정 필요) |
| 경사도·차량 진입 `/api/ai/slope`, `/vehicle-access` | 로드뷰 이미지 AI 분석으로 보완 | 공공데이터 + 건물 외곽선 골목 폭 + 팀 촬영 이미지 VLM. 로드뷰 이미지는 분석하지 않는다. 프론트는 카카오 JS SDK로 후보지 50m 안에 로드뷰가 **있는지만** 확인해, AI 판정이 없을 때 1차 판단으로 쓴다 (LOC-01·02, PRD 3장·9장) |
| 후보지 조회 | 확장 정보 요약 포함 | 입지 정보(경사도·진입성) 요약 (확장 정보 EXT 삭제, v0.9) |
| 비교표 `POST /comparisons` | 비교표를 생성·저장하고 GET으로 조회, 일조량·소음 포함 | 저장하지 않고 GET·POST 모두 요청 시 생성. 경사도·진입성·일조·소음·투표 (CMP-01, LOC-04) |
| 후보지 상세·이름 수정 | 행 없음 | `GET`·`PATCH /api/candidates/{id}` (CAND-02·04) |
| 미니게임 진행 통지 | 시그널링 카테고리 | 게임 중에는 투어 방이 없어 Workspace 소켓으로 보낸다. 중단(`GAME_ABORTED`)·참가자 이탈(`GAME_PLAYER_LEFT`) 통지 추가 (SIG-06, GAME-02·04) |
| 시그널링 연결 상태 | `CONNECTION_STATE`만 | 다른 참여자에게 `PEER_STATE`로 알린다 ("호스트 연결 끊김" 표시, SIG-04) |
| 호스트 넘기기·캠·마이크 상태 | 행 없음 | 호스트 넘기기 요청·수락·거절 API와 `HOST_HANDOFF_*`·`HOST_CHANGED`·`TOUR_HOST_CHANGED` 통지(TOUR-11), `MEDIA_STATE`(SIG-07). 노션에 추가 필요 |
| 조건 제안·확정 조건·매물 검색 링크 | 행 없음 | 기능명세서(REC-03, COND-01~03, LINK-01·02)를 보고 경로를 정했다. 노션에 추가 필요 |
| 보고 있는 Workspace 보고 `VIEWING_WORKSPACE` | 생략 가능 | Workspace 소켓 접속으로 판단하므로 받지 않는다 (API명세서 설명대로 생략) |
| 투어 녹화 | 행 없음 (NFR-008 "녹화·저장하지 않는다") | 투어 시작 때 자동 녹화(참여할 때 동의)·암호화 DB 저장·30일 자동 삭제 (TOUR-07~09, 2026-11-30 결정, 2026-12-06 변경). 노션에 추가 필요 |

---

## 데이터베이스

- **RDBMS**: PostgreSQL
- **ORM**: Spring Data JPA (Hibernate)
- **배포 DB**: AWS RDS PostgreSQL 18 (서울, `zipfit-db`). 매일 새벽 3시 덤프를 서버에 7개 남긴다 ([`deploy/README.md`](./deploy/README.md) 0장)
- **마이그레이션**: Flyway. 구조는 `src/main/resources/db/migration`의 SQL 파일이 정한다 (아래 "DB 마이그레이션")
- **공간 데이터**: PostGIS 없이 `latitude` / `longitude` 컬럼에 나눠 저장한다

### DB 마이그레이션 (Flyway)

테이블 구조는 앱이 바꾸지 않는다. `db/migration`의 SQL 파일이 순서대로 DB에 적용되고, 앱은 시작할 때 엔티티와 DB 구조가 맞는지만 확인한다(`ddl-auto=validate`). 맞지 않으면 앱이 뜨지 않고 어느 테이블·컬럼이 다른지 알려 준다.

- `V1__baseline.sql`: 2026-12-07 운영 DB 구조를 그대로 떠 온 기준선이다. **고치지 않는다.**
  - 운영 DB와 기존 로컬 DB(테이블은 있고 Flyway 기록은 없는 DB)에는 실행되지 않고 "V1까지 적용됨"으로만 표시된다(`baseline-on-migrate`).
  - 빈 DB(CI 테스트 DB, 새로 만든 로컬 DB)에는 이 파일이 실행돼 같은 구조가 된다.
- 엔티티를 바꿀 때는 **같은 PR에 다음 번호의 SQL 파일을 추가한다.** 예: `V3__add_vote_comment.sql`
  ```sql
  ALTER TABLE vote ADD COLUMN comment varchar(200);
  ```
  - 번호는 develop에 이미 있는 가장 큰 번호 + 1. 다른 사람과 번호가 겹치면 나중에 머지하는 쪽이 번호를 올린다.
  - 한 번 develop에 들어간 파일은 고치지 않는다(이미 적용된 DB와 내용이 달라진다). 잘못됐으면 다음 번호 파일로 고친다.
  - 컬럼 삭제·이름 변경처럼 데이터가 사라지는 변경은 PR 설명에 적고, 배포 전에 DB 백업이 있는지 확인한다.
- CI가 빈 테스트 DB에 모든 파일을 적용한 뒤 테스트를 돌리므로, 파일을 빠뜨리면 CI에서 바로 실패한다.
- H2로 혼자 돌릴 때는 마이그레이션 SQL을 쓸 수 없으니 `.env`에 `DB_MIGRATE=false`, `DB_DDL_AUTO=create-drop`을 같이 둔다.

### 주요 제약 (기능명세서 4장 CRUD 매트릭스 기준)

| 테이블 | 제약 | 이유 |
|---|---|---|
| `workspace_member` | `UNIQUE (workspace_id, user_id)` | 중복 참여 방지 |
| `invite` | `expires_at` 인덱스 | 기본 7일 만료 링크 정리 (MEM-01) |
| `vote` | `UNIQUE (candidate_id, user_id)` | 멤버당 후보지 1표 (변경은 UPDATE, 철회 없음) |
| `condition` | `UNIQUE (workspace_id)` | Workspace당 확정 조건 1건 (제안) |
| `push_subscription` | `UNIQUE (user_id, device_id)` | 기기 단위 구독 관리, 무효 구독 자동 정리 |
| `chat_message` | 작성자 탈퇴 시 `content` NULL 처리 | 회원 탈퇴 시 대화 내용 파기 (NFR-016), 메시지 자체는 유지 |
| `tour_recording` | `UNIQUE (active_tour_id)`, `expires_at` 인덱스 | 투어당 진행 중인 녹화 1개. `expires_at`(끝난 뒤 30일)이 지나면 구간·조각·동의 기록과 함께 지운다. 2026-12-06 전 녹화는 영상이 `RECORDING_DIR`에 있고 파일도 함께 지운다 (TOUR-07·09) |
| `recording_segment` | `UNIQUE (recording_id, segment_no)` | 지금 호스트 화면이 녹화를 새로 시작할 때마다 1행(호스트를 넘기면 새 호스트가 다음 행을 연다)(영상 머리가 새로 생기므로 따로 재생). 녹화자·형식·크기·시각, 마지막 조각을 받은 시각(`last_chunk_at`, 재생 길이 계산용) |
| `recording_chunk` | `UNIQUE (recording_id, segment_no, seq)` | AES-256-GCM으로 암호화한 조각(`bytea`). 매일 백업에서 내용은 뺀다 |
| `recording_consent` | `UNIQUE (recording_id, user_id)` | 참여자별 동의·거절·시각·안내 문구 버전 기록. 녹화와 함께 지운다 |
| `candidate` | 좌표+이름만 저장 (시설 정보 컬럼 없음) | 카카오 API 응답 비저장 원칙 (NFR-013) |
| `recommendation` | 좌표·장소명·추천 이유만 저장 | 시설 정보는 조회 시마다 재조회 |
| `location_info` | 후보지당 1건. 경사도·차량 진입(골목 폭 `vehicle_width_meters` 포함)·일조·소음 결과만 저장 | AI 서버·공공데이터로 계산한 결과라 저장한다. 카카오 장소 검색 응답 자체는 저장하지 않는다 |
| `withdrawn_user` | `expires_at` 인덱스, `user_id`에 외래 키 없음 | 탈퇴한 회원의 이메일·로그인 방식·가입일·탈퇴일만 1년 보관하고 지나면 지운다 (AUTH-06, NFR-016). 닉네임·프로필·비밀번호는 남기지 않는다 |

> 비교표(`CMP-01`), 매물 검색 링크(`LINK-01~02`), 시그널링 메시지(`SIG-02`)는 **테이블로 저장하지 않는다.**

**외래 키 (V2)**: 엔티티가 ID 숫자로만 들고 있는 관계에도 외래 키가 있다. 회원 탈퇴 뒤에도 남기는 "누가 했는지" 기록(투어 방문자·진행자, 미니게임 시작한 사람·방문자·참가자·선택, 투어 참가자, 녹화 동의, 조건 마지막 수정자)은 `ON DELETE SET NULL`이라 그때의 닉네임만 남고 회원 ID는 `null`이 된다. 녹화 조각·구간·동의는 녹화를 지우면 함께 지워진다(`CASCADE`). 나머지는 앱이 먼저 지우고 순서가 틀리면 DB가 막는다. 투어의 후보지 ID(`tour_session.candidate_id`)는 시작 때의 기록이라 외래 키를 걸지 않는다.

---

## 외부 API 사용 정책 및 법적 고려사항

캡스톤 프로젝트지만 **실제 서비스와 동일한 기준**으로 다음을 준수한다. (근거: PRD 3·9장, 기능명세서 6장 공통 요구사항)

### 1. 매물 데이터 — 크롤링 금지

- 네이버부동산·다방 등의 **상세 매물 데이터를 수집·저장하지 않는다**(NFR-012). 후보지 조건을 조합한 **검색결과 페이지 딥링크만 생성**한다(LINK-01).
- `land.naver.com`은 `robots.txt`로 전면 차단되어 있다.

### 2. 상용 거리뷰 — 분석 금지, 표시만 허용

- **카카오**: 로드뷰는 API 실시간 호출로 화면에 표시하는 것만 허용되며, 이미지 추출·저장·분석은 학술 목적도 예외 없이 금지된다(카카오 데브톡 공식 답변, 2026-04-20). 가이드 외 리소스 직접 접근은 2025-10-20부터 차단됨.
- **네이버**: Maps 서비스 이용약관(2025-03-20 시행) 제7조 ⑨·⑪은 결과 데이터 복제·저장·가공·DB화를 금지한다.
- **구글**: Street View Static API는 파노라마 ID 외 콘텐츠의 사전 수집·저장·캐싱을 금지한다.
- 오픈 거리뷰(Mapillary·KartaView, CC BY-SA 4.0)는 사용 가능하나 대구 시범 지역 커버리지 확인이 필요하고 출처 표시 의무가 있다.
- **입지 분석(LOC)은 공공데이터(DEM, 건물통합정보 건물 외곽선. 개선판은 연속수치지형도 도로경계 면)가 기본이며, 팀이 직접 촬영한 지점만 팀 사진으로 학습한 VLM(Qwen3-VL-8B QLoRA)으로 판정한다.** 상용 거리뷰는 분석에 쓰지 않는다.

### 3. 대화·개인정보 처리 (NFR-016)

- 가입 시 개인정보 수집·이용 동의를 받고 처리방침을 게시한다.
- **대화 분석은 자체 서버의 로컬 LLM에서만 처리하며 외부 LLM API로 절대 전송하지 않는다.**
- 대화 원본은 Workspace 삭제 또는 회원 탈퇴 시 파기한다(탈퇴 시 메시지는 내용만 삭제, 레코드는 유지).
- 회원 탈퇴 시 계정은 바로 지우고, 부정 이용 방지·분쟁 대응을 위해 이메일·로그인 방식·가입일·탈퇴일만 1년 보관한 뒤 자동으로 지운다(`withdrawn_user`, `WithdrawnUserScheduler`). 보관 기간은 `WITHDRAWN_RETENTION`(기본 `365d`).
- 현장 촬영 이미지의 얼굴·번호판 블러(비식별) 처리는 하지 않기로 했다 (2026-11-30 결정: 처리에 드는 자원이 커서 제외).

### 4. API 키 보관 (NFR-013)

- OpenAI 미사용. 카카오맵 API 키(로컬/로드뷰/도보경로)는 **서버에서만 보관**하며, 응답(로드뷰 이미지, 로컬 검색, 도보 경로)은 저장·가공하지 않고 실시간 호출만 한다.
- 프론트엔드가 필요한 지도 표시용 키는 **카카오 JavaScript 키(도메인 제한 설정)** 를 별도로 사용한다.

### 5. WebRTC 투어 (NFR-001, NFR-008, NFR-009)

- 투어 세션은 Workspace 멤버만 입장 가능(참여 시점 검증).
- 실시간 영상은 **API·시그널링 서버를 거치지 않는다.**
- 녹화(TOUR-07~09)는 **투어를 시작하면 자동으로 시작**하고, 참여자는 참여할 때 동의한다. 동의 기록(회원·시각·안내 문구 버전)을 남긴다. 녹화 중에는 모든 화면에 "녹화 중"을 띄운다.
- 녹화 영상은 지금 호스트 기기가 조각으로 올리고, 서버가 **AES-256-GCM으로 암호화**해 DB에 둔다. 영상 주소는 그룹 멤버가 받은 30분짜리 재생 티켓으로만 열린다. **그룹 멤버만** 볼 수 있고, 끝난 뒤 **30일이 지나면 자동으로 지운다.** 녹화를 시작한 집보기 호스트·동의한 참여자·그룹 호스트는 직접 지울 수 있다.
- 얼굴 블러는 서버 자원이 많이 들어 하지 않는다. 촬영되는 집주인·세입자의 동의는 호스트가 확인하도록 동의 팝업에서 안내한다. (캡스톤 범위라 별도 법률 검토는 하지 않았다. 상용화하면 검토가 필요하다.)
- TURN은 **시간 제한 자격증명**을 발급하며, 할당은 10분 이상 끊김 없이 갱신되어야 한다.

### 6. 입지 분석 — 배리어프리 제외, 등급 기준 공개

- **배리어프리(휠체어 접근성) 분석은 하지 않는다.** 진입성은 **차량 진입 가능 여부** 기준이다.
- 경사 등급: 완만(5% 이하) / 보통(5%초과~8.3%) / 가파름(8.3% 초과) — 건축법 접근로 기준·ADA 기준을 **참조**한 팀 정의 등급이며 법정 기준이 아니다.
- 일조(LOC-04)는 대법원 2006다35865 수인한도(동지 09~15시 연속 2시간, 08~16시 총 4시간)로 등급을 나눈다. 브이월드 건물정보와 태양 위치로 계산한다.
- 소음(LOC-04)은 공개 측정 API가 없어 주변 소음원(공항·역·술집·학교 등)까지의 거리·개수로 추정한다. dB 값이 아니며 기준 거리는 기능명세서 LOC-04 표를 따른다.

### 7. 커뮤니티 기능 보류

- 게시판 운영 시 정보통신망법상 **운영자의 유통 정보 관리 의무**가 발생하므로 범위에서 제외하고 캡스톤(2)로 분리한다.

---

## Collaboration Rules

### 브랜치 전략

```
main        # 배포 가능한 안정 버전
└── develop # 통합 개발 브랜치
    ├── feature/REC-01-ai-analysis
    ├── feature/TOUR-02-webrtc-join
    └── fix/chat-websocket-reconnect
```

- 모든 작업은 `develop`에서 분기한 **기능 단위 브랜치**에서 진행
- 브랜치명: `feature/{기능ID}-{요약}` / `fix/{요약}` / `docs/{요약}` (기능 ID는 [`기능명세서.md`](./기능명세서.md) 3장 기준, 예: `AUTH-02`, `REC-01`)
- **`main`, `develop` 직접 push 금지** → 반드시 PR

### 커밋 컨벤션

```
<type>: <subject>

<body (선택)>
```

| type | 용도 |
|---|---|
| `feat` | 새 기능 추가 |
| `fix` | 버그 수정 |
| `docs` | 문서 수정 (README 등) |
| `style` | 코드 포맷팅 (동작 변경 없음) |
| `refactor` | 리팩터링 (기능 변경 없음) |
| `test` | 테스트 코드 추가/수정 |
| `chore` | 빌드 설정, 의존성 등 |

예시:
```
feat: 카카오 로그인 API 구현 (AUTH-02)
fix: STOMP 재연결 시 중복 구독 발생 문제 수정
docs: README를 기능명세서 v0.9 기준으로 갱신
```

### PR 규칙

- PR 제목은 커밋 컨벤션과 동일한 형식
- 본문에 **관련 이슈 번호**(`Closes #12`)와 변경 요약 작성
- **리뷰어 1명 이상 승인 후 merge**
- merge 방식: `Squash and merge` 권장

### 이슈 관리

- 기능 단위로 이슈 생성 (`[REC-01] AI 분석 요청·추천 위치 생성 API`)
- GitHub Projects 보드로 `Todo → In Progress → Review → Done` 관리

> 📊 개인 코드 기여도는 [`git-quick-stats`](https://git-quick-stats.sh) 로 정량 집계된다.
> **본인 계정으로 커밋**하고, 로컬 `user.email`이 GitHub 계정 이메일과 일치하는지 확인할 것.
> ```bash
> git config user.name  "본인이름"
> git config user.email "github계정이메일"
> ```

---

## Team — 목데이터

> PRD 11장 "역할 분담(R&R, 3차 발표 기준)"과 동일. 회원·알림 담당은 팀 확정이 필요해 **TBD**로 표시한다.

| 이름 | 역할 | 주요 업무 | 관련 기능 |
|------|------|-----------|-----------|
| **신한목** (팀장) | PM / AI | 기획·일정·발표 총괄, 경사도 추정, 진입성 VLM, 현장 수집 총괄 | 전체, LOC |
| **김석현** | Frontend / AI | 채팅·지도 UI, 로컬 LLM 파인튜닝·서빙, 대화 분석·위치 추천 | CHAT, REC |
| **황성민** | Frontend / Backend | 미니게임·WebRTC 투어 화면, 시그널링 서버 | GAME, TOUR, SIG |
| **손지은** | Frontend | 후보지 비교표·투표 UI | CMP, VOTE |
| **표다은** | Frontend | Workspace 초대·멤버 관리 UI, 반응형 UI | WS, MEM |
| **이상민** | Backend | API 서버, DB 설계, CI/CD | 전체 (인프라) |
| **구대현** | Backend / Infra | 매물 검색 파라미터 조합·딥링크 | LINK |
| **TBD** | - | 회원(카카오 로그인) 담당 — 팀 확정 필요 | AUTH |
| **TBD** | - | 알림 담당 — 팀 확정 필요 | NOTI |

---

## Schedule

> PRD 8장 "남은 일정" 기준 (14주 기준, 7주차 = 2026-10-13 시점). 1~6주차 진척도를 반영해 팀이 확정한다.

| 주차 | AI (LLM) | AI (입지 분석) | Frontend / Backend | WebRTC |
|---|---|---|---|---|
| 7주 | 학습·평가 데이터 구축 | 데이터 소스 확정, 시범 지역 선정, AI Hub 신청·샘플 확인, 라벨링 기준 확정 | 비교표·투표, 카카오 로그인 | 시그널링 서버 |
| 8주 | 베이스 모델 비교, QLoRA 학습 | 공공데이터 경사·진입성 구현, 사전 시험 10지점, 본 측정·촬영 | 매물 딥링크 | 미니게임, P2P 투어 |
| 9주 | 평가·개선 | 장면 분할·기울기 보정, 진입성 라벨링 (2인 판정) | 입지 분석 결과 화면, 로드뷰 직접 확인 | TURN, 재연결 |
| 10주 | 양자화·서빙, API 연동 | VLM 평가 (사전 학습 그대로). 미달 시 few-shot → 파인튜닝 | CD/배포 자동화 | 4인 → 6인 검증 |
| 11주 | 전체 기능 통합 | | | |
| 12주 | 통합 테스트, 모델·투어 평가 | | | |
| 13주 | 발표 자료·시연 준비, 논문 작성 | | | |
| 14주 | 최종 발표 | | | |

### 마일스톤

- **10/17** — 지역혁신 인재양성 공모전 1차 심사 결과 발표
- **10/31** — 공모전 2차 심사 결과 발표
- **11/13** — 공모전 전시 및 시상식
- **14주차** — 최종 발표 및 데모 시연
- **TBD** — KIPS 학술발표대회 학부생 논문경진대회 투고

---

## 관련 문서

| 문서 | 내용 | 링크 |
|---|---|---|
| PRD | 문제 정의, 목표, 성공 지표, 요구사항(FR/NFR), 릴리스 범위, 리스크 | [`PRD.md`](./PRD.md) (로컬) · [Notion](https://app.notion.com/p/3ffb90513fa081478a30fd5e21aa6743) (원본) |
| 기능명세서 | 기능 ID별 CRUD·액터·입력·처리·예외 상세 | [`기능명세서.md`](./기능명세서.md) (로컬) · [Notion](https://app.notion.com/p/3ffb90513fa08135b7d9e3e1e0cbe012) (원본) |
| API 명세서 | 엔드포인트 설명 (노션 미러, 2026-12-03 구현 기준으로 갱신) | [`API명세서.md`](./API명세서.md). 실제 구현은 이 README의 [API 개요](#api-개요)가 기준 |
| 배포 | EC2·RDS·도메인·자동 배포·DB 백업 | [`deploy/README.md`](./deploy/README.md) |
| 프론트 진행현황 | 백엔드 기능별 프론트 화면 연결 현황 | [`백엔드_진행현황_프론트요청사항.md`](./백엔드_진행현황_프론트요청사항.md) |
| 화면 설계 / 기술 설계 문서 / ERD | - | TBD |

> ⚠️ 이 저장소의 `PRD.md` / `기능명세서.md`는 **Notion 게스트 권한만 있어 Claude 연동이 안 되는 팀원을 위한 로컬 사본**이다. 두 문서는 서로 다른 세션에서 수정될 수 있으므로, **내용이 바뀌면 Notion 원본도 함께 갱신**해야 한다. 최신성이 의심되면 Notion 쪽을 신뢰할 것.

---

<sub>© 2026 팀 목데이터 · 계명대학교 컴퓨터공학전공 캡스톤 디자인(1)</sub>
