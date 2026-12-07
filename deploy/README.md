# AWS EC2 배포

EC2 한 대에서 Docker로 세 가지를 함께 띄우고, 프론트와 백엔드를 **같은 주소** `https://zipfitland.com` 로 서비스한다.
`www.zipfitland.com`과 예전 주소 `zipfit.duckdns.org`로 들어오면 `zipfitland.com`으로 넘긴다 (2번).

| 컨테이너 | 역할 |
|---|---|
| `app` | 백엔드 (Spring Boot) |
| `caddy` | HTTPS 인증서 자동 발급·갱신. `/api`·`/ws`·`/uploads`는 백엔드로, 나머지는 프론트 빌드(`~/frontend/current`)로 |
| `coturn` | TURN 서버. 이동통신망처럼 P2P가 막힌 환경에서 WebRTC 영상을 중계한다 |

백엔드와 프론트 모두 **`main`**에 CI를 통과한 커밋이 올라오면 서버가 2분 안에 가져가 배포한다 (5번, 6번). 기능은 `develop`에 모으고, 배포할 때 `develop` → `main` PR을 머지한다 (2026-11-29부터. 그전에는 `develop`을 배포했다).
백엔드는 Tailscale 사설망으로 AI 담당 팀원의 GPU PC에 있는 AI 서버를 부른다 (7번).

서버는 **아시아 태평양(서울) ap-northeast-2**에 있다 (2026-11-22 시드니에서 옮김).
배포용 DB는 같은 서울 리전의 **RDS PostgreSQL**이다 (2026-11-29 Neon 시드니에서 옮김. 시드니까지 왕복 145ms라 채팅 한 건에 1~2초 걸렸다). Neon은 더 이상 쓰지 않는다. 개발은 로컬 PostgreSQL을 쓴다.

---

## 0. 배포용 DB (RDS, 만들어 둠, 2026-11-29)

| 리소스 | 값 |
|---|---|
| 인스턴스 | `zipfit-db`, PostgreSQL 18.7, db.t4g.micro, 단일 AZ (ap-northeast-2b, EC2와 같은 영역이라 전송 요금 없음) |
| 저장공간 | gp3 20GB 암호화 |
| 접근 | 공개 주소 없음. 보안 그룹 `zipfit-rds-sg`가 5432를 `zipfit-backend-sg`(EC2)에서만 받는다 |
| 계정 | 앱은 `zipfit`(DB `zipfit` 소유자). 관리자 `zipfit_admin`의 접속 정보는 서버의 `~/.zipfit-rds-admin`(권한 600)에만 있다 |
| 백업 | 자동 백업 1일 보관 (무료 플랜 최대값), 삭제 보호 켬 |

`deploy/.env`:
- `DB_URL=jdbc:postgresql://zipfit-db.cbwu6m8euhkz.ap-northeast-2.rds.amazonaws.com:5432/zipfit?sslmode=require`
- `DB_USERNAME=zipfit`, `DB_PASSWORD=<서버 .env에만 있음>`

테이블은 백엔드가 뜰 때 만든다 (`ddl-auto=update`).

**DB에 직접 접속 (서버에서)**: 서버에 psql을 설치하지 않고 컨테이너로 쓴다.
```bash
source <(sed 's/^/export RDS_/' ~/.zipfit-rds-admin)
docker run --rm -it -e PGPASSWORD="$RDS_password" postgres:18 psql "host=$RDS_host dbname=zipfit user=$RDS_user sslmode=require"
```

**매일 덤프 (서버)**: 무료 플랜은 RDS 자동 백업이 1일뿐이라, 서버가 매일 새벽 3시(한국 시간)에 `pg_dump`를 떠서 `~/backups/zipfit-<날짜-시각 UTC>.sql.gz`로 최근 7개를 남긴다.
```bash
bash deploy/install-db-backup.sh        # 처음 한 번: 타이머 설치
bash deploy/backup-db.sh                # 지금 바로 한 번 덤프
journalctl -u zipfit-db-backup -n 20    # 기록
```
덤프는 서버 디스크에 있으므로 EC2를 지우면 같이 사라진다. RDS 자동 백업·스냅샷과 함께 쓰는 보조 수단이다.
투어 녹화 조각(`recording_chunk`)은 커서 덤프에서 내용을 뺀다(표 정의는 남는다). 덤프로 되살리면 녹화 목록은 남지만 영상은 "영상이 없음"(`RECORDING_VIDEO_MISSING`)이 된다. 영상까지 되살려야 하면 RDS 스냅샷을 쓴다.

**덤프에서 되살리기**: 백엔드를 멈추고, 관리자 계정으로 DB를 비운 뒤 `zipfit` 계정으로 넣는다.
```bash
cd ~/Backend/deploy && sudo systemctl stop zipfit-backend-deploy.timer && docker compose stop app
source <(sed 's/^/export RDS_/' ~/.zipfit-rds-admin)
docker run --rm -i -e PGPASSWORD="$RDS_password" postgres:18 psql "host=$RDS_host dbname=zipfit user=$RDS_user sslmode=require"   -c 'DROP SCHEMA public CASCADE; CREATE SCHEMA public AUTHORIZATION zipfit;'
zcat ~/backups/<파일>.sql.gz | docker run --rm -i -e PGPASSWORD="$(grep '^DB_PASSWORD=' .env | cut -d= -f2-)" postgres:18   psql -q -v ON_ERROR_STOP=1 "host=$RDS_host dbname=zipfit user=zipfit sslmode=require"
docker compose up -d app && sudo systemctl start zipfit-backend-deploy.timer
```

**시연 전처럼 중요한 시점**: 수동 스냅샷을 만든다 (지울 때까지 남는다).
```bash
aws rds create-db-snapshot --db-instance-identifier zipfit-db --db-snapshot-identifier zipfit-db-$(date +%Y%m%d) --region ap-northeast-2 --profile zipfit
```

**Neon에서 옮길 때 한 일 (참고)**: 자동 배포와 백엔드를 멈추고, `postgres:18` 컨테이너로 `pg_dump --no-owner --no-acl`을 떠서 `zipfit` 계정으로 넣은 뒤, 테이블별 행 수가 같은지 확인하고 `.env`를 바꿨다. 점검 시간은 37초였다. 옮기기 전 `.env`는 서버의 `~/.zipfit-env-before-rds`에 있고, Neon 시드니 프로젝트(`MockData-Prod`)는 되돌릴 때를 위해 당분간 남겨 둔다.

### DB 관리 화면 (https://db.zipfitland.com)

팀원이 브라우저에서 운영 DB를 보고 고칠 수 있는 Adminer 화면이다. RDS는 공개 주소가 없으므로 서버의 `adminer` 컨테이너를 거친다.

1. 접속하면 **팀 공용 아이디·비밀번호**를 묻는다 (Caddy, `deploy/.env`의 `DB_ADMIN_USER`·`DB_ADMIN_PASSWORD_HASH`).
2. 통과하면 Adminer 로그인 없이 바로 `zipfit` DB의 테이블 목록이 나온다. 팀 DB 계정 `zipfit_team`으로 자동 로그인된다 (`adminer/zipfit-team.php`).
3. 왼쪽은 **DB > 테이블 > 컬럼 트리**다. 테이블을 펼치면 컬럼과 타입, `PK`·`FK`·`필수`(NOT NULL)가 보인다. 테이블 이름을 누르면 데이터, 컬럼 이름을 누르면 그 컬럼으로 정렬한 데이터가 열린다. 맨 위 검색 칸은 테이블과 컬럼 이름을 함께 찾는다.
   - 값 **더블클릭**: 그 자리에서 바로 수정 (Adminer의 Ctrl+클릭)
   - 여러 행: 왼쪽 체크 후 아래 `수정`·`삭제`·`복제`
   - 추가: `항목 만들기`, CSV로 여러 행: 아래 `가져 오기`
   - 내려받기: 아래 `내보내기` (CSV, JSON)
   - 데이터 화면 위쪽에 이 안내가 나온다. 저장하지 않은 수정이 있으면 다른 화면으로 넘어가기 전에 확인을 묻는다.
4. `zipfit_team`은 데이터 **조회·추가·수정·삭제만** 된다. 테이블 삭제·비우기(TRUNCATE)·구조 변경은 막혀 있다. 잘못 고쳤으면 매일 덤프에서 되살린다.

화면 설정은 `docker-compose.yml`의 `adminer`에 있다: zipfit 테마(`adminer/zipfit.css`), 내장 플러그인(`ADMINER_PLUGINS`: 외래 키 이름 표시·선택, 나가기 전 확인, JSON 내보내기, 긴 글자 입력 칸), `adminer/`의 플러그인 파일(`zipfit-team.php` 자동 로그인, `zipfit-tree.php` 트리·검색·편집 안내).
테이블 구조는 백엔드 코드가 관리한다(`ddl-auto=update`). 그래서 이 화면에서는 데이터만 고치고, 컬럼 추가 같은 구조 변경은 코드 PR로 한다.

두 비밀번호는 서버의 `~/.zipfit-db-admin`(본인만 읽기)에 있다. 자동 로그인도 이 파일의 `TEAM_DB_USER`·`TEAM_DB_PASSWORD`를 읽으므로(`env_file`) 파일을 지우면 compose가 시작하지 않는다. 바꿀 때:

```bash
# 공용 비밀번호: 해시를 만들어 .env의 DB_ADMIN_PASSWORD_HASH에 넣고 caddy를 다시 띄운다
docker run --rm caddy:2 caddy hash-password --plaintext '<새 비밀번호>' | tr -d '\n' | base64 -w0
cd ~/Backend/deploy && docker compose up -d caddy
# DB 계정 비밀번호: 관리자로 접속해 ALTER ROLE zipfit_team PASSWORD '<새 비밀번호>';
#   그다음 ~/.zipfit-db-admin의 TEAM_DB_PASSWORD도 바꾸고 adminer를 다시 띄운다
cd ~/Backend/deploy && docker compose up -d --force-recreate adminer
```

`zipfit_team` 권한 (앱이 새로 만드는 테이블에도 자동 적용):

```sql
CREATE ROLE zipfit_team LOGIN PASSWORD '...';
GRANT CONNECT ON DATABASE zipfit TO zipfit_team;
GRANT USAGE ON SCHEMA public TO zipfit_team;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO zipfit_team;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO zipfit_team;
ALTER DEFAULT PRIVILEGES FOR ROLE zipfit IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO zipfit_team;
ALTER DEFAULT PRIVILEGES FOR ROLE zipfit IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO zipfit_team;
```

DNS: Spaceship에 A 레코드 `db` → `3.38.18.55`.

## 1. EC2 (만들어 둠, 2026-11-22, 서울)

| 리소스 | 값 |
|---|---|
| 인스턴스 | `zipfit-backend` (`i-07050950f9e4c87a2`), t4g.small (ARM, 2GB), Ubuntu 24.04, gp3 20GB 암호화 |
| 탄력적 IP | **`3.38.18.55`** (서버를 껐다 켜도 바뀌지 않는다) |
| 보안 그룹 | `zipfit-backend-sg` — TCP 80·443, UDP 443, TCP·UDP 3478, UDP 49160-49359(TURN 중계, `docker-compose.yml`의 coturn `--min-port`·`--max-port`와 같게). **SSH(22)는 열지 않는다** |
| IAM 역할 | `zipfit-backend-role` — `AmazonSSMManagedInstanceCore`만 (Session Manager 접속용) |
| 기타 | IMDSv2만 허용, 종료 보호 켬, CPU 크레딧 standard (추가 요금 없음) |

첫 부팅 때 Docker 설치, 스왑 2GB, 저장소(`~/Backend`) 받기가 자동으로 끝났다 (`deploy/setup.sh`와 같은 일).
서버를 새로 만들 때만 `deploy/setup.sh`를 직접 실행한다.

## 2. 도메인 연결

HTTPS 인증서는 Caddy가 주소마다 Let's Encrypt에서 자동으로 받는다. 받으려면 **그 주소의 DNS A 레코드가 서버 IP를 가리켜야 한다.**

| 주소 | DNS | 역할 (`deploy/.env`) |
|---|---|---|
| `zipfitland.com` | Spaceship: A `@` → `3.38.18.55` | 기본 주소 `DOMAIN` |
| `www.zipfitland.com` | Spaceship: A `www` → `3.38.18.55` | `REDIRECT_DOMAINS` → 기본 주소로 넘김 |
| `zipfit.duckdns.org` | DuckDNS: current ip `3.38.18.55` | `REDIRECT_DOMAINS` → 기본 주소로 넘김 |

- AAAA(IPv6) 레코드나 등록 업체가 기본으로 넣는 주차 페이지 레코드는 지운다. 남아 있으면 인증서 발급이 실패할 수 있다.
- Cloudflare 같은 프록시는 켜지 않는다 (DNS만). 프록시를 거치면 TURN(3478)이 동작하지 않는다.
- 도메인을 바꾸면 `deploy/.env`의 `DOMAIN`·`REDIRECT_DOMAINS`를 고치고 `bash deploy/deploy.sh`로 다시 띄운다. 프론트 주소·CORS·카카오 리다이렉트·TURN 주소는 `DOMAIN`을 따라 바뀐다. 카카오 디벨로퍼스에도 새 주소를 등록한다 (6번).
- 인증서가 안 나오면: `docker compose logs --since 1h caddy | grep -iE 'error|<주소>'`. DNS를 고친 뒤에도 Caddy가 재시도 간격을 늘려 둔 상태면 `docker compose restart caddy`로 바로 다시 시도한다.

## 3. 서버 접속 (SSH over Session Manager)

22번 포트를 열지 않고, SSH를 AWS Session Manager 통로로 보낸다. `ssh`·`scp`·VS Code Remote-SSH가 그대로 된다.

**브라우저에서 바로 (설치 없음)**: AWS 콘솔 → EC2 → `zipfit-backend` → **연결 → Session Manager → 연결**.
`ssm-user`로 들어가므로 먼저 `sudo -iu ubuntu` 를 입력한다.

**내 PC에서 `ssh zipfit` (처음 한 번 설정)**

1. AWS CLI 로그인: `aws configure set region ap-northeast-2 --profile zipfit` 후 `aws login --profile zipfit` (12시간마다 자동 갱신, 90일마다 다시 로그인)
2. Session Manager 플러그인 설치 (관리자 권한):
   https://s3.amazonaws.com/session-manager-downloads/plugin/latest/windows/SessionManagerPluginSetup.exe
3. 내 PC 전용 키를 만들고, 공개키를 서버의 `~/.ssh/authorized_keys`에 추가한다 (이미 접속되는 사람이 브라우저 터미널이나 `ssh zipfit`으로 넣어 준다).
   ```powershell
   ssh-keygen -t ed25519 -f "$HOME\.ssh\zipfit_ed25519" -C "zipfit-backend ($env:USERNAME)"
   Get-Content "$HOME\.ssh\zipfit_ed25519.pub"   # 이 한 줄을 서버에 추가한다
   ```
4. `~/.ssh/config`에 추가한다 (경로는 내 PC에 맞게):
   ```
   Host zipfit
       HostName i-07050950f9e4c87a2
       User ubuntu
       IdentityFile ~/.ssh/zipfit_ed25519
       IdentitiesOnly yes
       ServerAliveInterval 30
       ProxyCommand C:\Windows\System32\WindowsPowerShell\v1.0\powershell.exe -NoProfile -Command "$env:Path = 'C:\Program Files\Amazon\SessionManagerPlugin\bin;' + $env:Path; & 'C:\Users\<내 계정>\AppData\Local\Programs\Amazon\AWSCLIV2\aws.exe' ssm start-session --target %h --document-name AWS-StartSSHSession --parameters portNumber=%p --region ap-northeast-2 --profile zipfit"
   ```
5. 접속: `ssh zipfit` (VS Code: Remote-SSH → `zipfit`)

팀원이 접속하려면 계정 관리자에게 IAM Identity Center 사용자(또는 IAM 사용자)를 받아 1번부터 진행한다.

## 4. 설정·비밀값 (AWS Parameter Store)

설정과 비밀값은 **AWS Systems Manager Parameter Store**에 `/zipfit/prod/<키>` 이름으로 둔다 (SecureString, AWS 관리형 키로 암호화, 표준 파라미터라 무료).
키 목록과 뜻은 `.env.example`과 같다. 서버의 `deploy/.env`는 `render-env.sh`가 이 값으로 만드는 결과물이라 **직접 고치지 않는다**.

- 서버의 IAM 역할 `zipfit-backend-role`이 인라인 정책 `zipfit-read-params`로 `/zipfit/prod/*`를 읽기만 한다. 서버에 AWS 키를 두지 않는다.
- 자동 배포 타이머(2분마다)가 `.env`를 다시 만들고, 값이 바뀌었으면 백엔드를 다시 띄운다. 읽지 못하면 기존 `.env`로 계속 돈다.
- `APP_TAG`, `TURN_PUBLIC_IP`, `TURN_PRIVATE_IP`는 `deploy.sh`가 직접 적는 값이라 Parameter Store에 넣지 않는다.
- 값을 바꾼 기록은 Parameter Store 버전 기록과 CloudTrail에 남는다. 이전 값으로 되돌릴 수도 있다.

값 바꾸기 (프로젝트에 접근할 수 있는 팀원 PC에서):

```bash
aws ssm put-parameter --region ap-northeast-2 --type SecureString --overwrite \
  --name /zipfit/prod/JWT_SECRET --value '<새 값>'
# 2분 안에 서버가 반영한다. 바로 반영하려면 서버에서: bash ~/Backend/deploy/deploy.sh
# 프론트 빌드에 들어가는 VITE_KAKAO_JS_KEY는 바꾼 뒤 서버에서 bash ~/Backend/deploy/deploy-frontend.sh
```

확인 (값은 출력하지 않는다): 서버에서 `bash ~/Backend/deploy/render-env.sh --check` → Parameter Store와 `.env`가 다른 키 이름만 보여 준다.

새 서버를 만들 때: `setup.sh`가 AWS CLI를 설치한다. 키 만들기는 아래처럼 한다.

```bash
openssl rand -hex 32      # TURN_SECRET
openssl rand -base64 48   # JWT_SECRET
openssl rand -base64 32   # RECORDING_ENCRYPTION_KEY (투어 녹화 암호화, 잃어버리면 녹화를 열 수 없다)
```

## 5. 백엔드 배포 (자동 배포)

처음 한 번 (서버에서):

```bash
cd ~/Backend
bash deploy/deploy.sh main             # main 최신 이미지를 받아 바로 띄운다
bash deploy/install-backend-cd.sh      # 2분마다 새 이미지를 확인하는 타이머 설치
```

끝나면 확인한다.

```bash
curl "https://zipfitland.com/api/auth/email-availability?email=test@test.com"
```

JSON이 나오면 성공이다.

## 6. 프론트 (같은 주소, 자동 배포)

처음 한 번 (서버에서):

```bash
cd ~/Backend
bash deploy/deploy-frontend.sh        # Frontend main을 빌드해 바로 올린다 (~/frontend 생성)
bash deploy/install-frontend-cd.sh    # 2분마다 자동 배포하는 타이머 설치
```

`deploy-frontend.sh`를 docker compose보다 먼저 한 번 돌려야 `~/frontend`가 ubuntu 소유로 만들어진다.

**자동 배포 흐름**: Frontend `main`에 머지 → GitHub Actions CI(lint·테스트·빌드) → 서버 타이머가 2분마다 새 커밋을 보고 **CI가 통과했을 때만** Node 컨테이너로 빌드해 `~/frontend/releases/<커밋>`에 두고 `current`를 한 번에 바꾼다.
빌드가 실패하거나 CI가 실패하면 기존 화면이 그대로 남는다. (서버가 가져가는 방식이라 GitHub에 AWS 자격 증명을 둘 필요가 없다.)

```bash
journalctl -u zipfit-frontend-deploy -n 30     # 자동 배포 기록
bash deploy/deploy-frontend.sh                  # 기다리지 않고 지금 배포
sudo systemctl disable --now zipfit-frontend-deploy.timer   # 자동 배포 끄기
```

- 프론트는 `VITE_API_BASE_URL`을 비워 빌드해서 API·WebSocket을 같은 주소로 보낸다. 같은 주소라 iOS Safari에서도 재발급 토큰 쿠키가 막히지 않는다.
- 카카오 지도 JavaScript 키는 `deploy/.env`의 `VITE_KAKAO_JS_KEY`. 바꾼 뒤 `bash deploy/deploy-frontend.sh`로 다시 빌드한다.
- **카카오 디벨로퍼스 등록**: 카카오 로그인 Redirect URI `https://zipfitland.com/oauth/kakao/callback`, 플랫폼 Web 사이트 도메인 `https://zipfitland.com`. (예전 `zipfit.duckdns.org` 등록은 지우지 않아도 된다.)

## 백엔드 자동 배포

**흐름**: Backend `main`에 머지 → GitHub Actions가 테스트(`Build & Test`) → 통과하면 서버용(ARM) 이미지를 만들어 GHCR(`ghcr.io/mockdata-capstone/zipfit-backend:main`, 커밋 SHA 태그도 함께. `develop` 이미지도 만들어 둔다)에 올림 → 서버 타이머가 2분마다 새 이미지를 보고 받아서 교체.
서버는 빌드하지 않고 이미지를 받기만 해서 부하가 거의 없다. 테스트가 실패하면 이미지가 올라가지 않아 기존 서버가 그대로 돈다.
교체할 때 15~20초 동안 API가 멈춘다. coturn은 설정이 바뀔 때만, caddy는 `Caddyfile`이 바뀔 때만 다시 띄운다. 업로드한 파일(프로필 이미지)과 HTTPS 인증서는 Docker 볼륨에 있어 남는다.

```bash
journalctl -u zipfit-backend-deploy -n 30                 # 자동 배포 기록
bash deploy/deploy.sh main                                # 기다리지 않고 지금 배포
sudo systemctl stop zipfit-backend-deploy.timer           # 시연 중 잠깐 끄기 (다시 켜기: start)
sudo systemctl disable --now zipfit-backend-deploy.timer  # 완전히 끄기
```

- **되돌리기**: 타이머를 끄고, 되돌릴 커밋의 이미지로 띄운다.
  ```bash
  sudo systemctl stop zipfit-backend-deploy.timer
  cd ~/Backend/deploy && APP_TAG=<커밋 SHA 전체> docker compose up -d --force-recreate --no-deps app
  ```
  고친 커밋이 `main`에 올라오면 `sudo systemctl start zipfit-backend-deploy.timer`로 다시 켠다.
- **GHCR을 쓸 수 없을 때**: `bash deploy/deploy.sh main --build` 로 서버에서 직접 빌드한다 (5~10분, 메모리를 많이 써서 그동안 느려진다).
- **이미지 공개 설정 (처음 한 번)**: 서버가 로그인 없이 받도록 GitHub Organization → Packages → `zipfit-backend` → Package settings → Change visibility → **Public**.

## 7. AI 서버 연결 (Tailscale, 2026-11-24 설정)

AI 서버(학습한 LLM + 카카오 로컬)는 AI 담당 팀원의 GPU PC에서 돈다. PC가 공유기 뒤에 있어 인터넷에서 바로 들어올 수 없으므로 EC2와 PC를 Tailscale(WireGuard 기반 사설망)로 묶는다.

```
브라우저 ──HTTPS──> EC2 (caddy → app) ──Tailscale──> GPU PC (AI 서버 :8700 → LLM :8810)
```

| 기기 | Tailscale 이름 | 주소 |
|---|---|---|
| EC2 | `zipfit-ec2` | 100.81.67.99 |
| GPU PC | `zipfit-ai-pc` | 100.121.45.98 |

- 백엔드는 `AI_BASE_URL`로 AI 서버를 찾는다. 다른 설정처럼 Parameter Store의 `/zipfit/prod/AI_BASE_URL`에 `http://100.121.45.98:8700`을 둔다 (4번, 끝에 `/`를 붙이지 않는다).
- AI 서버는 PC의 Tailscale 주소에만 열려 있고, Windows 방화벽도 Tailscale 대역(100.64.0.0/10)만 받는다. EC2 보안 그룹은 바꿀 필요가 없다 (Tailscale은 나가는 연결만 쓴다).
- 서버 DNS 설정은 그대로 두려고 `tailscale up --hostname zipfit-ec2 --accept-dns=false`로 넣었다.

**새 서버에 다시 연결할 때**
```bash
curl -fsSL https://tailscale.com/install.sh | sh
sudo tailscale up --hostname zipfit-ec2 --accept-dns=false
# 출력된 https://login.tailscale.com/a/... 를 GPU PC를 등록한 계정 주인에게 보내 그 계정으로 승인받는다 (다른 계정이면 다른 사설망이 된다)
tailscale status                                   # zipfit-ai-pc 가 보여야 한다
curl -s http://100.121.45.98:8700/health           # {"llm": {..., "ok": true}, "kakao": true, ...}
```
백엔드 컨테이너 안에서도 닿는지 본다 (`~/Backend/deploy`에서): `docker run --rm --network container:$(docker compose ps -q app) curlimages/curl -s http://100.121.45.98:8700/health`

**확인·문제 해결**
```bash
docker compose logs app | grep -i FakeAiClient   # 아무것도 안 나오면 실제 AI 서버를 쓰는 중
```
- **PC가 꺼져 있거나 절전이면**: 추천 요청은 연결 대기 3초 뒤 실패하고 분석이 실패(`AI_ERROR`)로 끝난다. 후보지의 경사도·진입성은 그 항목만 비어서 나온다. 사이트는 멈추지 않는다. 시연 기간에는 PC 절전을 끈다.
- **가짜 응답으로 되돌리기**: Parameter Store의 값을 지운다. 2분 안에 서버가 `.env`를 다시 만들고 백엔드를 다시 띄운다.
  ```bash
  aws ssm delete-parameter --region ap-northeast-2 --name /zipfit/prod/AI_BASE_URL
  ```
- **기기 키 만료**: Tailscale 기기 키는 기본 180일 뒤 만료된다. https://login.tailscale.com/admin/machines 에서 두 기기 모두 **Disable key expiry**를 켜 둔다.
- GPU PC 쪽 실행·로그는 AI 저장소 `ai_server/README.md`를 따른다.

## 자주 쓰는 명령

```bash
cd ~/Backend/deploy
docker compose ps                 # 상태
docker compose logs -f app        # 백엔드 로그 (나가기: Ctrl+C)
docker compose logs -f caddy      # HTTPS·프록시 로그
docker compose restart app        # 백엔드만 다시 시작
```

## 참고

- **비용**: AWS 무료 플랜 크레딧으로 쓴다. 남은 크레딧과 만료일은 콘솔 **Billing and Cost Management** 에서 보거나 `aws freetier get-account-plan-state --profile zipfit` 로 확인한다.
- **`ssh zipfit`이 안 될 때**: ① `aws sts get-caller-identity --profile zipfit` 이 실패하면 `aws login --profile zipfit` 으로 다시 로그인한다. ② `SessionManagerPlugin is not found` 가 나오면 플러그인을 설치했는지 확인하고 VS Code·터미널을 다시 연다. ③ `Permission denied (publickey)` 면 내 공개키가 서버 `~/.ssh/authorized_keys` 에 있는지 확인한다. 접속 장소(IP)가 바뀌는 것은 상관없다.
- **서버 비용 아끼기**: 쓰지 않을 때 `aws ec2 stop-instances --instance-ids i-07050950f9e4c87a2 --region ap-northeast-2 --profile zipfit` 로 끌 수 있다 (켜기: `start-instances`). 꺼 둬도 탄력적 IP와 디스크 비용은 나온다.
- **프론트 주소 설정**: `FRONTEND_URL`, `CORS_ALLOWED_ORIGINS`, `KAKAO_REDIRECT_URI`, `GOOGLE_REDIRECT_URI`는 `docker-compose.yml`이 `DOMAIN`으로 채운다 (`deploy/.env`에서 고치지 않는다). 로컬 프론트(`localhost:5173`)에서 이 서버를 불러도 되게 CORS에 함께 허용한다.
- **`TURN_PUBLIC_IP`·`TURN_PRIVATE_IP`**: `deploy.sh`가 배포할 때마다 `deploy/.env`에 적는다. 서버에서 `docker compose`를 직접 실행해도 coturn이 같은 값으로 뜬다.
