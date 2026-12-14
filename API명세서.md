# ZIPFIT API명세서

백엔드 API 주소 전체 목록이다. 2026-12-08 `develop` 코드와 대조했다.

- 요청·응답·오류 형식: [공통 규약](docs/API/공통_규약.md)
- 소켓 메시지의 필드: [소켓 메시지](docs/API/소켓_메시지.md)
- `/api/ai/*`의 필드: [AI 서버 연동](docs/API/AI_서버_연동.md)
- 기능별 규칙: [기능명세서](기능명세서.md)
- Notion 원본과 다른 행: [Notion API명세서와 다른 점](docs/기록/Notion_API명세서와_다른점.md)

## auth

| 기능명 | Method | Endpoint | 설명 |
|---|---|---|---|
| 회원가입 | POST | `/api/auth/signup` | [AUTH-01] 이메일·비밀번호·닉네임과 개인정보 수집·이용 동의(`privacyAgreed`)로 계정을 만들고 바로 토큰을 발급한다. 이미 가입된 이메일이면 409를 반환하고, 비밀번호는 복호화할 수 없는 형태로 저장한다. |
| 이메일 중복 확인 | GET | `/api/auth/email-availability?email=` | [AUTH-01 보조] 가입 전 이메일 사용 가능 여부를 반환한다. 입력 중에 중복을 안내하기 위한 API다. |
| 소셜 인증 URL 조회 | GET | `/api/auth/{kakao\|google}/authorize-url` | [AUTH-02 보조] 카카오(또는 구글) 로그인 화면으로 보낼 인증 URL을 반환한다. 클라이언트에 앱 키를 노출하지 않기 위해 서버가 만든다. 구글은 서버에 구현만 되어 있고 화면은 없다(팀 결정 필요). |
| 소셜 로그인 | POST | `/api/auth/{kakao\|google}` | [AUTH-02] 인증 코드로 소셜 사용자 정보를 받아, 이미 가입한 회원이면 `LOGIN`과 토큰을, 처음이면 `SIGNUP_REQUIRED`와 가입용 단기 토큰을 반환한다. 같은 이메일의 자체 계정이 있으면 409와 연동용 단기 토큰(`linkToken`)을 반환한다. 이메일은 선택 동의다. |
| 소셜 최초 가입 | POST | `/api/auth/signup/social` | [AUTH-02] 가입용 토큰, 개인정보 동의, 닉네임을 받아 계정을 만들고 로그인 처리한다. |
| 소셜 계정 연동 (로그인 중) | POST | `/api/auth/{kakao\|google}/link` | [AUTH-08] 연동용 토큰과 기존 계정의 비밀번호를 검증해 소셜 계정을 연동하고 로그인 처리한다. 비밀번호가 틀리면 연동도 로그인도 하지 않는다. |
| 로그인 | POST | `/api/auth/login` | [AUTH-03] 이메일·비밀번호를 검증해 access token과 refresh token을 발급한다. 실패 시 어느 쪽이 틀렸는지 구분하지 않고 같은 메시지를 반환한다. |
| 로그아웃 | POST | `/api/auth/logout` | [AUTH-09] 쿠키로 받은 refresh token을 폐기해 더 이상 재발급에 쓸 수 없게 한다. 본문은 없다. |
| 토큰 재발급 | POST | `/api/auth/token/refresh` | [AUTH-09] 쿠키로 받은 유효한 refresh token으로 새 access token을 발급한다. 폐기·만료된 토큰이면 401을 반환한다. |
| 비밀번호 재설정 요청 | POST | `/api/auth/password-reset/request` | [AUTH-07] 가입된 이메일로 재설정 링크를 보낸다. 가입되지 않은 이메일이어도 같은 응답을 반환한다. 소셜 전용 회원은 비밀번호가 없어 대상이 아니다. |
| 비밀번호 재설정 확인 | POST | `/api/auth/password-reset/confirm` | [AUTH-07] 재설정 토큰과 새 비밀번호를 받아 비밀번호를 바꾸고 기존 refresh token을 모두 폐기한다. 토큰은 일회용이며 만료되면 다시 요청해야 한다. |

## user

| 기능명 | Method | Endpoint | 설명 |
|---|---|---|---|
| 내 정보 조회 | GET | `/api/users/me` | [AUTH-04] 이메일, 닉네임, 연동된 로그인 방식(자체/카카오/구글), 비밀번호 보유 여부(`hasPassword`)를 반환한다. 비밀번호 보유 여부는 비밀번호 변경 입력란 표시 여부를 정한다. |
| 내 정보 수정 | PATCH | `/api/users/me` | [AUTH-05] 닉네임과 비밀번호(`currentPassword` + `newPassword`) 중 보낸 것만 바꾼다. 닉네임 변경은 참여 중인 모든 Workspace에 반영된다. 소셜 전용 회원은 비밀번호를 바꿀 수 없다. |
| 프로필 이미지 변경 | PATCH | `/api/users/me/profile-image` | [AUTH-05] multipart `image`(jpg·png·webp, 5MB)로 프로필 이미지를 바꾸고, 비워 보내면 기본 이미지로 되돌린다. 형식이나 용량이 맞지 않으면 400을 반환한다. |
| 소셜 계정 연동 (내 정보) | POST | `/api/users/me/social/{kakao\|google}` | [AUTH-08] 내 정보 화면에서 인증 코드와 비밀번호를 받아 소셜 계정을 연동한다. |
| 닉네임 중복 확인 | GET | `/api/users/nickname-availability?nickname=` | [AUTH-01·05 보조] 닉네임 사용 가능 여부를 반환한다. 로그인하지 않아도 되며 가입과 정보 수정 화면에서 함께 쓴다. |
| 회원 탈퇴 | DELETE | `/api/users/me` | [AUTH-06] 계정을 탈퇴 처리하고 모든 Workspace 멤버십, 토큰, 알림, 푸시 구독, 직접 녹화한 집보기 영상을 정리한다. 작성한 채팅은 내용을 지우고 `deleted: true`로 남긴다(NFR-016). 집보기 참여 기록과 조건 수정 기록은 그때의 닉네임만 남기고 회원 ID는 `null`이 된다. 문의·분쟁 대응을 위해 이메일·로그인 방식·가입일·탈퇴일만 1년 보관한 뒤 지운다(NFR-016). 다른 멤버가 있는 Workspace의 호스트면 409이며 위임한 뒤에만 탈퇴할 수 있다. |

## workspace

| 기능명 | Method | Endpoint | 설명 |
|---|---|---|---|
| Workspace 생성 | POST | `/api/workspaces` | [WS-01] 이름(필수)과 설명(선택)으로 Workspace를 만들고 생성자를 호스트로 등록한다. 이름은 30자, 설명은 200자까지 받는다. |
| 내 Workspace 목록 조회 | GET | `/api/workspaces` | [WS-02] 내가 속한 Workspace 목록을 반환한다. 각 항목에 이름, 멤버 수, 내 역할, 최근 활동 시각을 담고 최근 활동순으로 정렬한다. |
| Workspace 상세 조회 | GET | `/api/workspaces/{workspaceId}` | [WS-02] 이름, 설명, 호스트, 멤버 수와 내 역할(`myRole`)을 반환한다. 멤버가 아니면 조회할 수 없고, 없거나 삭제된 Workspace는 "찾을 수 없음"으로 안내한다. |
| Workspace 수정 | PATCH | `/api/workspaces/{workspaceId}` | [WS-03] 호스트가 이름·설명을 수정하며 보낸 필드만 바꾼다. 이름은 비울 수 없고, 변경은 「Workspace 변경 통지」로 모든 멤버 화면에 반영한다. |
| Workspace 삭제 | DELETE | `/api/workspaces/{workspaceId}` | [WS-04] 호스트가 Workspace와 하위 데이터를 삭제하며 복구할 수 없다. 진행 중인 투어는 서버가 자동으로 종료한 뒤 삭제한다. |
| Workspace 변경 통지 | WS | `WORKSPACE_UPDATED` / `WORKSPACE_DELETED` | [WS-03·04 보조] 수정되면 바뀐 이름·설명을, 삭제되면 삭제 사실을 Workspace 소켓(`/ws/workspaces`)으로 접속 중인 멤버 전원에게 보낸다. 삭제 통지 뒤 연결은 4404로 닫히고 클라이언트는 목록 화면으로 이동한다. |

## member

| 기능명 | Method | Endpoint | 설명 |
|---|---|---|---|
| 초대 링크 발급 | POST | `/api/workspaces/{workspaceId}/invitations` | [MEM-01] 호스트가 토큰이 든 초대 링크를 발급하며, 링크는 7일 후 만료된다. Workspace당 유효한 링크는 1개이고, 다시 발급하면 이전 링크는 바로 무효가 된다. |
| 현재 초대 링크 조회 | GET | `/api/workspaces/{workspaceId}/invitations/current` | [MEM-01 보조] 호스트에게 유효한 초대 링크와 만료 시각을 반환하고, 없으면 `invitation: null`을 반환한다. |
| 초대 정보 조회 | GET | `/api/invitations/{token}` | [MEM-02 보조] Workspace 이름, 호스트 닉네임, 멤버 수를 반환하고, 만료·무효 링크면 410을 반환한다. 로그인하지 않아도 조회할 수 있다. |
| 초대 수락 | POST | `/api/invitations/{token}/accept` | [MEM-02] 링크가 유효하면 멤버로 등록하고 `{ workspaceId, alreadyMember }`를 반환한다. 이미 멤버면 같은 Workspace ID를 반환한다. 만료·무효 링크는 "만료된 초대 링크입니다"로 안내한다. |
| 멤버 목록 조회 | GET | `/api/workspaces/{workspaceId}/members` | [MEM-03] 멤버의 닉네임, 프로필 이미지, 역할(호스트/멤버), 참여 시각, Workspace 소켓 접속 여부(`online`)를 참여순으로 반환한다. 멤버가 아니면 조회할 수 없다. |
| 멤버 프로필 조회 | GET | `/api/workspaces/{workspaceId}/members/{userId}/profile` | [MEM-07] 채팅에서 연 멤버 프로필. 닉네임, 프로필 이미지, 집핏 가입 시각(`signedUpAt`), 이 Workspace의 역할·참여 시각(`joinedAt`), 조회한 사람과 함께 속한 Workspace 목록(`sharedWorkspaces: [{ id, name }]`, 최근 활동순)을 반환한다. 조회한 사람이 멤버가 아니면 403, 대상이 이 Workspace 멤버가 아니면 404(`MEMBER_NOT_FOUND`). |
| 호스트 위임 | PATCH | `/api/workspaces/{workspaceId}/host` | [MEM-04] 호스트가 `{ userId }`로 지정한 멤버를 새 호스트로 바꾸고 기존 호스트는 일반 멤버가 된다. 본인이나 멤버가 아닌 사람에게는 위임할 수 없다. |
| 멤버 내보내기 | DELETE | `/api/workspaces/{workspaceId}/members/{userId}` | [MEM-05] 호스트가 대상의 멤버 자격을 없애고 진행 중인 투어에서도 제외한다. 호스트 본인은 내보낼 수 없다. 대상의 채팅은 유지하고 투표는 집계에서 뺀다. |
| Workspace 나가기 | DELETE | `/api/workspaces/{workspaceId}/members/me` | [MEM-06] 본인의 멤버 자격을 없앤다. 호스트는 위임한 뒤에만 나갈 수 있다. 혼자 남은 호스트에게는 Workspace 삭제를 안내한다. |
| 멤버 변경 통지 | WS | `MEMBER_JOINED` / `MEMBER_LEFT` / `MEMBER_KICKED` / `HOST_CHANGED` / `MEMBER_ONLINE` / `MEMBER_OFFLINE` | [MEM 보조] Workspace 소켓으로 접속 중인 멤버 전원에게 보내 목록과 접속 표시를 갱신하게 한다. 내보내진 당사자도 MEMBER_KICKED를 받은 뒤 4403으로 닫혀 목록 화면으로 이동한다. 접속·해제 통지는 같은 회원의 첫 연결·마지막 해제 때만 보낸다. |

## chat

| 기능명 | Method | Endpoint | 설명 |
|---|---|---|---|
| Workspace 소켓 접속 | WS | `/ws/workspaces?workspaceId=&token=` | [CHAT-01·02] Workspace 소켓을 연결하고 access token으로 인증한 뒤 멤버인지 확인한다. 채팅과 Workspace 실시간 동기화 이벤트(멤버·추천·후보지·투표·조건·투어)를 이 연결로 주고받는다. 다시 연결되면 「대화 기록 조회」의 after로 놓친 메시지를 받는다. |
| 메시지 전송 | WS | `CHAT_SEND` | [CHAT-01] 클라이언트가 clientMessageId와 내용(1~1,000자)을 보내면 서버가 저장한 뒤 CHAT_MESSAGE로 멤버 전원에게 보낸다. 비어 있거나 공백뿐인 메시지는 거절하고, 같은 clientMessageId로 다시 보내면 새로 저장하지 않는다. 집보기 화면에서 보낼 때는 `tourId`를 넣는다. LOC-03 주소 검색 결과를 공유할 때는 `place`(`name` 1~100자, `address` 1~200자, `latitude`, `longitude`, 선택 `vehicleAccess`·`widthMeters`·`slopeAveragePercent`·`slopeGrade`)를 함께 넣고 `content`에는 카드 내용을 한 줄로 적는다. `place` 값이 비었거나 범위를 벗어나면 `INVALID_SOCKET_MESSAGE`다. CHAT_MESSAGE와 대화 기록의 메시지에도 `place`가 담기고, 일반 메시지와 탈퇴한 회원의 메시지는 `place`가 없다. 그 투어가 이 Workspace에서 진행 중이고 보낸 사람이 지금 참여자여야 한다(아니면 `TOUR_NOT_FOUND`·`TOUR_NOT_IN_PROGRESS`·`NOT_TOUR_PARTICIPANT`). |
| 메시지 수신 | WS | `CHAT_MESSAGE` | [CHAT-01] 저장된 메시지를 멤버 전원에게 보낸다. 보낸 사람도 받으며, clientMessageId로 전송 중이던 메시지를 확정 상태로 바꾼다. 집보기 화면에서 보낸 메시지는 `tour: { tourId, visitor, candidate }`가 있고 아니면 `null`이다. `visitor`는 투어를 시작한 사람이다. |
| 대화 기록 조회 | GET | `/api/workspaces/{workspaceId}/messages?before=&after=&size=` | [CHAT-02] 채팅 기록을 시간순 커서 페이지(기본 50, 최대 100개)로 반환한다. before로 이전 기록을, after로 재연결 뒤 놓친 메시지를 받는다. 멤버가 아니면 조회할 수 없고, 기록이 없으면 빈 목록을 반환한다. 항목에는 `CHAT_MESSAGE`와 같은 `tour`가 있다. |

## recommendation

| 기능명 | Method | Endpoint | 설명 |
|---|---|---|---|
| AI 분석 요청 | POST | `/api/workspaces/{workspaceId}/recommendations` | [REC-01] 최근 메시지 300개로 분석을 시작하고 바로 202를 반환한다. 끝나면 「분석 진행 통지」로 알린다. 대화 기록이 없거나 이미 분석 중이면 409다. |
| 추천 위치 조회 | GET | `/api/workspaces/{workspaceId}/recommendations` | [REC-02] 가장 최근 분석의 상태와 최근 완료된 분석의 추천 위치 목록(좌표, 범위 반경 `radiusMeters`, 추천 이유, 후보지 추가 여부 `addedAsCandidate`)을 반환한다. 추천 위치는 법정동 단위다: AI가 고른 위치(대개 지하철역) 반경(없으면 500m) 둘레가 걸친 법정동을 위치가 속한 동부터 가까운 순으로 최대 4개 추천으로 나누고, 좌표는 동 경계 가운데, `radiusMeters`는 null, 추천 이유 앞에 "계명대역 기준: "처럼 AI가 고른 위치를 붙인다. 여러 위치에서 같은 동이 나오면 한 번만 준다. 동을 찾지 못한 위치는 나누지 않고 그대로 준다. 직전 완료 분석의 추출 조건 `previousConditions`(첫 분석이면 null)를 함께 준다. 좌표를 얻지 못한 위치는 좌표를 null로, 추천이 없으면 빈 목록을 반환한다. |
| 분석 진행 통지 | WS | `RECOMMENDATION_STARTED` / `RECOMMENDATION_COMPLETED` / `RECOMMENDATION_FAILED` | [REC-01 보조] 시작·완료·실패 사유(`NO_CONDITIONS` 대화 보충, `AI_ERROR`·`TIMEOUT` 재요청)를 Workspace 소켓 멤버 전원에게 보낸다. 완료 통지를 받으면 「추천 위치 조회」로 결과를 받는다. |
| 조건 제안 조회 | GET | `/api/workspaces/{workspaceId}/condition-suggestions` | [REC-03] 입지 분석이 끝난 후보지를 근거로 경사(`SLOPE`)·차량 진입(`VEHICLE_ACCESS`) 조건 제안과 근거 후보지를 반환한다. 대화나 그룹 조건에 이미 있는 조건은 빼며, 없으면 빈 목록이다. |
| 조건 제안 받아들이기 | POST | `/api/workspaces/{workspaceId}/condition-suggestions/{SLOPE\|VEHICLE_ACCESS}/accept` | [REC-03] 제안을 조건 초기값에 반영한다. 이미 조건을 확정했으면 확정 조건에 반영한다. 모든 멤버에게 `CONDITION_SUGGESTION_ACCEPTED`를 보낸다. |
| 추천 범위 실거래가 | GET | `/api/workspaces/{workspaceId}/rent-deals?latitude=&longitude=&radiusMeters=500&singleDong=false` | [REC-02, LINK-01] 추천 범위 안 최근 6개월 전월세 실거래가(연립다세대·오피스텔, 지번 위치)와 네이버 부동산·다방 링크를 반환한다. 범위는 위치와 반경 `radiusMeters` 둘레가 걸친 법정동이고, `singleDong=true`면 반경을 보지 않고 위치가 속한 법정동 하나다(동 단위 추천·후보지). 거래는 거리와 상관없이 그 동 안 계약을 모두 준다. 거래마다 그룹 조건(확정 조건, 없으면 분석 초안) 범위 안인지 `matchesCondition`을 붙인다. 지번이 없는 단독·다가구는 법정동 단위 통계 `dongStats`(동 가운데 좌표: 경계의 무게중심, 경계가 없거나 무게중심이 경계 밖이면 카카오 동 대표 좌표, 계약·전세·조건 맞는 수, 월세 전체와 원룸(33㎡ 이하) 보증금·월세 중간값, 동 경계 `boundary`)로 준다. `boundary`는 브이월드 읍면동 경계의 다각형마다 바깥 고리 하나이고, 고리는 `[위도, 경도]` 점 목록이다. 브이월드 키가 없거나 조회에 실패하면 `null`이다. 반경은 100~1,500m로 맞추고 거래는 최대 300건을 준다. 실거래가 키가 없으면 `available: false`와 링크만 준다. |
| LLM 위치 추천 | POST | `/api/ai/recommendations` | [REC-01] 내부 API(백엔드 → AI 서버). 익명화한 대화(`멤버1` 등)로 조건 8가지를 추출하고, 카카오 로컬로 찾은 추천 위치 최대 3곳(좌표, 반경 500m, 추천 이유)을 반환한다. |
| 경사도 추정 | POST | `/api/ai/slope` | [LOC-01] 내부 API. 후보지에서 목적지(없으면 가까운 지하철역)까지 OpenStreetMap 기반 도보 경로를 따라 DEM(없으면 위성 고도)으로 평균·최대 경사율과 등급(완만/보통/가파름)을 반환한다. 신뢰도는 낮음이다. |
| 차량 진입 가능 여부 추정 | POST | `/api/ai/vehicle-access` | [LOC-02] 내부 API. 팀 촬영 지점(30m 안)이면 미리 계산한 VLM 판정을, 아니면 항공사진 VLM 판정(`source` 항공사진 VLM·토지 정보), 필지 도로접면·건물 층수 규칙(`source` 토지특성…), 건물 외곽선으로 계산한 건물 사이 폭에서 담장 등 2.0m를 뺀 골목 진입 폭(`widthMeters`, 2.5m 이상 가능) 순서로 반환한다. 모두 없으면 `UNKNOWN`이다. 로드뷰 이미지는 분석하지 않는다. 촬영 지점 판정 결과 파일은 아직 없다. VLM 서버가 꺼져 있거나 10초 안에 답하지 않으면 도로접면·층수 규칙이 답한다. |

## candidate

| 기능명 | Method | Endpoint | 설명 |
|---|---|---|---|
| 후보지 추가 | POST | `/api/workspaces/{workspaceId}/candidates` | [CAND-01] 추천 위치(`{ recommendationId }`) 또는 LOC-03 주소 검색으로 확인한 집 주소(`{ address }`, 1~100자)를 후보지로 추가한다. 둘 중 하나만 주고, 둘 다 주거나 둘 다 없으면 400이다. 주소로 추가하면 이름은 건물·장소 이름, 없으면 도로명(없으면 지번) 주소이고, 주소를 찾지 못하면 404 `ADDRESS_NOT_FOUND`, 카카오 호출에 실패하면 503 `ADDRESS_SEARCH_UNAVAILABLE`이다. 입지 분석을 기다리지 않고 먼저 저장해 `location.analyzing: true`로 바로 응답하고 모든 멤버에게 `CANDIDATE_ADDED`로 알린다. 입지 정보(경사도·진입성·일조·소음)는 뒤에서 한 번 산출해 저장한 뒤 `CANDIDATE_UPDATED`(`location` 포함)로 알린다. 분석 중에 목록·상세·비교표를 조회하면 `location.analyzing`(비교표는 `locationAnalyzing`)이 true다. 이미 후보지로 추가된 위치는 중복으로 추가할 수 없다. |
| 후보지 목록 조회 | GET | `/api/workspaces/{workspaceId}/candidates` | [CAND-02] 후보지 목록(위치, 입지 정보 요약, 투표 집계 요약)을 조회하고, 없으면 빈 목록을 반환한다. |
| 주소 검색 입지 분석 | GET | `/api/locations/analysis?address=&workspaceId=` | [LOC-03] 검색창에 넣은 주소(도로명·지번, 찾지 못하면 장소 이름으로 다시 찾는다, 1~100자)를 카카오로 좌표와 정식 주소로 바꾸고, 그 좌표의 입지 정보를 후보지와 같은 형식으로 반환한다: `query`, `address`(지번), `roadAddress`, `placeName`(장소 이름 또는 건물 이름), `latitude`, `longitude`, `destinations`, `location`(`slope`·`vehicleAccess`·`sunlight`·`noise`, 산출 실패 항목은 null). `workspaceId`(선택)를 주면 그 그룹 최근 분석의 목적지(최대 3곳)까지 경사를 재고, 없으면 가장 가까운 지하철역까지 잰다. 저장하지 않는다. 주소를 찾지 못하면 404 `ADDRESS_NOT_FOUND`, 카카오 키가 없거나 호출에 실패하면 503 `ADDRESS_SEARCH_UNAVAILABLE`, 그룹 멤버가 아니면 403, 주소가 비었거나 100자를 넘으면 400이다. AI 서버를 부르므로 수십 초 걸릴 수 있다. |
| 후보지 상세 조회 | GET | `/api/candidates/{candidateId}` | [CAND-02, LOC-03] 후보지와 입지 정보(경사율·등급, 진입성 판정과 골목 폭, 일조·소음, 근거·출처·신뢰도)를 반환한다. |
| 후보지 이름 수정 | PATCH | `/api/candidates/{candidateId}` | [CAND-04] `{ name }`으로 이름을 바꾸고 모든 멤버에게 `CANDIDATE_UPDATED`로 알린다. 이름은 비울 수 없다. |
| 후보지 제외 | DELETE | `/api/candidates/{candidateId}` | [CAND-03] 후보지를 제외하고 연관된 투표를 삭제해 비교표에도 반영한다. 그룹 멤버면 누가 추가한 후보지든 제외할 수 있다. 모든 멤버에게 `CANDIDATE_REMOVED`로 알린다. |

## comparison

| 기능명 | Method | Endpoint | 설명 |
|---|---|---|---|
| 비교표 조회 | GET, POST | `/api/workspaces/{workspaceId}/comparisons?candidateIds=` | [CMP-01] 요청할 때마다 최신 후보지 입지 정보로 비교표(경사도, 진입성, 일조, 소음, 투표 집계)를 만든다. 각 줄의 `recommendationId`가 null이면 검색한 집 주소로 추가한 후보지다. 비교표는 저장하지 않으며 GET과 POST의 결과는 같다. 후보지가 2개 미만이면 409다. |

## vote

| 기능명 | Method | Endpoint | 설명 |
|---|---|---|---|
| 후보지 투표 | POST | `/api/candidates/{candidateId}/votes` | [VOTE-01] `{ choice: AGREE \| DISAGREE }`로 찬성 또는 반대 투표를 등록하고 `VOTE_UPDATED`로 집계를 실시간 반영한다. 후보지당 멤버별 1표이고 이미 투표했으면 변경 API를 쓴다. |
| 투표 변경 | PATCH | `/api/candidates/{candidateId}/votes/me` | [VOTE-03] 내 투표를 변경한다. 실시간으로 반영되며, 다른 멤버의 투표 변경과 투표 철회는 할 수 없다. |
| 투표 결과 조회 | GET | `/api/workspaces/{workspaceId}/votes` | [VOTE-02] 후보지별 찬성·반대 수, 의견 갈림(`split`, 찬성·반대 각각 1표 이상), 멤버별 선택을 조회한다. 투표가 없는 후보지는 0표로 표시한다. |

## condition

| 기능명 | Method | Endpoint | 설명 |
|---|---|---|---|
| 확정 조건 조회 | GET | `/api/workspaces/{workspaceId}/condition` | [COND-02] 확정 조건과 초기값 `{ condition, draft }`를 반환한다. 확정 전이면 `condition: null`이고, `draft`는 최근 분석의 추출 조건과 받아들인 제안으로 채운다. |
| 조건 확정 | POST | `/api/workspaces/{workspaceId}/condition` | [COND-01] 가격(보증금·월세 범위)과 면적(방 구조 또는 ㎡ 범위)을 확정한다. Workspace당 1건이라 이미 있으면 409이고, 범위의 최솟값이 최댓값보다 크면 400이다. |
| 확정 조건 수정 | PUT | `/api/workspaces/{workspaceId}/condition` | [COND-03] 화면 값 전체로 확정 조건을 바꾸고 마지막 수정자를 기록한다. 확정 전이면 404다. 동시에 수정하면 마지막 저장을 반영한다. |
| 조건 변경 통지 | WS | `CONDITION_UPDATED` / `CONDITION_SUGGESTION_ACCEPTED` | [COND-03, REC-03 보조] 확정 조건이 바뀌면 바뀐 조건(`lastModifiedBy` 포함)을, 제안을 받아들이면 제안 유형을 Workspace 소켓 멤버 전원에게 보낸다. |

## listing

| 기능명 | Method | Endpoint | 설명 |
|---|---|---|---|
| 매물 검색 링크 | GET | `/api/workspaces/{workspaceId}/listing-links?candidateId=` | [LINK-01·02] 선택한 후보지 위치와 확정 조건으로 네이버 부동산·다방 검색 결과 링크를 사이트별로 만들고, 반영한 조건과 뺀 조건(`excludedConditions`)을 함께 준다. 두 사이트 모두 위치·보증금·월세·방 구조·면적을 주소로 받는다. 링크는 저장하지 않고 요청 시 만든다. 매물 데이터는 수집하지 않는다. |

## tour

| 기능명 | Method | Endpoint | 설명 |
|---|---|---|---|
| 실시간 투어 시작 | POST | `/api/workspaces/{workspaceId}/tours` | [TOUR-01·10] 그룹 멤버 누구나 투어를 만들고 `{ tour, signalingPath, ice }`를 받는다. 본문 `{ candidateId }`(볼 후보지)는 선택이고 본문 없이도 시작한다. 시작한 멤버가 방문자이자 처음 호스트다. 다른 Workspace의 후보지면 404 `CANDIDATE_NOT_FOUND`, 진행 중인 투어가 있으면 409 `TOUR_IN_PROGRESS`다. 멤버에게 `TOUR_STARTED`와 알림(볼 후보지가 있으면 이름 포함)을 보낸다. |
| 투어 상태·참여자 조회 | GET | `/api/workspaces/{workspaceId}/tours/current` | [TOUR-03] 진행 여부, 방문자(`visitor`, 시작한 사람), 지금 호스트(`host`), 볼 후보지(`candidate`), 참여자 목록과 연결 상태, 현재·최대 인원, 진행 중인 녹화(`recording`), 저장 공간이 모자라 녹화 없이 진행 중인지(`recordingSkipped`, TOUR-07)를 반환한다. 진행 중인 투어가 없으면 `tour: null`을 반환한다. |
| 투어 이력 조회 | GET | `/api/workspaces/{workspaceId}/tours` | [TOUR-06] 종료된 투어의 방문자, 볼 후보지, 시작·종료 시각 목록을 반환한다. |
| 실시간 투어 참여 | POST | `/api/tours/{tourId}/participants?recordingConsent=` | [TOUR-02] 진행 중인 투어에 참여자로 등록하고 `{ tour, signalingPath, ice }`를 받는다. 호스트 포함 최대 6명이며, 진행 중이 아닌 투어에는 참여할 수 없다. 녹화 중이면 `recordingConsent=true`로 녹화에 동의해야 참여할 수 있다(아니면 409 `RECORDING_CONSENT_REQUIRED`, TOUR-07). 투어를 시작하면 녹화되므로 저장 공간이 모자란 경우가 아니면 동의가 필요하다. 이미 동의한 사람은 다시 묻지 않는다. |
| 투어 나가기 | DELETE | `/api/tours/{tourId}/participants/me` | [TOUR-04] 호스트가 아닌 참여자 본인의 연결만 끊고 퇴장 시각을 기록한다. 투어는 유지된다. 호스트를 넘긴 사람도 나갈 수 있다. 지금 호스트는 409 `VISITOR_CANNOT_LEAVE`다(종료하거나 호스트를 넘긴 뒤 나간다). |
| 투어 종료 | DELETE | `/api/tours/{tourId}` | [TOUR-04] 지금 호스트가 투어를 종료한다. 모든 참여자의 연결이 끊기고 종료 시각이 기록된다. 지금 호스트가 아니면 403 `ONLY_VISITOR_ALLOWED`다. |
| 호스트 투어 재참여 | POST | `/api/tours/{tourId}/rejoin` | [TOUR-05] 접속이 끊긴 지금 호스트가 진행 중인 투어에 다시 들어온다. 지금 호스트만 호출할 수 있고(아니면 403 `ONLY_VISITOR_ALLOWED`), 3분 안에 돌아오지 않으면 투어는 자동 종료된다. |
| 호스트 넘기기 요청 | POST | `/api/tours/{tourId}/host-handoff` | [TOUR-11] 지금 호스트가 `{ targetUserId }`로 요청하고 201 `{ tourId, from, target, expiresAt }`를 받는다. 대상은 지금 연결된(`CONNECTED`) 다른 참여자다(아니면 409 `HOST_HANDOFF_TARGET_UNAVAILABLE`). 요청은 투어당 1건, 60초 유효이고 새 요청이 이전 요청을 대신한다. 대상에게 시그널링 `HOST_HANDOFF_REQUESTED`를 보낸다. |
| 호스트 넘기기 수락 | POST | `/api/tours/{tourId}/host-handoff/accept` | [TOUR-11] 요청받은 참여자가 수락하면 바뀐 투어 상태를 받는다. 호스트와 역할이 서로 바뀌고 넘긴 사람의 열린 녹화 구간이 닫힌다. 시그널링 `HOST_CHANGED`와 Workspace 소켓 `TOUR_HOST_CHANGED`를 보낸다. 요청이 없거나 60초가 지났으면 409 `NO_HOST_HANDOFF_REQUEST`다. |
| 호스트 넘기기 거절 | POST | `/api/tours/{tourId}/host-handoff/reject` | [TOUR-11] 요청받은 참여자가 거절하고 204를 받는다. 요청한 호스트에게만 시그널링 `HOST_HANDOFF_REJECTED`를 보낸다. |
| ICE 서버 정보 조회 | GET | `/api/tours/{tourId}/ice-servers` | [TOUR-02 보조] STUN·TURN 서버 주소와 시간 제한 자격증명을 발급한다. `expiresAt` 전에 다시 받는다. |
| 녹화 구간 열기 | POST | `/api/recordings/{recordingId}/segments` | [TOUR-07] 녹화는 투어를 시작할 때 서버가 만든다(요청·동의 응답·중지 API는 2026-12-06에 없앴다). 지금 호스트 화면이 녹화를 시작할 때(화면은 1분마다 새 구간을 연다. 호스트를 넘기면 새 호스트가 연다) 녹화 형식(`mimeType`, video/webm 또는 video/mp4)을 보내 구간을 열고 `{ segmentNo }`(201)를 받는다. 열려 있던 구간은 닫힌다. 지금 호스트만 열 수 있고(403 `ONLY_VISITOR_ALLOWED`), 녹화 중이 아니면 409 `RECORDING_NOT_ACTIVE`다. 첫 구간의 형식이 녹화의 `mimeType`이 된다. |
| 녹화 조각 올리기 | PUT | `/api/recordings/{recordingId}/segments/{segmentNo}/chunks/{seq}` | [TOUR-07] 그 구간을 연 사람이 MediaRecorder 조각을 `application/octet-stream`으로 구간마다 0번부터 순서대로 올리고 `{ chunkCount, sizeBytes }`(이 구간의 값)를 받는다. 이미 받은 순번은 무시하고 건너뛴 순번은 409다. 조각은 10MB, 녹화 하나는 모든 구간을 합해 4GiB까지이며 넘으면 녹화를 끝내고 409 `RECORDING_TOO_LARGE`다. 서버는 AES-256-GCM으로 암호화해 DB에 저장한다. 구간이 닫히거나 녹화가 끝난 뒤 2분 동안은 마지막 조각을 받는다. |
| 녹화 목록 조회 | GET | `/api/workspaces/{workspaceId}/recordings` | [TOUR-08] 다시 볼 수 있는 녹화를 최신순으로 반환한다(녹화한 방문자, 본 후보지 `candidate`(후보지 없이 시작했으면 `null`), 시작·종료 시각, 크기, 동의 기록, 자동 삭제 시각, 구간 목록 `segments`). 구간 `endedAt`은 닫힌 시각과 마지막 조각을 받은 시각 중 이른 쪽이다. 그룹 멤버만 조회한다. DB 저장 전에 디스크에 저장한 녹화는 0번 구간 하나로 보인다. |
| 녹화 재생 티켓 받기 | POST | `/api/recordings/{recordingId}/tickets` | [TOUR-08] 끝난 녹화를 볼 재생 티켓 `{ ticket, expiresAt }`(201)을 그룹 멤버에게 준다. video 요소는 로그인 토큰을 보낼 수 없어서 영상 주소에 붙인다. 녹화 1건과 받은 회원에 묶이고 30분 동안 여러 번 쓴다. 끝나지 않은 녹화는 404다. |
| 다시보기 대화 조회 | GET | `/api/recordings/{recordingId}/messages` | [TOUR-08] 녹화한 집보기에서 보낸 메시지(`tourId`가 같은 메시지)를 시간순으로 `{ items: [{ messageId, sender, content, deleted, createdAt, offsetMs }] }`로 반환한다. `offsetMs`는 녹화 시작 시각(투어 시작 시각과 같다)부터 보낸 시각까지(밀리초)이고 구간 사이 빈틈을 포함한다. 그룹 멤버만 보고, 끝나지 않은 녹화는 404다. |
| 녹화 구간 영상 보기 | GET | `/api/recordings/{recordingId}/segments/{segmentNo}/video?ticket=` | [TOUR-08] 로그인 토큰 없이 재생 티켓으로 확인한다(없거나 만료·다른 녹화면 401 `RECORDING_TICKET_INVALID`, 그룹을 나갔으면 403). 구간의 조각을 복호화해 이어서 내보내고 캐시하지 않는다(`Cache-Control: no-store`, `Accept-Ranges: bytes`). `Range` 한 범위에는 206과 `Content-Range`로 그 부분만 보내고, 형식이 틀리거나 범위 밖이거나 여러 범위면 416 `RECORDING_RANGE_NOT_SATISFIABLE`이다. 조각 내용이 없으면(백업으로 되살린 녹화) 404 `RECORDING_VIDEO_MISSING`이다. (옛 `GET /api/recordings/{recordingId}/video`는 없앴다) |
| 녹화 삭제 | DELETE | `/api/recordings/{recordingId}` | [TOUR-09] 녹화한 방문자, 그 녹화에 동의한 참여자, Workspace 호스트가 영상 조각·구간과 동의 기록을 지운다. 녹화 중에는 지울 수 없다. 끝난 뒤 30일이 지나면 서버가 자동으로 지운다. |
| 투어 시작 통지 | WS | `TOUR_STARTED` / `TOUR_ENDED` / `TOUR_HOST_CHANGED` | [TOUR-01·04·11 보조] 투어가 시작되거나 끝나거나 호스트가 바뀌면 Workspace 소켓 멤버 전원에게 투어 상태(끝나면 `{ tourId, reason }`)를 보낸다. |

## signaling

| 기능명 | Method | Endpoint | 설명 |
|---|---|---|---|
| 시그널링 접속 | WS | `/ws/signaling?tourId=&token=` | [SIG-01] 투어 시작·참여 응답의 `signalingPath`에 토큰을 붙여 연결한다. 해당 투어의 참여자인지 확인하고, 입장 시 JOIN을 보내면 JOINED로 기존 참여자 목록, 지금 호스트 ID(`hostUserId`), 참여자들의 마지막 캠·마이크 상태(`mediaStates`)를 받는다. JOIN 전에는 중계하지 않는다. |
| 연결 협상 메시지 중계 | WS | `OFFER` / `ANSWER` / `ICE_CANDIDATE` | [SIG-02] SDP offer·answer와 ICE 후보를 `targetUserId`로 지정한 상대에게만 전달하고, 받는 쪽에는 `fromUserId`를 붙인다. 브로드캐스트하지 않고 저장하지 않는다. 참여자 모두가 서로 연결해 목소리를 주고받고 영상은 호스트만 보낸다. |
| 참여자 입·퇴장 통지 | WS | `PEER_JOINED` / `PEER_LEFT` | [SIG-03] 참여자가 들어오거나 나가면 방 안에 알린다. 새로 들어온 참여자가 JOINED에 있는 기존 참여자 모두에게 offer를 보내고, 기존 참여자는 PEER_JOINED를 받은 뒤 답만 한다. |
| 연결 상태 보고 | WS | `CONNECTION_STATE` / `PEER_STATE` | [SIG-04] 클라이언트가 연결 상태(CONNECTING/CONNECTED/DISCONNECTED)를 보고하면, 서버는 투어 상태 조회(TOUR-03)에 반영하고 다른 참여자에게 PEER_STATE로 알린다("호스트 연결 끊김" 표시). |
| 캠·마이크 상태 | WS | `MEDIA_STATE` | [SIG-07] 클라이언트가 `{ camera, mic, device: PC \| MOBILE }`을 보내면 다른 참여자에게 `userId`를 붙여 전한다. 서버는 연결이 끝날 때까지 마지막 값을 기억해 나중에 들어온 사람의 JOINED `mediaStates`에 넣는다. 호스트는 `device`로 받는 기기별 화질을 정한다. |
| 호스트 넘기기 통지 | WS | `HOST_HANDOFF_REQUESTED` / `HOST_HANDOFF_REJECTED` / `HOST_CHANGED` | [TOUR-11] 요청은 대상에게만, 거절은 요청한 호스트에게만, 바뀐 호스트(`{ tourId, previousHostUserId, hostUserId, hostNickname }`)는 전원에게 보낸다. |
| 녹화 상태 통지 | WS | `RECORDING_UPDATED` | [TOUR-07] 녹화 중에 누가 동의하고 들어오거나 녹화가 끝날 때(투어 종료, 최대 크기) 녹화 상태(`RECORDING` / `COMPLETED`, 동의 기록·구간 목록 포함)를 모든 참여자에게 보낸다. 받은 화면은 "녹화 중" 표시를 바꾼다. `PENDING_CONSENT`·`CANCELLED`는 2026-12-06 전에 만든 녹화에만 있다. 영상 자체는 이 경로로 지나가지 않는다. |
| 투어 종료 통지 | WS | `TOUR_ENDED` | [SIG-05] 지금 호스트가 투어를 종료하거나, 재참여 대기 시간이 지나거나, Workspace가 삭제되면 모든 참여자에게 종료를 알리고 4404로 연결을 닫는다. |

## notification

| 기능명 | Method | Endpoint | 설명 |
|---|---|---|---|
| 알림 소켓 접속 | WS | `/ws/notifications?token=` | [NOTI-01] 로그인한 동안 열어 두며 서버가 보내기만 한다. 같은 회원의 여러 탭·기기 연결에 모두 전달하되 알림은 한 번만 기록한다. 토큰이 만료되면 서버가 연결을 닫는다. |
| 새 알림 통지 | WS | `NOTIFICATION_CREATED` | [NOTI-01] 새 알림과 읽지 않은 개수를 접속 중인 대상에게 보낸다. 행위자 본인에게는 보내지 않는다. 새 메시지 알림은 Workspace별로 읽지 않은 1건에 묶이고 `count`가 늘어나며, 그 Workspace 소켓에 접속해 있으면 보내지 않는다. 집보기 대화(`tour`가 있는 메시지)는 지금 그 집보기에 참여 중인 사람에게 보내지 않고, 집보기가 끝나면 한 번도 참여하지 않았고 그룹 화면을 보고 있지 않은 멤버에게 푸시를 1번 보낸다(집보기 대화가 0개이거나, 새 메시지 알림을 이미 읽었거나, 알림 소켓에 접속해 있으면 보내지 않는다). 알림 유형은 `MEMBER_JOINED`, `NEW_MESSAGE`, `ANALYSIS_COMPLETED`, `VOTE_NEEDED`, `TOUR_STARTED`다. |
| 읽음 상태 동기화 | WS | `NOTIFICATION_READ` | [NOTI-03 보조] 읽음 처리하면 같은 회원의 다른 연결에 읽은 알림 ID와 읽지 않은 개수를 보낸다. |
| 알림함 조회 | GET | `/api/notifications?cursor=&size=&unreadOnly=` | [NOTI-02] 내 알림을 최신순 커서 페이지(`{ items, nextCursor, hasNext, unreadCount }`)로 반환한다. 나간 Workspace의 알림은 빼고, 삭제된 리소스의 알림은 링크를 비활성으로 표시한다. 2주가 지난 알림은 반환하지 않는다. |
| 읽지 않은 알림 개수 조회 | GET | `/api/notifications/unread-count` | [NOTI-02 보조] 헤더 배지에 쓸 읽지 않은 개수만 반환한다. |
| 알림 읽음 처리 | PATCH | `/api/notifications/{notificationId}/read` | [NOTI-03] 알림 하나를 읽음으로 바꾸고 `{ notificationId, unreadCount }`를 반환한다. 이미 읽은 알림은 상태를 바꾸지 않는다. |
| 전체 읽음 처리 | PATCH | `/api/notifications/read-all` | [NOTI-03] 내 읽지 않은 알림을 모두 읽음으로 바꾸고 `{ updatedCount, unreadCount }`를 반환한다. |
| 웹 푸시 공개키 조회 | GET | `/api/push-subscriptions/vapid-public-key` | [NOTI-04 보조] 서비스 워커가 구독을 만들 때 쓰는 VAPID 공개키를 반환한다. `enabled: false`면 웹 푸시를 쓰지 않는다. |
| 웹 푸시 구독 등록 | POST | `/api/push-subscriptions` | [NOTI-04, P2] `PushSubscription.toJSON()` 그대로 받아 회원·기기 단위로 저장하고, 같은 endpoint가 있으면 갱신한다. 다른 회원의 endpoint면 현재 회원으로 옮긴다. 실제 푸시 발송은 아직 로그만 남긴다. |
| 웹 푸시 구독 해제 | DELETE | `/api/push-subscriptions?endpoint=` | [NOTI-05, P2] 지정한 endpoint의 구독을 삭제한다. 본인 구독만 해제할 수 있고, 로그아웃할 때도 현재 기기의 구독을 해제한다. |
