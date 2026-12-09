package com.fsx.poisonarena;

import android.util.Log;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/** 加入房间的客户端 + 局域网房间发现. */
public class GameClient implements Session {
    Socket s;
    WsSocket ws;             // 在线模式（服务器房间）时用
    boolean online;
    DataOutputStream out;
    volatile boolean running;
    volatile Snap snap;
    volatile int myId = -1;
    volatile List<String> lobby = new ArrayList<String>();
    volatile boolean over;
    volatile List<Result> results;
    volatile String err;
    boolean welcome;
    volatile int myClass;
    volatile int mySummoner;
    volatile int lobbyState;
    volatile int lobbyMode;
    volatile int readyN, pickedN, totalN;
    volatile boolean meReady;
    volatile boolean mePicked;

    public void connect(String ip, String name) throws IOException {
        Socket sk = new Socket();
        sk.setTcpNoDelay(true);
        sk.connect(new InetSocketAddress(ip, Proto.PORT_TCP), 5000);
        s = sk;
        begin(new DataInputStream(new BufferedInputStream(sk.getInputStream())),
                new DataOutputStream(new BufferedOutputStream(sk.getOutputStream())), name);
    }

    /**
     * 在线房间：手机 → 服务器网关（WebSocket）→ 房间进程。
     * 走的是同一套帧协议，所以上层逻辑完全不用改。
     */
    public void connectWs(String host, int port, String path, String name) throws IOException {
        WsSocket w = new WsSocket(host, port, path);
        ws = w;
        online = true;
        begin(new DataInputStream(new BufferedInputStream(w.in())),
                new DataOutputStream(new BufferedOutputStream(w.out())), name);
    }

    void begin(DataInputStream in, DataOutputStream out, String name) throws IOException {
        this.out = out;
        running = true;
        final String nm = name;
        out.write(Proto.frame(Proto.HELLO, new Proto.Body() {
            public void write(DataOutputStream d) throws IOException { d.writeUTF(nm); }
        }));
        out.flush();
        Thread t = new Thread(new Runnable() {
            public void run() { reader(in); }
        }, "pa-cli");
        t.setDaemon(true);
        t.start();
    }

    void reader(DataInputStream in) {
        try {
            while (running) {
                DataInputStream f = Proto.readFrame(in);
                int type = f.readUnsignedByte();
                if (type == Proto.WELCOME) {
                    myId = f.readUnsignedByte();
                } else if (type == Proto.LOBBY) {
                    int st = f.readUnsignedByte();
                    lobbyMode = f.readUnsignedByte();
                    int n = f.readUnsignedByte();
                    List<String> l = new ArrayList<String>();
                    int rn = 0, pn = 0;
                    for (int i = 0; i < n; i++) {
                        int pid = f.readUnsignedByte();
                        String nm = f.readUTF();
                        f.readBoolean();
                        int wp = f.readUnsignedByte();
                        boolean rdy = f.readBoolean();
                        boolean pk = f.readBoolean();
                        int smn = f.readUnsignedByte();
                        if (rdy) rn++;
                        if (pk) pn++;
                        if (pid == myId) {
                            mySummoner = smn;
                            myClass = wp;
                            meReady = rdy;
                            mePicked = pk;
                        }
                        StringBuilder sb = new StringBuilder(nm);
                        if (st == World.SELECT) {
                            sb.append("  ·  ").append(World.weaponName(wp));
                            sb.append(pk ? "  ✔ 已选" : "  … 选人中");
                        } else {
                            sb.append(rdy ? "  ✔ 已准备" : "  … 等待准备");
                        }
                        l.add(sb.toString());
                    }
                    lobbyState = st;
                    readyN = rn;
                    pickedN = pn;
                    totalN = n;
                    lobby = l;
                } else if (type == Proto.SNAP) {
                    Snap ns = new Snap();
                    GameServer.readSnap(f, ns);
                    if (ns.hasMap) MapData.setFrom(ns.tiles, ns.mapVer);
                    if (ns.state != World.OVER) over = false;
                    snap = ns;
                } else if (type == Proto.OVER) {
                    results = GameServer.readResults(f);
                    over = true;
                } else if (type == Proto.DENY) {
                    err = f.readUTF();
                    running = false;
                    close();
                    return;
                }
            }
        } catch (IOException e) {
            if (running) err = "和房主断开了";
            Log.i("PA", "client read end: " + e);
        } finally {
            running = false;
        }
    }

    public void setMode(int m) { }

    public void setReady(final boolean r) {
        if (out == null || !running) return;
        meReady = r;
        try {
            byte[] b = Proto.frame(Proto.READY, new Proto.Body() {
                public void write(DataOutputStream d) throws IOException { d.writeBoolean(r); }
            });
            synchronized (this) {
                out.write(b);
                out.flush();
            }
        } catch (IOException e) {
            running = false;
        }
    }

    public boolean isReady() { return meReady; }

    public void pick(int w, int sm) {
        mePicked = true;
        myClass = Math.abs(w) % World.WEAPONS.length;
        mySummoner = Math.abs(sm) % 4;
        setClass(w, sm);
    }

    public boolean iAmPicked() { return mePicked; }

    public int lobbyState() { return lobbyState; }

    public int readyCount() { return readyN; }

    public int pickedCount() { return pickedN; }

    public int playerCount() { return totalN; }

    public void sendInput(Input in) {
        if (out == null || !running) return;
        try {
            byte[] b = Proto.frame(Proto.INPUT, new Proto.Body() {
                public void write(DataOutputStream d) throws IOException {
                    d.writeFloat(in.mx);
                    d.writeFloat(in.my);
                    d.writeFloat(in.ax);
                    d.writeFloat(in.ay);
                    d.writeBoolean(in.fire);
                    d.writeBoolean(in.shield);
                    d.writeByte(in.summoner);
                    d.writeByte(in.skill);
                    d.writeBoolean(in.aimSnap);
                }
            });
            synchronized (this) {
                out.write(b);
                out.flush();
            }
        } catch (IOException e) {
            running = false;
            Log.i("PA", "client send failed: " + e);
        }
    }

    public void setClass(int w, int sm) {
        myClass = Math.abs(w) % World.WEAPONS.length;
        mySummoner = Math.abs(sm) % 4;
        if (out == null || !running) return;
        final int ww = myClass, ss = mySummoner;
        try {
            byte[] b = Proto.frame(Proto.CLASS, new Proto.Body() {
                public void write(DataOutputStream d) throws IOException { d.writeByte(ww); d.writeByte(ss); }
            });
            synchronized (this) {
                out.write(b);
                out.flush();
            }
        } catch (IOException e) {
            running = false;
        }
    }

    public int myClass() { return myClass; }

    public int mySummoner() { return mySummoner; }

    public int lobbyMode() { return lobbyMode; }

    public Snap snap() { return snap; }

    public int myId() { return myId; }

    public boolean isOver() { return over; }

    public List<Result> results() { return results; }

    public List<String> lobbyNames() { return lobby; }

    public String error() { return err; }

    public void close() {
        running = false;
        try { if (s != null) s.close(); } catch (IOException ignored) {}
        try { if (ws != null) ws.close(); } catch (Exception ignored) {}
    }

    // ---------- 局域网发现 ----------
    public static class Room {
        public String ip = "";
        public String name = "";
        public int players;
        public int state;
    }

    public static List<Room> discover(int ms) {
        List<Room> out = new ArrayList<Room>();
        DatagramSocket ds = null;
        try {
            ds = new DatagramSocket();
            ds.setBroadcast(true);
            byte[] msg = "PA_DISCOVER".getBytes("UTF-8");
            List<InetAddress> targets = new ArrayList<InetAddress>();
            targets.add(InetAddress.getByName("255.255.255.255"));
            for (InetAddress a : subnetBroadcasts()) targets.add(a);
            for (InetAddress a : targets) {
                try {
                    ds.send(new DatagramPacket(msg, msg.length, a, Proto.PORT_UDP));
                } catch (IOException ignored) {
                }
            }
            ds.setSoTimeout(120);
            byte[] buf = new byte[512];
            long end = System.currentTimeMillis() + ms;
            while (System.currentTimeMillis() < end) {
                try {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    ds.receive(p);
                    String m = new String(p.getData(), 0, p.getLength(), "UTF-8");
                    if (!m.startsWith("PA_ROOM|")) continue;
                    String[] parts = m.split("\\|");
                    if (parts.length < 4) continue;
                    Room r = new Room();
                    r.ip = p.getAddress().getHostAddress();
                    r.name = parts[1];
                    try { r.players = Integer.parseInt(parts[2]); } catch (Exception ignored) {}
                    try { r.state = Integer.parseInt(parts[3]); } catch (Exception ignored) {}
                    boolean dup = false;
                    for (Room x : out) if (x.ip.equals(r.ip)) dup = true;
                    if (!dup) out.add(r);
                } catch (IOException ignored) {
                    // timeout slice, keep waiting
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (ds != null) ds.close();
        }
        Collections.sort(out, new java.util.Comparator<Room>() {
            public int compare(Room a, Room b) { return a.ip.compareTo(b.ip); }
        });
        return out;
    }

    public static List<InetAddress> subnetBroadcasts() {
        List<InetAddress> l = new ArrayList<InetAddress>();
        try {
            Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces();
            while (e.hasMoreElements()) {
                NetworkInterface ni = e.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress b = ia.getBroadcast();
                    if (b != null) l.add(b);
                }
            }
        } catch (Exception ignored) {
        }
        return l;
    }

    public static String localIp() {
        try {
            Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces();
            String best = null;
            while (e.hasMoreElements()) {
                NetworkInterface ni = e.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> as = ni.getInetAddresses();
                while (as.hasMoreElements()) {
                    InetAddress a = as.nextElement();
                    if (!(a instanceof java.net.Inet4Address)) continue;
                    String ip = a.getHostAddress();
                    if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                        if (ni.getName().startsWith("wlan")) return ip;
                        if (best == null) best = ip;
                    }
                }
            }
            return best == null ? "未知" : best;
        } catch (Exception e) {
            return "未知";
        }
    }
}
