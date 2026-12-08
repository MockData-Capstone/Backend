# Notion API명세서와 다른 점

Notion 원본을 고칠 때 보는 목록이다. 저장소의 [API명세서](../../API명세서.md)는 구현과 같다. Notion에는 2026-12-07에 tour·signaling·minigame 전체와 chat 3개, notification 1개 행을 반영했고, 아래는 반영하지 않은 내용이다.

| API | 노션 API명세서 | 구현 (근거) |
|---|---|---|
| 카카오 로그인 `POST /api/auth/kakao` | 없는 회원은 자동 생성, 이메일 미동의 시 403 | 동의·닉네임을 받은 뒤 가입(`SIGNUP_REQUIRED` → `/signup/social`), 이메일은 선택 (기능명세서 AUTH-02, 7장 #3) |
| 회원가입 `POST /api/auth/signup` | 이메일·비밀번호·닉네임 | 개인정보 동의 `privacyAgreed`도 받는다 (AUTH-01, COM-07) |
| 회원 탈퇴 `DELETE /api/users/me` | 채팅은 '탈퇴한 사용자'로 유지 | 내용을 지우고 `deleted: true`로 남긴다 (AUTH-06, NFR-016) |
| 내 정보 화면 카카오 연동 | 행 없음 | `POST /api/users/me/social/kakao` (AUTH-08) |
| 구글 로그인 | 행 없음 | `/api/auth/google/...` 구현됨 (팀 결정 필요) |
| 경사도·차량 진입 `/api/ai/slope`, `/vehicle-access` | 로드뷰 이미지 AI 분석으로 보완 | 공공데이터(도로접면·층수, 건물 외곽선 골목 폭) + VLM(항공사진, 팀 촬영 이미지). 로드뷰 이미지는 분석하지 않는다. 프론트는 카카오 JS SDK로 후보지 50m 안에 로드뷰가 **있는지만** 확인해, AI 판정이 없을 때 1차 판단으로 쓴다 (LOC-01·02, PRD 3장·9장) |
| 후보지 조회 | 확장 정보 요약 포함 | 입지 정보(경사도·진입성) 요약 (확장 정보 EXT 삭제, v0.9) |
| 비교표 `POST /comparisons` | 비교표를 생성·저장하고 GET으로 조회, 일조량·소음 포함 | 저장하지 않고 GET·POST 모두 요청 시 생성. 경사도·진입성·일조·소음·투표 (CMP-01, LOC-04) |
| 후보지 상세·이름 수정 | 행 없음 | `GET`·`PATCH /api/candidates/{id}` (CAND-02·04) |
| 조건 제안·확정 조건·매물 검색 링크 | 행 없음 | 기능명세서(REC-03, COND-01~03, LINK-01·02)를 보고 경로를 정했다. 노션에 추가 필요 |
| 보고 있는 Workspace 보고 `VIEWING_WORKSPACE` | 생략 가능 | Workspace 소켓 접속으로 판단하므로 받지 않는다 (API명세서 설명대로 생략) |
| 멤버 프로필 | 행 없음 | `GET /api/workspaces/{workspaceId}/members/{userId}/profile` (MEM-07) |
| 미니게임 | 사용 안 함으로 표시 | API와 테이블을 삭제했다(2026-12-07, V4) |
