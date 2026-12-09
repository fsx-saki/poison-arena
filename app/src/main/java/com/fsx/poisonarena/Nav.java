package com.fsx.poisonarena;

/**
 * 网格寻路：A* + 视线平滑。
 *
 * <p>地图固定 48×48、格子 64，一格一个 byte，直接在格子上跑 A* 很便宜；
 * 平滑之后再交给机器人当路点，免得贴着每块石头的边一格一格拐。
 *
 * <p>只在 World 的锁里调用，数组复用，不额外分配（结果数组除外）。
 */
public final class Nav {

    private static final int W = MapData.W, H = MapData.H, N = W * H;
    private static final float SQ2 = 1.41421356f;
    private static final float WATER_COST = 3.5f;      // 能蹚水，但绕一下更好
    private static final float CLEAR_STEP = 18f;       // 视线检查步长（世界单位）

    private static final float[] gCost = new float[N];
    private static final int[] parent = new int[N];
    private static final int[] mark = new int[N];
    private static int stamp = 0;

    // 惰性删除的堆里会留重复项，最坏约 8N，留够别越界
    private static final int[] heap = new int[N * 9];
    private static final float[] heapF = new float[N * 9];
    private static int heapN;

    private static final float[] pathX = new float[N];
    private static final float[] pathY = new float[N];

    private static final int[] DX = {1, -1, 0, 0, 1, 1, -1, -1};
    private static final int[] DY = {0, 0, 1, -1, 1, -1, 1, -1};

    private Nav() {
    }

    /** 格子能不能走：墙不能，水能但要加价 */
    static boolean walkable(int tx, int ty) {
        if (tx < 0 || ty < 0 || tx >= W || ty >= H) return false;
        return MapData.tile[ty * W + tx] != MapData.T_WALL;
    }

    static float cost(int tx, int ty) {
        return MapData.tile[ty * W + tx] == MapData.T_WATER ? WATER_COST : 1f;
    }

    /**
     * 找一条从 (sx,sy) 到 (tx,ty) 的路径。
     *
     * @return 世界坐标的折线 {x0,y0,x1,y1,...}（不含起点），走不到返回 null
     */
    public static float[] find(float sx, float sy, float tx, float ty) {
        int s = MapData.tileIndex(sx, sy);
        int t = MapData.tileIndex(tx, ty);
        if (s < 0 || t < 0) return null;
        if (!walkable(t % W, t / W)) {
            t = nearestWalkable(t);
            if (t < 0) return null;
        }
        if (s == t) return new float[]{tx, ty};
        if (!walkable(s % W, s / W)) {
            s = nearestWalkable(s);
            if (s < 0) return null;
        }

        stamp++;
        heapN = 0;
        gCost[s] = 0f;
        parent[s] = -1;
        mark[s] = stamp;
        push(s, heuristic(s, t));

        int found = -1;
        int guard = 0;
        while (heapN > 0 && guard++ < N * 3) {
            int cur = pop();
            if (cur == t) {
                found = t;
                break;
            }
            int cx = cur % W, cy = cur / W;
            for (int k = 0; k < 8; k++) {
                int nx = cx + DX[k], ny = cy + DY[k];
                if (!walkable(nx, ny)) continue;
                if (k >= 4) {                       // 斜着走不许切墙角
                    if (!walkable(cx + DX[k], cy) || !walkable(cx, cy + DY[k])) continue;
                }
                int ni = ny * W + nx;
                float step = (k >= 4 ? SQ2 : 1f) * cost(nx, ny);
                float ng = gCost[cur] + step;
                if (mark[ni] == stamp && gCost[ni] <= ng) continue;
                mark[ni] = stamp;
                gCost[ni] = ng;
                parent[ni] = cur;
                push(ni, ng + heuristic(ni, t));
            }
        }
        if (found < 0) return null;

        // 回溯
        int n = 0;
        for (int c = found; c != -1; c = parent[c]) {
            if (n >= N) break;
            pathX[n] = (c % W) * MapData.TILE - MapData.worldHalf() + MapData.TILE / 2f;
            pathY[n] = (c / W) * MapData.TILE - MapData.worldHalf() + MapData.TILE / 2f;
            n++;
        }
        // 反转成起点→终点，并替换最后一个点为精确目标
        float[] raw = new float[n * 2];
        for (int i = 0; i < n; i++) {
            raw[i * 2] = pathX[n - 1 - i];
            raw[i * 2 + 1] = pathY[n - 1 - i];
        }
        raw[raw.length - 2] = tx;
        raw[raw.length - 1] = ty;
        return smooth(sx, sy, raw);
    }

    /** 拉直：从当前点能直线走到的最远路点优先 */
    private static float[] smooth(float sx, float sy, float[] pts) {
        int n = pts.length / 2;
        if (n <= 1) return pts;
        float[] out = new float[pts.length];
        int on = 0;
        float cx = sx, cy = sy;
        int i = 0;
        while (i < n) {
            int far = i;
            for (int j = n - 1; j > i; j--) {
                if (clear(cx, cy, pts[j * 2], pts[j * 2 + 1])) {
                    far = j;
                    break;
                }
            }
            out[on++] = pts[far * 2];
            out[on++] = pts[far * 2 + 1];
            cx = pts[far * 2];
            cy = pts[far * 2 + 1];
            i = far + 1;
        }
        float[] res = new float[on];
        System.arraycopy(out, 0, res, 0, on);
        return res;
    }

    /** 两点之间有没有墙（按步长采样） */
    public static boolean clear(float x0, float y0, float x1, float y1) {
        float dx = x1 - x0, dy = y1 - y0;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        int steps = (int) (len / CLEAR_STEP) + 1;
        for (int i = 1; i <= steps; i++) {
            float k = (float) i / steps;
            if (MapData.solid(x0 + dx * k, y0 + dy * k)) return false;
        }
        return true;
    }

    private static int nearestWalkable(int start) {
        int sx = start % W, sy = start / W;
        for (int r = 1; r <= 3; r++) {
            for (int y = sy - r; y <= sy + r; y++) {
                for (int x = sx - r; x <= sx + r; x++) {
                    if (walkable(x, y)) return y * W + x;
                }
            }
        }
        return -1;
    }

    private static float heuristic(int a, int b) {
        int ax = a % W, ay = a / W, bx = b % W, by = b / W;
        int dx = Math.abs(ax - bx), dy = Math.abs(ay - by);
        int mn = Math.min(dx, dy), mx = Math.max(dx, dy);
        return mn * SQ2 + (mx - mn);
    }

    private static void push(int node, float f) {
        if (heapN >= heap.length) return;
        int i = heapN++;
        heap[i] = node;
        heapF[i] = f;
        while (i > 0) {
            int up = (i - 1) >> 1;
            if (heapF[up] <= heapF[i]) break;
            swap(up, i);
            i = up;
        }
    }

    private static int pop() {
        int top = heap[0];
        heapN--;
        if (heapN > 0) {
            heap[0] = heap[heapN];
            heapF[0] = heapF[heapN];
            int i = 0;
            while (true) {
                int l = i * 2 + 1, r = l + 1, small = i;
                if (l < heapN && heapF[l] < heapF[small]) small = l;
                if (r < heapN && heapF[r] < heapF[small]) small = r;
                if (small == i) break;
                swap(small, i);
                i = small;
            }
        }
        return top;
    }

    private static void swap(int a, int b) {
        int ti = heap[a];
        heap[a] = heap[b];
        heap[b] = ti;
        float tf = heapF[a];
        heapF[a] = heapF[b];
        heapF[b] = tf;
    }
}
