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
    public int[] weapon = new int[Proto.MAXP];
    public boolean[] reveal = new boolean[Proto.MAXP];
    public byte[] mark = new byte[Proto.MAXP];     // 老牧师印记层数
    public float[] stun = new float[Proto.MAXP];   // 被击晕剩余秒
    public float[] cast = new float[Proto.MAXP];   // 前摇进度 0~1（1=刚起手）
    public float[] charge = new float[Proto.MAXP];  // 奶蛙蓄力进度 0~1
    public byte[] combo = new byte[Proto.MAXP];    // 哈基米连哈 / 大狗叫连吼
    public float[] disarm = new float[Proto.MAXP]; // 被缴械剩余秒
    public boolean[] blind = new boolean[Proto.MAXP]; // 眼前一黑

    // 地图（只在 hasMap 的帧里有效）
    public int mapVer = -1;
    public boolean hasMap;
    public byte[] tiles = MapData.tile;

    // 燃烧地面（火焰法师）
    public static final int MAXF = 10;
    public int nF;
    public float[] fx = new float[MAXF], fy = new float[MAXF];
    public float[] fr = new float[MAXF], fp = new float[MAXF];

    // 奶蛙冲击波
    public static final int MAXW = 6;
    public int nW;
    public float[] wwx = new float[MAXW], wwy = new float[MAXW];
    public float[] wang = new float[MAXW], wdist = new float[MAXW];
    public float[] whalf = new float[MAXW], wreach = new float[MAXW];
    public byte[] wowner = new byte[MAXW];

    // 飞行中的榴弹（落点警示）
    public static final int MAXG = 12;
    public int nG;
    public float[] gx = new float[MAXG], gy = new float[MAXG];
    public float[] gtx = new float[MAXG], gty = new float[MAXG];
    public float[] gp = new float[MAXG];
    public byte[] gowner = new byte[MAXG];

    public int nb;
    public float[] bx = new float[Proto.MAXB];
    public float[] by = new float[Proto.MAXB];
    public float[] bvx = new float[Proto.MAXB];
    public float[] bvy = new float[Proto.MAXB];
    public byte[] bowner = new byte[Proto.MAXB];
    public byte[] bkind = new byte[Proto.MAXB];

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
