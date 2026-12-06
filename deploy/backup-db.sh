#!/usr/bin/env bash
# 배포 DB(RDS)를 덤프해 ~/backups에 최근 7개를 남긴다 (zipfit-db-backup.timer가 매일 새벽 3시에 실행).
# 무료 플랜이라 RDS 자동 백업이 1일뿐이어서 따로 남긴다. 접속 정보는 deploy/.env의 DB_URL·DB_USERNAME·DB_PASSWORD.
# 사용: bash deploy/backup-db.sh    되살리기는 deploy/README.md 0번
set -euo pipefail
cd "$(dirname "$0")"

KEEP=7
OUT="$HOME/backups"

val() { grep -E "^$1=" .env | head -1 | cut -d= -f2-; }
url="$(val DB_URL)"
host="$(echo "$url" | sed -E 's|jdbc:postgresql://([^/:?]+).*|\1|')"
port="$(echo "$url" | sed -nE 's|jdbc:postgresql://[^/:?]+:([0-9]+).*|\1|p')"
db="$(echo "$url" | sed -E 's|jdbc:postgresql://[^/]+/([^?]+).*|\1|')"

mkdir -p "$OUT"
chmod 700 "$OUT"
file="$OUT/zipfit-$(date +%Y%m%d-%H%M).sql.gz"

# pg_dump는 서버에 설치하지 않고 DB와 같은 버전의 postgres 컨테이너로 쓴다. 덤프가 실패하면 파일을 남기지 않는다.
# 녹화 조각(recording_chunk)은 커서 표 정의만 남기고 내용은 뺀다(TOUR-07). 되살린 녹화는 목록에 있어도 "영상이 없음"이 된다.
umask 077
docker run --rm -e PGPASSWORD="$(val DB_PASSWORD)" postgres:18 \
	pg_dump --no-owner --no-acl --exclude-table-data=recording_chunk \
	"host=$host port=${port:-5432} dbname=$db user=$(val DB_USERNAME) sslmode=require" \
	| gzip > "$file.tmp"
mv "$file.tmp" "$file"

ls -1t "$OUT"/zipfit-*.sql.gz | tail -n +$((KEEP + 1)) | xargs -r rm -f
echo "백업: $file ($(du -h "$file" | cut -f1)), 보관 $(ls -1 "$OUT"/zipfit-*.sql.gz | wc -l)개"
