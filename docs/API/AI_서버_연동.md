# AI 서버 연동

백엔드가 AI 서버를 부르는 내부 API다. 요청·응답 형식은 `ai/dto` 패키지가 기준이고, AI 서버 코드는 [AI 저장소](https://github.com/MockData-Capstone/AI) `ai_server/`에 있다.

- `AI_BASE_URL`을 비우면 가짜 응답(`FakeAiClient`)을 쓴다. AI 서버 없이 화면을 개발할 때 쓴다.
- 배포 서버는 Tailscale로 팀 GPU PC의 AI 서버를 부른다. [AI 서버 연결](../../deploy/docs/7_AI서버_연결.md)

| Endpoint | 요청 | 응답 |
|---|---|---|
| `POST /api/ai/recommendations` | `{ workspaceId, messages: [{ speaker: "멤버1", content, sentAt }] }` | `{ conditions: { region, depositMin/Max, monthlyRentMin/Max, roomType, areaMin/Max, facilities, destinations, avoidSlope, needVehicleAccess }, places: [{ placeName, latitude, longitude, radiusMeters, reason, kakaoPlaceId }] }` (`radiusMeters`: 추천 범위 반경 m, 없으면 핀만 표시) |
| `POST /api/ai/slope` | `{ latitude, longitude, destinations }` | `{ averagePercent, maxPercent, grade: GENTLE\|MODERATE\|STEEP, destination, source, confidence: HIGH\|LOW }` |
| `POST /api/ai/vehicle-access` | `{ latitude, longitude }` | `{ access: POSSIBLE\|LIMITED\|IMPOSSIBLE\|UNKNOWN, reason, source, confidence, widthMeters }` |

- 금액은 만원, 면적은 ㎡ 단위다. 대화에 없던 조건은 null이다.
- `widthMeters`는 큰길에서 후보지까지 가는 길의 가장 좁은 폭(m)이다. AI 서버가 골목 폭으로 판정했을 때만 있고, VLM이나 도로접면·층수 규칙으로 판정했거나 자료 밖이면 null이다. 후보지 응답에는 `location.vehicleAccess.widthMeters`로 나간다 (LOC-02). 모르는 응답 필드는 무시한다.
- 경사도·진입성은 후보지를 추가할 때 한 번 받아 `candidate` 테이블에 저장한다. 일조·소음도 그때 백엔드가 직접 계산해 함께 저장하고, 실패해 비어 있으면 서버가 다시 시작할 때 채운다 (LOC-04).
- 대화는 회원 ID 대신 "멤버1"처럼 익명으로 보내고, 탈퇴한 회원의 메시지는 보내지 않는다 (NFR-016).
- 차량 진입 판정 순서는 [LOC-02](../기능/06_입지분석.md)에 있다.
