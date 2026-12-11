# 0. 배포용 DB

AWS RDS PostgreSQL이다. 개발에는 쓰지 않는다(개발은 로컬 PostgreSQL).

## 지금 구성

| 리소스 | 값 |
|---|---|
| 인스턴스 | `zipfit-db`, PostgreSQL 18.7, db.t4g.micro, 단일 AZ (ap-northeast-2b, EC2와 같은 영역이라 전송 요금 없음) |
| 저장공간 | gp3 20GB 암호화 |
| 접근 | 공개 주소 없음. 보안 그룹 `zipfit-rds-sg`가 5432를 `zipfit-backend-sg`(EC2)에서만 받는다 |
| 계정 | 앱은 `zipfit`(DB `zipfit` 소유자). 관리자 `zipfit_admin`의 접속 정보는 서버의 `~/.zipfit-rds-admin`(권한 600)에만 있다 |
| 백업 | 자동 백업 1일 보관 (무료 플랜 최대값), 삭제 보호 켬 |

접속 주소와 계정은 [설정·비밀값](4_설정과_비밀값.md)의 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`에 있다. 테이블 구조는 백엔드가 켜질 때 Flyway가 맞춘다([DB 마이그레이션](../../docs/개발/DB_마이그레이션.md)).

## DB에 직접 접속

서버에서 실행한다. psql은 컨테이너로 쓴다.

```bash
source <(sed 's/^/export RDS_/' ~/.zipfit-rds-admin)
docker run --rm -it -e PGPASSWORD="$RDS_password" postgres:18 psql "host=$RDS_host dbname=zipfit user=$RDS_user sslmode=require"
```

## 매일 백업

서버가 매일 새벽 3시(한국 시간)에 `pg_dump`를 떠서 `~/backups/zipfit-<날짜-시각 UTC>.sql.gz`로 최근 7개를 남긴다.

```bash
bash deploy/install-db-backup.sh        # 처음 한 번: 타이머 설치
bash deploy/backup-db.sh                # 지금 바로 한 번 덤프
journalctl -u zipfit-db-backup -n 20    # 기록
```

덤프는 서버 디스크에 있으므로 EC2를 지우면 같이 사라진다. RDS 자동 백업·스냅샷과 함께 쓰는 보조 수단이다.

투어 녹화 조각(`recording_chunk`)은 커서 덤프에서 내용을 뺀다(표 정의는 남는다). 덤프로 되살리면 녹화 목록은 남지만 영상은 "영상이 없음"(`RECORDING_VIDEO_MISSING`)이 된다. 영상까지 되살려야 하면 RDS 스냅샷을 쓴다.

## 덤프에서 되살리기

백엔드를 멈추고, 관리자 계정으로 DB를 비운 뒤 `zipfit` 계정으로 넣는다.

```bash
cd ~/Backend/deploy && sudo systemctl stop zipfit-backend-deploy.timer && docker compose stop app
source <(sed 's/^/export RDS_/' ~/.zipfit-rds-admin)
docker run --rm -i -e PGPASSWORD="$RDS_password" postgres:18 psql "host=$RDS_host dbname=zipfit user=$RDS_user sslmode=require" \
  -c 'DROP SCHEMA public CASCADE; CREATE SCHEMA public AUTHORIZATION zipfit;'
zcat ~/backups/<파일>.sql.gz | docker run --rm -i -e PGPASSWORD="$(grep '^DB_PASSWORD=' .env | cut -d= -f2-)" postgres:18 \
  psql -q -v ON_ERROR_STOP=1 "host=$RDS_host dbname=zipfit user=zipfit sslmode=require"
docker compose up -d app && sudo systemctl start zipfit-backend-deploy.timer
```

## 수동 스냅샷

시연 전처럼 중요한 시점에 만든다. 지울 때까지 남는다.

```bash
aws rds create-db-snapshot --db-instance-identifier zipfit-db --db-snapshot-identifier zipfit-db-$(date +%Y%m%d) --region ap-northeast-2 --profile zipfit
```
