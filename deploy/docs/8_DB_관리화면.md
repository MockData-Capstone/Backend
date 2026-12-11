# 8. DB 관리 화면

주소는 <https://db.zipfitland.com>이다.

팀원이 브라우저에서 운영 DB를 보고 고칠 수 있는 Adminer 화면이다. RDS는 공개 주소가 없으므로 서버의 `adminer` 컨테이너를 거친다.

## 쓰는 법

1. 접속하면 **팀 공용 아이디·비밀번호**를 묻는다 (Caddy, `deploy/.env`의 `DB_ADMIN_USER`·`DB_ADMIN_PASSWORD_HASH`).
2. 통과하면 Adminer 로그인 없이 바로 `zipfit` DB의 테이블 목록이 나온다. 팀 DB 계정 `zipfit_team`으로 자동 로그인된다 (`adminer/zipfit-team.php`).
3. 왼쪽은 **DB > 테이블 > 컬럼 트리**다. 테이블을 펼치면 컬럼과 타입, `PK`·`FK`·`필수`(NOT NULL)가 보인다. 테이블 이름을 누르면 데이터, 컬럼 이름을 누르면 그 컬럼으로 정렬한 데이터가 열린다. 맨 위 검색 칸은 테이블과 컬럼 이름을 함께 찾는다.
   - 값 **더블클릭**: 그 자리에서 바로 수정 (Adminer의 Ctrl+클릭)
   - 여러 행: 왼쪽 체크 후 아래 `수정`·`삭제`·`복제`
   - 추가: `항목 만들기`, CSV로 여러 행: 아래 `가져 오기`
   - 내려받기: 아래 `내보내기` (CSV, JSON)
   - 데이터 화면 위쪽에 이 안내가 나온다. 저장하지 않은 수정이 있으면 다른 화면으로 넘어가기 전에 확인을 묻는다.
4. `zipfit_team`은 데이터 **조회·추가·수정·삭제만** 된다. 테이블 삭제·비우기(TRUNCATE)·구조 변경은 막혀 있다. 구조는 [DB 마이그레이션](../../docs/개발/DB_마이그레이션.md)으로 바꾼다. 잘못 고쳤으면 [덤프에서 되살린다](0_배포용_DB.md).

## 화면 설정

`docker-compose.yml`의 `adminer`에 있다: zipfit 테마(`adminer/zipfit.css`), 내장 플러그인(`ADMINER_PLUGINS`: 외래 키 이름 표시·선택, 나가기 전 확인, JSON 내보내기, 긴 글자 입력 칸), `adminer/`의 플러그인 파일(`zipfit-team.php` 자동 로그인, `zipfit-tree.php` 트리·검색·편집 안내).

## 비밀번호 바꾸기

두 비밀번호는 서버의 `~/.zipfit-db-admin`(본인만 읽기)에 있다. 자동 로그인도 이 파일의 `TEAM_DB_USER`·`TEAM_DB_PASSWORD`를 읽으므로(`env_file`) 파일을 지우면 compose가 시작하지 않는다. 바꿀 때:

```bash
# 공용 비밀번호: 해시를 만들어 Parameter Store의 DB_ADMIN_PASSWORD_HASH에 넣고 caddy를 다시 띄운다
docker run --rm caddy:2 caddy hash-password --plaintext '<새 비밀번호>' | tr -d '\n' | base64 -w0
cd ~/Backend/deploy && docker compose up -d caddy
# DB 계정 비밀번호: 관리자로 접속해 ALTER ROLE zipfit_team PASSWORD '<새 비밀번호>';
#   그다음 ~/.zipfit-db-admin의 TEAM_DB_PASSWORD도 바꾸고 adminer를 다시 띄운다
cd ~/Backend/deploy && docker compose up -d --force-recreate adminer
```

## 별첨. `zipfit_team` 권한

새로 만드는 테이블에도 자동으로 적용된다.

```sql
CREATE ROLE zipfit_team LOGIN PASSWORD '...';
GRANT CONNECT ON DATABASE zipfit TO zipfit_team;
GRANT USAGE ON SCHEMA public TO zipfit_team;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO zipfit_team;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO zipfit_team;
ALTER DEFAULT PRIVILEGES FOR ROLE zipfit IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO zipfit_team;
ALTER DEFAULT PRIVILEGES FOR ROLE zipfit IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO zipfit_team;
```
