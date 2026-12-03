# Backend 저장소 작업 규칙

## 1. 적용 범위
- 공통 규칙(`zipfit/CLAUDE.md`)에 더해 Backend 저장소 작업에 적용한다.
- 기술 스택: Spring Boot 4.1, Java 21, PostgreSQL

## 2. 커밋·PR 표기
- 커밋 메시지에 `Co-Authored-By: Claude …`, `Claude-Session: …`을 넣지 않는다.
- PR 본문에 `Generated with Claude Code`, claude.ai 세션·프로젝트 링크, `Requested by …` 등 생성 도구 표기를 넣지 않는다.
- 커밋 작성자는 작업한 팀원 본인으로 한다.
- 위 표기는 `.claude/settings.json`의 `attribution` 설정으로 차단되어 있으므로 해당 설정을 삭제하거나 변경하지 않는다.

## 3. 코드 작성
- 패키지 구조: 기능별 패키지(`com.mockdata.zipfit.auth`, `candidate`, `chat` 등) 하위에 `controller`, `service`, `repository`, `dto`, `entity`를 두는 기존 구조를 따른다. 공통 코드는 `common`에 둔다. 새로운 계층이나 패턴은 도입하지 않는다.
- API 계약: 응답·오류 형식과 HTTP status code는 `API명세서.md` 및 기존 구현과 일치시킨다. 변경이 불가피하면 Breaking Change로 별도 보고한다.
- JPA: 필요한 컬럼만 조회하고, N+1 발생 여부를 확인하며, transaction 범위를 명확히 지정한다.
- 보안: 입력값은 Bean Validation으로 검증하고, 비밀번호는 해시로 저장한다. 비밀값은 환경 변수로 관리하며, 민감 정보는 응답과 로그에 포함하지 않는다.
- Entity·schema 변경: 승인 후 진행하며, 마이그레이션 방법을 함께 보고한다.

## 4. 완료 기준
- `./gradlew test`가 모두 통과해야 완료로 본다. 테스트 DB는 `TEST_DB_URL` 환경 변수 또는 `localhost:5432/zipfit_test`를 사용한다.
- 신규 기능에는 정상 입력, 경계값, 잘못된 입력, 외부 의존성 실패에 대한 테스트를 포함한다. 외부 API는 mock으로 대체한다.
