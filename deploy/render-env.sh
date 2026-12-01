#!/usr/bin/env bash
# AWS Systems Manager Parameter Store(/zipfit/prod/)의 값으로 deploy/.env를 만든다.
# 비밀값은 Parameter Store에만 두고 바꾼다. 서버의 .env는 이 스크립트가 만드는 결과물이라 직접 고치지 않는다.
#
# 사용: bash deploy/render-env.sh            .env를 새로 만든다. 내용이 바뀌었으면 "changed"를 출력한다.
#       bash deploy/render-env.sh --check    .env는 그대로 두고, Parameter Store와 다른 키 이름만 보여 준다 (값은 출력하지 않는다).
#
# - 서버의 IAM 역할(zipfit-backend-role)이 /zipfit/prod/* 를 읽는다. 키를 따로 두지 않는다.
# - 배포 스크립트가 직접 적는 키(APP_TAG, TURN_PUBLIC_IP, TURN_PRIVATE_IP)는 지금 .env 값을 이어 쓴다.
# - 가져오기에 실패하거나 값이 하나도 없으면 .env를 건드리지 않고 실패로 끝난다 (서비스는 기존 .env로 계속 돈다).
set -euo pipefail
cd "$(dirname "$0")"

PREFIX="${ZIPFIT_PARAM_PREFIX:-/zipfit/prod/}"
REGION="${ZIPFIT_PARAM_REGION:-ap-northeast-2}"
MANAGED="APP_TAG TURN_PUBLIC_IP TURN_PRIVATE_IP"
check=0
[ "${1:-}" = "--check" ] && check=1

tmp="$(mktemp .env.render.XXXXXX)"
trap 'rm -f "$tmp" "$tmp.json"' EXIT
chmod 600 "$tmp"

aws ssm get-parameters-by-path --region "$REGION" --path "$PREFIX" --recursive --with-decryption \
	--query 'Parameters[].[Name,Value]' --output json > "$tmp.json"

{
	echo "# 자동 생성 파일 (deploy/render-env.sh). 직접 고치지 말고 Parameter Store ${PREFIX} 값을 바꾼다."
	python3 - "$tmp.json" "$PREFIX" <<'PY'
import json, re, sys
params, prefix = json.load(open(sys.argv[1])), sys.argv[2]
for name, value in sorted(params):
    key = name[len(prefix):]
    if not re.fullmatch(r'[A-Z][A-Z0-9_]*', key):
        sys.exit(f"잘못된 키 이름: {name}")
    if '\n' in value:
        sys.exit(f"{key}: 값에 줄바꿈이 있으면 .env에 넣을 수 없다")
    print(f"{key}={value}")
PY
	for key in $MANAGED; do
		grep -E "^$key=" .env 2>/dev/null || true
	done
} > "$tmp"

count="$(grep -cE '^[A-Z]' "$tmp" || true)"
if [ "$count" -le "$(echo $MANAGED | wc -w)" ]; then
	echo "Parameter Store ${PREFIX}에 값이 없다. .env를 바꾸지 않는다." >&2
	exit 1
fi

if [ "$check" = 1 ]; then
	keys() { grep -oE '^[A-Z][A-Z0-9_]*' "$1" | sort; }
	echo "Parameter Store에만 있는 키: $(comm -13 <(keys .env) <(keys "$tmp") | tr '\n' ' ')"
	echo ".env에만 있는 키: $(comm -23 <(keys .env) <(keys "$tmp") | tr '\n' ' ')"
	printf '값이 다른 키: '
	for k in $(comm -12 <(keys .env) <(keys "$tmp")); do
		[ "$(grep -E "^$k=" .env | cut -d= -f2-)" = "$(grep -E "^$k=" "$tmp" | cut -d= -f2-)" ] || printf '%s ' "$k"
	done
	echo
	exit 0
fi

if ! cmp -s <(grep -E '^[A-Z]' "$tmp") <(grep -E '^[A-Z]' .env 2>/dev/null); then
	mv "$tmp" .env
	echo changed
fi
