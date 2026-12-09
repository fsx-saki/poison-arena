package com.fsx.poisonarena;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/** 帧协议：长度(4B) + 类型(1B) + 负载. 走 TCP，局域网内简单可靠. */
public final class Proto {
    public static final int HELLO = 1;   // C->S 昵称
    public static final int INPUT = 2;   // C->S 一帧操作
    public static final int CLASS = 3;   // C->S 选角色（选人界面）
    public static final int READY = 4;   // C->S 大厅准备 / 取消准备
    public static final int UNSTUCK = 5; // C->S 脱离卡死（卡进墙里时挪到最近的空地）
    public static final int WELCOME = 10; // S->C 分配 id
    public static final int LOBBY = 11;   // S->C 大厅名单
    public static final int SNAP = 12;    // S->C 世界快照
    public static final int OVER = 13;    // S->C 结算
    public static final int DENY = 14;    // S->C 拒绝进入
    public static final int SPEC = 20;    // C->S 我要观战（只收快照，不进对局）

    public static final int PORT_TCP = 45455;
    public static final int PORT_UDP = 45454;
    public static final int MAXP = 12;
    public static final int MAXB = 192;
    public static final int MAXE = 48;

    public interface Body {
        void write(DataOutputStream d) throws IOException;
    }

    public static byte[] frame(int type, Body body) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(512);
        DataOutputStream d = new DataOutputStream(bos);
        d.writeByte(type);
        body.write(d);
        d.flush();
        byte[] b = bos.toByteArray();
        byte[] out = new byte[b.length + 4];
        int n = b.length;
        out[0] = (byte) (n >>> 24);
        out[1] = (byte) (n >>> 16);
        out[2] = (byte) (n >>> 8);
        out[3] = (byte) n;
        System.arraycopy(b, 0, out, 4, n);
        return out;
    }

    public static DataInputStream readFrame(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n <= 0 || n > (1 << 20)) throw new IOException("bad frame length " + n);
        byte[] b = new byte[n];
        in.readFully(b);
        return new DataInputStream(new ByteArrayInputStream(b));
    }
}
