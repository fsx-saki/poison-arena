package com.fsx.poisonarena;

/**
 * 方格地图：地面 / 草丛 / 水域 / 障碍各占格子，服务端每局随机生成后下发。
 * 96×96 格 × 64 = 6144 世界单位（原来 48×48 的四倍面积）。
 * 草丛按连通块编号（patch），同块才互相看得见。
 */
public final class MapData {
    public static final int TILE = 64;
    public static final int W = 96, H = 96;
    public static final int T_FLOOR = 0, T_GRASS = 1, T_WATER = 2, T_WALL = 3;

    public static volatile int ver = -1;
    public static volatile byte[] tile = new byte[W * H];
    /** 草丛连通块 id，-1 表示不是草 */
    public static volatile int[] patch = new int[W * H];

    public static int tileIndex(float x, float y) {
        int tx = (int) Math.floor((x + worldHalf()) / TILE);
        int ty = (int) Math.floor((y + worldHalf()) / TILE);
        if (tx < 0 || ty < 0 || tx >= W || ty >= H) return -1;
        return ty * W + tx;
    }

    public static int worldHalf() { return W * TILE / 2; }

    public static int tileAt(float x, float y) {
        int i = tileIndex(x, y);
        return i < 0 ? T_WALL : tile[i];
    }

    public static boolean solid(float x, float y) { return tileAt(x, y) == T_WALL; }

    public static boolean inWater(float x, float y) { return tileAt(x, y) == T_WATER; }

    /** 所在草丛连通块，不在草丛返回 -1 */
    public static int patchAt(float x, float y) {
        int i = tileIndex(x, y);
        if (i < 0) return -1;
        int[] p = patch;
        return p[i];
    }

    public static boolean inGrass(float x, float y) { return patchAt(x, y) >= 0; }

    /** 用新一局的格子重建草丛连通块（服务端与客户端跑同一套，结果一致） */
    public static void rebuildPatches() {
        int[] p = new int[W * H];
        java.util.Arrays.fill(p, -1);
        byte[] t = tile;
        int next = 0;
        int[] stack = new int[W * H];
        for (int i = 0; i < t.length; i++) {
            if (t[i] != T_GRASS || p[i] >= 0) continue;
            int sp = 0;
            stack[sp++] = i;
            p[i] = next;
            while (sp > 0) {
                int cur = stack[--sp];
                int cx = cur % W, cy = cur / W;
                for (int k = 0; k < 4; k++) {
                    int nx = cx + (k == 0 ? 1 : k == 1 ? -1 : 0);
                    int ny = cy + (k == 2 ? 1 : k == 3 ? -1 : 0);
                    if (nx < 0 || ny < 0 || nx >= W || ny >= H) continue;
                    int ni = ny * W + nx;
                    if (t[ni] == T_GRASS && p[ni] < 0) {
                        p[ni] = next;
                        stack[sp++] = ni;
                    }
                }
            }
            next++;
        }
        patch = p;
    }

    /** 客户端收到带地图的快照后同步 */
    public static void setFrom(byte[] tiles, int v) {
        tile = tiles;
        ver = v;
        rebuildPatches();
    }
}
