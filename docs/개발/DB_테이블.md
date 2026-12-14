# DB 테이블

PostgreSQL을 쓴다. 전체 컬럼은 `src/main/resources/db/migration`의 SQL에 있고, 여기에는 제약과 그 이유만 적는다.

## 회원

| 테이블 | 제약 | 이유 |
|---|---|---|
| `users` | `UNIQUE (nickname)` | 닉네임 중복 방지 |
| `social_account` | `UNIQUE (provider, provider_user_id)`, `UNIQUE (user_id, provider)` | 소셜 계정 하나는 회원 한 명에게만, 회원당 공급자별 1개 |
| `withdrawn_user` | `expires_at` 인덱스, 회원 ID 없음 | 탈퇴 회원의 이메일·로그인 방식·가입일·탈퇴일만 1년 보관한다 (AUTH-06) |

## 그룹과 대화

| 테이블 | 제약 | 이유 |
|---|---|---|
| `workspace_member` | `UNIQUE (workspace_id, user_id)` | 중복 참여 방지 |
| `invitation` | `UNIQUE (token)`, `workspace_id` 인덱스 | 초대 링크 조회 (MEM-01) |
| `chat_message` | `UNIQUE (workspace_id, sender_id, client_message_id)` | 다시 보낸 메시지를 두 번 저장하지 않는다. 작성자가 탈퇴하면 `content`와 공유한 집 주소 카드(`place_*`, V6)를 지운다 (NFR-016) |

## 추천·후보지·투표·조건

| 테이블 | 제약 | 이유 |
|---|---|---|
| `recommendation` | 좌표·장소명·추천 이유만 저장 | 카카오 응답을 저장하지 않는다 (NFR-013) |
| `candidate` | `UNIQUE (workspace_id, latitude, longitude)` | 같은 위치 중복 추가 방지. 경사도·차량 진입·일조·소음 결과(`LocationInfo`)도 이 테이블에 있다 |
| `vote` | `UNIQUE (candidate_id, user_id)` | 멤버당 후보지 1표 |
| `house_condition` | `UNIQUE (workspace_id)` | 그룹당 확정 조건 1건 |
| `accepted_suggestion` | `UNIQUE (workspace_id, analysis_id, type)` | 같은 제안을 두 번 받아들이지 않는다 |

## 투어와 녹화

| 테이블 | 제약 | 이유 |
|---|---|---|
| `tour_session` | `UNIQUE (in_progress_workspace_id)` | 그룹당 진행 중인 투어 1개 |
| `tour_participant` | `UNIQUE (tour_id, user_id)` | 투어당 참여 기록 1건 |
| `tour_recording` | `UNIQUE (active_tour_id)`, `expires_at` 인덱스 | 투어당 진행 중인 녹화 1개. 끝난 뒤 30일이 지나면 지운다 (TOUR-09) |
| `recording_segment` | `UNIQUE (recording_id, segment_no)` | 호스트 화면이 녹화를 새로 시작할 때마다 1행 |
| `recording_chunk` | `UNIQUE (recording_id, segment_no, seq)` | 암호화한 영상 조각. 매일 백업에서 내용은 뺀다 |
| `recording_consent` | `UNIQUE (recording_id, user_id)` | 참여자별 동의 기록 |

## 알림

| 테이블 | 제약 | 이유 |
|---|---|---|
| `push_subscription` | `UNIQUE (endpoint)`, `user_id` 인덱스 | 기기별 구독 1건 |

비교표(CMP-01), 매물 검색 링크(LINK-01·02), 시그널링 메시지(SIG-02)는 저장하지 않는다.

## 외래 키

엔티티가 ID 숫자로만 들고 있는 관계에도 외래 키가 있다. 회원 탈퇴 뒤에도 남기는 "누가 했는지" 기록(투어 방문자·진행자·참가자, 녹화 동의, 조건 마지막 수정자)와 녹화가 가리키는 녹화자·투어·Workspace(그 녹화는 `DELETING`이 되어 곧 지워진다, V5)은 `ON DELETE SET NULL`이라 그때의 닉네임만 남고 회원 ID는 `null`이 된다. 녹화 조각·구간·동의는 녹화를 지우면 함께 지워진다(`CASCADE`). 나머지는 앱이 먼저 지우고 순서가 틀리면 DB가 막는다. 투어의 후보지 ID(`tour_session.candidate_id`)는 시작 때의 기록이라 외래 키를 걸지 않는다.
