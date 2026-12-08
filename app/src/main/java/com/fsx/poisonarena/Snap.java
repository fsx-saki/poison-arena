package com.fsx.poisonarena;

/** 服务器发来的世界快照（也用于房主本机渲染）. */
public final class Snap {
    public int tick;
    public int state;          // 0=大厅 1=倒计时 2=对局 3=结算
    public float time;         // 对局已进行秒数
    public float countdown;    // 开局倒计时剩余
    public float cx, cy;       // 毒圈圆心
    public float radius;       // 当前半径
    public float phaseLeft;    // 当前阶段剩余秒
    public int phaseMode;      // 0=等待 1=收缩
    public float dps;          // 圈外每秒伤害

    public int n;
    public int[] id = new int[Proto.MAXP];
    public String[] name = new String[Proto.MAXP];
    public float[] px = new float[Proto.MAXP];
    public float[] py = new float[Proto.MAXP];
    public float[] facing = new float[Proto.MAXP];
    public float[] hp = new float[Proto.MAXP];
    public boolean[] alive = new boolean[Proto.MAXP];
    public boolean[] shield = new boolean[Proto.MAXP];
    public int[] dmg = new int[Proto.MAXP];
    public int[] kills = new int[Proto.MAXP];
    public int[] color = new int[Proto.MAXP];

    public int nb;
    public float[] bx = new float[Proto.MAXB];
    public float[] by = new float[Proto.MAXB];
    public float[] bvx = new float[Proto.MAXB];
    public float[] bvy = new float[Proto.MAXB];
    public byte[] bowner = new byte[Proto.MAXB];

    public int ne;
    public byte[] ek = new byte[Proto.MAXE];
    public float[] ex = new float[Proto.MAXE];
    public float[] ey = new float[Proto.MAXE];
    public byte[] ea = new byte[Proto.MAXE];

    public long recvAt;

    public int indexOf(int pid) {
        for (int i = 0; i < n; i++) if (id[i] == pid) return i;
        return -1;
    }
}
