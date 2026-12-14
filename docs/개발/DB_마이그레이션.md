# DB 마이그레이션

테이블 구조는 `src/main/resources/db/migration`의 SQL 파일이 정한다. 앱이 켜질 때 Flyway가 아직 적용하지 않은 파일을 번호 순서로 실행하고, 엔티티와 DB 구조가 맞는지 확인한다(`ddl-auto=validate`). 맞지 않으면 앱이 뜨지 않고 다른 테이블·컬럼을 알려 준다.

## 엔티티를 바꿀 때

1. `develop`에서 가장 큰 번호를 확인한다. 2026-12-14 기준 V5다.
2. 다음 번호로 SQL 파일을 만든다. 예: `V5__add_vote_comment.sql`

   ```sql
   ALTER TABLE vote ADD COLUMN comment varchar(200);
   ```

3. 엔티티 변경과 SQL 파일을 같은 PR에 넣는다. 빠뜨리면 CI가 실패한다.

## 지킬 것

- `develop`에 들어간 파일은 고치지 않는다. 잘못됐으면 다음 번호 파일로 고친다.
- 번호가 다른 PR과 겹치면 나중에 merge하는 쪽이 번호를 올린다.
- 컬럼 삭제처럼 데이터가 사라지는 변경은 PR 설명에 적고, 배포 전에 [DB 백업](../../deploy/docs/0_배포용_DB.md)이 있는지 확인한다.

## 지금까지의 파일

| 파일 | 내용 |
|---|---|
| `V1__baseline.sql` | 2026-12-07 운영 DB 구조 |
| `V2__foreign_keys.sql` | 외래 키 |
| `V3__withdrawn_user.sql` | 탈퇴 회원 최소 정보 테이블 |
| `V4__drop_mini_game.sql` | 미니게임 테이블 삭제 |
| `V5__defer_recording_purge.sql` | 녹화의 녹화자·투어·Workspace와 구간의 녹화자 외래 키를 `SET NULL`로, 녹화 상태에 `DELETING` 추가 (탈퇴·Workspace 삭제 때 녹화를 응답 뒤에 지움) |

## 별첨

- 테이블은 있고 Flyway 기록이 없는 DB에서는 V1을 실행하지 않고 적용된 것으로 표시한다(`baseline-on-migrate`).
- H2에서는 이 SQL을 쓸 수 없다. [로컬에서 켜기](로컬에서_켜기.md) 별첨 B의 값을 쓴다.
