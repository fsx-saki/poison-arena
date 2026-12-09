#!/usr/bin/env bash
# 一键部署官网 + 在线房间到雨云 VPS（183.66.27.21，nginx :80 ← NAT :21061）
#
#   server/deploy.sh            部署并重启
#   server/deploy.sh --no-restart  只同步文件
#
# 依赖：本地能 ssh rainyun；服务器已装 openjdk-17-jre-headless。
set -euo pipefail
cd "$(dirname "$0")/.."

HOST=${ARENA_HOST:-rainyun}
REMOTE_APP=/opt/arena
REMOTE_SITE=/www/wwwroot/arena
REMOTE_ROOMS=/var/lib/arena/rooms
JAR=server/out/arena-server.jar

[ -f "$JAR" ] || { echo "先跑 server/build.sh"; exit 1; }

ssh "$HOST" "mkdir -p $REMOTE_APP $REMOTE_SITE $REMOTE_ROOMS /var/lib/arena"
scp -q "$JAR" "$HOST:$REMOTE_APP/arena-server.jar"
scp -q server/arena_gateway.py "$HOST:$REMOTE_APP/arena_gateway.py"
scp -q site/index.html site/app.css site/app.js site/favicon.svg "$HOST:$REMOTE_SITE/"

# 房间：两个进程（一进程一房间，地图是静态的，必须隔离）
ssh "$HOST" "cat > /etc/systemd/system/arena-room1.service" <<'UNIT'
[Unit]
Description=Poison Arena room 1 (poison, bots loop)
After=network-online.target

[Service]
ExecStart=/usr/bin/java -Xmx160m -XX:+UseSerialGC -Darena.dir=/var/lib/arena/rooms -cp /opt/arena/arena-server.jar com.fsx.poisonarena.ArenaMain --room arena1 --name 毒圈乱斗·公开房 --port 46001 --mode 0 --autostart 1 --bots 4
Restart=always
RestartSec=2
LimitNOFILE=4096

[Install]
WantedBy=multi-user.target
UNIT

ssh "$HOST" "cat > /etc/systemd/system/arena-room2.service" <<'UNIT'
[Unit]
Description=Poison Arena room 2 (capture, wait for human)
After=network-online.target

[Service]
ExecStart=/usr/bin/java -Xmx160m -XX:+UseSerialGC -Darena.dir=/var/lib/arena/rooms -cp /opt/arena/arena-server.jar com.fsx.poisonarena.ArenaMain --room arena2 --name 据点争夺·随时进 --port 46002 --mode 3 --autostart 0 --bots 4
Restart=always
RestartSec=2
LimitNOFILE=4096

[Install]
WantedBy=multi-user.target
UNIT

ssh "$HOST" "cat > /etc/systemd/system/arena-gateway.service" <<'UNIT'
[Unit]
Description=Poison Arena gateway (site API + websocket bridge)
After=network-online.target arena-room1.service arena-room2.service

[Service]
Environment=ARENA_ROOMS=/var/lib/arena/rooms
Environment=ARENA_SITE=/www/wwwroot/arena
Environment=ARENA_LISTEN_HOST=127.0.0.1
Environment=ARENA_LISTEN_PORT=18090
ExecStart=/usr/bin/python3 /opt/arena/arena_gateway.py
Restart=always
RestartSec=2

[Install]
WantedBy=multi-user.target
UNIT

ssh "$HOST" "systemctl daemon-reload && systemctl enable --now arena-room1 arena-room2 arena-gateway >/dev/null"

if [ "${1:-}" != "--no-restart" ]; then
  ssh "$HOST" "systemctl restart arena-room1 arena-room2 arena-gateway; sleep 3; systemctl is-active arena-room1 arena-room2 arena-gateway"
fi

echo "== 本地自检 =="
ssh "$HOST" 'curl -s http://127.0.0.1:18090/arena/api/rooms; echo; curl -s -o /dev/null -w "site %{http_code}\n" http://127.0.0.1/arena/'
