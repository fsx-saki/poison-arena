package com.fsx.poisonarena;

import android.util.Log;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 房主：本地权威服务端 + UDP 局域网发现应答. */
public class GameServer implements Session {
    static final float STEP = 1f / 30f;

    static class Conn {
        Socket s;
        DataInputStream in;
        DataOutputStream out;
        int pid;
        volatile boolean alive = true;
        volatile boolean welcomed;
        int mapVer = -1;          // 观战者已经收到过哪一版地图
        boolean bin;              // true = 观战走二进制快照（含子弹/技能/特效事件）

        void send(byte[] b) {
            try {
                out.write(b);
                out.flush();
            } catch (IOException e) {
                alive = false;
            }
        }
    }

    public final World world = new World();
    final List<Conn> conns = Collections.synchronizedList(new ArrayList<Conn>());
    volatile boolean running;
    ServerSocket ss;
    DatagramSocket ds;
    volatile Snap last;
    volatile byte[] lastBytes;
    int sentMapVer = -1;
    volatile boolean over;
    volatile List<Result> results;
    int nextId = 1;
    volatile String err;
    String roomName = "神人vs入机";
    public String roomId = "p1";
    public int port = Proto.PORT_TCP;
    /** 无头：跑在服务器上，没有本机玩家、不做 UDP 发现 */
    public boolean headless;
    /** true = 大厅人齐就自动开（机器人循环打给人看）；false = 等真人点准备 */
    public boolean autoStart = true;
    /** 开局前先塞几个机器人（必须在 tick 线程之前，否则会被"已进入选人"挡掉） */
    public int preBots;
    final List<Conn> specs = Collections.synchronizedList(new ArrayList<Conn>());
    final Input hostIn = new Input();
    final ExecutorService io = Executors.newSingleThreadExecutor();

    void post(final Conn c, final byte[] b) {
        try {
            io.execute(new Runnable() {
                public void run() { c.send(b); }
            });
        } catch (Exception ignored) {
        }
    }

    public void start(String hostName) throws IOException {
        start(Proto.PORT_TCP, hostName, false, true);
    }

    /** 无头模式：服务器上跑的房间，没有本机玩家、不做局域网发现 */
    public void start(int port, String hostName, boolean headless, boolean autoStart) throws IOException {
        start(port, hostName, headless, autoStart, World.MODE_POISON);
    }

    /**
     * @param mode 开局玩法。必须在 reset 之后、tick 线程启动之前设好：
     *             以前是 start() 之后再 setMode()，autoStart 的房间第一局已经按毒圈开了。
     */
    public void start(int port, String hostName, boolean headless, boolean autoStart, int mode)
            throws IOException {
        this.port = port;
        this.headless = headless;
        this.autoStart = autoStart;
        world.reset();
        world.mode = Math.abs(mode) % 4;
        if (!headless) world.addPlayer(0, hostName, false);
        for (int i = 0; i < preBots; i++) {
            int n = nextId++;
            world.addPlayer(n, "机器人" + n, true);
        }
        ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress(port));
        running = true;
        spawn("pa-accept", new Runnable() { public void run() { acceptLoop(); } });
        spawn("pa-tick", new Runnable() { public void run() { tickLoop(); } });
        if (!headless) spawn("pa-udp", new Runnable() { public void run() { discoveryLoop(); } });
    }

    static void spawn(String name, Runnable r) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
    }

    // ----- Session -----
    public Snap snap() { return last; }

    public int myId() { return 0; }

    public void sendInput(Input in) { hostIn.set(in); }

    public void setClass(int w, int sm) {
        synchronized (world) {
            World.P p = world.byId(0);
            if (p != null) {
                p.weapon = Math.abs(w) % World.WEAPONS.length;
                p.summoner = Math.abs(sm) % 4;
            }
        }
        broadcastLobby();
    }

    public void setMode(int m) {
        synchronized (world) {
            if (world.state != World.LOBBY) return;
            world.mode = Math.abs(m) % 4;
        }
        broadcastLobby();
    }

    public void setReady(boolean r) {
        synchronized (world) {
            World.P p = world.byId(0);
            if (p != null && world.state == World.LOBBY) {
                p.ready = r;
                if (!r) p.picked = false;
            }
        }
        broadcastLobby();
    }

    public boolean isReady() {
        synchronized (world) {
            World.P p = world.byId(0);
            return p != null && p.ready;
        }
    }

    public void pick(int w, int sm) {
        synchronized (world) {
            World.P p = world.byId(0);
            if (p != null && world.state == World.SELECT) {
                p.weapon = Math.abs(w) % World.WEAPONS.length;
                p.summoner = Math.abs(sm) % 4;
                p.picked = true;
            }
        }
        broadcastLobby();
    }

    public boolean iAmPicked() {
        synchronized (world) {
            World.P p = world.byId(0);
            return p != null && p.picked;
        }
    }

    public int mySummoner() {
        synchronized (world) {
            World.P p = world.byId(0);
            return p == null ? 0 : p.summoner;
        }
    }

    public int lobbyState() {
        synchronized (world) { return world.state; }
    }

    public int lobbyMode() {
        synchronized (world) { return world.mode; }
    }

    public int readyCount() {
        synchronized (world) { return world.countReady(); }
    }

    public int pickedCount() {
        synchronized (world) { return world.countPicked(); }
    }

    public int playerCount() {
        synchronized (world) { return world.players.size(); }
    }

    /** 打完一局回大厅（准备 → 选人再来一遍） */
    public void rematch() {
        over = false;
        results = null;
        synchronized (world) { world.backToLobby(); }
        broadcastLobby();
    }

    public int myClass() {
        synchronized (world) {
            World.P p = world.byId(0);
            return p == null ? 0 : p.weapon;
        }
    }

    public boolean isOver() { return over; }

    public List<Result> results() { return results; }

    public List<String> lobbyNames() {
        List<String> l = new ArrayList<String>();
        synchronized (world) {
            for (World.P p : world.players) {
                StringBuilder sb = new StringBuilder(p.name);
                if (world.state == World.SELECT) {
                    sb.append("  ·  ").append(World.weaponName(p.weapon));
                    sb.append(p.picked ? "  ✔ 已选" : "  … 选人中");
                } else {
                    sb.append(p.ready ? "  ✔ 已准备" : "  … 等待准备");
                }
                l.add(sb.toString());
            }
        }
        return l;
    }

    public String error() { return err; }

    public void close() {
        running = false;
        io.shutdownNow();
        try { if (ss != null) ss.close(); } catch (IOException ignored) {}
        try { if (ds != null) ds.close(); } catch (Exception ignored) {}
        synchronized (conns) {
            for (Conn c : conns) {
                try { c.s.close(); } catch (IOException ignored) {}
            }
            conns.clear();
        }
        synchronized (specs) {
            for (Conn c : specs) {
                try { c.s.close(); } catch (IOException ignored) {}
            }
            specs.clear();
        }
    }

    /** 房间里还连着几个真人 */
    int humans() {
        int n = 0;
        for (World.P p : world.players) if (!p.bot && !p.dummy) n++;
        return n;
    }

    boolean anyHumanReady() {
        synchronized (world) {
            for (World.P p : world.players) {
                if (!p.bot && !p.dummy && p.ready) return true;
            }
        }
        return false;
    }

    /** 房间概况：给 rooms.json 用 */
    public String[] summary() {
        synchronized (world) {
            int humans = 0;
            for (World.P p : world.players) if (!p.bot && !p.dummy) humans++;
            return new String[] {
                    roomId, roomName, String.valueOf(port),
                    String.valueOf(world.state), String.valueOf(world.mode),
                    String.valueOf(world.players.size()), String.valueOf(humans),
                    String.valueOf(Math.round(world.time)), String.valueOf(specs.size())
            };
        }
    }

    public void addBot() {
        synchronized (world) {
            if (world.state != World.LOBBY && world.state != World.OVER) return;
            if (world.players.size() >= Proto.MAXP) return;
            int n = nextId++;
            world.addPlayer(n, "机器人" + (n), true);
        }
        broadcastLobby();
    }

    public void removeBot() {
        synchronized (world) {
            for (int i = world.players.size() - 1; i >= 0; i--) {
                if (world.players.get(i).bot) {
                    world.players.remove(i);
                    break;
                }
            }
        }
        broadcastLobby();
    }

    public void startMatch() {
        over = false;
        results = null;
        synchronized (world) {
            world.startMatch();
        }
        broadcastLobby();
    }

    /** 让所有机器人开局（房主单机测试用） */
    public void fillBots(int n) {
        while (world.players.size() < n) addBot();
    }

    // ----- 线程 -----
    void acceptLoop() {
        while (running) {
            try {
                Socket s = ss.accept();
                handleNew(s);
            } catch (IOException e) {
                if (running) sleep(60);
            }
        }
    }

    void handleNew(Socket s) {
        try {
            s.setTcpNoDelay(true);
            s.setSoTimeout(6000);
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
            DataInputStream f = Proto.readFrame(in);
            int type = f.readUnsignedByte();
            if (type == Proto.SPEC) {                       // 官网观战：只读 JSON 快照
                handleSpec(s, in, out, false);
                return;
            }
            if (type == 21) {                               // 官网观战：只读二进制快照（网页全量渲染）
                handleSpec(s, in, out, true);
                return;
            }
            if (type != Proto.HELLO) { s.close(); return; }
            final String name = f.readUTF();
            if (world.state != World.LOBBY || world.players.size() >= Proto.MAXP) {
                out.write(Proto.frame(Proto.DENY, new Proto.Body() {
                    public void write(DataOutputStream d) throws IOException {
                        d.writeUTF(world.state != World.LOBBY ? "房间已经开打，等这局结束再进" : "房间满了");
                    }
                }));
                out.flush();
                s.close();
                return;
            }
            final int id = nextId++;
            final Conn c = new Conn();
            c.s = s;
            c.in = in;
            c.out = out;
            c.pid = id;
            conns.add(c);
            synchronized (world) {
                world.addPlayer(id, name, false);
            }
            s.setSoTimeout(0);
            post(c, Proto.frame(Proto.WELCOME, new Proto.Body() {
                public void write(DataOutputStream d) throws IOException { d.writeByte(id); }
            }));
            broadcastLobby();
            broadcastSnap();
            Thread t = new Thread(new Runnable() {
                public void run() { reader(c); }
            }, "pa-conn-" + id);
            t.setDaemon(true);
            t.start();
        } catch (IOException e) {
            Log.i("PA", "accept/first-frame failed: " + e);
            try { s.close(); } catch (IOException ignored) {}
        }
    }

    void reader(Conn c) {
        DataInputStream in = c.in;
        try {
            while (running && c.alive) {
                DataInputStream f = Proto.readFrame(in);
                int type = f.readUnsignedByte();
                if (type == Proto.CLASS) {
                    int w = f.readUnsignedByte();
                    int sm = f.readUnsignedByte();
                    synchronized (world) {
                        World.P p = world.byId(c.pid);
                        if (p != null && world.state == World.SELECT) {
                            p.weapon = Math.abs(w) % World.WEAPONS.length;
                            p.summoner = Math.abs(sm) % 4;
                            p.picked = true;
                        }
                    }
                    broadcastLobby();
                } else if (type == Proto.READY) {
                    boolean r = f.readBoolean();
                    synchronized (world) {
                        World.P p = world.byId(c.pid);
                        if (p != null && world.state == World.LOBBY) {
                            p.ready = r;
                            if (!r) p.picked = false;
                        }
                    }
                    broadcastLobby();
                } else if (type == Proto.UNSTUCK) {           // 卡进墙里：挪到最近的空地
                    synchronized (world) {
                        World.P p = world.byId(c.pid);
                        if (p != null) world.unstuck(p);
                    }
                } else if (type == Proto.INPUT) {
                    Input in2 = new Input();
                    in2.mx = f.readFloat();
                    in2.my = f.readFloat();
                    in2.ax = f.readFloat();
                    in2.ay = f.readFloat();
                    in2.fire = f.readBoolean();
                    in2.shield = f.readBoolean();
                    in2.summoner = f.readUnsignedByte();
                    in2.skill = f.readUnsignedByte();
                    in2.aimSnap = f.readBoolean();
                    synchronized (world) {
                        World.P p = world.byId(c.pid);
                        if (p != null) {
                            p.in.set(in2);
                            p.inAge = 0;
                        }
                    }
                }
            }
        } catch (IOException e) {
            Log.i("PA", "conn " + c.pid + " read end: " + e);
        } finally {
            c.alive = false;
            conns.remove(c);
            try { c.s.close(); } catch (IOException ignored) {}
            synchronized (world) { world.removePlayer(c.pid); }
            Log.i("PA", "conn " + c.pid + " removed, players=" + world.players.size());
            broadcastLobby();
        }
    }

    volatile boolean needLobby;
    long overAt;
    long selectAt;          // 进选人的时间，用来兜底「有人挂着不选，整间房卡死」

    void tickLoop() {
        long lastT = System.nanoTime();
        float acc = 0;
        while (running) {
            long now = System.nanoTime();
            float dt = (now - lastT) / 1e9f;
            lastT = now;
            if (dt > 0.3f) dt = 0.3f;
            acc += dt;
            int guard = 0;
            while (acc >= STEP && guard++ < 4) {
                acc -= STEP;
                synchronized (world) {
                    World.P host = world.byId(0);
                    if (host != null) {
                        host.in.set(hostIn);
                        host.inAge = 0f;   // 本机输入每帧都是新的，不该被断线保护清掉
                    }
                    world.update(STEP);
                    // 无头房：真人在选人/倒计时阶段全走光了，别把人走出来的局硬开下去，
                    // 直接回大厅等人（否则 arena2 会先被机器人占着打一整局）
                    if (headless && !autoStart && humans() == 0
                            && (world.state == World.SELECT || world.state == World.COUNTDOWN_S
                                || world.state == World.PLAYING)) {
                        world.backToLobby();
                        needLobby = true;
                    } else if (world.state == World.LOBBY && world.allReady()
                            && (autoStart || anyHumanReady())) {
                        world.enterSelect();
                        needLobby = true;
                    } else if (world.state == World.SELECT && world.allPicked()) {
                        world.startMatch();
                        needLobby = true;
                        selectAt = 0L;
                    } else if (world.state == World.SELECT) {
                        // 有人挂在选人界面不选（或者手机断网了但连接没断），
                        // 两分钟还没选完就回大厅，别让整间房永远停在「选人」
                        if (selectAt == 0L) selectAt = System.currentTimeMillis();
                        else if (System.currentTimeMillis() - selectAt > 120_000L) {
                            world.backToLobby();
                            needLobby = true;
                            selectAt = 0L;
                        }
                    } else {
                        selectAt = 0L;
                    }
                }
                if (needLobby) {
                    broadcastLobby();
                    needLobby = false;
                }
                broadcastSnap();
                if (world.state == World.OVER && !over) {
                    over = true;
                    synchronized (world) {
                        results = world.results();
                    }
                    broadcastOver();
                    if (headless) overAt = System.currentTimeMillis();   // 无头房：几秒后自己开下一局
                }
                if (headless && over && System.currentTimeMillis() - overAt > 6000) {
                    over = false;
                    results = null;
                    synchronized (world) { world.backToLobby(); }
                    broadcastLobby();
                }
            }
            sleep(2);
        }
    }

    void broadcastLobby() {
        byte[] b;
        try {
            b = Proto.frame(Proto.LOBBY, new Proto.Body() {
                public void write(DataOutputStream d) throws IOException {
                    List<World.P> ps = world.players;
                    d.writeByte(world.state);
                    d.writeByte(world.mode);
                    d.writeByte(ps.size());
                    for (World.P p : ps) {
                        d.writeByte(p.id);
                        d.writeUTF(p.name);
                        d.writeBoolean(p.bot);
                        d.writeByte(p.weapon);
                        d.writeBoolean(p.ready);
                        d.writeBoolean(p.picked);
                        d.writeByte(p.summoner);
                    }
                }
            });
        } catch (IOException e) {
            return;
        }
        synchronized (conns) {
            for (Conn c : conns) if (c.alive) post(c, b);
        }
    }

    void broadcastSnap() {
        Snap s = new Snap();
        boolean withMap;
        int ver;
        synchronized (world) {
            // 地图变了立刻带上；平时每秒补发一次，晚进来的人也能拿到
            withMap = world.mapVer != sentMapVer
                    || (world.state == World.PLAYING && world.tick % 30 == 0);
            ver = world.mapVer;
            world.buildSnap(s, withMap);
        }
        if (withMap) sentMapVer = ver;
        last = s;
        byte[] b;
        try {
            b = Proto.frame(Proto.SNAP, new Proto.Body() {
                public void write(DataOutputStream d) throws IOException {
                    writeSnap(d, last);
                }
            });
        } catch (IOException e) {
            return;
        }
        lastBytes = b;
        synchronized (conns) {
            for (Conn c : conns) if (c.alive) post(c, b);
        }
    }

    void broadcastOver() {
        byte[] b;
        try {
            b = Proto.frame(Proto.OVER, new Proto.Body() {
                public void write(DataOutputStream d) throws IOException {
                    writeResults(d, results);
                }
            });
        } catch (IOException e) {
            return;
        }
        synchronized (conns) {
            for (Conn c : conns) if (c.alive) post(c, b);
        }
    }

    void discoveryLoop() {
        try {
            ds = new DatagramSocket(null);
            ds.setReuseAddress(true);
            ds.setBroadcast(true);
            ds.bind(new InetSocketAddress(Proto.PORT_UDP));
        } catch (Exception e) {
            return;
        }
        byte[] buf = new byte[256];
        while (running) {
            try {
                DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                ds.setSoTimeout(1000);
                ds.receive(pkt);
                String msg = new String(pkt.getData(), 0, pkt.getLength(), "UTF-8");
                if (!msg.startsWith("PA_DISCOVER")) continue;
                int st = world.state;
                String reply = "PA_ROOM|" + roomName + "|" + world.players.size() + "|" + st + "|" + limitName();
                byte[] rb = reply.getBytes("UTF-8");
                ds.send(new DatagramPacket(rb, rb.length, pkt.getAddress(), pkt.getPort()));
            } catch (Exception ignored) {
            }
        }
    }

    String limitName() {
        return "";
    }

    static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }

    // ----- 官网观战：一行一个 JSON，10Hz -----
    void handleSpec(Socket s, DataInputStream in, DataOutputStream out, final boolean bin) {
        final Conn c = new Conn();
        c.bin = bin;
        c.s = s;
        c.in = in;
        c.out = out;
        c.pid = -1;
        synchronized (specs) {
            if (specs.size() >= 8) {
                try { s.close(); } catch (IOException ignored) {}
                return;
            }
            specs.add(c);
        }
        spawn("pa-spec", new Runnable() { public void run() { specLoop(c); } });
    }

    void specLoop(Conn c) {
        try {
            while (running && c.alive) {
                byte[] j;
                if (c.bin) {
                    final Snap sn = new Snap();
                    synchronized (world) {
                        // 地图只在换图时带一次；其余每 100ms 一帧
                        world.buildSnap(sn, c.mapVer != world.mapVer);
                        c.mapVer = world.mapVer;
                    }
                    j = Proto.frame(Proto.SNAP, new Proto.Body() {
                        public void write(DataOutputStream d) throws IOException { writeSnap(d, sn); }
                    });
                } else {
                    j = specJson(c).getBytes("UTF-8");
                }
                c.out.write(j);
                if (!c.bin) c.out.write('\n');
                c.out.flush();
                sleep(100);
            }
        } catch (Exception ignored) {
        } finally {
            c.alive = false;
            specs.remove(c);
            try { c.s.close(); } catch (IOException ignored) {}
        }
    }

    String specJson(Conn c) {
        StringBuilder b = new StringBuilder(1400);
        b.append("{\"room\":\"").append(esc(roomId))
                .append("\",\"name\":\"").append(esc(roomName)).append('"');
        synchronized (world) {
            b.append(",\"st\":").append(world.state)
                    .append(",\"mode\":").append(world.mode)
                    .append(",\"t\":").append((int) world.time)
                    .append(",\"cd\":").append((int) Math.ceil(world.countdown))
                    .append(",\"zx\":").append(Math.round(world.zoneX))
                    .append(",\"zy\":").append(Math.round(world.zoneY))
                    .append(",\"zr\":").append(Math.round(world.zoneR))
                    // 毒圈（收缩圈）和据点圈是两套坐标：z* 是据点专用，cx/cy/r 才是毒圈
                    .append(",\"cx\":").append(Math.round(world.cx))
                    .append(",\"cy\":").append(Math.round(world.cy))
                    .append(",\"r\":").append(Math.round(world.radius))
                    .append(",\"sa\":").append(world.scoreA)
                    .append(",\"sb\":").append(world.scoreB)
                    .append(",\"ph\":").append(world.phaseMode)
                    .append(",\"pl\":").append((int) Math.max(0f, world.phaseLeft))
                    .append(",\"mv\":").append(world.mapVer)
                    .append(",\"mw\":").append(MapData.W)
                    .append(",\"mh\":").append(MapData.H)
                    .append(",\"ts\":").append(MapData.TILE);
            if (c.mapVer != world.mapVer) {          // 地图只在换图时发一次
                c.mapVer = world.mapVer;
                b.append(",\"map\":\"")
                        .append(java.util.Base64.getEncoder().encodeToString(MapData.tile))
                        .append('"');
            }
            b.append(",\"p\":[");
            int n = 0;
            for (World.P p : world.players) {
                if (n++ > 0) b.append(',');
                b.append("{\"i\":").append(p.id)
                        .append(",\"n\":\"").append(esc(p.name)).append('"')
                        .append(",\"x\":").append(Math.round(p.x))
                        .append(",\"y\":").append(Math.round(p.y))
                        .append(",\"s\":").append(p.capScore)
                        .append(",\"h\":").append(Math.round(p.hp))
                        .append(",\"a\":").append(p.alive ? 1 : 0)
                        .append(",\"k\":").append(p.kills)
                        .append(",\"w\":").append(p.weapon)
                        .append(",\"t\":").append(p.team)
                        .append(",\"c\":").append(p.color & 0xFFFFFF)
                        .append(",\"b\":").append(p.bot ? 1 : 0)
                        .append('}');
            }
            b.append("]}");
        }
        return b.toString();
    }

    static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '"' || ch == '\\') b.append('\\').append(ch);
            else if (ch < 0x20) b.append(' ');
            else b.append(ch);
        }
        return b.toString();
    }

    // ----- 序列化 -----
    public static void writeSnap(DataOutputStream d, Snap s) throws IOException {
        d.writeInt(s.tick);
        d.writeByte(s.state);
        d.writeFloat(s.time);
        d.writeFloat(s.countdown);
        d.writeFloat(s.cx);
        d.writeFloat(s.cy);
        d.writeFloat(s.radius);
        d.writeFloat(s.phaseLeft);
        d.writeByte(s.phaseMode);
        d.writeFloat(s.dps);
        d.writeInt(s.mapVer);
        d.writeByte(s.hasMap ? 1 : 0);
        if (s.hasMap) {
            d.write(s.tiles);
        }
        d.writeByte(s.n);
        for (int i = 0; i < s.n; i++) {
            d.writeByte(s.id[i]);
            d.writeUTF(s.name[i] == null ? "" : s.name[i]);
            d.writeFloat(s.px[i]);
            d.writeFloat(s.py[i]);
            d.writeFloat(s.facing[i]);
            d.writeFloat(s.hp[i]);
            d.writeBoolean(s.alive[i]);
            d.writeBoolean(s.shield[i]);
            d.writeShort(s.dmg[i]);
            d.writeShort(s.kills[i]);
            d.writeByte(s.color[i]);
            d.writeByte(s.weapon[i]);
            d.writeBoolean(s.reveal[i]);
            d.writeByte(s.mark[i]);
            d.writeFloat(s.stun[i]);
            d.writeFloat(s.cast[i]);
            d.writeFloat(s.charge[i]);
            d.writeByte(s.combo[i]);
            d.writeFloat(s.disarm[i]);
            d.writeBoolean(s.blind[i]);
            d.writeByte(s.summoner[i]);
            d.writeFloat(s.sumCd[i]);
            d.writeBoolean(s.invul[i]);
            d.writeFloat(s.skillCd[i]);
            d.writeFloat(s.respawnT[i]);
            d.writeFloat(s.tempHp[i]);
            d.writeFloat(s.swingT[i]);
            d.writeFloat(s.swingMax[i]);
            d.writeByte(s.swingCh[i]);
            d.writeByte(s.team[i]);
            d.writeBoolean(s.dummy[i]);
        }
        d.writeByte(s.nW);
        for (int i = 0; i < s.nW; i++) {
            d.writeFloat(s.wwx[i]);
            d.writeFloat(s.wwy[i]);
            d.writeFloat(s.wang[i]);
            d.writeFloat(s.wdist[i]);
            d.writeFloat(s.whalf[i]);
            d.writeFloat(s.wreach[i]);
            d.writeByte(s.wowner[i]);
        }
        d.writeByte(s.nF);
        for (int i = 0; i < s.nF; i++) {
            d.writeFloat(s.fx[i]);
            d.writeFloat(s.fy[i]);
            d.writeFloat(s.fr[i]);
            d.writeFloat(s.fp[i]);
        }
        d.writeByte(s.nG);
        for (int i = 0; i < s.nG; i++) {
            d.writeFloat(s.gx[i]);
            d.writeFloat(s.gy[i]);
            d.writeFloat(s.gtx[i]);
            d.writeFloat(s.gty[i]);
            d.writeFloat(s.gp[i]);
            d.writeByte(s.gowner[i]);
        }
        d.writeByte(s.nb);
        for (int i = 0; i < s.nb; i++) {
            d.writeFloat(s.bx[i]);
            d.writeFloat(s.by[i]);
            d.writeFloat(s.bvx[i]);
            d.writeFloat(s.bvy[i]);
            d.writeByte(s.bowner[i]);
            d.writeByte(s.bkind[i]);
        }
        d.writeByte(s.nA);
        for (int i = 0; i < s.nA; i++) {
            d.writeFloat(s.aX[i]); d.writeFloat(s.aY[i]);
            d.writeFloat(s.aAng[i]); d.writeFloat(s.aR[i]);
            d.writeFloat(s.aHalf[i]); d.writeFloat(s.aT[i]);
        }
        d.writeByte(s.ne);
        for (int i = 0; i < s.ne; i++) {
            d.writeByte(s.ek[i]);
            d.writeFloat(s.ex[i]);
            d.writeFloat(s.ey[i]);
            d.writeInt(s.ea[i]);
        }
        // 追加在末尾：老客户端读到这儿就停，多余字节随帧丢弃，不会串包
        d.writeByte(s.mode);
        d.writeShort(s.scoreA);
        d.writeShort(s.scoreB);
        d.writeFloat(s.zoneX);
        d.writeFloat(s.zoneY);
        d.writeFloat(s.zoneR);
        d.writeByte(s.n);
        for (int i = 0; i < s.n; i++) d.writeShort(s.cap[i]);
        // 再追加一段：起飞 / 哈基米连击 / 普攻冷却
        d.writeByte(s.n);
        for (int i = 0; i < s.n; i++) {
            d.writeBoolean(s.fly[i]);
            d.writeByte(s.streak[i]);
            d.writeFloat(s.fireCd[i]);
        }
        // 再追加：叮咚鸡虚影
        d.writeByte(s.nPh);
        for (int i = 0; i < s.nPh; i++) {
            d.writeFloat(s.phX[i]);
            d.writeFloat(s.phY[i]);
            d.writeByte(s.phOwner[i]);
            d.writeFloat(s.phLife[i]);
        }
    }

    public static void readSnap(DataInputStream d, Snap s) throws IOException {
        s.tick = d.readInt();
        s.state = d.readUnsignedByte();
        s.time = d.readFloat();
        s.countdown = d.readFloat();
        s.cx = d.readFloat();
        s.cy = d.readFloat();
        s.radius = d.readFloat();
        s.phaseLeft = d.readFloat();
        s.phaseMode = d.readUnsignedByte();
        s.dps = d.readFloat();
        s.mapVer = d.readInt();
        s.hasMap = d.readUnsignedByte() == 1;
        if (s.hasMap) {
            byte[] t = new byte[MapData.W * MapData.H];
            d.readFully(t);
            s.tiles = t;
        }
        s.n = d.readUnsignedByte();
        for (int i = 0; i < s.n; i++) {
            s.id[i] = d.readUnsignedByte();
            s.name[i] = d.readUTF();
            s.px[i] = d.readFloat();
            s.py[i] = d.readFloat();
            s.facing[i] = d.readFloat();
            s.hp[i] = d.readFloat();
            s.alive[i] = d.readBoolean();
            s.shield[i] = d.readBoolean();
            s.dmg[i] = d.readShort();
            s.kills[i] = d.readShort();
            s.color[i] = d.readUnsignedByte();
            s.weapon[i] = d.readUnsignedByte();
            s.reveal[i] = d.readBoolean();
            s.mark[i] = d.readByte();
            s.stun[i] = d.readFloat();
            s.cast[i] = d.readFloat();
            s.charge[i] = d.readFloat();
            s.combo[i] = d.readByte();
            s.disarm[i] = d.readFloat();
            s.blind[i] = d.readBoolean();
            s.summoner[i] = d.readByte();
            s.sumCd[i] = d.readFloat();
            s.invul[i] = d.readBoolean();
            s.skillCd[i] = d.readFloat();
            s.respawnT[i] = d.readFloat();
            s.tempHp[i] = d.readFloat();
            s.swingT[i] = d.readFloat();
            s.swingMax[i] = d.readFloat();
            s.swingCh[i] = d.readByte();
            s.team[i] = d.readByte();
            s.dummy[i] = d.readBoolean();
        }
        s.nW = d.readUnsignedByte();
        for (int i = 0; i < s.nW; i++) {
            s.wwx[i] = d.readFloat();
            s.wwy[i] = d.readFloat();
            s.wang[i] = d.readFloat();
            s.wdist[i] = d.readFloat();
            s.whalf[i] = d.readFloat();
            s.wreach[i] = d.readFloat();
            s.wowner[i] = d.readByte();
        }
        s.nF = d.readUnsignedByte();
        for (int i = 0; i < s.nF; i++) {
            s.fx[i] = d.readFloat();
            s.fy[i] = d.readFloat();
            s.fr[i] = d.readFloat();
            s.fp[i] = d.readFloat();
        }
        s.nG = d.readUnsignedByte();
        for (int i = 0; i < s.nG; i++) {
            s.gx[i] = d.readFloat();
            s.gy[i] = d.readFloat();
            s.gtx[i] = d.readFloat();
            s.gty[i] = d.readFloat();
            s.gp[i] = d.readFloat();
            s.gowner[i] = d.readByte();
        }
        s.nb = d.readUnsignedByte();
        for (int i = 0; i < s.nb; i++) {
            s.bx[i] = d.readFloat();
            s.by[i] = d.readFloat();
            s.bvx[i] = d.readFloat();
            s.bvy[i] = d.readFloat();
            s.bowner[i] = d.readByte();
            s.bkind[i] = d.readByte();
        }
        s.nA = d.readUnsignedByte();
        for (int i = 0; i < s.nA; i++) {
            s.aX[i] = d.readFloat(); s.aY[i] = d.readFloat();
            s.aAng[i] = d.readFloat(); s.aR[i] = d.readFloat();
            s.aHalf[i] = d.readFloat(); s.aT[i] = d.readFloat();
        }
        s.ne = d.readUnsignedByte();
        for (int i = 0; i < s.ne; i++) {
            s.ek[i] = d.readByte();
            s.ex[i] = d.readFloat();
            s.ey[i] = d.readFloat();
            s.ea[i] = d.readInt();
        }
        // 老版本服务器不带这一段，读不到就当毒圈模式，别把连接读崩
        try {
            s.mode = d.readUnsignedByte();
            s.scoreA = d.readShort();
            s.scoreB = d.readShort();
            s.zoneX = d.readFloat();
            s.zoneY = d.readFloat();
            s.zoneR = d.readFloat();
        } catch (java.io.EOFException ignored) {
            s.mode = World.MODE_POISON;
        }
        for (int i = 0; i < s.cap.length; i++) s.cap[i] = 0;
        try {
            int cn = d.readUnsignedByte();
            for (int i = 0; i < cn && i < s.cap.length; i++) s.cap[i] = d.readShort();
        } catch (java.io.EOFException ignored) {
        }
        for (int i = 0; i < s.fly.length; i++) { s.fly[i] = false; s.streak[i] = 0; s.fireCd[i] = 0f; }
        try {
            int pn = d.readUnsignedByte();
            for (int i = 0; i < pn && i < s.fly.length; i++) {
                s.fly[i] = d.readBoolean();
                s.streak[i] = d.readByte();
                s.fireCd[i] = d.readFloat();
            }
        } catch (java.io.EOFException ignored) {
        }
        s.nPh = 0;
        try {
            int hn = d.readUnsignedByte();
            for (int i = 0; i < hn && i < Snap.MAXPH; i++) {
                s.phX[i] = d.readFloat();
                s.phY[i] = d.readFloat();
                s.phOwner[i] = d.readByte();
                s.phLife[i] = d.readFloat();
            }
            s.nPh = Math.min(hn, Snap.MAXPH);
        } catch (java.io.EOFException ignored) {
        }
        s.recvAt = System.currentTimeMillis();
    }

    public static void writeResults(DataOutputStream d, List<Result> rs) throws IOException {
        int n = rs == null ? 0 : rs.size();
        d.writeByte(n);
        for (int i = 0; i < n; i++) {
            Result r = rs.get(i);
            d.writeByte(r.id);
            d.writeUTF(r.name == null ? "" : r.name);
            d.writeFloat(r.survival);
            d.writeShort(r.damage);
            d.writeShort(r.kills);
            d.writeByte(r.color);
        }
        // 追加在末尾：据点分
        for (int i = 0; i < n; i++) d.writeShort(rs.get(i).score);
    }

    public static List<Result> readResults(DataInputStream d) throws IOException {
        int n = d.readUnsignedByte();
        List<Result> rs = new ArrayList<Result>();
        for (int i = 0; i < n; i++) {
            Result r = new Result();
            r.id = d.readUnsignedByte();
            r.name = d.readUTF();
            r.survival = d.readFloat();
            r.damage = d.readShort();
            r.kills = d.readShort();
            r.color = d.readUnsignedByte();
            rs.add(r);
        }
        try {
            for (Result r : rs) r.score = d.readShort();
        } catch (java.io.EOFException ignored) {
            // 老版本服务器不带据点分
        }
        return rs;
    }
}
