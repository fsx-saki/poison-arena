package com.fsx.poisonarena;

/** 纯逻辑回归测试：不启安卓，直接跑 World 模拟，验证新角色技能数值. */
public class RoleTest {
    static int fails;

    static void check(String name, boolean ok, String detail) {
        System.out.println((ok ? "[PASS] " : "[FAIL] ") + name + "  " + detail);
        if (!ok) fails++;
    }

    static World make(int wa, int wb) {
        World w = new World();
        w.addPlayer(1, "A", false);
        w.addPlayer(2, "B", false);
        w.startMatch();
        for (int i = 0; i < 400 && w.state != World.PLAYING; i++) w.update(0.0333f);
        // 全清成平地，排除随机墙/水干扰
        java.util.Arrays.fill(MapData.tile, (byte) MapData.T_FLOOR);
        MapData.rebuildPatches();
        w.byId(1).weapon = wa;
        w.byId(2).weapon = wb;
        w.byId(1).bot = false;
        w.byId(2).bot = false;
        w.byId(1).x = 0f;
        w.byId(1).y = 0f;
        w.byId(2).x = 120f;
        w.byId(2).y = 0f;
        w.byId(2).hp = 100f;
        w.byId(1).hp = 100f;
        w.byId(1).in.clear();
        w.byId(2).in.clear();
        w.byId(2).stun = 0f;
        w.byId(1).stunCd = 0f;
        return w;
    }

    /** A 朝右开火 holdSec，然后松手再跑 settleSec */
    static void shoot(World w, float holdSec, float settleSec) {
        World.P a = w.byId(1);
        a.facing = 0f;              // 已经面朝右边（对局里玩家早就把枪口转过去了）
        a.in.ax = 1f;
        a.in.ay = 0f;
        a.in.fire = true;
        int n = (int) (holdSec / 0.0333f);
        for (int i = 0; i < n; i++) {
            a.inAge = 0f;            // 模拟持续按键，别被 0.6s 超时清掉
            w.update(0.0333f);
        }
        a.in.fire = false;
        a.in.ax = 0f;
        a.in.ay = 0f;
        idle(w, settleSec);
    }

    static void idle(World w, float sec) {
        int n = (int) (sec / 0.0333f);
        for (int i = 0; i < n; i++) w.update(0.0333f);
    }

    /** 在 (x,y) 所在格子的右边放一面 3 格高的墙，返回墙的左边界世界坐标 */
    static float wallRightOf(World w, float x, float y) {
        int ti = MapData.tileIndex(x, y);
        int tx = ti % MapData.W, ty = ti / MapData.W;
        for (int k = -1; k <= 1; k++) {
            int row = ty + k;
            if (row < 0 || row >= MapData.H) continue;
            MapData.tile[row * MapData.W + tx + 1] = MapData.T_WALL;
        }
        return (tx + 1) * MapData.TILE - World.HALF;
    }

    static void wallTests() {
        // ---- 斜着贴墙走：要顺着墙滑，不能整个人钉住 ----
        World w = make(World.W_SNIPER, World.W_SNIPER);
        World.P p = w.byId(1);
        int ti = MapData.tileIndex(0f, 0f);
        int tx = ti % MapData.W, ty = ti / MapData.W;
        p.x = tx * MapData.TILE - World.HALF + MapData.TILE / 2f;
        p.y = ty * MapData.TILE - World.HALF + MapData.TILE / 2f;
        float wallX = wallRightOf(w, p.x, p.y);
        float y0 = p.y;
        for (int i = 0; i < 18; i++) {
            p.in.mx = 0.75f;          // 斜着顶墙（墙在正右方）
            p.in.my = -0.75f;
            p.inAge = 0f;
            w.update(0.0333f);
        }
        check("斜着贴墙能顺墙滑", y0 - p.y > 30f, "y " + y0 + " → " + p.y);
        check("贴墙没穿过去", p.x < wallX - (World.PLAYER_R - 3f) + 1f,
                "x=" + p.x + " 墙面=" + wallX);

        // ---- 被塞进墙里：下一帧直接弹出来 ----
        World w2 = make(World.W_SNIPER, World.W_SNIPER);
        World.P q = w2.byId(1);
        int ti2 = MapData.tileIndex(0f, 0f);
        int tx2 = ti2 % MapData.W, ty2 = ti2 / MapData.W;
        int wallIdx = (ty2 * MapData.W + tx2 + 1);
        MapData.tile[wallIdx] = MapData.T_WALL;
        MapData.tile[wallIdx - MapData.W] = MapData.T_WALL;
        MapData.tile[wallIdx + MapData.W] = MapData.T_WALL;
        q.x = (tx2 + 1) * MapData.TILE - World.HALF + MapData.TILE / 2f;
        q.y = ty2 * MapData.TILE - World.HALF + MapData.TILE / 2f;
        q.in.clear();
        w2.update(0.0333f);
        check("卡进墙里一帧弹出", w2.free(q.x, q.y),
                "x=" + q.x + " y=" + q.y);

        // ---- 正面顶墙：不穿墙，也不被弹飞 ----
        World w3 = make(World.W_SNIPER, World.W_SNIPER);
        World.P r = w3.byId(1);
        int ti3 = MapData.tileIndex(0f, 0f);
        int tx3 = ti3 % MapData.W, ty3 = ti3 / MapData.W;
        r.x = tx3 * MapData.TILE - World.HALF + MapData.TILE / 2f;
        r.y = ty3 * MapData.TILE - World.HALF + MapData.TILE / 2f;
        float wx = wallRightOf(w3, r.x, r.y);
        float x0 = r.x;
        for (int i = 0; i < 30; i++) {
            r.in.mx = 1f;
            r.in.my = 0f;
            r.inAge = 0f;
            w3.update(0.0333f);
        }
        check("正面顶墙不穿墙", r.x < wx - (World.PLAYER_R - 3f) + 1f,
                "x=" + r.x + " 墙面=" + wx);
        check("正面顶墙不乱飞", Math.abs(r.x - x0) < MapData.TILE,
                "位移 " + (r.x - x0));

        // ---- 位移技能允许穿墙：落点进了墙就就近弹出，位移够长远侧更近 ----
        World wf = make(World.W_SNIPER, World.W_SNIPER);
        World.P f = wf.byId(1);
        int tf = MapData.tileIndex(0f, 0f);
        int ftx = tf % MapData.W, fty = tf / MapData.W;
        f.x = ftx * MapData.TILE - World.HALF + MapData.TILE / 2f;
        f.y = fty * MapData.TILE - World.HALF + MapData.TILE / 2f;
        float fx0 = f.x;
        float wface = wallRightOf(wf, f.x, f.y);
        wf.byId(2).x = 900f; wf.byId(2).y = 900f;
        f.facing = 0f;
        f.summoner = World.SUM_FLASH;
        f.in.summoner = 1;
        wf.update(0.0333f);
        check("闪现能穿过一格墙", f.x > wface + MapData.TILE,
                "x " + fx0 + " → " + f.x + " 墙 " + wface + "~" + (wface + MapData.TILE));
        check("闪现落点不卡墙", wf.free(f.x, f.y), "x=" + f.x + " y=" + f.y);

        // ---- 滑铲同样能穿过去（整段滑完再弹出） ----
        World wd = make(World.W_PENGUIN, World.W_SNIPER);
        World.P dp = wd.byId(1);
        int td = MapData.tileIndex(0f, 0f);
        int dtx = td % MapData.W, dty = td / MapData.W;
        dp.x = dtx * MapData.TILE - World.HALF + MapData.TILE / 2f;
        dp.y = dty * MapData.TILE - World.HALF + MapData.TILE / 2f;
        float dx0 = dp.x;
        float dface = wallRightOf(wd, dp.x, dp.y);
        wd.byId(2).x = 1000f; wd.byId(2).y = 1000f;
        dp.dashVX = 760f; dp.dashVY = 0f;
        dp.dashMax = 0.22f; dp.dashT = 0.22f; dp.dashN = 0;
        dp.hitMask = 0;
        idle(wd, 0.5f);
        check("滑铲能穿过一格墙", dp.x > dface + MapData.TILE,
                "x " + dx0 + " → " + dp.x + " 墙 " + dface + "~" + (dface + MapData.TILE));
        check("滑铲落点不卡墙", wd.free(dp.x, dp.y), "x=" + dp.x + " y=" + dp.y);
    }

    public static void main(String[] a) {
        wallTests();
        World w;
        float before, dmg;

        // ---- 奶蛙：蓄力 0.7s 后朝正前方推出冲击波 ----
        w = make(World.W_FROG, World.W_SNIPER);
        w.byId(2).x = 200f;
        before = w.byId(2).hp;
        shoot(w, 0.7f, 0.9f);
        dmg = before - w.byId(2).hp;
        check("奶蛙冲击波命中", dmg > 24f && dmg < 36f, "掉了 " + dmg);
        check("奶蛙冲击波击退", w.byId(2).x > 240f, "靶子被推到 x=" + w.byId(2).x);
        check("冲击波打完就清掉", w.waves.isEmpty(), "waves=" + w.waves.size());

        // ---- 奶蛙：波是扇形，侧后方的人不吃伤害 ----
        w = make(World.W_FROG, World.W_SNIPER);
        w.byId(2).x = 150f;
        w.byId(2).y = 240f;         // 侧面 240，超出半宽
        before = w.byId(2).hp;
        shoot(w, 0.7f, 0.9f);
        check("奶蛙侧面不伤", Math.abs(before - w.byId(2).hp) < 0.01f,
                "只掉了 " + (before - w.byId(2).hp));

        w = make(World.W_FROG, World.W_SNIPER);
        w.byId(2).x = -200f;        // 身后
        before = w.byId(2).hp;
        shoot(w, 0.7f, 0.9f);
        check("奶蛙身后不伤", Math.abs(before - w.byId(2).hp) < 0.01f,
                "只掉了 " + (before - w.byId(2).hp));

        // ---- 奶蛙：射程外不伤（满蓄力最远 500） ----
        w = make(World.W_FROG, World.W_SNIPER);
        w.byId(2).x = 700f;
        before = w.byId(2).hp;
        shoot(w, 1.1f, 1.4f);
        check("奶蛙射程外无伤", Math.abs(before - w.byId(2).hp) < 0.01f,
                "只掉了 " + (before - w.byId(2).hp));

        // ---- 老牧师：叠 3 层引爆 34（圣光本身不打血） ----
        w = make(World.W_PRIEST, World.W_SNIPER);
        w.byId(2).x = 150f;
        before = w.byId(2).hp;
        for (int i = 0; i < 3; i++) shoot(w, 0.05f, 0.75f);
        dmg = before - w.byId(2).hp;
        check("牧师叠 3 层引爆", Math.abs(dmg - World.JUDGE_DMG) < 2f,
                "总掉血 " + dmg + "（三层印记才引爆，圣光本身 0 伤）");
        check("引爆后印记清零", w.byId(2).mark == 0, "mark=" + w.byId(2).mark);

        // ---- 老牧师：单发圣光不造成伤害，只叠印记 ----
        w = make(World.W_PRIEST, World.W_SNIPER);
        w.byId(2).x = 200f;
        before = w.byId(2).hp;
        shoot(w, 0.05f, 0.55f);
        check("圣光本身 0 伤", Math.abs(before - w.byId(2).hp) < 0.01f,
                "掉了 " + (before - w.byId(2).hp));
        check("圣光挂 1 层印记", w.byId(2).mark == 1, "mark=" + w.byId(2).mark);

        // ---- 老牧师：举盾也挡不住圣光（照常叠印记） ----
        w = make(World.W_PRIEST, World.W_SNIPER);
        w.byId(2).x = 200f;
        w.byId(2).in.shield = true;
        float hp0 = w.byId(2).hp;
        for (int i = 0; i < 3; i++) {
            w.byId(2).in.shield = true;
            shoot(w, 0.05f, 0.75f);
        }
        check("护盾挡不住圣光", Math.abs(hp0 - w.byId(2).hp - World.JUDGE_DMG) < 2f,
                "举盾照样被引爆，掉血 " + (hp0 - w.byId(2).hp));

        // ---- 老牧师：自己慢慢回血 ----
        w = make(World.W_PRIEST, World.W_SNIPER);
        w.byId(1).hp = 60f;
        idle(w, 3f);
        check("牧师回血", w.byId(1).hp > 65f, "hp=" + w.byId(1).hp);

        // ---- 老牧师：贴脸把敌人敲晕 ----
        w = make(World.W_PRIEST, World.W_SNIPER);
        w.byId(2).x = 60f;
        idle(w, 0.2f);
        check("牧师近身击晕", w.byId(2).stun > 0.5f, "stun=" + w.byId(2).stun);
        float sx = w.byId(2).x;
        w.byId(2).in.mx = 1f;
        idle(w, 0.4f);
        check("眩晕不能移动", Math.abs(w.byId(2).x - sx) < 0.6f,
                "位移 " + (w.byId(2).x - sx));

        w = make(World.W_SNIPER, World.W_SNIPER);
        w.byId(2).x = 600f;
        before = w.byId(2).hp;
        shoot(w, 1.05f, 0.5f);
        check("血鹰蓄满 1 秒打 75", Math.abs(before - w.byId(2).hp - 75f) < 1.5f,
                "掉血 " + (before - w.byId(2).hp));

        w = make(World.W_GRENADE, World.W_SNIPER);
        w.byId(2).x = 520f;      // 满力投掷落点 520
        before = w.byId(2).hp;
        shoot(w, 0.1f, 1.6f);
        check("榴弹手爆炸", before - w.byId(2).hp >= 14f, "掉血 " + (before - w.byId(2).hp));

        // ================= 草丛视野 =================
        // 两块互不相连的草：patch 0 在 x≈0 附近，patch 1 在 x≈640 附近
        World g = make(World.W_SNIPER, World.W_SNIPER);
        java.util.Arrays.fill(MapData.tile, (byte) MapData.T_FLOOR);
        for (int ty = MapData.H / 2; ty <= MapData.H / 2 + 2; ty++) {
            for (int tx = MapData.W / 2; tx <= MapData.W / 2 + 2; tx++) MapData.tile[ty * MapData.W + tx] = MapData.T_GRASS;
            for (int tx = MapData.W / 2 + 8; tx <= MapData.W / 2 + 10; tx++) MapData.tile[ty * MapData.W + tx] = MapData.T_GRASS;
        }
        MapData.rebuildPatches();
        World.P ga = g.byId(1), gb = g.byId(2);
        ga.x = 32f; ga.y = 32f;        // tile(24,24) 草块 0
        gb.x = 620f; gb.y = 32f;       // tile(33,24) 草块 1
        g.update(0.0333f);
        check("分块草丛：各自编号不同", ga.grassIdx >= 0 && gb.grassIdx >= 0
                && ga.grassIdx != gb.grassIdx, "A=" + ga.grassIdx + " B=" + gb.grassIdx);
        check("不同草丛互相看不见", !g.canSee(ga, gb) && !g.canSee(gb, ga),
                "A→B=" + g.canSee(ga, gb) + " B→A=" + g.canSee(gb, ga));

        gb.x = 96f; gb.y = 32f;        // 挪到同一块草
        g.update(0.0333f);
        check("同一草丛互相看得见", ga.grassIdx == gb.grassIdx
                && g.canSee(ga, gb) && g.canSee(gb, ga),
                "A=" + ga.grassIdx + " B=" + gb.grassIdx);

        gb.x = 900f; gb.y = 32f;       // 出草，站在空地上
        g.update(0.0333f);
        check("草里能看见草外", g.canSee(ga, gb), "A→B=" + g.canSee(ga, gb));
        check("草外看不见草里", !g.canSee(gb, ga), "B→A=" + g.canSee(gb, ga));

        gb.x = 620f; gb.y = 32f;       // 回自己那块草，互相看不见
        g.update(0.0333f);
        check("重回草丛后再次隐身", !g.canSee(ga, gb), "A→B=" + g.canSee(ga, gb));

        gb.facing = (float) Math.PI;   // 朝左开枪，对面草里有人
        gb.in.ax = -1f; gb.in.ay = 0f;
        gb.in.fire = true;
        for (int i = 0; i < 3; i++) { gb.inAge = 0f; g.update(0.0333f); }
        gb.in.fire = false; gb.in.ax = 0f; gb.in.ay = 0f;
        check("草丛里开枪但没打中不暴露", gb.revealT <= 0f && !g.canSee(ga, gb),
                "revealT=" + gb.revealT);
        idle(g, 0.6f);                // 子弹飞到对面，打中蹲草的 A
        check("打中人才暴露", gb.revealT > 0.3f, "revealT=" + gb.revealT);
        idle(g, 1.2f);
        check("暴露结束重新隐身", gb.revealT <= 0f && !g.canSee(ga, gb),
                "revealT=" + gb.revealT);

        // 奶蛙推波也会暴露自己（不是只有开枪才暴露）
        World g2 = make(World.W_FROG, World.W_SNIPER);
        java.util.Arrays.fill(MapData.tile, (byte) MapData.T_FLOOR);
        for (int ty = MapData.H / 2; ty <= MapData.H / 2 + 2; ty++)
            for (int tx = MapData.W / 2; tx <= MapData.W / 2 + 2; tx++) MapData.tile[ty * MapData.W + tx] = MapData.T_GRASS;
        MapData.rebuildPatches();
        World.P f1 = g2.byId(1), f2 = g2.byId(2);
        f1.x = 32f; f1.y = 32f;
        f2.x = 300f; f2.y = 32f;
        g2.update(0.0333f);
        f1.facing = 0f;
        f1.in.ax = 1f;
        f1.in.fire = true;
        for (int i = 0; i < 21; i++) { f1.inAge = 0f; g2.update(0.0333f); }
        f1.in.fire = false;
        f1.in.ax = 0f;
        idle(g2, 0.5f);              // 等冲击波推到目标身上
        check("奶蛙推波打中才暴露", f1.revealT > 0.4f, "revealT=" + f1.revealT);

        // ================= 梗角色 =================
        // ---- 酱板鸭：喷油穿人、低伤减速；技能起飞三秒 ----
        w = make(World.W_SAUCE, World.W_SNIPER);
        w.addPlayer(3, "C", false);
        World.P c3 = w.byId(3);
        c3.weapon = World.W_SNIPER;
        c3.bot = false;
        c3.x = 300f; c3.y = 0f; c3.hp = 100f;
        c3.alive = true; c3.reviveT = 0f; c3.respawnT = 0f;
        w.byId(2).x = 200f;
        before = w.byId(2).hp;
        float before3 = c3.hp;
        shoot(w, 0.2f, 0.4f);
        dmg = before - w.byId(2).hp;
        check("酱板鸭喷油命中", dmg > 3f && dmg < 8f, "掉了 " + dmg);
        check("油不被敌人挡住", before3 - c3.hp > 3f, "后面那个掉了 " + (before3 - c3.hp));
        check("油喷到会减速", w.byId(2).slowT > 1f, "slowT=" + w.byId(2).slowT);

        // 起飞：三秒，期间无视地形
        w = make(World.W_SAUCE, World.W_SNIPER);
        w.byId(1).skillCd = 0f;
        w.byId(1).in.skill = 1;
        idle(w, 0.1f);
        check("起飞三秒", w.byId(1).flyT > 2.5f, "flyT=" + w.byId(1).flyT);
        int wx = MapData.W / 2 + 2, wy = MapData.H / 2;
        for (int ty = wy - 3; ty <= wy + 3; ty++) MapData.tile[ty * MapData.W + wx] = MapData.T_WALL;
        MapData.rebuildPatches();
        w.byId(1).x = wx * MapData.TILE - World.HALF - 40f;
        w.byId(1).y = wy * MapData.TILE - World.HALF + 32f;
        float fxx = w.byId(1).x;
        w.byId(1).in.mx = 1f;
        w.byId(1).in.my = 0f;
        idle(w, 0.5f);
        check("起飞能穿墙", w.byId(1).x > fxx + 60f, "x " + fxx + " -> " + w.byId(1).x);

        // ---- 酱板鸭：第一次倒下能爬起来，第二次才真死 ----
        w = make(World.W_SNIPER, World.W_SAUCE);
        w.byId(2).hp = 5f;
        w.damage(w.byId(2), 20f, 1, w.byId(2).x, w.byId(2).y, false);
        check("酱板鸭第一次不死", w.byId(2).alive && w.byId(2).hp >= 20f,
                "hp=" + w.byId(2).hp + " alive=" + w.byId(2).alive);
        w.byId(2).reviveT = 0f;
        w.damage(w.byId(2), 40f, 1, w.byId(2).x, w.byId(2).y, false);
        check("第二次死透", !w.byId(2).alive, "alive=" + w.byId(2).alive);

        // ---- 蒜鸟：不打血，只缴械 ----
        w = make(World.W_GARLIC, World.W_SNIPER);
        w.byId(2).x = 160f;
        before = w.byId(2).hp;
        shoot(w, 0.2f, 0.5f);
        check("蒜鸟不掉血", Math.abs(before - w.byId(2).hp) < 0.5f, "掉了 " + (before - w.byId(2).hp));
        check("蒜鸟缴械 1 秒", w.byId(2).disarmT > 0.3f && w.byId(2).disarmT <= 1.05f,
                "disarmT=" + w.byId(2).disarmT);
        w.byId(2).disarmT = 2f;
        w.byId(2).in.fire = true;
        w.byId(2).in.ax = -1f;
        idle(w, 0.6f);
        check("缴械期间开不了枪", w.bullets.isEmpty(), "bullets=" + w.bullets.size());

        // ---- 大狗叫：扇形吼 + 连中三次变爆发 ----
        w = make(World.W_DOGE, World.W_SNIPER);
        w.byId(2).x = 120f;
        before = w.byId(2).hp;
        shoot(w, 0.2f, 0.4f);
        dmg = before - w.byId(2).hp;
        check("大狗叫扇面命中", dmg > 8.5f && dmg < 12f, "掉了 " + dmg);
        check("大狗叫吼完闪到敌人另一侧", w.byId(1).x > w.byId(2).x,
                "自己 x=" + w.byId(1).x + " 敌人 x=" + w.byId(2).x);
        check("大狗叫连击计数", w.byId(1).combo == 1, "combo=" + w.byId(1).combo);
        idle(w, 1.2f);
        w.byId(1).x = 0f;
        w.byId(1).y = 0f;
        w.byId(2).x = 120f;
        w.byId(2).y = 0f;
        w.byId(2).hp = 100f;
        w.byId(1).combo = 3;
        w.byId(1).comboT = 3f;
        before = w.byId(2).hp;
        shoot(w, 0.2f, 0.4f);
        dmg = before - w.byId(2).hp;
        check("第三声变爆发", dmg > 17f, "掉了 " + dmg);
        check("爆发后计数清零", w.byId(1).combo == 0, "combo=" + w.byId(1).combo);

        // ---- 鸽... 大狗叫背后的不受伤 ----
        w = make(World.W_DOGE, World.W_SNIPER);
        w.byId(2).x = -120f;
        before = w.byId(2).hp;
        shoot(w, 0.2f, 0.4f);
        check("身后不挨吼", Math.abs(before - w.byId(2).hp) < 0.5f,
                "掉了 " + (before - w.byId(2).hp));

        // ---- 哈基米：连哈三下解锁炸毛 ----
        w = make(World.W_HAJIMI, World.W_SNIPER);
        w.byId(2).x = 105f;
        shoot(w, 0.1f, 0.35f);
        check("哈气一下叠一层", w.byId(1).combo == 1, "combo=" + w.byId(1).combo);
        float hx = w.byId(1).x;
        check("哈完自己往后弹", hx < -8f, "x=" + hx);
        shoot(w, 0.1f, 0.35f);
        shoot(w, 0.1f, 0.35f);
        check("哈三下满层", w.byId(1).combo >= 3, "combo=" + w.byId(1).combo);
        w.byId(1).x = 0f;
        w.byId(2).x = 120f;
        w.byId(2).hp = 100f;
        before = w.byId(2).hp;
        shoot(w, 0.1f, 0.5f);
        dmg = before - w.byId(2).hp;
        check("第四下是炸毛", dmg > 14f, "掉了 " + dmg);
        check("炸毛后加速", w.byId(1).boostT > 0.5f, "boostT=" + w.byId(1).boostT);

        // ---- 叮咚鸡：鸣笛把草丛里的人照出来 ----
        w = make(World.W_PING, World.W_SNIPER);
        java.util.Arrays.fill(MapData.tile, (byte) MapData.T_FLOOR);
        for (int ty = MapData.H / 2; ty <= MapData.H / 2 + 2; ty++)
            for (int tx = MapData.W / 2 + 6; tx <= MapData.W / 2 + 8; tx++) MapData.tile[ty * MapData.W + tx] = MapData.T_GRASS;
        MapData.rebuildPatches();
        World.P p1 = w.byId(1), p2 = w.byId(2);
        p1.x = 0f; p1.y = 32f;
        p2.x = 200f; p2.y = 32f;
        p1.pingT = 0.05f;
        w.update(0.0333f);
        w.update(0.0333f);
        check("叮咚鸡鸣笛照草", p2.revealT > 0.8f && w.canSee(p1, p2),
                "revealT=" + p2.revealT);

        // ---- 坤坤：篮球撞墙弹回来还在飞 ----
        w = make(World.W_BALL, World.W_SNIPER);
        java.util.Arrays.fill(MapData.tile, (byte) MapData.T_FLOOR);
        int wx0 = MapData.W / 2 + 4;
        int wy0 = MapData.H / 2;
        for (int k = -2; k <= 2; k++) MapData.tile[(wy0 + k) * MapData.W + wx0] = MapData.T_WALL;
        MapData.rebuildPatches();
        w.byId(1).x = 0f; w.byId(1).y = 0f;
        w.byId(2).x = 0f; w.byId(2).y = 0f;
        shoot(w, 0.2f, 0.30f);
        boolean alive = false;
        for (World.B b : w.bullets) if (b.special == World.SP_BALL && b.bounce < 2) alive = true;
        check("篮球撞墙弹回", alive, "bullets=" + w.bullets.size());

        // ---- 咕咕嘎嘎：打它的人眼前一黑 ----
        w = make(World.W_SNIPER, World.W_PENGUIN);
        w.byId(2).x = 160f;
        shoot(w, 0.15f, 0.12f);
        check("咕咕嘎嘎反制致盲", w.byId(1).blindT > 0.2f, "blindT=" + w.byId(1).blindT);

        // ---- 咕咕嘎嘎：滑铲位移 + 撞人 ----
        w = make(World.W_PENGUIN, World.W_SNIPER);
        w.byId(2).x = 150f;
        before = w.byId(2).hp;
        float x0 = w.byId(1).x;
        shoot(w, 0.15f, 0.4f);
        check("滑铲位移", w.byId(1).x > x0 + 90f, "x=" + w.byId(1).x);
        check("滑铲撞人掉血", before - w.byId(2).hp > 5f, "掉了 " + (before - w.byId(2).hp));

        // ---- 大肥鱼：泡水里回血 ----
        w = make(World.W_FISH, World.W_SNIPER);
        java.util.Arrays.fill(MapData.tile, (byte) MapData.T_FLOOR);
        for (int ty = MapData.H / 2 - 2; ty <= MapData.H / 2 + 2; ty++)
            for (int tx = MapData.W / 2 - 2; tx <= MapData.W / 2 + 2; tx++) MapData.tile[ty * MapData.W + tx] = MapData.T_WATER;
        MapData.rebuildPatches();
        World.P fp = w.byId(1);
        fp.x = 32f; fp.y = 32f;
        fp.hp = 50f;
        idle(w, 1.2f);
        check("大肥鱼水里回血", fp.hp > 52f, "hp=" + fp.hp);

        // ---- 大肥鱼：近身咸鱼斩 ----
        w = make(World.W_FISH, World.W_SNIPER);
        w.byId(1).facing = 0f;
        w.byId(2).x = 100f;
        before = w.byId(2).hp;
        float cdAfterSlash;
        shoot(w, 0.25f, 0.0f);
        idle(w, 0.1f);
        cdAfterSlash = w.byId(1).fireCd;
        idle(w, 1.4f);
        dmg = before - w.byId(2).hp;
        check("大肥鱼咸鱼斩命中", dmg > 12f, "掉了 " + dmg);
        check("咸鱼斩后摇取消，只剩攻击间隔", cdAfterSlash > 0.1f && cdAfterSlash <= 0.9f,
                "fireCd=" + cdAfterSlash);

        // ---- 大肥鱼：背身斩不到 ----
        w = make(World.W_FISH, World.W_SNIPER);
        w.byId(1).facing = 0f;
        w.byId(2).x = -100f;
        before = w.byId(2).hp;
        shoot(w, 0.25f, 0.0f);
        idle(w, 1.2f);
        check("咸鱼斩打不到背后", Math.abs(before - w.byId(2).hp) < 0.5f,
                "掉了 " + (before - w.byId(2).hp));

        // ---- 大肥鱼：满血泡水攒临时血 ----
        w = make(World.W_FISH, World.W_SNIPER);
        java.util.Arrays.fill(MapData.tile, (byte) MapData.T_FLOOR);
        for (int ty = MapData.H / 2 - 2; ty <= MapData.H / 2 + 2; ty++)
            for (int tx = MapData.W / 2 - 2; tx <= MapData.W / 2 + 2; tx++) MapData.tile[ty * MapData.W + tx] = MapData.T_WATER;
        MapData.rebuildPatches();
        World.P fish = w.byId(1);
        fish.x = 32f; fish.y = 32f; fish.hp = 100f; fish.tempHp = 0f;
        idle(w, 1.0f);
        check("大肥鱼泡水攒临时血", fish.tempHp > 4f, "tempHp=" + fish.tempHp);
        float t0 = fish.tempHp;
        w.damage(fish, 10f, 2, fish.x, fish.y, false);
        check("临时血先被打掉", fish.tempHp < t0 && fish.hp > 95f,
                "tempHp=" + fish.tempHp + " hp=" + fish.hp);

        // ---- 咕咕嘎嘎：滑铲期间无敌 ----
        w = make(World.W_SNIPER, World.W_PENGUIN);
        World.P pg = w.byId(2);
        pg.dashT = 0.2f;
        float php = pg.hp;
        w.damage(pg, 30f, 1, pg.x, pg.y, false);
        check("滑铲中无敌", Math.abs(php - pg.hp) < 0.01f, "hp=" + pg.hp);

        // ================= 召唤师技能 =================
        // 盾：3 秒无敌
        w = make(World.W_SNIPER, World.W_SNIPER);
        World.P sa = w.byId(1);
        sa.summoner = World.SUM_SHIELD;
        sa.in.summoner = 1;
        w.update(0.0333f);
        check("盾进入无敌", sa.invulT > 2.5f, "invulT=" + sa.invulT);
        float hpBefore = sa.hp;
        w.damage(sa, 50f, 2, sa.x, sa.y, false);
        check("无敌期间不掉血", Math.abs(hpBefore - sa.hp) < 0.01f, "hp=" + sa.hp);
        check("盾有冷却", sa.sumCd > 14f, "sumCd=" + sa.sumCd);

        // 闪现：朝枪口方向瞬移约 260
        w = make(World.W_SNIPER, World.W_SNIPER);
        sa = w.byId(1);
        sa.facing = 0f;
        sa.x = 0f; sa.y = 0f; sa.summoner = World.SUM_FLASH;
        sa.in.summoner = 1;
        w.update(0.0333f);
        check("闪现往前 260", sa.x > 200f && sa.x < 300f, "x=" + sa.x);

        // 治疗：回 40
        w = make(World.W_SNIPER, World.W_SNIPER);
        sa = w.byId(1);
        sa.hp = 40f; sa.summoner = World.SUM_HEAL;
        sa.in.summoner = 1;
        w.update(0.0333f);
        check("治疗回 40", sa.hp >= 78f, "hp=" + sa.hp);

        // 眩晕：周围敌人被晕
        w = make(World.W_SNIPER, World.W_SNIPER);
        sa = w.byId(1);
        w.byId(2).x = 100f; w.byId(2).y = 0f;
        sa.summoner = World.SUM_STUN;
        sa.in.summoner = 1;
        w.update(0.0333f);
        check("眩晕圈命中", w.byId(2).stun > 1f, "stun=" + w.byId(2).stun);

        // 冷却期间按不出来
        sa.sumCd = 5f;
        sa.in.summoner = 1;
        w.update(0.0333f);
        check("冷却中放不出", sa.sumCd > 4f, "sumCd=" + sa.sumCd);

        // ================= 角色技能 =================
        // 奶蛙：回血
        w = make(World.W_FROG, World.W_SNIPER);
        sa = w.byId(1);
        sa.hp = 50f;
        sa.in.skill = 1;
        w.update(0.0333f);
        check("奶蛙技能回血", sa.hp > 80f, "hp=" + sa.hp);

        // 大狗叫：技能直接爆发（不吃连击）
        w = make(World.W_DOGE, World.W_SNIPER);
        sa = w.byId(1);
        sa.facing = 0f;
        w.byId(2).x = 150f;
        float bhp = w.byId(2).hp;
        sa.in.skill = 1;
        w.update(0.0333f);
        w.update(0.0333f);
        check("大狗叫技能直接爆发", bhp - w.byId(2).hp > 20f,
                "掉了 " + (bhp - w.byId(2).hp));

        // 狙击：贯穿弹
        w = make(World.W_SNIPER, World.W_SNIPER);
        sa = w.byId(1);
        sa.in.skill = 1;
        w.update(0.0333f);
        boolean pierce = false;
        for (World.B b : w.bullets) if (b.pierce >= 3) pierce = true;
        check("狙击技能是贯穿弹", pierce, "bullets=" + w.bullets.size());

        // 叮咚鸡：长鸣照出远处敌人
        w = make(World.W_PING, World.W_SNIPER);
        sa = w.byId(1);
        w.byId(2).x = 300f;
        w.byId(2).y = 0f;
        sa.in.skill = 1;
        w.update(0.0333f);
        w.update(0.0333f);
        check("长鸣照出 300 外的人", w.byId(2).revealT > 1f, "revealT=" + w.byId(2).revealT);

        // ================= 训练营 =================
        World tw = new World();
        tw.addPlayer(1, "练习", false);
        tw.addPlayer(2, "机器人", true);
        tw.mode = World.MODE_TRAINING;
        tw.startMatch();
        for (int i = 0; i < 200 && tw.state != World.PLAYING; i++) tw.update(0.0333f);
        int dummies = 0, bots = 0;
        for (World.P q : tw.players) {
            if (q.dummy) dummies++;
            if (q.bot) bots++;
        }
        check("训练营只有一个木桩", dummies == 1, "dummies=" + dummies + " bots=" + bots);
        check("训练营没有机器人", bots == 0, "bots=" + bots);
        World.P dm = null;
        for (World.P q : tw.players) if (q.dummy) dm = q;
        check("木桩血量 300", dm != null && dm.hp >= 299f, "hp=" + (dm == null ? -1 : dm.hp));
        // 木桩打死后会原地复活
        if (dm != null) {
            tw.damage(dm, 400f, 1, dm.x, dm.y, false);
            check("木桩能被打倒", !dm.alive, "alive=" + dm.alive);
            for (int i = 0; i < 80; i++) tw.update(0.0333f);
            check("木桩原地复活", dm.alive && Math.abs(dm.x - 180f) < 1f,
                    "alive=" + dm.alive + " x=" + dm.x);
        }
        // 训练营不会因为时间/只剩一个人结束
        for (int i = 0; i < 200; i++) tw.update(0.0333f);
        check("训练营不会结束", tw.state == World.PLAYING, "state=" + tw.state);

        // ================= 技能库（数据驱动） =================
        int missing = 0;
        for (int i = 0; i < World.WEAPONS.length; i++) {
            Skill sk = Skills.of(i);
            if (sk == null || sk.role != i || sk.name == null || sk.name.isEmpty() || sk.cd <= 0f) missing++;
        }
        check(World.WEAPONS.length + " 个角色都配了技能数据", missing == 0, "missing=" + missing);

        boolean allCast = true;
        for (int i = 0; i < World.WEAPONS.length; i++) {
            World cw = make(i, World.W_SNIPER);
            World.P me = cw.byId(1);
            me.skillCd = 0f;
            me.in.skill = 1;
            cw.update(0.0333f);
            if (Math.abs(me.skillCd - Skills.of(i).cd) > 0.02f) {
                allCast = false;
                System.out.println("    cd mismatch role=" + i + " cd=" + me.skillCd);
            }
        }
        check("每个角色技能都能放、冷却取注册表", allCast, "");

        // 特效库：编号 / 大小打包往返
        check("特效打包往返", Fx.idOf(Fx.pack(Fx.WATER, 1.5f)) == Fx.WATER
                        && Math.abs(Fx.scaleOf(Fx.pack(Fx.WATER, 1.5f)) - 1.5f) < 0.01f,
                "packed=" + Fx.pack(Fx.WATER, 1.5f));
        check("技能都带特效编号", Skills.of(World.W_GRENADE).vfx == Fx.FIRE
                        && Skills.of(World.W_FISH).vfx == Fx.WATER
                        && Skills.of(World.W_DOGE).vfx == Fx.SHOCK,
                "");

        // 三连炮：三颗榴弹，落点错开
        w = make(World.W_GRENADE, World.W_SNIPER);
        w.byId(1).skillCd = 0f;
        w.byId(1).in.skill = 1;
        idle(w, 0.05f);
        check("三连炮三颗榴弹", w.lobs.size() == 3, "lobs=" + w.lobs.size());

        // 蒜雾：八发缴械弹
        w = make(World.W_GARLIC, World.W_SNIPER);
        w.byId(1).skillCd = 0f;
        w.byId(1).in.skill = 1;
        idle(w, 0.05f);
        int disarmBullets = 0;
        for (World.B b : w.bullets) if (b.special == World.SP_DISARM) disarmBullets++;
        check("蒜雾八方向缴械弹", disarmBullets == 8, "n=" + disarmBullets);

        // 长鸣：大范围显形 + 减速
        w = make(World.W_PING, World.W_SNIPER);
        w.byId(2).x = 300f;
        w.byId(2).revealT = 0f;
        w.byId(2).slowT = 0f;
        w.byId(1).skillCd = 0f;
        w.byId(1).in.skill = 1;
        idle(w, 0.05f);
        check("长鸣照出并减速", w.byId(2).revealT > 1f && w.byId(2).slowT > 1f,
                "reveal=" + w.byId(2).revealT + " slow=" + w.byId(2).slowT);

        // 审判：直接两层印记
        w = make(World.W_PRIEST, World.W_SNIPER);
        w.byId(2).x = 150f;
        w.byId(2).mark = 0;
        w.byId(1).skillCd = 0f;
        w.byId(1).in.skill = 1;
        idle(w, 0.05f);
        check("审判挂两层印记", w.byId(2).mark == 2, "mark=" + w.byId(2).mark);

        // 连滑：两段位移
        w = make(World.W_PENGUIN, World.W_SNIPER);
        w.byId(1).facing = 0f;
        w.byId(1).skillCd = 0f;
        w.byId(1).in.skill = 1;
        idle(w, 0.05f);
        check("连滑第一段起步", w.byId(1).dashT > 0f && w.byId(1).dashN == 1,
                "dashT=" + w.byId(1).dashT + " dashN=" + w.byId(1).dashN);
        float dashX0 = w.byId(1).x;
        idle(w, 0.5f);
        check("连滑接上第二段", w.byId(1).dashT > 0f && w.byId(1).x > dashX0 + 100f,
                "x=" + w.byId(1).x + " dashT=" + w.byId(1).dashT);

        // 跃水：位移 + 回血
        w = make(World.W_FISH, World.W_SNIPER);
        w.byId(1).x = 0f;
        w.byId(1).facing = 0f;
        w.byId(1).hp = 50f;
        w.byId(1).skillCd = 0f;
        w.byId(1).in.skill = 1;
        idle(w, 0.05f);
        check("跃水向前位移并回血",
                w.byId(1).x > 180f && w.byId(1).hp > 60f,
                "x=" + w.byId(1).x + " hp=" + w.byId(1).hp);

        // 狂吠：无视连击直接爆发
        w = make(World.W_DOGE, World.W_SNIPER);
        w.byId(2).x = 150f;
        w.byId(1).facing = 0f;
        w.byId(1).combo = 0;
        before = w.byId(2).hp;
        w.byId(1).skillCd = 0f;
        w.byId(1).in.skill = 1;
        idle(w, 0.1f);
        check("狂吠无视连击直接爆发", before - w.byId(2).hp >= 23f,
                "dmg=" + (before - w.byId(2).hp));

        // 贯穿：一发穿三人
        w = make(World.W_SNIPER, World.W_SNIPER);
        w.byId(1).facing = 0f;
        w.addPlayer(3, "C", false);
        World.P c = w.byId(3);
        c.weapon = World.W_SNIPER;
        c.bot = false;
        c.x = 340f; c.y = 0f; c.hp = 100f;
        c.alive = true; c.reviveT = 0f; c.respawnT = 0f;
        w.byId(2).x = 200f;
        w.byId(1).skillCd = 0f;
        w.byId(1).in.skill = 1;
        idle(w, 0.5f);
        check("贯穿一发穿两人",
                w.byId(2).hp < 60f && c.hp < 60f,
                "hp2=" + w.byId(2).hp + " hp3=" + c.hp);

        // 机器人必须会用「弹速为 0」的那几个角色出手（v2.0.0 修过一个 bug：
        // 这些角色 range() 是 0，机器人被判定成永远够不着，整局不还手）
        float dmgSauce = botDamage(World.W_SAUCE, 40f);
        float dmgDoge = botDamage(World.W_DOGE, 40f);
        float dmgFish = botDamage(World.W_FISH, 40f);
        check("机器人会扔酱板鸭", dmgSauce > 0f, "dmg=" + dmgSauce);
        check("机器人会大狗叫", dmgDoge > 0f, "dmg=" + dmgDoge);
        check("机器人会咕咕嘎嘎滑铲", botDash(20f), "dash=yes");
        check("机器人会抡咸鱼", dmgFish > 0f, "dmg=" + dmgFish);

        // ---- 呼吸回血：脱战 2 秒后慢慢回 ----
        w = make(World.W_SNIPER, World.W_SNIPER);
        w.byId(1).hp = 50f;
        w.byId(1).hurtT = 0f;
        idle(w, 1.2f);
        check("脱战 1 秒还不回血", Math.abs(w.byId(1).hp - 50f) < 0.6f, "hp=" + w.byId(1).hp);
        idle(w, 2.2f);
        check("脱战 2 秒后开始回血", w.byId(1).hp > 52f, "hp=" + w.byId(1).hp);

        // ---- 滑铲撞人带晕 ----
        w = make(World.W_PENGUIN, World.W_SNIPER);
        w.byId(2).x = 200f;
        shoot(w, 0.2f, 0.2f);
        check("滑铲撞人带晕", w.byId(2).stun > 0.3f, "stun=" + w.byId(2).stun);

        // ---- 篮球掉进墙里不再无限反弹 ----
        w = make(World.W_BALL, World.W_SNIPER);
        w.byId(2).x = 900f;
        shoot(w, 0.1f, 0.1f);
        if (!w.bullets.isEmpty()) {
            int bx = MapData.W / 2 + 3, by = MapData.H / 2;
            MapData.tile[by * MapData.W + bx] = MapData.T_WALL;
            MapData.rebuildPatches();
            World.B bb = w.bullets.get(0);
            bb.x = bx * MapData.TILE - World.HALF + 32f;
            bb.y = by * MapData.TILE - World.HALF + 32f;
            bb.vx = 300f;
            bb.vy = 0f;
            idle(w, 0.2f);
        }
        check("篮球卡进墙里会消失", w.bullets.isEmpty(), "bullets=" + w.bullets.size());

        // ---- 平A小位移：大狗叫吼完朝摇杆方向压半步 ----
        w = make(World.W_DOGE, World.W_SNIPER);
        w.byId(2).x = 700f;
        World.P dp = w.byId(1);
        float dx0 = dp.x;
        dp.in.mx = 1f; dp.in.my = 0f;
        dp.in.ax = 1f; dp.in.ay = 0f; dp.in.fire = true;
        dp.inAge = 0f;
        w.update(0.0333f);
        dp.in.fire = false;          // 松手放吼，摇杆还推着
        dp.inAge = 0f;
        w.update(0.0333f);
        dp.in.mx = 0f; dp.in.my = 0f;
        idle(w, 0.2f);
        check("大狗叫吼完往前压", dp.x > dx0 + 30f, "x=" + dp.x);

        // ---- 普攻后摇已取消，只剩射击间隔 ----
        w = make(World.W_PING, World.W_SNIPER);
        w.byId(2).x = 400f;
        World.P rp = w.byId(1);
        rp.in.fire = true; rp.in.ax = 1f; rp.in.ay = 0f;
        rp.inAge = 0f;
        w.update(0.0333f);
        check("普攻没有后摇，只剩射击间隔", rp.fireCd > 0.5f && rp.fireCd <= 0.6f,
                "fireCd=" + rp.fireCd);
        rp.in.fire = false;

        // ---- 哈基米：0.5 秒内连续命中越哈越疼 ----
        w = make(World.W_HAJIMI, World.W_SNIPER);
        float[] hd = new float[3];
        for (int k = 0; k < 3; k++) {
            w.byId(1).x = 0f;
            w.byId(1).y = 0f;
            w.byId(2).x = 60f;
            w.byId(2).y = 0f;
            w.byId(2).hp = 100f;
            w.byId(2).slowT = 0f;
            float b4 = w.byId(2).hp;
            World.P h = w.byId(1);
            h.facing = 0f;
            h.in.fire = true; h.in.ax = 1f; h.in.ay = 0f;
            for (int i = 0; i < 6; i++) { h.inAge = 0f; w.update(0.0333f); }
            h.in.fire = false; h.in.ax = 0f; h.in.ay = 0f;
            for (int i = 0; i < 6; i++) { h.inAge = 0f; w.update(0.0333f); }
            hd[k] = b4 - w.byId(2).hp;
        }
        check("哈基米连中越打越疼", hd[0] > 3f && hd[1] > hd[0] && hd[2] > hd[1],
                "三下 " + hd[0] + " / " + hd[1] + " / " + hd[2]);

        // ---- 大狗叫：蓄得越久扇面越大 ----
        w = make(World.W_DOGE, World.W_SNIPER);
        w.byId(2).x = 300f;
        before = w.byId(2).hp;
        shoot(w, 0.05f, 0.4f);
        check("短按够不着远处", Math.abs(before - w.byId(2).hp) < 0.5f,
                "掉了 " + (before - w.byId(2).hp));
        idle(w, 1.2f);
        w.byId(2).x = 300f;
        before = w.byId(2).hp;
        shoot(w, 1.1f, 0.4f);
        check("蓄满扇面变大叫得到", before - w.byId(2).hp > 8f,
                "掉了 " + (before - w.byId(2).hp));

        // ---- 玩家单发：连着两次松手，两次都一定打得出去 ----
        w = make(World.W_SNIPER, World.W_SNIPER);
        w.byId(2).x = 700f;
        w.byId(2).hp = 300f;           // 血加厚一点，才分得清打了几发
        World.P snp = w.byId(1);
        snp.facing = 0f;
        for (int t = 0; t < 2; t++) {
            snp.in.fire = true; snp.in.ax = 1f; snp.in.ay = 0f;
            for (int i = 0; i < 32; i++) { snp.inAge = 0f; w.update(0.0333f); }  // 蓄满 1 秒
            snp.in.fire = false; snp.in.ax = 0f; snp.in.ay = 0f;
            snp.inAge = 0f;
            w.update(0.0333f);
            idle(w, 0.12f);          // 两次松手间隔远小于 1.35s 的射击间隔
        }
        idle(w, 0.8f);               // 等子弹飞到
        check("单发连着松手两次都能开火", 300f - w.byId(2).hp >= 140f,
                "总共掉了 " + (300f - w.byId(2).hp));

        // ---- 机器人不能靠这个漏洞无限连发 ----
        World bw = new World();
        bw.mode = World.MODE_POISON;
        bw.reset();
        bw.addPlayer(1, "BOT", true);
        bw.addPlayer(2, "STOP", false);
        bw.enterSelect();
        bw.byId(1).weapon = World.W_SNIPER;
        bw.byId(1).picked = true;
        bw.byId(2).weapon = World.W_SNIPER;
        bw.byId(2).picked = true;
        bw.startMatch();
        for (int i = 0; i < 300 && bw.state != World.PLAYING; i++) bw.update(0.0333f);
        java.util.Arrays.fill(MapData.tile, (byte) MapData.T_FLOOR);
        MapData.rebuildPatches();
        bw.byId(1).x = -90f; bw.byId(1).y = 0f;
        bw.byId(2).x = 90f; bw.byId(2).y = 0f;
        bw.byId(2).bot = false;
        bw.byId(2).in.clear();
        // 盯着 fireCd 的跳变来数「真的开了几枪」：每开一枪它会跳到 1.4 左右。
        // 如果机器人能靠连按绕过间隔，两次跳变之间会短得离谱。
        boolean botFired = false, tooFast = false;
        float prevCd = 0f, since = 99f;
        for (int i = 0; i < 300; i++) {
            bw.update(0.0333f);
            float cd = bw.byId(1).fireCd;
            if (cd - prevCd > 0.6f) {              // 这一帧刚开火
                if (botFired && since < 1.0f) tooFast = true;
                botFired = true;
                since = 0f;
            }
            prevCd = cd;
            since += 0.0333f;
        }
        check("机器人狙击会开火", botFired, "10 秒内开过枪=" + botFired);
        check("机器人狙击仍受射击间隔限制", botFired && !tooFast,
                tooFast ? "有两次开火间隔 < 1s" : "间隔正常");

        // ---- 边界限制框：人走到边上会被挡住，不会贴到地图最外沿 ----
        w = make(World.W_SNIPER, World.W_SNIPER);
        World.P ep = w.byId(1);
        ep.x = -World.FIELD + 20f;
        ep.y = 0f;
        ep.in.mx = -1f;
        ep.in.my = 0f;
        idle(w, 1.2f);
        check("走不出限制框", ep.x >= -World.FIELD + World.PLAYER_R - 1f,
                "x=" + ep.x + " 下限=" + (-World.FIELD + World.PLAYER_R));

        // ---- 叮咚鸡：命中召唤虚影，1 秒一只，最多 5 只，5 秒后散 ----
        w = make(World.W_PING, World.W_SNIPER);
        w.byId(2).x = 160f;
        w.byId(2).hp = 100f;
        shoot(w, 0.2f, 0.5f);
        check("叮咚鸡命中召唤虚影", w.phantoms.size() >= 1, "虚影=" + w.phantoms.size());
        int pn0 = w.phantoms.size();
        w.byId(1).phantomCd = 0.4f;
        w.summonPhantom(w.byId(1));
        check("虚影 0.5 秒冷却", w.phantoms.size() == pn0, "虚影=" + w.phantoms.size());
        idle(w, 0.55f);
        w.summonPhantom(w.byId(1));
        check("冷却好了能再召一只", w.phantoms.size() == pn0 + 1, "虚影=" + w.phantoms.size());

        // 虚影会自己打人
        w.byId(1).x = 0f;
        w.byId(1).y = 0f;
        w.byId(2).x = 160f;
        w.byId(2).y = 0f;
        w.byId(2).hp = 100f;
        w.byId(1).in.fire = false;
        w.byId(1).in.clear();
        idle(w, 1.6f);
        check("虚影会跟着一起普攻", w.byId(2).hp < 100f, "hp=" + w.byId(2).hp);

        // 长鸣：照到几个敌人就立刻多几只
        w = make(World.W_PING, World.W_SNIPER);
        World.P pgn = w.byId(1);
        pgn.x = 0f;
        pgn.y = 0f;
        w.byId(2).x = 200f;
        w.addPlayer(3, "C", false);
        World.P c4 = w.byId(3);
        c4.weapon = World.W_SNIPER;
        c4.bot = false;
        c4.x = -260f; c4.y = 0f; c4.hp = 100f;
        c4.alive = true; c4.reviveT = 0f; c4.respawnT = 0f;
        w.addPlayer(4, "D", false);
        World.P c5 = w.byId(4);
        c5.weapon = World.W_SNIPER;
        c5.bot = false;
        c5.x = 0f; c5.y = 300f; c5.hp = 100f;
        c5.alive = true; c5.reviveT = 0f; c5.respawnT = 0f;
        w.addPlayer(5, "E", false);
        World.P c6 = w.byId(5);
        c6.weapon = World.W_SNIPER;
        c6.bot = false;
        c6.x = 2000f; c6.y = 2000f; c6.hp = 100f;   // 太远，不算命中
        c6.alive = true; c6.reviveT = 0f; c6.respawnT = 0f;
        pgn.skillCd = 0f;
        pgn.in.skill = 1;
        idle(w, 0.15f);
        check("长鸣按命中人数召虚影", w.phantoms.size() == 3, "虚影=" + w.phantoms.size());

        // 上限 5 只
        for (int i = 0; i < 8; i++) {
            w.byId(1).phantomCd = 0f;
            w.summonPhantom(w.byId(1));
        }
        check("虚影最多 5 只", w.phantoms.size() <= 5, "虚影=" + w.phantoms.size());

        // 5 秒后自己消失
        w.byId(1).phantomCd = 999f;
        w.byId(2).hp = 100f;
        idle(w, 5.5f);
        check("虚影 5 秒后消失", w.phantoms.isEmpty(), "虚影=" + w.phantoms.size());

        // ---- 咕咕嘎嘎滑铲晕 1.5 秒 ----
        w = make(World.W_PENGUIN, World.W_SNIPER);
        w.byId(1).facing = 0f;
        w.byId(2).x = 150f;
        w.byId(1).in.fire = true;
        w.byId(1).in.ax = 1f;
        w.update(0.0333f);
        w.byId(1).in.fire = false;
        idle(w, 0.35f);
        check("滑铲晕眩 1.5 秒", w.byId(2).stun > 1.0f,
                "stun=" + w.byId(2).stun);

        System.out.println(fails == 0 ? "\n全部通过" : "\n失败 " + fails + " 项");
        System.exit(fails == 0 ? 0 : 1);
    }

    /** 8 个机器人全用同一个角色，站在一个很小的圈上（保证一开局就互相看见） */
    static World botWorld(int weapon) {
        World w = new World();
        w.mode = World.MODE_POISON;
        w.reset();
        for (int i = 0; i < 8; i++) w.addPlayer(i + 1, "B" + i, true);
        w.enterSelect();
        for (int i = 0; i < 8; i++) {
            World.P p = w.players.get(i);
            p.weapon = weapon;
            p.picked = true;
        }
        w.startMatch();
        for (int i = 0; i < 8; i++) {
            World.P p = w.players.get(i);
            float a = (float) (Math.PI * 2 * i / 8);
            p.x = (float) Math.cos(a) * 170f;
            p.y = (float) Math.sin(a) * 170f;
            p.hp = 100f;
            p.alive = true;
        }
        java.util.Arrays.fill(MapData.tile, (byte) MapData.T_FLOOR);
        MapData.rebuildPatches();
        return w;
    }

    /** 机器人互殴 sec 秒，返回合计伤害 */
    static float botDamage(int weapon, float sec) {
        World w = botWorld(weapon);
        int n = (int) (sec / 0.0333f);
        for (int i = 0; i < n; i++) w.update(0.0333f);
        float d = 0f;
        for (World.P p : w.players) d += p.dmg;
        return d;
    }

    /**
     * 咕咕嘎嘎的滑铲期间是无敌的，8 个同样的角色互撞时伤害天然会是 0，
     * 所以这里不测伤害，只测「机器人到底有没有按下滑铲」。
     */
    static boolean botDash(float sec) {
        World w = botWorld(World.W_PENGUIN);
        int n = (int) (sec / 0.0333f);
        for (int i = 0; i < n; i++) {
            w.update(0.0333f);
            for (World.P p : w.players) if (p.dashT > 0f) return true;
        }
        return false;
    }

}
