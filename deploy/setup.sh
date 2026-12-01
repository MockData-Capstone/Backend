#!/usr/bin/env bash
# EC2(Ubuntu 24.04)에서 처음 한 번만 실행한다: Docker 설치, 스왑 2GB 추가.
# 사용: bash deploy/setup.sh  (Backend 폴더에서)
set -euo pipefail

if ! command -v docker >/dev/null 2>&1; then
	echo "==> Docker 설치"
	curl -fsSL https://get.docker.com | sudo sh
	sudo usermod -aG docker "$USER"
fi

# deploy/render-env.sh가 Parameter Store에서 설정을 읽을 때 쓴다 (서버 IAM 역할로 인증).
if ! command -v aws >/dev/null 2>&1; then
	echo "==> AWS CLI 설치"
	tmp="$(mktemp -d)"
	curl -fsSL "https://awscli.amazonaws.com/awscli-exe-linux-$(uname -m).zip" -o "$tmp/awscliv2.zip"
	python3 -m zipfile -e "$tmp/awscliv2.zip" "$tmp"
	chmod +x "$tmp/aws/install" "$tmp/aws/dist/aws"
	sudo "$tmp/aws/install"
	rm -rf "$tmp"
fi

# 메모리 2GB(t3.small)에서 서버를 돌리면서 이미지를 빌드해도 모자라지 않게 스왑을 둔다.
if ! swapon --show | grep -q /swapfile; then
	echo "==> 스왑 2GB 추가"
	sudo fallocate -l 2G /swapfile
	sudo chmod 600 /swapfile
	sudo mkswap /swapfile
	sudo swapon /swapfile
	echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab >/dev/null
fi

echo
echo "완료. 다음 순서:"
echo "  1) 로그아웃 후 다시 접속한다 (docker 그룹 적용)"
echo "  2) 설정 값을 Parameter Store /zipfit/prod/ 에 넣는다 (README '설정·비밀값'). deploy.sh가 .env를 만든다"
echo "  3) bash deploy/deploy.sh develop"
