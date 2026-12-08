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
    volatile boolean over;
    volatile List<Result> results;
    int nextId = 1;
    volatile String err;
    String roomName = "毒圈竞技场";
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
        world.reset();
        world.addPlayer(0, hostName, false);
        ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress(Proto.PORT_TCP));
        running = true;
        Thread t = new Thread(new Runnable() {
            public void run() { acceptLoop(); }
        }, "pa-accept");
        t.setDaemon(true);
        t.start();
        Thread t2 = new Thread(new Runnable() {
            public void run() { tickLoop(); }
        }, "pa-tick");
        t2.setDaemon(true);
        t2.start();
        Thread t3 = new Thread(new Runnable() {
            public void run() { discoveryLoop(); }
        }, "pa-udp");
        t3.setDaemon(true);
        t3.start();
    }

    // ----- Session -----
    public Snap snap() { return last; }

    public int myId() { return 0; }

    public void sendInput(Input in) { hostIn.set(in); }

    public boolean isOver() { return over; }

    public List<Result> results() { return results; }

    public List<String> lobbyNames() {
        List<String> l = new ArrayList<String>();
        synchronized (world) {
            for (World.P p : world.players) l.add(p.name);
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
            if (type != Proto.HELLO) { s.close(); return; }
            final String name = f.readUTF();
            if (world.state != World.LOBBY || world.players.size() >= Proto.MAXP) {
                out.write(Proto.frame(Proto.DENY, new Proto.Body() {
                    public void write(DataOutputStream d) throws IOException {
                        d.writeUTF(world.state != World.LOBBY ? "房间已开始，等这局结束后再进" : "房间满了");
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
                if (type == Proto.INPUT) {
                    Input in2 = new Input();
                    in2.mx = f.readFloat();
                    in2.my = f.readFloat();
                    in2.ax = f.readFloat();
                    in2.ay = f.readFloat();
                    in2.shield = f.readBoolean();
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
                        if (hostIn.mx != 0 || hostIn.my != 0 || hostIn.ax != 0 || hostIn.ay != 0 || hostIn.shield)
                            host.inAge = 0;
                    }
                    world.update(STEP);
                }
                broadcastSnap();
                if (world.state == World.OVER && !over) {
                    over = true;
                    synchronized (world) {
                        results = world.results();
                    }
                    broadcastOver();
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
                    d.writeByte(ps.size());
                    for (World.P p : ps) {
                        d.writeByte(p.id);
                        d.writeUTF(p.name);
                        d.writeBoolean(p.bot);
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
        synchronized (world) {
            world.buildSnap(s);
        }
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
        }
        d.writeByte(s.nb);
        for (int i = 0; i < s.nb; i++) {
            d.writeFloat(s.bx[i]);
            d.writeFloat(s.by[i]);
            d.writeFloat(s.bvx[i]);
            d.writeFloat(s.bvy[i]);
            d.writeByte(s.bowner[i]);
        }
        d.writeByte(s.ne);
        for (int i = 0; i < s.ne; i++) {
            d.writeByte(s.ek[i]);
            d.writeFloat(s.ex[i]);
            d.writeFloat(s.ey[i]);
            d.writeByte(s.ea[i]);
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
        }
        s.nb = d.readUnsignedByte();
        for (int i = 0; i < s.nb; i++) {
            s.bx[i] = d.readFloat();
            s.by[i] = d.readFloat();
            s.bvx[i] = d.readFloat();
            s.bvy[i] = d.readFloat();
            s.bowner[i] = d.readByte();
        }
        s.ne = d.readUnsignedByte();
        for (int i = 0; i < s.ne; i++) {
            s.ek[i] = d.readByte();
            s.ex[i] = d.readFloat();
            s.ey[i] = d.readFloat();
            s.ea[i] = d.readByte();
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
        return rs;
    }
}
