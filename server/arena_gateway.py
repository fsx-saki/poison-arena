#!/usr/bin/env python3
"""神人vs入机 · 官网网关（纯标准库）

职责：
  1. GET /arena/api/rooms   合并 <rooms>/*.json，给官网和 App 的大厅列表用
  2. GET /arena/ws?room=x&mode=play|spec   把浏览器/App 的 WebSocket 桥到房间进程的 TCP
       - play：二进制帧，原样转发（手机 App 用，替代局域网直连）
       - spec：文本帧，一行一个 JSON（官网观战画布用）

设计取舍：
  - 不解析游戏协议，只做字节搬运，协议升级只改 Java 侧
  - 每个观战连接只用 ~1 个 100ms 的 JSON 帧，2 个房间 + 几个观众对 2C2G 没压力
"""

import asyncio
import base64
import hashlib
import json
import os
import re
import socket
import struct
import sys
import time
from urllib.parse import unquote

ROOMS_DIR = os.environ.get("ARENA_ROOMS", "/var/lib/arena/rooms")
LOG_PATH = os.environ.get("ARENA_LOG", "/var/log/arena-gateway.log")
GAME_HOST = os.environ.get("ARENA_GAME_HOST", "127.0.0.1")
LISTEN_HOST = os.environ.get("ARENA_LISTEN_HOST", "127.0.0.1")
LISTEN_PORT = int(os.environ.get("ARENA_LISTEN_PORT", "18090"))
WS_GUID = b"258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
ROOM_RE = re.compile(r"^[a-z0-9_-]{1,16}$")
MAX_SPEC = 24          # 同时观战上限（每个房间进程另有限制）

STATIC_TYPES = {
    ".html": "text/html; charset=utf-8",
    ".css": "text/css; charset=utf-8",
    ".js": "application/javascript; charset=utf-8",
    ".svg": "image/svg+xml",
    ".png": "image/png",
    ".jpg": "image/jpeg",
    ".ico": "image/x-icon",
    ".json": "application/json; charset=utf-8",
}


# ---------------- 房间数据 ----------------
def load_rooms():
    out = []
    try:
        names = sorted(os.listdir(ROOMS_DIR))
    except OSError:
        return out
    now = time.time()
    for n in names:
        if not n.endswith(".json"):
            continue
        try:
            with open(os.path.join(ROOMS_DIR, n), "r", encoding="utf-8") as f:
                r = json.load(f)
            if not isinstance(r, dict) or "id" not in r or "port" not in r:
                continue
            # 进程挂了就别再展示（arena 每 2s 刷新一次）
            if now - float(r.get("updated", 0)) > 20:
                continue
            out.append(r)
        except Exception:
            continue
    return out


def room_by_id(rid):
    for r in load_rooms():
        if r.get("id") == rid:
            return r
    return None


# ---------------- WebSocket ----------------
async def ws_handshake(reader, writer, path, headers):
    key = headers.get("sec-websocket-key")
    if not key:
        return False
    accept = base64.b64encode(hashlib.sha1(key.encode() + WS_GUID).digest()).decode()
    extra = ""
    writer.write((
        "HTTP/1.1 101 Switching Protocols\r\n"
        "Upgrade: websocket\r\n"
        "Connection: Upgrade\r\n"
        f"Sec-WebSocket-Accept: {accept}\r\n"
    ).encode() + extra.encode() + b"\r\n")
    await writer.drain()
    return True


async def ws_send(writer, data, text=False, lock=None):
    if not isinstance(data, (bytes, bytearray)):
        data = data.encode("utf-8")
    head = bytearray()
    head.append(0x81 if text else 0x82)
    n = len(data)
    if n < 126:
        head.append(n)
    elif n < (1 << 16):
        head.append(126)
        head += struct.pack(">H", n)
    else:
        head.append(127)
        head += struct.pack(">Q", n)
    if lock:
        async with lock:
            writer.write(bytes(head) + bytes(data))
            await writer.drain()
    else:
        writer.write(bytes(head) + bytes(data))
        await writer.drain()


async def ws_ping(writer, payload=b""):
    """发一个 WS ping（浏览器/客户端会自动回 pong），用来发现半死的连接。"""
    n = len(payload)
    if n < 126:
        head = bytes([0x89, n])
    elif n < (1 << 16):
        head = bytes([0x89, 126]) + struct.pack(">H", n)
    else:
        head = bytes([0x89, 127]) + struct.pack(">Q", n)
    writer.write(head + payload)
    await writer.drain()


async def ws_read(reader):
    """返回 (opcode, payload)；连接关闭返回 (None, None)。"""
    h = await reader.readexactly(2)
    b0, b1 = h[0], h[1]
    opcode = b0 & 0x0F
    masked = b1 & 0x80
    n = b1 & 0x7F
    if n == 126:
        n = struct.unpack(">H", await reader.readexactly(2))[0]
    elif n == 127:
        n = struct.unpack(">Q", await reader.readexactly(8))[0]
    mask = await reader.readexactly(4) if masked else b"\x00\x00\x00\x00"
    payload = bytearray(await reader.readexactly(n)) if n else bytearray()
    if masked:
        for i in range(n):
            payload[i] ^= mask[i & 3]
    return opcode, bytes(payload)


def log(msg):
    """简单文件日志：这台 VPS 没有持久 journal，出问题要能回看。"""
    try:
        with open(LOG_PATH, "a", encoding="utf-8") as f:
            f.write("%s %s\n" % (time.strftime("%m-%d %H:%M:%S"), msg))
    except Exception:
        pass


# ---------------- 工具 ----------------
def java_utf8(s, max_chars=12):
    """
    按 Java DataOutputStream.writeUTF 的「modified UTF-8」编码，并且按字符截断。

    为什么不用 s.encode("utf-8")[:30]：按字节切会把汉字/emoji 切成半个字符，
    服务端 readUTF 直接抛异常 → 连接立刻被关掉（表现就是"连不上服务器"）。
    另外 Java 的 writeUTF 不认 4 字节 UTF-8（emoji），这里也一并剔掉。
    """
    out = bytearray()
    n = 0
    for ch in s:
        o = ord(ch)
        if o < 0x20 or o >= 0x10000 or 0xD800 <= o <= 0xDFFF:
            continue                      # 控制符 / emoji / 半个代理对，跳过
        if o == 0:
            out += b"\xc0\x80"
        elif o < 0x80:
            out.append(o)
        elif o < 0x800:
            out += bytes([0xC0 | (o >> 6), 0x80 | (o & 0x3F)])
        else:
            out += bytes([0xE0 | (o >> 12), 0x80 | ((o >> 6) & 0x3F), 0x80 | (o & 0x3F)])
        n += 1
        if n >= max_chars:
            break
    if not out:
        out += "玩家".encode("utf-8")
    return bytes(out)


# ---------------- 桥接 ----------------
async def bridge_player(reader, writer, room, name):
    try:
        gr, gw = await asyncio.wait_for(
            asyncio.open_connection(GAME_HOST, int(room["port"])), timeout=5)
    except Exception as e:
        sys.stderr.write("[gateway] connect %s failed: %r\n" % (room.get("id"), e))
        sys.stderr.flush()
        await ws_send(writer, "房间连不上", text=True)
        return

    nm = java_utf8(name, 12)
    body = bytes([1]) + struct.pack(">H", len(nm)) + nm      # Proto.HELLO
    gw.write(struct.pack(">I", len(body)) + body)
    await gw.drain()

    closed = asyncio.Event()
    tag = "play:%s" % room.get("id")

    state = {"last": time.time()}
    log("open %s" % tag)

    async def beat():
        """半死的连接（浏览器被杀、手机断网）靠 ping 收不到 pong 来收尾，
        不然房间的 spectators 会永远显示有人在看。"""
        try:
            while not closed.is_set():
                await asyncio.sleep(20)
                if time.time() - state["last"] > 55:
                    log("beat timeout %s (no frame for %.0fs)" % (tag, time.time() - state["last"]))
                    break
                # drain 在对端消失后可能永远不返回，加超时，否则心跳自己也卡死
                await asyncio.wait_for(ws_ping(writer), timeout=8)
        except Exception as e:
            log("beat error %s: %r" % (tag, e))
        finally:
            closed.set()

    async def up():          # WS -> 游戏
        lock = asyncio.Lock()
        try:
            while True:
                op, payload = await ws_read(reader)
                state["last"] = time.time()
                if op is None or op == 0x8:
                    break
                if op == 0x9:
                    async with lock:
                        writer.write(b"\x8a" + bytes([len(payload)]) + payload)
                        await writer.drain()
                    continue
                if op in (0x1, 0x2) and payload:
                    gw.write(payload)
                    await gw.drain()
        except Exception:
            pass
        finally:
            closed.set()

    async def down():        # 游戏 -> WS
        try:
            while True:
                chunk = await gr.read(65536)
                if not chunk:
                    break
                await ws_send(writer, chunk)
        except Exception:
            pass
        finally:
            closed.set()

    t1 = asyncio.create_task(up())
    t2 = asyncio.create_task(down())
    t3 = asyncio.create_task(beat())
    await closed.wait()
    log("closed %s" % tag)
    sys.stderr.flush()
    for t in (t1, t2, t3):
        t.cancel()
    for w in (gw, writer):
        try:
            w.close()
        except Exception:
            pass


async def bridge_spec(reader, writer, room, bin_mode=False):
    try:
        gr, gw = await asyncio.wait_for(
            asyncio.open_connection(GAME_HOST, int(room["port"])), timeout=5)
    except Exception:
        await ws_send(writer, "{\"error\":\"room down\"}", text=True)
        return
    body = bytes([21] if bin_mode else [20])                  # Proto.SPEC / 21=二进制快照
    gw.write(struct.pack(">I", len(body)) + body)
    await gw.drain()

    closed = asyncio.Event()

    async def down():
        buf = b""
        try:
            while True:
                chunk = await gr.read(65536)
                if not chunk:
                    break
                if bin_mode:                       # 二进制观战：原样转成 WS 二进制帧
                    state["last"] = time.time()
                    await ws_send(writer, chunk)
                    continue
                buf += chunk
                while b"\n" in buf:
                    line, buf = buf.split(b"\n", 1)
                    if line.strip():
                        await ws_send(writer, line.decode("utf-8", "replace"), text=True)
        except Exception:
            pass
        finally:
            closed.set()

    state = {"last": time.time()}
    tag = "spec:%s" % room.get("id")
    log("open %s" % tag)

    async def beat():
        try:
            while not closed.is_set():
                await asyncio.sleep(20)
                if time.time() - state["last"] > 55:
                    log("beat timeout %s (no frame for %.0fs)" % (tag, time.time() - state["last"]))
                    break
                # drain 在对端消失后可能永远不返回，加超时，否则心跳自己也卡死
                await asyncio.wait_for(ws_ping(writer), timeout=8)
        except Exception as e:
            log("beat error %s: %r" % (tag, e))
        finally:
            closed.set()

    async def up():          # 观战只读，忽略任何输入，但要把 close 处理掉
        try:
            while True:
                op, _ = await ws_read(reader)
                state["last"] = time.time()
                if op is None or op == 0x8:
                    break
        except Exception:
            pass
        finally:
            closed.set()

    t1 = asyncio.create_task(up())
    t2 = asyncio.create_task(down())
    t3 = asyncio.create_task(beat())
    await closed.wait()
    log("closed %s" % tag)
    for t in (t1, t2, t3):
        t.cancel()
    for w in (gw, writer):
        try:
            w.close()
        except Exception:
            pass


# ---------------- HTTP ----------------
async def http_response(writer, code, body, ctype="application/json; charset=utf-8", extra=""):
    if isinstance(body, str):
        body = body.encode("utf-8")
    writer.write((
        f"HTTP/1.1 {code}\r\n"
        f"Content-Type: {ctype}\r\n"
        f"Content-Length: {len(body)}\r\n"
        "Cache-Control: no-store\r\n"
        f"{extra}"
        "Connection: close\r\n\r\n"
    ).encode() + body)
    await writer.drain()


def site_root():
    return os.environ.get("ARENA_SITE", "/www/wwwroot/arena")


async def serve_static(writer, rel):
    root = os.path.realpath(site_root())
    path = os.path.realpath(os.path.join(root, rel))
    if not path.startswith(root) or not os.path.isfile(path):
        await http_response(writer, "404 Not Found", "not found", "text/plain; charset=utf-8")
        return
    ext = os.path.splitext(path)[1].lower()
    ctype = STATIC_TYPES.get(ext, "application/octet-stream")
    with open(path, "rb") as f:
        data = f.read()
    await http_response(writer, "200 OK", data, ctype)


async def handle_client(reader, writer):
    try:
        head = await asyncio.wait_for(reader.readuntil(b"\r\n\r\n"), timeout=10)
        lines = head.decode("latin-1").split("\r\n")
        req = lines[0].split()
        if len(req) < 2:
            writer.close()
            return
        target = req[1]
        path, _, query = target.partition("?")
        headers = {}
        for ln in lines[1:]:
            if ":" in ln:
                k, v = ln.split(":", 1)
                headers[k.strip().lower()] = v.strip()
        params = {}
        for kv in query.split("&"):
            if "=" in kv:
                k, v = kv.split("=", 1)
                params[k] = unquote(v)

        if path in ("/arena/ws", "/arena/ws/"):
            rid = params.get("room", "")
            if not ROOM_RE.match(rid):
                await http_response(writer, "400 Bad Request", "{\"error\":\"bad room\"}")
                return
            room = room_by_id(rid)
            if not room:
                await http_response(writer, "404 Not Found", "{\"error\":\"no such room\"}")
                return
            if not await ws_handshake(reader, writer, path, headers):
                await http_response(writer, "400 Bad Request", "{\"error\":\"no ws key\"}")
                return
            kind = params.get("mode", "spec")
            if kind == "play":
                await bridge_player(reader, writer, room, params.get("name", "玩家"))
            else:
                await bridge_spec(reader, writer, room, params.get("bin") in ("1", "true"))
            return

        if path in ("/arena/api/rooms", "/arena/api/rooms/"):
            await http_response(writer, "200 OK",
                                json.dumps({"rooms": load_rooms(), "now": int(time.time())},
                                           ensure_ascii=False))
            return
        if path in ("/arena/api/health", "/arena/healthz"):
            await http_response(writer, "200 OK",
                                json.dumps({"ok": True, "rooms": len(load_rooms())}))
            return

        if path.startswith("/arena/"):
            rel = path[len("/arena/"):] or "index.html"
            await serve_static(writer, rel)
            return

        await http_response(writer, "404 Not Found", "not found", "text/plain; charset=utf-8")
    except Exception as e:
        sys.stderr.write("[gateway] %s: %s\n" % (type(e).__name__, e))
        sys.stderr.flush()
    finally:
        try:
            writer.close()
        except Exception:
            pass


async def main():
    server = await asyncio.start_server(handle_client, LISTEN_HOST, LISTEN_PORT, backlog=64)
    print(f"[gateway] listening {LISTEN_HOST}:{LISTEN_PORT} rooms={ROOMS_DIR} site={site_root()}")
    async with server:
        await server.serve_forever()


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except KeyboardInterrupt:
        pass
