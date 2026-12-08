package com.fsx.poisonarena;

import java.util.ArrayList;
import java.util.List;

/**
 * 服务端权威模拟：移动 / 子弹 / 举盾格挡 / 毒圈收缩 / 结算.
 * 固定 30Hz 步进.
 */
public class World {
    public static final float HALF = 1500f;         // 地图半边长
    public static final float START_R = 1000f;      // 初始毒圈半径
    public static final float PLAYER_R = 26f;
    public static final float SPEED = 250f;
    public static final float SPEED_SHIELD = 105f;
    public static final float BULLET_SPEED = 820f;
    public static final float BULLET_R = 7f;
    public static final float BULLET_DMG = 7f;
    public static final float BULLET_LIFE = 1.0f;
    public static final float FIRE_CD = 0.26f;
    public static final float SHIELD_ARC = 0.95f;   // 半个张角(rad) ≈ 54°，正面格挡范围
    public static final float MATCH_MAX = 150f;
    public static final float COUNTDOWN = 3.2f;
    public static final float SPAWN_R = 0.58f;

    public static final int LOBBY = 0, COUNTDOWN_S = 1, PLAYING = 2, OVER = 3;

    public static final int EV_HIT = 1, EV_BLOCK = 2, EV_DEATH = 3, EV_POISON = 4;

    // 阶段：{等待秒, 收缩秒, 目标半径, 圈外DPS}
    static final float[][] PHASES = {
            {6f, 20f, 780f, 1.5f},
            {10f, 17f, 560f, 3f},
            {9f, 14f, 390f, 5f},
            {8f, 12f, 250f, 8f},
            {7f, 10f, 150f, 12f},
            {6f, 9f, 60f, 18f},
    };

    /** 固定障碍物（客户端同源生成，无需同步） */
    public static final float[][] BOXES = {
            // x, y, w, h, 高度
            {-640f, -360f, 190f, 120f, 78f},
            {430f, -650f, 150f, 150f, 96f},
            {700f, 250f, 210f, 120f, 62f},
            {-260f, 540f, 170f, 165f, 84f},
            {40f, -150f, 150f, 100f, 110f},
            {-900f, 180f, 165f, 110f, 60f},
            {880f, -320f, 125f, 185f, 72f},
            {-120f, -820f, 230f, 115f, 64f},
            {360f, 800f, 165f, 160f, 80f},
            {-760f, -740f, 135f, 135f, 92f},
            {150f, 380f, 120f, 120f, 70f},
    };

    public static class P {
        public int id;
        public String name = "";
        public int color;
        public boolean bot;
        public boolean alive;
        public boolean connected = true;
        public float x, y, facing;
        public float hp = 100f;
        public final Input in = new Input();
        public float inAge;
        public float fireCd;
        public int dmg, kills;
        public float deathT;
        public float poisonAcc;

        // bot 内部
        public float botT, botShieldT, botStrafe = 1f, botErr;
    }

    public static class B {
        public float x, y, vx, vy, life;
        public int owner;
        public boolean alive;
    }

    public final List<P> players = new ArrayList<>();
    public final List<B> bullets = new ArrayList<>();
    public int state = LOBBY;
    public int tick;
    public float time;
    public float countdown;
    public float cx, cy, radius = START_R;
    public int phaseIdx;
    public int phaseMode;      // 0 等待 1 收缩
    public float phaseLeft = PHASES[0][0];
    public float fromR = START_R, toR = START_R, fromCx, fromCy, toCx, toCy;

    // 每 tick 事件
    final List<float[]> events = new ArrayList<>();
    final int[] evK = new int[Proto.MAXE];
    final float[] evX = new float[Proto.MAXE];
    final float[] evY = new float[Proto.MAXE];
    final int[] evA = new int[Proto.MAXE];
    int evN;

    public World() {
        reset();
    }

    public void reset() {
        players.clear();
        bullets.clear();
        state = LOBBY;
        tick = 0;
        time = 0;
        countdown = 0;
        cx = cy = 0;
        radius = START_R;
        phaseIdx = 0;
        phaseMode = 0;
        phaseLeft = PHASES[0][0];
        fromR = toR = START_R;
        fromCx = fromCy = toCx = toCy = 0;
        evN = 0;
        events.clear();
    }

    public float dps() {
        int i = Math.min(phaseIdx, PHASES.length - 1);
        return PHASES[i][3];
    }

    public P addPlayer(int id, String name, boolean bot) {
        P p = new P();
        p.id = id;
        p.name = name == null || name.isEmpty() ? ("玩家" + id) : name;
        p.bot = bot;
        p.color = id % 8;
        p.alive = state == LOBBY;
        p.hp = 100f;
        players.add(p);
        return p;
    }

    public void removePlayer(int id) {
        for (int i = players.size() - 1; i >= 0; i--) {
            if (players.get(i).id == id) {
                P p = players.get(i);
                if (state == PLAYING && p.alive) {
                    p.alive = false;
                    p.deathT = time;
                }
                players.remove(i);
            }
        }
    }

    public P byId(int id) {
        for (P p : players) if (p.id == id) return p;
        return null;
    }

    public void startMatch() {
        if (players.isEmpty()) return;
        state = COUNTDOWN_S;
        countdown = COUNTDOWN;
        time = 0;
        tick = 0;
        cx = cy = 0;
        radius = START_R;
        phaseIdx = 0;
        phaseMode = 0;
        phaseLeft = PHASES[0][0];
        fromR = toR = START_R;
        fromCx = fromCy = toCx = toCy = 0;
        bullets.clear();
        evN = 0;
        int n = players.size();
        for (int i = 0; i < n; i++) {
            P p = players.get(i);
            p.alive = true;
            p.hp = 100f;
            p.dmg = 0;
            p.kills = 0;
            p.fireCd = 0;
            p.poisonAcc = 0;
            p.deathT = 0;
            p.in.clear();
            float a = (float) (Math.PI * 2 * i / n) + 0.3f;
            p.x = (float) Math.cos(a) * START_R * SPAWN_R;
            p.y = (float) Math.sin(a) * START_R * SPAWN_R;
            p.facing = a + (float) Math.PI;
            pushOutOfBox(p);
        }
    }

    void pushOutOfBox(P p) {
        for (float[] b : BOXES) {
            float bx0 = b[0] - b[2] / 2, bx1 = b[0] + b[2] / 2;
            float by0 = b[1] - b[3] / 2, by1 = b[1] + b[3] / 2;
            if (p.x > bx0 - PLAYER_R && p.x < bx1 + PLAYER_R && p.y > by0 - PLAYER_R && p.y < by1 + PLAYER_R) {
                float dl = Math.abs(p.x - (bx0 - PLAYER_R)), dr = Math.abs(bx1 + PLAYER_R - p.x);
                float du = Math.abs(p.y - (by0 - PLAYER_R)), dd = Math.abs(by1 + PLAYER_R - p.y);
                float m = Math.min(Math.min(dl, dr), Math.min(du, dd));
                if (m == dl) p.x = bx0 - PLAYER_R;
                else if (m == dr) p.x = bx1 + PLAYER_R;
                else if (m == du) p.y = by0 - PLAYER_R;
                else p.y = by1 + PLAYER_R;
            }
        }
    }

    public void update(float dt) {
        evN = 0;
        events.clear();
        if (state == COUNTDOWN_S) {
            countdown -= dt;
            if (countdown <= 0) {
                state = PLAYING;
                time = 0;
            }
            tick++;
            return;
        }
        if (state != PLAYING) return;
        time += dt;
        tick++;
        stepCircle(dt);
        for (P p : players) {
            if (!p.alive) continue;
            p.inAge += dt;
            if (p.inAge > 0.6f) p.in.clear();   // 断线/卡顿时不让状态粘住
            if (p.bot) botThink(p, dt);
            stepPlayer(p, dt);
        }
        separate();
        stepBullets(dt);
        applyPoison(dt);
        checkEnd();
    }

    // ---------- 毒圈 ----------
    void stepCircle(float dt) {
        if (phaseIdx >= PHASES.length) return;
        phaseLeft -= dt;
        float[] ph = PHASES[phaseIdx];
        if (phaseMode == 0) {
            if (phaseLeft <= 0) {
                phaseMode = 1;
                phaseLeft = ph[1];
                fromR = radius;
                toR = ph[2];
                fromCx = cx;
                fromCy = cy;
                float maxOff = Math.max(0f, (fromR - toR) * 0.75f);
                double a = Math.random() * Math.PI * 2;
                float d = (float) Math.sqrt(Math.random()) * maxOff;
                toCx = cx + (float) Math.cos(a) * d;
                toCy = cy + (float) Math.sin(a) * d;
            }
        } else {
            float k = 1f - Math.max(0f, phaseLeft) / ph[1];
            k = Math.max(0f, Math.min(1f, k));
            radius = fromR + (toR - fromR) * k;
            cx = fromCx + (toCx - fromCx) * k;
            cy = fromCy + (toCy - fromCy) * k;
            if (phaseLeft <= 0) {
                phaseIdx++;
                phaseMode = 0;
                if (phaseIdx < PHASES.length) {
                    phaseLeft = PHASES[phaseIdx][0];
                    radius = PHASES[phaseIdx - 1][2];
                    toR = radius;
                } else {
                    radius = toR;
                    phaseLeft = 0;
                }
            }
        }
    }

    // ---------- 玩家 ----------
    void stepPlayer(P p, float dt) {
        float mx = p.in.mx, my = p.in.my;
        float ml = (float) Math.sqrt(mx * mx + my * my);
        if (ml > 1f) { mx /= ml; my /= ml; ml = 1f; }
        boolean moving = ml > 0.08f;

        float ax = p.in.ax, ay = p.in.ay;
        float al = (float) Math.sqrt(ax * ax + ay * ay);
        boolean aiming = al > 0.18f;

        float want;
        if (aiming) want = (float) Math.atan2(ay, ax);
        else if (moving) want = (float) Math.atan2(my, mx);
        else want = p.facing;
        float turn = (aiming ? 16f : 11f) * dt;
        p.facing = turnToward(p.facing, want, turn);

        boolean shield = p.in.shield;

        float sp = shield ? SPEED_SHIELD : SPEED;
        float nx = p.x + mx * sp * dt;
        float ny = p.y + my * sp * dt;

        // 障碍物
        for (float[] b : BOXES) {
            float bx0 = b[0] - b[2] / 2 - PLAYER_R, bx1 = b[0] + b[2] / 2 + PLAYER_R;
            float by0 = b[1] - b[3] / 2 - PLAYER_R, by1 = b[1] + b[3] / 2 + PLAYER_R;
            if (nx > bx0 && nx < bx1 && ny > by0 && ny < by1) {
                float dl = nx - bx0, dr = bx1 - nx, du = ny - by0, dd = by1 - ny;
                float m = Math.min(Math.min(dl, dr), Math.min(du, dd));
                if (m == dl) nx = bx0;
                else if (m == dr) nx = bx1;
                else if (m == du) ny = by0;
                else ny = by1;
            }
        }
        p.x = Math.max(-HALF, Math.min(HALF, nx));
        p.y = Math.max(-HALF, Math.min(HALF, ny));

        // 射击
        p.fireCd -= dt;
        if (p.fireCd < 0) p.fireCd = 0;
        if (aiming && !shield && p.fireCd <= 0) {
            p.fireCd = FIRE_CD;
            B b = new B();
            float dx = (float) Math.cos(p.facing), dy = (float) Math.sin(p.facing);
            b.x = p.x + dx * (PLAYER_R + 10);
            b.y = p.y + dy * (PLAYER_R + 10);
            b.vx = dx * BULLET_SPEED;
            b.vy = dy * BULLET_SPEED;
            b.life = BULLET_LIFE;
            b.owner = p.id;
            b.alive = true;
            if (bullets.size() < Proto.MAXB) bullets.add(b);
        }
    }

    void separate() {
        int n = players.size();
        for (int i = 0; i < n; i++) {
            P a = players.get(i);
            if (!a.alive) continue;
            for (int j = i + 1; j < n; j++) {
                P b = players.get(j);
                if (!b.alive) continue;
                float dx = b.x - a.x, dy = b.y - a.y;
                float d2 = dx * dx + dy * dy;
                float min = PLAYER_R * 2f;
                if (d2 < min * min && d2 > 0.001f) {
                    float d = (float) Math.sqrt(d2);
                    float push = (min - d) * 0.5f;
                    float ux = dx / d, uy = dy / d;
                    a.x -= ux * push;
                    a.y -= uy * push;
                    b.x += ux * push;
                    b.y += uy * push;
                }
            }
        }
    }

    void stepBullets(float dt) {
        for (int i = bullets.size() - 1; i >= 0; i--) {
            B b = bullets.get(i);
            b.x += b.vx * dt;
            b.y += b.vy * dt;
            b.life -= dt;
            if (b.life <= 0 || Math.abs(b.x) > HALF || Math.abs(b.y) > HALF) {
                bullets.remove(i);
                continue;
            }
            boolean hitBox = false;
            for (float[] bx : BOXES) {
                if (Math.abs(b.x - bx[0]) < bx[2] / 2 + BULLET_R && Math.abs(b.y - bx[1]) < bx[3] / 2 + BULLET_R) {
                    hitBox = true;
                    break;
                }
            }
            if (hitBox) {
                addEvent(EV_HIT, b.x, b.y, -1);
                bullets.remove(i);
                continue;
            }
            boolean consumed = false;
            for (P p : players) {
                if (!p.alive || p.id == b.owner) continue;
                float dx = p.x - b.x, dy = p.y - b.y;
                float rr = PLAYER_R + BULLET_R;
                if (dx * dx + dy * dy > rr * rr) continue;
                consumed = true;
                // 正面格挡：子弹飞行方向 ≈ 与朝向相反
                boolean blocked = false;
                if (p.in.shield) {
                    float bl = (float) Math.sqrt(b.vx * b.vx + b.vy * b.vy);
                    if (bl > 0.001f) {
                        float dot = (b.vx / bl) * (float) Math.cos(p.facing) + (b.vy / bl) * (float) Math.sin(p.facing);
                        if (dot < -0.45f) blocked = true;
                    }
                }
                if (blocked) {
                    addEvent(EV_BLOCK, b.x, b.y, p.id);
                } else {
                    p.hp -= BULLET_DMG;
                    addEvent(EV_HIT, b.x, b.y, p.id);
                    P owner = byId(b.owner);
                    if (owner != null) owner.dmg += (int) BULLET_DMG;
                    if (p.hp <= 0) {
                        p.hp = 0;
                        p.alive = false;
                        p.deathT = time;
                        addEvent(EV_DEATH, p.x, p.y, p.id);
                        if (owner != null) owner.kills++;
                    }
                }
                break;
            }
            if (consumed) bullets.remove(i);
        }
    }

    void applyPoison(float dt) {
        for (P p : players) {
            if (!p.alive) continue;
            float dx = p.x - cx, dy = p.y - cy;
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d > radius) {
                p.hp -= dps() * dt;
                p.poisonAcc += dt;
                if (p.poisonAcc > 0.45f) {
                    p.poisonAcc = 0;
                    addEvent(EV_POISON, p.x, p.y, p.id);
                }
                if (p.hp <= 0) {
                    p.hp = 0;
                    p.alive = false;
                    p.deathT = time;
                    addEvent(EV_DEATH, p.x, p.y, p.id);
                }
            }
        }
    }

    int aliveCount() {
        int c = 0;
        for (P p : players) if (p.alive) c++;
        return c;
    }

    void checkEnd() {
        if (aliveCount() <= 1 || time > MATCH_MAX) {
            state = OVER;
        }
    }

    // ---------- BOT ----------
    void botThink(P p, float dt) {
        p.botT -= dt;
        p.botShieldT -= dt;
        if (p.botT <= 0) {
            p.botT = 0.12f + (float) Math.random() * 0.1f;
            p.botErr = (float) ((Math.random() - 0.5) * 0.34);
        }
        P tgt = null;
        float bd = 1e9f;
        for (P q : players) {
            if (q == p || !q.alive) continue;
            float d = dist(p.x, p.y, q.x, q.y);
            if (d < bd) { bd = d; tgt = q; }
        }
        float dxc = cx - p.x, dyc = cy - p.y;
        float dc = (float) Math.sqrt(dxc * dxc + dyc * dyc);
        boolean outside = dc > radius - 70;

        float mvx = 0, mvy = 0;
        if (outside) {
            float l = Math.max(1f, dc);
            mvx = dxc / l;
            mvy = dyc / l;
            if (tgt != null) {
                float dx = tgt.x - p.x, dy = tgt.y - p.y;
                float l2 = Math.max(1f, (float) Math.sqrt(dx * dx + dy * dy));
                mvx = mvx * 0.75f + dx / l2 * 0.25f;
                mvy = mvy * 0.75f + dy / l2 * 0.25f;
            }
        } else if (tgt != null) {
            float dx = tgt.x - p.x, dy = tgt.y - p.y;
            float l = Math.max(1f, (float) Math.sqrt(dx * dx + dy * dy));
            float ux = dx / l, uy = dy / l;
            if (bd > 520) { mvx = ux; mvy = uy; }
            else if (bd < 300) { mvx = -ux; mvy = -uy; }
            else {
                mvx = -uy * p.botStrafe;
                mvy = ux * p.botStrafe;
                if (Math.random() < dt * 0.7f) p.botStrafe = -p.botStrafe;
            }
        }
        p.in.mx = mvx;
        p.in.my = mvy;

        if (tgt != null) {
            float dx = tgt.x - p.x, dy = tgt.y - p.y;
            float l = Math.max(1f, (float) Math.sqrt(dx * dx + dy * dy));
            // 预判
            float lead = 0.12f;
            float px = tgt.x + (tgt.in.mx * SPEED * lead);
            float py = tgt.y + (tgt.in.my * SPEED * lead);
            float a = (float) Math.atan2(py - p.y, px - p.x) + p.botErr;
            if (bd < 560) {
                p.in.ax = (float) Math.cos(a);
                p.in.ay = (float) Math.sin(a);
            } else {
                p.in.ax = 0;
                p.in.ay = 0;
            }
        } else {
            p.in.ax = 0;
            p.in.ay = 0;
        }

        // 看有没有正对着自己的子弹
        boolean danger = false;
        for (B b : bullets) {
            if (b.owner == p.id) continue;
            float dx = p.x - b.x, dy = p.y - b.y;
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d > 420) continue;
            float bl = (float) Math.sqrt(b.vx * b.vx + b.vy * b.vy);
            if (bl < 1) continue;
            float dot = (b.vx / bl) * (dx / Math.max(1f, d)) + (b.vy / bl) * (dy / Math.max(1f, d));
            if (dot > 0.86f) { danger = true; break; }
        }
        if (danger && p.botShieldT <= 0 && Math.random() < 0.5f) p.botShieldT = 0.45f;
        p.in.shield = p.botShieldT > 0;
    }

    // ---------- 结算 ----------
    public List<Result> results() {
        List<Result> rs = new ArrayList<>();
        for (P p : players) {
            Result r = new Result();
            r.id = p.id;
            r.name = p.name;
            r.damage = p.dmg;
            r.kills = p.kills;
            r.color = p.color;
            r.survival = p.alive ? time : p.deathT;
            rs.add(r);
        }
        // 存活时间优先，其次伤害
        java.util.Collections.sort(rs, new java.util.Comparator<Result>() {
            @Override
            public int compare(Result a, Result b) {
                if (Math.abs(a.survival - b.survival) > 0.02f)
                    return a.survival > b.survival ? -1 : 1;
                if (a.damage != b.damage) return a.damage > b.damage ? -1 : 1;
                return 0;
            }
        });
        return rs;
    }

    // ---------- 快照 ----------
    public void buildSnap(Snap s) {
        s.tick = tick;
        s.state = state;
        s.countdown = Math.max(0f, countdown);
        s.time = time;
        s.cx = cx;
        s.cy = cy;
        s.radius = radius;
        s.phaseLeft = Math.max(0f, phaseLeft);
        s.phaseMode = phaseMode;
        s.dps = dps();
        s.n = Math.min(players.size(), Proto.MAXP);
        for (int i = 0; i < s.n; i++) {
            P p = players.get(i);
            s.id[i] = p.id;
            s.name[i] = p.name;
            s.px[i] = p.x;
            s.py[i] = p.y;
            s.facing[i] = p.facing;
            s.hp[i] = Math.max(0f, p.hp);
            s.alive[i] = p.alive;
            s.shield[i] = p.in.shield;
            s.dmg[i] = p.dmg;
            s.kills[i] = p.kills;
            s.color[i] = p.color;
        }
        s.nb = Math.min(bullets.size(), Proto.MAXB);
        for (int i = 0; i < s.nb; i++) {
            B b = bullets.get(i);
            s.bx[i] = b.x;
            s.by[i] = b.y;
            s.bvx[i] = b.vx;
            s.bvy[i] = b.vy;
            s.bowner[i] = (byte) b.owner;
        }
        s.ne = Math.min(evN, Proto.MAXE);
        for (int i = 0; i < s.ne; i++) {
            s.ek[i] = (byte) evK[i];
            s.ex[i] = evX[i];
            s.ey[i] = evY[i];
            s.ea[i] = (byte) evA[i];
        }
        s.recvAt = System.currentTimeMillis();
    }

    void addEvent(int k, float x, float y, int a) {
        if (evN >= Proto.MAXE) return;
        evK[evN] = k;
        evX[evN] = x;
        evY[evN] = y;
        evA[evN] = a;
        evN++;
    }

    static float dist(float x0, float y0, float x1, float y1) {
        float dx = x1 - x0, dy = y1 - y0;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    static float turnToward(float cur, float want, float maxStep) {
        float d = want - cur;
        while (d > Math.PI) d -= Math.PI * 2;
        while (d < -Math.PI) d += Math.PI * 2;
        if (d > maxStep) d = maxStep;
        if (d < -maxStep) d = -maxStep;
        return cur + d;
    }
}
