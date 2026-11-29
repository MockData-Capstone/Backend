#!/usr/bin/env bash
# DB 백업 타이머를 설치한다 (처음 한 번, 서버에서 ubuntu 사용자로 실행).
# 매일 새벽 3시(한국 시간)에 backup-db.sh를 돌린다. 서버가 꺼져 있어 놓치면 켜질 때 바로 돈다.
# 로그: journalctl -u zipfit-db-backup -n 20    끄기: sudo systemctl disable --now zipfit-db-backup.timer
set -euo pipefail
SCRIPT="$(cd "$(dirname "$0")" && pwd)/backup-db.sh"
USER_NAME="$(id -un)"

sudo tee /etc/systemd/system/zipfit-db-backup.service >/dev/null <<EOF
[Unit]
Description=zipfit: dump the production database to ~/backups
After=network-online.target docker.service
Wants=network-online.target

[Service]
Type=oneshot
User=$USER_NAME
Environment=HOME=/home/$USER_NAME
ExecStart=/usr/bin/bash $SCRIPT
TimeoutStartSec=15min
EOF

sudo tee /etc/systemd/system/zipfit-db-backup.timer >/dev/null <<'EOF'
[Unit]
Description=zipfit: daily database dump at 03:00 KST

[Timer]
OnCalendar=*-*-* 18:00:00 UTC
Persistent=true
RandomizedDelaySec=10min

[Install]
WantedBy=timers.target
EOF

sudo systemctl daemon-reload
sudo systemctl enable --now zipfit-db-backup.timer
systemctl list-timers zipfit-db-backup.timer --no-pager
