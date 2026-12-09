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
# 整站同步（排除模板源 site/src）：官网改版后页面不止四个文件，逐个 scp 会漏
tar -cz -C site --exclude=src . | ssh "$HOST" "mkdir -p $REMOTE_SITE && tar -xz -C $REMOTE_SITE"

# 房间：一个模式一个进程（一进程一房间，地图是静态的，必须隔离）
#   毒圈：自动循环开打，随时进去看
#   无限复活 / 据点：等真人进来准备后才开，人走光回大厅
room_unit() {
  local n=$1 port=$2 mode=$3 auto=$4 name=$5 desc=$6
  ssh "$HOST" "cat > /etc/systemd/system/arena-room$n.service" <<UNIT
[Unit]
Description=Poison Arena room $n ($desc)
After=network-online.target

[Service]
ExecStart=/usr/bin/java -Xmx160m -XX:+UseSerialGC -Darena.dir=/var/lib/arena/rooms -cp /opt/arena/arena-server.jar com.fsx.poisonarena.ArenaMain --room arena$n --name $name --port $port --mode $mode --autostart $auto --bots 4
Restart=always
RestartSec=2
LimitNOFILE=4096

[Install]
WantedBy=multi-user.target
UNIT
}

room_unit 1 46001 0 1 "毒圈乱斗·公开房" "poison, bots loop"
room_unit 2 46002 1 0 "无限复活·随时进" "deathmatch, wait for human"
room_unit 3 46003 3 0 "据点争夺·随时进" "capture, wait for human"

ssh "$HOST" "cat > /etc/systemd/system/arena-gateway.service" <<'UNIT'
[Unit]
Description=Poison Arena gateway (site API + websocket bridge)
After=network-online.target arena-room1.service arena-room2.service arena-room3.service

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

ssh "$HOST" "systemctl daemon-reload && systemctl enable --now arena-room1 arena-room2 arena-room3 arena-gateway >/dev/null"

if [ "${1:-}" != "--no-restart" ]; then
  ssh "$HOST" "systemctl restart arena-room1 arena-room2 arena-room3 arena-gateway; sleep 3; systemctl is-active arena-room1 arena-room2 arena-room3 arena-gateway"
fi

echo "== 本地自检 =="
ssh "$HOST" 'curl -s http://127.0.0.1:18090/arena/api/rooms; echo; curl -s -o /dev/null -w "site %{http_code}\n" http://127.0.0.1/arena/'
