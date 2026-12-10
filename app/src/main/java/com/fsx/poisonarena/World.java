package com.fsx.poisonarena;

import java.util.ArrayList;
import java.util.List;

/**
 * 服务端权威模拟：移动 / 子弹 / 举盾格挡 / 毒圈收缩 / 结算.
 * 固定 30Hz 步进.
 */
public class World {
    public static final float HALF = MapData.worldHalf() * 1f;   // 地图半边长（与格子对齐）
    /** 边界内留出的「限制框」宽度：人在框里活动，框外只留给镜头看 */
    public static final float EDGE = 96f;
    /** 人可以走到的半边长（±FIELD） */
    public static final float FIELD = HALF - EDGE;
    public static final float START_R = 2000f;      // 初始毒圈半径（地图放大一倍，圈同比）
    public static final float PLAYER_R = 26f;
    public static final float SPEED = 250f;
    public static final float SPEED_SHIELD = 105f;
    // ---- 角色 / 武器（每个角色一套完全不同的打法）----
    public static final int W_SNIPER = 0, W_GRENADE = 1, W_FROG = 2, W_PRIEST = 3,
            W_SAUCE = 4, W_GARLIC = 5, W_DOGE = 6, W_HAJIMI = 7,
            W_PING = 8, W_BALL = 9, W_PENGUIN = 10, W_FISH = 11;

    /** 武器特殊行为 */
    public static final int SP_NONE = 0, SP_LOB = 1, SP_BURN = 2, SP_WAVE = 3, SP_MARK = 4,
            SP_SAUCE = 5, SP_DISARM = 6, SP_SHOUT = 7, SP_HISS = 8,
            SP_TWIN = 9, SP_BALL = 10, SP_DASH = 11, SP_FISH = 12, SP_SLASH = 13, SP_OIL = 14,
            SP_CHARGE = 15;   // 按住蓄力，松手打一发（血鹰）

    /** 角色立绘（drawable-nodpi 里的资源名），按角色 id 一一对应；null = 没有贴图，用几何画法。 */
    public static final String[] PIC = {
            "role_xueying", "role_zhadanbing", "meme_naiwa", null,
            "meme_jiangbanya", "meme_suanniao", "meme_dagou", "meme_hajimi",
            "meme_dingdongji", "meme_kunkun", "meme_gugugaga", "meme_dafeiyu"
    };

    /** 角色 id → 贴图下标；没有贴图的角色返回 -1。 */
    public static int memeIndex(int w) {
        int k = Math.abs(w) % WEAPONS.length;
        return PIC[k] == null ? -1 : k;
    }

    public static boolean isMeme(int w) {
        return memeIndex(w) >= 0;
    }

    /** 实拍方图（血鹰 / 炸弹兵）：图标画成方形，不做圆形裁切 */
    public static boolean isPhoto(int w) {
        int k = Math.abs(w) % WEAPONS.length;
        return k == W_SNIPER || k == W_GRENADE;
    }

    public static String memePic(int w) {
        int i = memeIndex(w);
        return i < 0 ? PIC[0] : PIC[i];
    }

    public static final class Weapon {
        public final String name;    // 显示名
        public final String desc;    // 一句话说明
        public final float cd;       // 射击间隔
        public final float dmg;      // 单发伤害（AoE 武器为爆炸伤害）
        public final float speed;    // 弹速
        public final float life;     // 存活秒数（= 射程）
        public final float r;        // 碰撞半径
        public final int pellets;    // 每次几发
        public final float spread;   // 多发之间的角间隔
        public final float aoeR;     // >0 = 范围效果半径（爆炸 / 大笑）
        public final int color;      // 弹体颜色
        public final boolean auto;   // true=按住连射, false=松手开火（单发）
        public final int pierce;     // 可额外穿透几个目标
        public final float knock;    // 命中击退距离
        public final int special;    // SP_*
        public final float windup;   // 施法前摇（秒）：起手到弹体离手
        public final float recover;  // 后摇（秒）：弹体离手到能再动/再打

        Weapon(String name, String desc, float cd, float dmg, float speed, float life,
               float r, int pellets, float spread, float aoeR, int color,
               boolean auto, int pierce, float knock, int special,
               float windup, float recover) {
            this.name = name;
            this.desc = desc;
            this.cd = cd;
            this.dmg = dmg;
            this.speed = speed;
            this.life = life;
            this.r = r;
            this.pellets = pellets;
            this.spread = spread;
            this.aoeR = aoeR;
            this.color = color;
            this.auto = auto;
            this.pierce = pierce;
            this.knock = knock;
            this.special = special;
            this.windup = windup;
            this.recover = recover;
        }

        /** 一次完整循环要多久（前摇 + 冷却） */
        public float cycle() { return cd + windup + recover; }

        public float range() { return speed * life; }
    }

    public static final Weapon[] WEAPONS = {
            // 血鹰：单发，松手开火，一发穿透两个人，射程最远，有瞄准线
            new Weapon("血鹰", "按住蓄力，松手打一发；蓄满 1 秒 75 伤、穿透两人", 1.35f, 75f, 1800f, 1.2f, 5f, 1, 0f, 0f,
                    0xFF80D8FF, false, 2, 0f, SP_CHARGE, 0.05f, 0f),
            // 炸弹兵：单发榴弹，曲线慢弹，命中炸一片；落点按摇杆幅度算，有预览
            new Weapon("炸弹兵", "拖得越远扔得越远，爆炸半径 110", 1.05f, 16f, 560f, 0.85f, 11f, 1, 0f, 115f,
                    0xFFA5D6A7, false, 0, 16f, SP_LOB, 0.10f, 0f),
            // 奶蛙：按住蓄力，松手朝一个方向推出一道冲击波
            new Weapon("奶蛙", "按住攒劲，松手朝枪口推一道波，16~29 伤", 1.28f, 20f, 0f, 0f, 0f, 1, 0f, 0f,
                    0xFFFFE066, false, 0, 0f, SP_WAVE, 0f, 0f),
            // 老牧师：圣光弹不造成伤害，只叠审判印记，3 层引爆；护盾挡不住光
            new Weapon("老牧师", "圣光不掉血，叠三层印记炸 34，盾挡不住", 0.50f, 0f, 640f, 0.82f, 9f, 1, 0f, 0f,
                    0xFFFFF59D, false, 0, 0f, SP_MARK, 0.06f, 0f),
            // ---- 梗角色 ----
            // 酱板鸭：按住像喷火器一样一直喷油，穿人、减速；技能起飞三秒无视地形
            new Weapon("酱板鸭", "按住一直喷油，穿人减速；技能起飞三秒", 0.09f, 3f, 800f, 0.34f, 9f, 1, 0f, 0f,
                    0xFFB0683C, true, 99, 0f, SP_OIL, 0.03f, 0f),
            // 蒜鸟：蒜头弹不打血，命中缴械一秒；身边敌人开枪变慢
            new Weapon("蒜鸟", "蒜头弹不打血，中了缴械一秒，身边人开枪变慢", 0.95f, 6f, 760f, 0.60f, 9f, 1, 0f, 0f,
                    0xFFB7DF6A, false, 0, 0f, SP_DISARM, 0.06f, 0f),
            // 大狗叫：按住蓄力，松手汪一声扇形，蓄得越久范围越大
            new Weapon("大狗叫", "按住蓄力，松手汪一声，越蓄范围越大", 0.95f, 9f, 0f, 0f, 0f, 1, 0f, 170f,
                    0xFFE0B060, false, 0, 70f, SP_SHOUT, 0f, 0f),
            // 哈基米：贴脸哈气，连续命中越哈越疼；哈三下解锁炸毛
            new Weapon("哈基米", "贴脸哈气 4 伤，连中越哈越疼", 0.32f, 4f, 900f, 0.16f, 10f, 1, 0f, 0f,
                    0xFFE8B26A, true, 0, 0f, SP_HISS, 0f, 0f),
            // 叮咚鸡：两发并排音波；每 6 秒鸣笛，草丛里的人也藏不住
            new Weapon("叮咚鸡", "两发并排音波各 5，每 6 秒鸣笛照出草丛", 0.55f, 5f, 700f, 0.46f, 9f, 2, 0f, 0f,
                    0xFFFFF0A0, true, 0, 0f, SP_TWIN, 0f, 0f),
            // 坤坤：扔篮球，撞墙反弹两次，越弹越疼
            new Weapon("坤坤", "扔篮球，撞墙反弹两次，越弹越疼", 0.70f, 12f, 520f, 1.55f, 13f, 1, 0f, 0f,
                    0xFFF2A03C, false, 0, 0f, SP_BALL, 0.06f, 0f),
            // 咕咕嘎嘎：滑铲过去撞人，撞到就晕，谁打它谁眼前一黑
            new Weapon("咕咕嘎嘎", "滑过去撞人 8 伤带眩晕，打它的人会眼前一黑", 1.20f, 8f, 0f, 0f, 0f, 1, 0f, 0f,
                    0xFF9FD8E8, false, 0, 40f, SP_DASH, 0.10f, 0f),
            // 大肥鱼：抡咸鱼近身斩；满血泡水里能攒临时血，血越厚越大只
            new Weapon("大肥鱼", "抡咸鱼近身斩；满血泡水攒临时血", 0.85f, 16f, 0f, 0f, 0f, 1, 0f, 0f,
                    0xFF7EA6E0, false, 0, 95f, SP_SLASH, 0.16f, 0f),
    };

    /** 召唤师技能：0 无敌盾 1 闪现 2 治疗 3 眩晕 */
    public static final int SUM_SHIELD = 0, SUM_FLASH = 1, SUM_HEAL = 2, SUM_STUN = 3;
    public static final String[] SUM_NAME = { "盾", "闪", "疗", "晕" };
    public static final String[] SUM_DESC = {
            "3 秒无敌，15 秒冷却",
            "朝枪口方向瞬移 260，20 秒冷却",
            "立刻回 40 血，25 秒冷却",
            "脚下 180 范围晕 1.2 秒，22 秒冷却"
    };
    public static final float[] SUM_CD = { 15f, 20f, 25f, 22f };

    /** 每个角色一个主动技能：数据都在 {@link Skills#ALL} 里，这里只是给 UI 用的视图 */
    public static final String[] SKILL_NAME = Skills.NAME;
    public static final String[] SKILL_DESC = Skills.DESC;
    public static final float[] SKILL_CD = Skills.CD;

    /** 奶蛙蓄力上限（秒） */
    public static final float CHARGE_MAX = 1.10f;
    /** 印记引爆伤害 */
    public static final float JUDGE_DMG = 34f;

    public static String weaponName(int w) {
        return WEAPONS[Math.abs(w) % WEAPONS.length].name;
    }
    public static final float SHIELD_ARC = 0.95f;   // 半个张角(rad) ≈ 54°，正面格挡范围
    public static final float MATCH_MAX = 150f;
    public static final float COUNTDOWN = 3.2f;
    public static final float SPAWN_R = 0.58f;

    public static final int LOBBY = 0, SELECT = 1, COUNTDOWN_S = 2, PLAYING = 3, OVER = 4;

    /** 玩法模式 */
    public static final int MODE_POISON = 0, MODE_DEATH = 1, MODE_TRAINING = 2, MODE_CAPTURE = 3;
    public static final String[] MODE_NAME = { "毒圈乱斗", "无限复活", "训练营", "据点争夺" };
    public static final String[] MODE_DESC = {
            "经典：毒圈收缩，活到最后",
            "死了 3 秒原地复活，150 秒内比击杀",
            "单人练枪：木桩、无限冷却、随时复活",
            "两队抢中心据点，先攒满 60 分"
    };

    public static final int EV_HIT = 1, EV_BLOCK = 2, EV_DEATH = 3, EV_POISON = 4, EV_BOOM = 5,
            EV_SHOUT = 6, EV_MARK = 7, EV_JUDGE = 8, EV_HEAL = 9, EV_BURN = 10, EV_STUN = 11,
            EV_WAVE = 12, EV_WAVE_HIT = 13, EV_SPLASH = 14, EV_DMG = 15, EV_ARC = 16,
            EV_KILL = 17, EV_HEALNUM = 18, EV_VFX = 19, EV_ATK = 20;  // 普攻/技能音效（a=角色 id）

    // 阶段：{等待秒, 收缩秒, 目标半径, 圈外DPS}
    static final float[][] PHASES = {
            {6f, 22f, 1560f, 1.5f},
            {10f, 19f, 1120f, 3f},
            {9f, 16f, 780f, 5f},
            {8f, 13f, 500f, 8f},
            {7f, 11f, 300f, 12f},
            {6f, 10f, 120f, 18f},
    };

    /** 榴弹：摇杆幅度决定落点距离，落点先警示再炸 */
    public static final float LOB_MIN = 220f, LOB_MAX = 520f;

    /** 草丛长度对速度无影响；水里减速 */
    public static final float WATER_MUL = 0.62f;
    public static final float REVEAL_T = 0.75f;   // 开枪后短暂暴露

    /** 呼吸回血：脱战 2 秒后每秒回 5 点，所有模式通用（木桩除外） */
    public static final float REGEN_DELAY = 2f, REGEN_RATE = 5f;

    /** 调试开关：草丛视野演示地图（adb 启动时 --ez grassdemo true 打开） */
    public static boolean demoGrass;

    public static class P {
        public int id;
        public String name = "";
        public int color;
        public int weapon;      // 角色/武器 id
        public boolean bot;
        public boolean dummy;      // 训练营木桩
        public boolean alive;
        public boolean connected = true;
        public float x, y, facing;
        public float hp = 100f;
        public final Input in = new Input();
        public float inAge;
        public float fireCd;
        public boolean firePrev;    // 上一帧是否按住（松手边沿）
        public int dmg, kills;
        public int capScore;        // 据点模式：自己站圈里攒的分
        public float capAcc;        // 攒分的小数余量
        public float deathT;
        public float poisonAcc;
        public float hurtT;          // 距上次挨打过了多久（呼吸回血用）
        public float flyT;           // 酱板鸭起飞剩余秒（无视地形 + 加速）
        public int hitStreak;        // 哈基米连续命中次数
        public float hitStreakT;     // 距上次命中的时间，>0.5s 断连

        // bot 内部
        public float botT, botShieldT, botStrafe = 1f, botErr;
        public float detourT, detourA;   // 卡住后沿切线绕一小段，别一直顶着墙
        // AI 状态机 + 寻路
        public int aiState;
        public float aiT;
        public float[] navPath;
        public int navIdx;
        public float navGoalX, navGoalY, navT;
        public int grassIdx = -1;   // 所在草丛
        public float revealT;       // 开枪暴露计时
        public float stun;          // 被击晕剩余秒
        public int mark;            // 老牧师印记层数 0~2（第 3 层引爆）
        public float healT;         // 牧师回血计时
        public float stunCd;        // 牧师击晕冷却
        public float markCd;        // 印记施加间隔（防止一次齐射瞬间叠满）
        public float castT;         // 前摇剩余
        public float castMax;       // 本次前摇总时长（客户端画进度圈）
        public int castSp;          // 正在蓄的是什么技能
        public float castAimX, castAimY;   // 起手那一刻的摇杆方向（松手后不再改）
        public float castFacing;           // 起手那一刻的朝向
        public float charge;        // 奶蛙蓄力时长
        // ---- 梗角色 ----
        public int combo;           // 哈基米连哈 / 大狗叫连吼
        public float comboT;        // 连段保留时间
        public boolean reviveUsed;  // 酱板鸭复活用过没
        public float reviveT;       // 复活后短暂无敌
        public float blindT;        // 眼前一黑（咕咕嘎嘎的反制）
        public float disarmT;       // 缴械（蒜鸟）
        public float slowT;         // 踩到酱汁/减速区
        public float boostT;        // 出水上岸的加速
        public float pingT;         // 叮咚鸡鸣笛计时
        public float phantomCd;     // 叮咚鸡虚影的召唤冷却（1 秒）
        public int summoner;        // 携带的召唤师技能
        public float sumCd;         // 召唤师技能冷却剩余
        public float invulT;        // 无敌盾剩余
        public float skillCd;       // 角色技能冷却
        public float tempHp;        // 大肥鱼的临时血（泡水攒）
        public float fishCalm;      // 挥砍/挨打后的攒血冷却
        public float swingT, swingMax, swingCharge;   // 咸鱼挥砍动画
        public float swingR, swingD, swingK;          // 这一刀的范围/伤害/击退
        public boolean swingHit;                       // 已经结算过伤害
        public float respawnT;      // 复活倒计时（非毒圈模式）
        public int team;            // 据点模式 0/1
        public float dashT;         // 滑铲剩余
        public float dashMax;       // 单段滑铲时长
        public int dashN;           // 还能续几段
        public float dashVX, dashVY;
        public int hitMask;         // 滑铲/吼 只打一次
        public boolean wasWet;
        public float chargeMax = CHARGE_MAX;
        public boolean ready;       // 大厅：已准备
        public boolean picked;      // 选人：已选好角色
        // bot 行为状态
        public float wanderX, wanderY, wanderT;
        public float lastSeenX, lastSeenY, lastSeenT;
        public float prevX, prevY, stuckT;
    }

    /** 范围特效（扇形/圆），存 0.35 秒，快照里直接下发给客户端 */
    public static class Arc {
        public float x, y, ang, radius, half, t;
    }

    /** 叮咚鸡命中后留下的虚影：跟着本体跑，一起普攻 */
    public static class Ph {
        public int owner;
        public float x, y;
        public float life;
        public float fireCd;
    }

    public static class B {
        public float x, y, vx, vy, life;
        public float r;         // 碰撞半径
        public float dmg;       // 命中伤害
        public float aoeR;      // >0 = 命中后爆炸
        public int owner;
        public int kind;        // 渲染用武器 id
        public int pierce;      // 剩余可穿透数
        public float knock;     // 击退
        public int hitMask;     // 已经打过的目标（避免穿透重复命中）
        public int special;     // SP_*
        public int bounce;      // 还能弹几次（坤坤的篮球）
        public boolean alive;
    }

    /** 奶蛙冲击波：沿一个方向推进的扇形波墙 */
    public static class Wv {
        public float x, y, ang;      // 起点 + 方向
        public float dist;           // 当前推进距离
        public float speed;          // 推进速度
        public float reach;          // 最远距离
        public float halfW;          // 波墙半宽（横向容差）
        public float dmg;
        public float knock;
        public int owner;
        public int hitMask;
        public float life;           // 用于客户端淡出
    }

    /** 燃烧地面（火焰法师） */
    public static class F {
        public float x, y, r, life, maxLife, tickAcc;
        public int owner;
        public int kind;        // 0=火 1=酱汁/气味（减速）
        public float slow;      // 减速区：移速乘数
    }

    public static class G {
        public float x0, y0, tx, ty, t, dur;
        public int owner;
        public float x, y, p;
        public float dmg, aoeR, slow;   // 落点伤害 / 半径 / 留下的减速秒数
        public int kind;                // 渲染用角色 id
        public int special;
    }

    public final List<P> players = new ArrayList<>();
    public final List<Arc> arcs = new ArrayList<>();
    public final List<B> bullets = new ArrayList<>();
    public final List<G> lobs = new ArrayList<>();
    /** 叮咚鸡的虚影（每只 5 秒，每人最多 5 只） */
    public final List<Ph> phantoms = new ArrayList<>();
    public static final int PH_MAX = 5;
    public static final float PH_LIFE = 5f, PH_CD = 0.5f;
    public final List<F> fires = new ArrayList<>();
    public final List<Wv> waves = new ArrayList<>();
    public int state = LOBBY;
    public int mode = MODE_POISON;
    public float zoneX, zoneY, zoneR = 340f;
    public int scoreA, scoreB;
    public float scorePulse;
    float scoreAccA, scoreAccB;      // 据点：按秒累计，避免 dt*10 四舍五入成 0
    public int tick;
    public float time;
    public float countdown;
    public float cx, cy, radius = START_R;
    public int phaseIdx;
    public int phaseMode;      // 0 等待 1 收缩
    public float phaseLeft = PHASES[0][0];
    public float fromR = START_R, toR = START_R, fromCx, fromCy, toCx, toCy;
    public int mapVer;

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
        arcs.clear();
        lobs.clear();
        fires.clear();
        waves.clear();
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
        generateMap();
    }

    // ---------- 随机方格地图 ----------
    /** 每局摇一张：2~4 片水域、9~13 块草丛、10~15 处障碍，全部落在格子上 */
    void generateMap() {
        java.util.Random r = new java.util.Random();
        byte[] t = new byte[MapData.W * MapData.H];

        // 水域：随机游走挖湖
        int lakes = 6 + r.nextInt(4);
        for (int i = 0; i < lakes; i++) {
            int x = 4 + r.nextInt(MapData.W - 8);
            int y = 4 + r.nextInt(MapData.H - 8);
            int n = 110 + r.nextInt(120);
            for (int k = 0; k < n; k++) {
                t[y * MapData.W + x] = MapData.T_WATER;
                int d = r.nextInt(4);
                x += d == 0 ? 1 : d == 1 ? -1 : 0;
                y += d == 2 ? 1 : d == 3 ? -1 : 0;
                x = Math.max(2, Math.min(MapData.W - 3, x));
                y = Math.max(2, Math.min(MapData.H - 3, y));
                if (r.nextInt(6) == 0) {
                    // 偶尔横向长一脚，别太像一条蛇
                    int dx = r.nextBoolean() ? 1 : -1;
                    for (int q = 0; q < 2; q++) {
                        int xx = Math.max(2, Math.min(MapData.W - 3, x + dx * (q + 1)));
                        t[y * MapData.W + xx] = MapData.T_WATER;
                    }
                }
            }
        }

        // 草丛：一块一块长出来
        int patches = 38 + r.nextInt(16);
        for (int i = 0; i < patches; i++) {
            int x = 2 + r.nextInt(MapData.W - 4);
            int y = 2 + r.nextInt(MapData.H - 4);
            int n = 16 + r.nextInt(34);
            for (int k = 0; k < n; k++) {
                int idx = y * MapData.W + x;
                if (t[idx] == MapData.T_FLOOR) t[idx] = MapData.T_GRASS;
                int d = r.nextInt(4);
                x += d == 0 ? 1 : d == 1 ? -1 : 0;
                y += d == 2 ? 1 : d == 3 ? -1 : 0;
                x = Math.max(2, Math.min(MapData.W - 3, x));
                y = Math.max(2, Math.min(MapData.H - 3, y));
            }
        }

        // 障碍：矩形块，周围留一格通道，不会把人卡死
        int walls = 44 + r.nextInt(18);
        int made = 0;
        for (int i = 0; i < walls * 30 && made < walls; i++) {
            int bw = 2 + r.nextInt(4);
            int bh = 2 + r.nextInt(3);
            int bx = 2 + r.nextInt(MapData.W - bw - 4);
            int by = 2 + r.nextInt(MapData.H - bh - 4);
            boolean ok = true;
            // 中央（据点圈 / 毒圈终点）留出空地，别把决赛圈变成迷宫
            float cxc = bx * MapData.TILE + bw * MapData.TILE * 0.5f - World.HALF;
            float cyc = by * MapData.TILE + bh * MapData.TILE * 0.5f - World.HALF;
            if (cxc * cxc + cyc * cyc < 430f * 430f) ok = false;
            for (int yy = by - 1; yy <= by + bh && ok; yy++) {
                for (int xx = bx - 1; xx <= bx + bw && ok; xx++) {
                    if (xx < 0 || yy < 0 || xx >= MapData.W || yy >= MapData.H) continue;
                    int ti = yy * MapData.W + xx;
                    if (t[ti] != MapData.T_FLOOR) ok = false;
                }
            }
            if (!ok) continue;
            for (int yy = by; yy < by + bh; yy++)
                for (int xx = bx; xx < bx + bw; xx++)
                    t[yy * MapData.W + xx] = MapData.T_WALL;
            made++;
        }

        MapData.tile = t;
        MapData.rebuildPatches();
        mapVer++;
        MapData.ver = mapVer;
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
        p.weapon = W_SNIPER;
        p.alive = state == LOBBY;
        p.hp = 100f;
        p.ready = bot;          // 机器人自动就绪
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

    // ---------- 大厅流程：准备 → 选人 → 开始 ----------
    public boolean allReady() {
        if (players.isEmpty()) return false;
        for (P p : players) if (!p.ready) return false;
        return true;
    }

    public boolean allPicked() {
        if (players.isEmpty()) return false;
        for (P p : players) if (!p.picked) return false;
        return true;
    }

    public int countReady() {
        int c = 0;
        for (P p : players) if (p.ready) c++;
        return c;
    }

    public int countPicked() {
        int c = 0;
        for (P p : players) if (p.picked) c++;
        return c;
    }

    /** 全员准备 → 进入选人；机器人立刻随机挑一个 */
    public void enterSelect() {
        state = SELECT;
        for (P p : players) {
            if (p.bot) {
                p.weapon = (int) (Math.random() * WEAPONS.length);
                p.picked = true;
            } else {
                p.picked = false;
            }
            p.ready = p.bot;      // 机器人不用点准备，直接算就绪
        }
    }

    /** 一局打完回到大厅：清准备/选人状态 */
    public void backToLobby() {
        state = LOBBY;
        // 回大厅就把上一局的比分/计时清掉，否则观战会看到大厅里挂着一个不动的旧比分
        scoreA = scoreB = 0;
        scoreAccA = scoreAccB = 0f;
        time = 0;
        for (P p : players) {
            p.ready = p.bot;
            p.picked = false;
            p.alive = true;
            p.hp = 100f;
            p.stun = 0;
            p.mark = 0;
            p.combo = 0;
            p.blindT = 0;
            p.disarmT = 0;
            p.slowT = 0;
            p.boostT = 0;
            p.dashT = 0;
            p.dashN = 0;
            p.reviveUsed = false;
            p.respawnT = 0f;
            p.capScore = 0;
            p.capAcc = 0f;
            p.reviveT = 0;
            p.invulT = 0;
            p.sumCd = 0;
            p.summoner = 0;
            p.wasWet = false;
            p.in.clear();
        }
        bullets.clear();
        arcs.clear();
        lobs.clear();
        fires.clear();
        waves.clear();
        time = 0;
        tick = 0;
        radius = START_R;
        cx = cy = 0;
        phaseIdx = 0;
        phaseMode = 0;
        phaseLeft = PHASES[0][0];
        fromR = toR = START_R;
    }

    public P byId(int id) {
        for (P p : players) if (p.id == id) return p;
        return null;
    }

    public void startMatch() {
        if (players.isEmpty()) return;
        state = COUNTDOWN_S;
        countdown = mode == MODE_TRAINING ? 1.2f : COUNTDOWN;
        time = 0;
        scoreA = scoreB = 0;
        scoreAccA = scoreAccB = 0f;
        zoneX = zoneY = 0;
        zoneR = 340f;
        tick = 0;
        cx = cy = 0;
        radius = START_R;
        phaseIdx = 0;
        phaseMode = 0;
        phaseLeft = PHASES[0][0];
        fromR = toR = START_R;
        fromCx = fromCy = toCx = toCy = 0;
        bullets.clear();
        arcs.clear();
        lobs.clear();
        fires.clear();
        waves.clear();
        evN = 0;
        generateMap();          // 每局换一张地图
        if (demoGrass) demoGrassMap();
        if (mode == MODE_TRAINING) {
            for (int i = players.size() - 1; i >= 0; i--)
                if (players.get(i).bot) players.remove(i);
            boolean has = false;
            for (P q : players) if (q.dummy) has = true;
            if (!has) {
                P d = new P();
                d.id = 90;
                d.name = "木桩";
                d.dummy = true;
                d.bot = false;
                d.color = 0xFF9E9E9E;
                d.weapon = W_SNIPER;
                players.add(d);
            }
        }
        int n = players.size();
        for (int i = 0; i < n; i++) {
            P p = players.get(i);
            p.alive = true;
            p.hp = p.dummy ? 300f : 100f;
            p.dmg = 0;
            p.kills = 0;
            p.capScore = 0;
            p.capAcc = 0f;
            p.team = i % 2;                 // 仅用于配色/出生点错开，不是分队
            p.respawnT = 0f;
            p.tempHp = 0f;
            p.fishCalm = 0f;
            p.swingT = 0f;
            p.swingCharge = 0f;
            p.swingHit = false;
            p.fireCd = 0;
            p.poisonAcc = 0;
            p.hurtT = 0f;
            p.deathT = 0;
            p.in.clear();
            p.revealT = 0;
            p.stun = 0;
            p.mark = 0;
            p.healT = 0;
            p.stunCd = 0;
            p.markCd = 0;
            p.castT = 0;
            p.castMax = 0;
            p.castSp = SP_NONE;
            p.castAimX = 0;
            p.castAimY = 0;
            p.castFacing = 0;
            p.charge = 0;
            p.firePrev = false;
            p.grassIdx = -1;
            p.wanderT = 0;
            p.lastSeenT = 0;
            p.stuckT = 0;
            p.prevX = p.x;
            p.prevY = p.y;
            p.aiState = AI_ROAM;
            p.aiT = 0f;
            p.navPath = null;
            p.navIdx = 0;
            p.navT = 0f;
            p.detourT = 0f;
            p.stuckT = 0f;
            if (p.bot && !p.picked) p.weapon = (int) (Math.random() * WEAPONS.length);
            p.picked = true;
            float a = (float) (Math.PI * 2 * i / n) + 0.3f;
            float sr = mode == MODE_CAPTURE ? 560f : START_R * SPAWN_R;
            p.x = (float) Math.cos(a) * sr;
            p.y = (float) Math.sin(a) * sr;
            if (mode == MODE_CAPTURE) {
                // 圈外的站位可能正好压在石头上，卡住的机器人整局都动不了
                for (int k = 0; k < 24 && !free(p.x, p.y); k++) {
                    a += 0.26f;
                    p.x = (float) Math.cos(a) * sr;
                    p.y = (float) Math.sin(a) * sr;
                }
            }
            p.facing = a + (float) Math.PI;
            pushOutOfBox(p);
        }
        if (demoGrass) demoGrassPlace();
    }

    /** 演示地图：中心一块 6x6 草，两个真人玩家一里一外，用来肉眼核对草丛视野 */
    void demoGrassMap() {
        java.util.Arrays.fill(MapData.tile, (byte) MapData.T_FLOOR);
        for (int ty = 21; ty <= 26; ty++)
            for (int tx = 21; tx <= 26; tx++)
                MapData.tile[ty * MapData.W + tx] = MapData.T_GRASS;
        MapData.rebuildPatches();
        // 去掉机器人，只留真人
        for (int i = players.size() - 1; i >= 0; i--)
            if (players.get(i).bot) players.remove(i);
    }

    /** 演示：一个在草里、一个在草外，相机刚好能同时看到两人 */
    void demoGrassPlace() {
        int n = players.size();
        if (n >= 1) {
            P a = players.get(0);
            a.x = 0f;
            a.y = 0f;            // 草里（tile 24,23）
            a.facing = -1.5708f;
        }
        if (n >= 2) {
            P b = players.get(1);
            b.x = 0f;
            b.y = 330f;          // 草外（草的下边界在 y=256）
            b.facing = 1.5708f;
        }
    }

    void pushOutOfBox(P p) {
        for (int pass = 0; pass < 2; pass++) {
            int ti = MapData.tileIndex(p.x, p.y);
            if (ti < 0) return;
            int ctx = ti % MapData.W, cty = ti / MapData.W;
            for (int y = cty - 1; y <= cty + 1; y++) {
                for (int x = ctx - 1; x <= ctx + 1; x++) {
                    if (x < 0 || y < 0 || x >= MapData.W || y >= MapData.H) continue;
                    if (MapData.tile[y * MapData.W + x] != MapData.T_WALL) continue;
                    float bx0 = x * MapData.TILE - HALF, bx1 = bx0 + MapData.TILE;
                    float by0 = y * MapData.TILE - HALF, by1 = by0 + MapData.TILE;
                    if (p.x > bx0 - PLAYER_R && p.x < bx1 + PLAYER_R
                            && p.y > by0 - PLAYER_R && p.y < by1 + PLAYER_R) {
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
        }
        p.x = Math.max(-FIELD + PLAYER_R, Math.min(FIELD - PLAYER_R, p.x));
        p.y = Math.max(-FIELD + PLAYER_R, Math.min(FIELD - PLAYER_R, p.y));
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
        for (int i = arcs.size() - 1; i >= 0; i--) {
            arcs.get(i).t += dt;
            if (arcs.get(i).t > 0.35f) arcs.remove(i);
        }
        if (mode == MODE_POISON) stepCircle(dt);
        else { radius = START_R; cx = 0; cy = 0; }
        scorePulse = Math.max(0f, scorePulse - dt);
        for (P p : players) {
            if (!p.alive && mode != MODE_POISON && p.respawnT > 0f) {
                p.respawnT -= dt;
                if (p.respawnT <= 0f) respawn(p);
                continue;
            }
            if (!p.alive) continue;
            p.inAge += dt;
            if (p.inAge > 0.6f) p.in.clear();   // 断线/卡顿时不让状态粘住
            if (p.dummy) { stepDummy(p, dt); continue; }
            if (p.bot) botThink(p, dt);
            stepPlayer(p, dt);
            stepSupport(p, dt);
        }
        if (mode == MODE_TRAINING) {
            for (P p : players) { p.skillCd = 0f; p.sumCd = 0f; p.hp = Math.min(100f, p.hp); }
        }
        separate();
        updatePhantoms(dt);
        stepBullets(dt);
        stepLobs(dt);
        stepFires(dt);
        stepWaves(dt);
        if (mode == MODE_POISON) applyPoison(dt);
        if (mode == MODE_CAPTURE) stepCapture(dt);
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
        p.blindT = Math.max(0f, p.blindT - dt);
        p.disarmT = Math.max(0f, p.disarmT - dt);
        p.slowT = Math.max(0f, p.slowT - dt);
        p.boostT = Math.max(0f, p.boostT - dt);
        p.reviveT = Math.max(0f, p.reviveT - dt);
        p.invulT = Math.max(0f, p.invulT - dt);
        p.sumCd = Math.max(0f, p.sumCd - dt);
        p.skillCd = Math.max(0f, p.skillCd - dt);
        if (p.swingT > 0f) {
            p.swingT = Math.max(0f, p.swingT - dt);
            if (!p.swingHit && p.swingT <= p.swingMax * 0.55f) {
                p.swingHit = true;
                applySlashHit(p);
            }
        }
        p.comboT = Math.max(0f, p.comboT - dt);
        if (p.comboT <= 0f && p.combo > 0) p.combo = 0;
        int wid = Math.abs(p.weapon) % WEAPONS.length;

        if (p.flyT > 0f) {
            p.flyT -= dt;
            if (p.flyT <= 0f) {
                p.flyT = 0f;
                if (!free(p.x, p.y)) unstuck(p);    // 落在墙里就挪到最近的空地
            }
        }
        if (p.stun > 0f) {
            p.stun = Math.max(0f, p.stun - dt);
            p.in.mx = 0;
            p.in.my = 0;
            p.in.shield = false;
            p.in.fire = false;
        p.grassIdx = MapData.patchAt(p.x, p.y);
            p.revealT = Math.max(0f, p.revealT - dt);
            p.markCd = Math.max(0f, p.markCd - dt);
            return;
        }

        boolean wet = MapData.inWater(p.x, p.y);
        // 大肥鱼：泡水里回血，刚从水里上岸会快一阵
        if (wid == W_FISH) {
            if (wet && p.hp < 100f) p.hp = Math.min(100f, p.hp + 3f * dt);
            boolean gain = wet && p.hp >= 99.5f && p.fishCalm <= 0f;
            if (gain) p.tempHp = Math.min(40f, p.tempHp + 8f * dt);
            else p.tempHp = Math.max(0f, p.tempHp - 2.5f * dt);
            p.fishCalm = Math.max(0f, p.fishCalm - dt);
            if (p.wasWet && !wet) p.boostT = 2f;
        }
        p.wasWet = wet;

        // 叮咚鸡：每 6 秒鸣一次笛，周围的对手就算蹲草丛也被照出来
        if (wid == W_PING) {
            p.pingT -= dt;
            if (p.pingT <= 0f) {
                p.pingT = 6f;
                addEvent(EV_SHOUT, p.x, p.y, p.id);
                for (P q : players) {
                    if (!q.alive || q.id == p.id) continue;
                    if (dist(q.x, q.y, p.x, p.y) < 420f) {
                        q.revealT = Math.max(q.revealT, 1.2f);
                        addEvent(EV_MARK, q.x, q.y, 9);
                    }
                }
            }
        }

        // 咕咕嘎嘎滑铲：这个期间只走直线，撞到人算一次
        if (p.dashT > 0f) {
            p.dashT -= dt;
            p.x = clampX(p.x + p.dashVX * dt);      // 滑铲是位移技能：直接推进，落点再弹出
            p.y = clampY(p.y + p.dashVY * dt);
            for (P q : players) {
                if (!q.alive || q.id == p.id) continue;
                if ((p.hitMask & (1 << (q.id & 31))) != 0) continue;
                if (dist(q.x, q.y, p.x, p.y) > PLAYER_R * 1.9f) continue;
                p.hitMask |= 1 << (q.id & 31);
                q.stun = Math.max(q.stun, 1.5f);       // 撞上就晕一下（1.5 秒）
                damage(q, WEAPONS[W_PENGUIN].dmg, p.id, p.x, p.y, false);
                knock(q, p.dashVX, p.dashVY, 45f);
                q.slowT = Math.max(q.slowT, 1.0f);
            }
            if (p.dashT <= 0f) {
                if (p.dashN > 0) {                   // 连滑：接上下一段
                    p.dashN--;
                    p.dashT = p.dashMax;
                    p.hitMask = 0;
                } else {
                    phaseLand(p, p.dashVX, p.dashVY); // 整段滑完，就近弹出（够远就已经穿墙了）
                }
            }
        p.grassIdx = MapData.patchAt(p.x, p.y);
            p.revealT = Math.max(0f, p.revealT - dt);
            p.markCd = Math.max(0f, p.markCd - dt);
            p.firePrev = p.in.fire;
            return;
        }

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
        if (p.castT > 0f) {
            p.facing = p.castFacing;
        } else if (aiming && p.in.aimSnap) {
            p.facing = want;
        } else {
            p.facing = turnToward(p.facing, want, turn);
        }

        boolean shield = p.in.shield;

        float sp = (shield ? SPEED_SHIELD : SPEED);
        sp *= (wet ? WATER_MUL : 1f);
        if (wid == W_HAJIMI) {
            sp *= 1.10f;                                  // 猫步
            if (p.grassIdx >= 0) sp *= 1.15f;              // 钻草更快
        }
        if (p.slowT > 0f) sp *= 0.62f;                      // 酱汁 / 气味
        if (p.boostT > 0f) sp *= 1.25f;                    // 上岸冲刺
        if (p.castT > 0f) sp *= 0.55f;
        if (p.charge > 0.15f) sp *= 0.7f;
        boolean flying = p.flyT > 0f;
        if (flying) sp *= 1.45f;                            // 起飞：又快又能穿墙
        float nx = p.x + mx * sp * dt;
        float ny = p.y + my * sp * dt;

        if (flying) {
            p.x = clampX(nx);
            p.y = clampY(ny);
        } else {
            slideMove(p, nx, ny);
        }

        // ---- 开火 / 施法 ----
        p.fireCd -= dt;
        if (p.fireCd < 0f) p.fireCd = 0f;
        Weapon w = WEAPONS[wid];
        boolean canFire = p.in.fire && !shield && p.disarmT <= 0f;

        if (p.castT > 0f) {
            p.castT -= dt;
            if (p.castT <= 0f) {
                p.castT = 0f;
                shoot(p, w);
            }
        }

        if (p.in.summoner == 1 && p.sumCd <= 0f) {
            castSummoner(p);
            p.in.summoner = 0;
        }
        if (p.in.skill == 1 && p.skillCd <= 0f) {
            castSkill(p, w);
            p.in.skill = 0;
        }

        if (w.special == SP_SHOUT) {
            if (canFire) {
                p.charge = Math.min(CHARGE_MAX, p.charge + dt);
            } else if (p.charge > 0.03f && (!p.bot || p.fireCd <= 0f)) {
                doShout(p, w, p.charge);
                p.charge = 0f;
            } else if (p.charge > 0f) {
                p.charge = Math.max(0f, p.charge - dt * 2.5f);
            }
        } else if (w.special == SP_SLASH) {
            if (canFire) {
                p.charge = Math.min(CHARGE_MAX, p.charge + dt);
            } else if (p.charge > 0.05f && (!p.bot || p.fireCd <= 0f)) {
                doSlash(p, w, Math.min(1f, p.charge / CHARGE_MAX));
                p.charge = 0f;
            } else if (p.charge > 0f) {
                p.charge = Math.max(0f, p.charge - dt * 2.5f);
            }
        } else if (w.special == SP_WAVE) {
            if (canFire) {
                p.charge = Math.min(CHARGE_MAX, p.charge + dt);
            } else if (p.charge > 0.03f && (!p.bot || p.fireCd <= 0f)) {
                releaseWave(p, w, p.charge);
                p.charge = 0f;
                p.fireCd = w.cd + w.recover;
            } else if (p.charge > 0f) {
                p.charge = Math.max(0f, p.charge - dt * 2.5f);
            }
        } else if (w.special == SP_CHARGE) {
            // 血鹰：按住蓄力，1 秒蓄满；松手打一发，伤害按蓄力比例 0~100%
            if (canFire) {
                p.charge = Math.min(1f, p.charge + dt);
            } else if (p.firePrev && (p.bot ? p.fireCd <= 0f : true)) {
                shoot(p, w);
                p.charge = 0f;
                p.fireCd = w.cd + w.recover;
            } else if (p.charge > 0f) {
                p.charge = Math.max(0f, p.charge - dt * 4f);
            }
        } else if (p.castT <= 0f
                && (p.bot || w.auto ? canFire : (canFire && !p.firePrev))  // 玩家单发：松手那一下必发
                && ((p.bot || w.auto) ? p.fireCd <= 0f : true)) {
            // 机器人一直按着开火，必须靠射击间隔控速，不能让它无限连发
            if (w.special == SP_DASH) {
                startDash(p, w);
            } else if (w.special == SP_HISS) {
                doHiss(p, w);
            } else if (w.windup > 0.01f) {
                p.castT = w.windup;
                p.castMax = w.windup;
                p.castSp = w.special;
                p.castAimX = p.in.ax;
                p.castAimY = p.in.ay;
                p.castFacing = p.facing;
                p.fireCd = (w.cd + w.recover + w.windup) * fireMul(p);
            } else {
                p.fireCd = (w.cd + w.recover) * fireMul(p);
                shoot(p, w);
            }
        }
        p.firePrev = p.in.fire;

        p.hitStreakT += dt;

        // 呼吸回血：脱战 2 秒后慢慢回（木桩不回）
        p.hurtT += dt;
        if (!p.dummy && p.hp > 0f && p.hp < 100f && p.hurtT > REGEN_DELAY) {
            p.hp = Math.min(100f, p.hp + REGEN_RATE * dt);
        }

        p.phantomCd = Math.max(0f, p.phantomCd - dt);
        p.grassIdx = MapData.patchAt(p.x, p.y);
        p.revealT = Math.max(0f, p.revealT - dt);
        p.markCd = Math.max(0f, p.markCd - dt);
    }

    /** 召唤师技能：盾 / 闪 / 疗 / 晕 */
    void castSummoner(P p) {
        int k = Math.abs(p.summoner) % 4;
        p.sumCd = SUM_CD[k];
        if (k == SUM_SHIELD) {
            p.invulT = 3f;
            addEvent(EV_HEAL, p.x, p.y, p.id);
            for (P q : players) if (q.alive && q.id == p.id) q.invulT = 3f;
        } else if (k == SUM_FLASH) {
            float ang = p.facing;
            addEvent(EV_WAVE, p.x, p.y, 70);
            // 瞬移到底，落点进了墙就就近弹出：位移够远就能穿过去
            float ux = (float) Math.cos(ang), uy = (float) Math.sin(ang);
            p.x = clampX(p.x + ux * 260f);
            p.y = clampY(p.y + uy * 260f);
            phaseLand(p, ux, uy);
            p.fireCd = 0f;            // 闪现取消后摇
            p.castT = 0f;
            addEvent(EV_WAVE, p.x, p.y, 90);
        } else if (k == SUM_HEAL) {
            p.hp = Math.min(100f, p.hp + 40f);
            addEvent(EV_HEAL, p.x, p.y, p.id);
            addEvent(EV_HEALNUM, p.x, p.y, 40);
        } else {
            addEvent(EV_STUN, p.x, p.y, 180);
            for (P q : players) {
                if (!q.alive || q.id == p.id) continue;
                if (dist(q.x, q.y, p.x, p.y) < 180f) q.stun = Math.max(q.stun, 1.2f);
            }
        }
    }

    /** 通用弹体生成 */
    B spawnBullet(P p, float ang, float speed, float life, float r, float dmg,
                  int kind, int special) {
        B b = new B();
        float dx = (float) Math.cos(ang), dy = (float) Math.sin(ang);
        b.x = p.x + dx * (PLAYER_R + 10);
        b.y = p.y + dy * (PLAYER_R + 10);
        b.vx = dx * speed;
        b.vy = dy * speed;
        b.life = life;
        b.r = r;
        b.dmg = dmg;
        b.kind = kind;
        b.special = special;
        b.owner = p.id;
        b.alive = true;
        if (bullets.size() < Proto.MAXB) bullets.add(b);
        return b;
    }

    /**
     * 角色主动技能：数值与形状来自 {@link Skills} 注册表，这里只是通用执行器。
     * 新技能优先靠数据表达；真的需要新机制再往 switch 里加一个 mode 分支。
     */
    void castSkill(P p, Weapon w) {
        int k = Math.abs(p.weapon) % WEAPONS.length;
        addEvent(EV_ATK, p.x, p.y, k);
        Skill s = Skills.of(k);
        p.skillCd = s.cd;
        p.castT = 0f;
        p.charge = 0f;
        if (s.recover > 0f) p.fireCd = Math.max(p.fireCd, s.recover);

        switch (s.mode) {
            case Skill.MODE_PROJECTILE: {
                int shots = Math.max(1, s.shots);
                boolean radial = s.shape == Skill.SHAPE_RADIAL;
                for (int i = 0; i < shots; i++) {
                    float ang = radial
                            ? p.facing + i * s.spread
                            : p.facing + (i - (shots - 1) / 2f) * s.spread;
                    B b = spawnBullet(p, ang, s.speed, s.life, s.radius, s.dmg, k, s.bulletSpecial);
                    b.pierce = s.pierce;
                    b.bounce = s.bounce;
                    b.knock = s.knock;
                }
                addEvent(EV_VFX, p.x, p.y, Fx.pack(s.vfx, 0.8f + shots * 0.05f));
                break;
            }
            case Skill.MODE_LOB: {
                int shots = Math.max(1, s.shots);
                for (int i = 0; i < shots; i++) {
                    float ang = p.facing + (i - (shots - 1) / 2f) * s.spread;
                    float dist = s.range + i * s.rangeStep;
                    G g = new G();
                    g.x0 = p.x; g.y0 = p.y;
                    g.tx = p.x + (float) Math.cos(ang) * dist;
                    g.ty = p.y + (float) Math.sin(ang) * dist;
                    g.dur = 0.7f + dist / 1800f;
                    g.owner = p.id;
                    g.x = g.x0; g.y = g.y0;
                    g.dmg = s.dmg;
                    g.aoeR = s.radius;
                    g.kind = k;
                    if (lobs.size() >= 12) lobs.remove(0);
                    lobs.add(g);
                }
                addEvent(EV_VFX, p.x, p.y, Fx.pack(s.vfx, 0.9f));
                break;
            }
            case Skill.MODE_ZONE: {
                for (int i = 0; i < Math.max(1, s.shots); i++) {
                    float d = s.range + i * s.rangeStep;
                    addZone(p.x + (float) Math.cos(p.facing) * d,
                            p.y + (float) Math.sin(p.facing) * d,
                            s.zoneR, s.zoneT, p.id, 0, 1f);
                }
                addEvent(EV_VFX, p.x, p.y, Fx.pack(s.vfx, 1.1f));
                break;
            }
            case Skill.MODE_AREA: {
                float cx = p.x, cy = p.y;
                boolean fan = s.shape == Skill.SHAPE_FAN;
                if (s.shape == Skill.SHAPE_POINT) {
                    cx += (float) Math.cos(p.facing) * s.range;
                    cy += (float) Math.sin(p.facing) * s.range;
                }
                hitArea(p, s, cx, cy, s.range, fan);
                addArc(cx, cy, fan ? (float) Math.toDegrees(p.facing) : 0f,
                        s.range, fan ? s.half : 180f);
                addEvent(EV_VFX, cx, cy, Fx.packForRadius(s.vfx, s.range));
                break;
            }
            case Skill.MODE_BLINK: {
                addEvent(EV_VFX, p.x, p.y, Fx.pack(Fx.TRACE, 0.8f));
                float ux = (float) Math.cos(p.facing), uy = (float) Math.sin(p.facing);
                p.x = clampX(p.x + ux * s.range);
                p.y = clampY(p.y + uy * s.range);
                phaseLand(p, ux, uy);
                float r = s.radius > 0f ? s.radius : s.range;
                hitArea(p, s, p.x, p.y, r, false);
                addArc(p.x, p.y, 0f, r, 180f);
                addEvent(EV_VFX, p.x, p.y, Fx.packForRadius(s.vfx, r));
                break;
            }
            case Skill.MODE_DASH: {
                p.dashMax = s.dashT;
                p.dashT = s.dashT;
                p.dashN = Math.max(0, s.shots - 1);
                p.dashVX = (float) Math.cos(p.facing) * s.speed;
                p.dashVY = (float) Math.sin(p.facing) * s.speed;
                p.hitMask = 0;
                addEvent(EV_VFX, p.x, p.y, Fx.pack(s.vfx, 1f));
                break;
            }
            default:
                break;
        }

        if (s.role == World.W_PING) {
            // 长鸣：照到几个敌人，就立刻多出几只虚影（不看冷却，仍受 5 只上限）
            int hitN = 0;
            for (P q : players) {
                if (!q.alive || q.id == p.id) continue;
                if (dist(q.x, q.y, p.x, p.y) <= s.range) hitN++;
            }
            for (int i = 0; i < hitN; i++) summonPhantom(p, true);
        }
        if (s.has(Skill.E_FLY)) {
            p.flyT = Math.max(p.flyT, s.flyT);
            p.stun = 0f;
            addEvent(EV_VFX, p.x, p.y, Fx.pack(Fx.STAR, 1.1f));
        }
        if (s.has(Skill.E_HEAL) && s.heal > 0f) {
            p.hp = Math.min(100f, p.hp + s.heal);
            addEvent(EV_HEAL, p.x, p.y, p.id);
            addEvent(EV_HEALNUM, p.x, p.y, Math.round(s.heal));
        }
        // MODE_ZONE 已经把区域铺在面前了，这里只补「以自己为中心留一片」的技能（鸭油）
        if (s.has(Skill.E_ZONE) && s.mode != Skill.MODE_ZONE) {
            addZone(p.x, p.y, s.zoneR, s.zoneT, p.id, s.zoneSlow < 1f ? 1 : 0, s.zoneSlow);
        }
    }

    /** 伤害 / 击退 / 减速 / 晕 / 缴械 / 印记 / 显形 / 打断，统一在这里结算 */
    void hitArea(P p, Skill s, float cx, float cy, float radius, boolean fan) {
        float cosA = (float) Math.cos(p.facing), sinA = (float) Math.sin(p.facing);
        float minDot = (float) Math.cos(Math.toRadians(s.half));
        for (P q : players) {
            if (!q.alive || q.id == p.id) continue;
            float dx = q.x - cx, dy = q.y - cy;
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d > radius + PLAYER_R) continue;
            if (fan && d > 1f) {
                float dot = (dx * cosA + dy * sinA) / d;
                if (dot < minDot) continue;
            }
            if (s.has(Skill.E_DMG) && s.dmg > 0f) damage(q, s.dmg, p.id, q.x, q.y, false);
            if (s.has(Skill.E_KNOCK) && s.knock > 0f) knock(q, dx, dy, s.knock);
            if (s.has(Skill.E_SLOW)) q.slowT = Math.max(q.slowT, s.slowT);
            if (s.has(Skill.E_STUN)) q.stun = Math.max(q.stun, s.stunT01 / 100f);
            if (s.has(Skill.E_DISARM)) q.disarmT = Math.max(q.disarmT, s.disarmT01 / 100f);
            if (s.has(Skill.E_MARK) && s.mark > 0) {
                q.mark = Math.min(2, q.mark + s.mark);
                q.markCd = 0.6f;
                addEvent(EV_MARK, q.x, q.y, 9);
            }
            if (s.has(Skill.E_REVEAL)) q.revealT = Math.max(q.revealT, s.revealT);
            if (s.has(Skill.E_INTERRUPT)) {
                q.castT = 0f;
                q.charge = 0f;
                q.fireCd = Math.max(q.fireCd, 0.30f);
            }
        }
    }

    /** 铺一块地面区域：kind 0 = 火（会合并），kind 1 = 减速酱 */
    void addZone(float x, float y, float r, float life, int ownerId, int kind, float slow) {
        F f = null;
        if (kind == 0) {
            for (F q : fires) {
                if (q.kind == 0 && dist(q.x, q.y, x, y) < q.r * 0.6f) { f = q; break; }
            }
        }
        if (f == null) {
            if (fires.size() >= 10) fires.remove(0);
            f = new F();
            f.x = x;
            f.y = y;
            fires.add(f);
        }
        f.r = r;
        f.maxLife = life;
        f.life = life;
        f.owner = ownerId;
        f.kind = kind;
        f.slow = slow;
        f.tickAcc = 0f;
        if (kind == 0) addEvent(EV_BURN, x, y, (int) r);
    }

    /** 蒜鸟的和平光环：打折的射速，敌人的冷却变长 */
    float fireMul(P p) {
        for (P q : players) {
            if (!q.alive || q.id == p.id) continue;
            if (Math.abs(q.weapon) % WEAPONS.length != W_GARLIC) continue;
            if (dist(q.x, q.y, p.x, p.y) < 240f) return 1.15f;
        }
        return 1f;
    }

    /** 大狗叫：正面扇形吼，连中三次下一声变爆发 */
    void doShout(P p, Weapon w, float charge) {
        addEvent(EV_ATK, p.x, p.y, Math.abs(p.weapon) % WEAPONS.length);
        float r = Math.max(0f, Math.min(1f, charge / CHARGE_MAX));
        boolean big = p.combo >= 3;
        if (big) p.combo = 0;
        // 蓄得越久，扇形越大（170 → 357），连击爆发那声固定 280
        float radius = (big ? 280f : w.aoeR) * (1f + 1.1f * r);
        float dmg = big ? 18f : w.dmg;
        float kb = big ? 220f : w.knock;
        p.fireCd = (big ? 1.15f : w.cd + w.recover) * fireMul(p);
        p.castMax = 0f;
        addEvent(big ? EV_JUDGE : EV_SHOUT, p.x, p.y, (int) radius);
        addArc(p.x, p.y, (float) Math.toDegrees(p.facing), radius, big ? 78f : 70f);
        boolean hitAny = false;
        P far = null;
        float farD = -1f;
        for (P q : players) {
            if (!q.alive || q.id == p.id) continue;
            float dx = q.x - p.x, dy = q.y - p.y;
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d > radius + PLAYER_R) continue;
            float dot = (dx * (float) Math.cos(p.facing) + dy * (float) Math.sin(p.facing)) / Math.max(1f, d);
            if (dot < -0.20f) continue;                  // 身后的不吼
            damage(q, dmg, p.id, q.x, q.y, false);
            knock(q, dx, dy, kb);
            q.castT = 0f;                                 // 打断前摇
            q.charge = 0f;
            q.fireCd = Math.max(q.fireCd, 0.30f);
            hitAny = true;
            if (d > farD) { farD = d; far = q; }          // 记最远的那个，吼完闪到它背后
        }
        if (hitAny && !big) {
            p.combo++;
            p.comboT = 3f;
        }
        if (!shoutWarp(p, far)) attackStep(p, 46f);       // 没吼到人才往前压半步
    }

    /**
     * 大狗叫的位移：闪到被吼中的敌人「另一侧」。
     * 选最远的那个，等于顺着扇面穿过去；落点卡墙就留在原地。
     */
    boolean shoutWarp(P p, P target) {
        if (target == null || !target.alive) return false;
        float dx = target.x - p.x, dy = target.y - p.y;
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        if (d < 0.01f) return false;
        float ux = dx / d, uy = dy / d;
        float gap = PLAYER_R * 2f + 16f;
        addEvent(EV_WAVE, p.x, p.y, 70);
        p.x = clampX(target.x + ux * gap);
        p.y = clampY(target.y + uy * gap);
        phaseLand(p, ux, uy);       // 闪到背后时允许穿墙，落点再就近弹出
        addEvent(EV_WAVE, p.x, p.y, 90);
        return true;
    }

    /** 哈基米：贴脸哈一口，自己往后弹；哈满三下下一口炸毛 */
    void doHiss(P p, Weapon w) {
        addEvent(EV_ATK, p.x, p.y, Math.abs(p.weapon) % WEAPONS.length);
        boolean puff = p.combo >= 3;
        if (puff) {
            p.combo = 0;
            p.boostT = 1.5f;
            p.fireCd = 0.55f;
            p.castMax = 0f;
            addEvent(EV_JUDGE, p.x, p.y, 200);
            addArc(p.x, p.y, 0f, 200f, 180f);
            for (P q : players) {
                if (!q.alive || q.id == p.id) continue;
                float dx = q.x - p.x, dy = q.y - p.y;
                if (dx * dx + dy * dy > 200f * 200f) continue;
                damage(q, 18f, p.id, q.x, q.y, false);
                knock(q, dx, dy, 140f);
            }
            return;
        }
        p.fireCd = w.cd;
        p.castMax = 0f;
        p.combo++;
        p.comboT = 1.6f;        // 哈三下之间不能停太久
        addArc(p.x, p.y, (float) Math.toDegrees(p.facing), 95f, 42f);
        for (int k = 0; k < w.pellets; k++) {
            float ang = p.facing + (k - (w.pellets - 1) / 2f) * w.spread;
            B b = new B();
            b.x = p.x + (float) Math.cos(ang) * (PLAYER_R + 8);
            b.y = p.y + (float) Math.sin(ang) * (PLAYER_R + 8);
            b.vx = (float) Math.cos(ang) * w.speed;
            b.vy = (float) Math.sin(ang) * w.speed;
            b.life = w.life;
            b.r = w.r;
            b.dmg = w.dmg;
            b.kind = W_HAJIMI;
            b.special = SP_HISS;
            b.owner = p.id;
            b.alive = true;
            if (bullets.size() < Proto.MAXB) bullets.add(b);
        }
        // 哈一下顺势朝摇杆方向挪一小步；没推摇杆就照旧往后弹
        if (!attackStep(p, 24f)) {
            p.x -= (float) Math.cos(p.facing) * 40f;
            p.y -= (float) Math.sin(p.facing) * 40f;
            p.x = Math.max(-FIELD + PLAYER_R, Math.min(FIELD - PLAYER_R, p.x));
            p.y = Math.max(-FIELD + PLAYER_R, Math.min(FIELD - PLAYER_R, p.y));
            pushOutOfBox(p);
        }
    }

    /** 大肥鱼：前方扇形咸鱼斩 */
    void doSlash(P p, Weapon w, float r) {
        attackStep(p, 38f);          // 抡的同时朝摇杆方向挪半步，够得着人
        p.fireCd = w.cd * fireMul(p);           // 后摇取消，只留挥砍后的攻击间隔
        p.castMax = 0f;
        p.fishCalm = 1.6f;
        p.swingMax = 0.32f + 0.10f * r;
        p.swingT = p.swingMax;
        p.swingCharge = r;
        p.swingR = 120f + 80f * r;
        p.swingD = w.dmg + 9f * r;
        p.swingK = w.knock * (1f + r);
        p.swingHit = false;
    }

    /** 咸鱼挥到中段，结算这一刀（伤害和挥砍动画对得上） */
    void applySlashHit(P p) {
        float radius = p.swingR;
        addArc(p.x, p.y, (float) Math.toDegrees(p.facing), radius, 62f);
        addEvent(EV_WAVE, p.x, p.y, (int) radius);
        for (P q : players) {
            if (!q.alive || q.id == p.id) continue;
            float dx = q.x - p.x, dy = q.y - p.y;
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d > radius + PLAYER_R) continue;
            float dot = (dx * (float) Math.cos(p.facing) + dy * (float) Math.sin(p.facing)) / Math.max(1f, d);
            if (dot < 0.30f) continue;                   // 前方约 ±72°
            damage(q, p.swingD, p.id, q.x, q.y, false);
            knock(q, dx, dy, p.swingK);
            q.castT = 0f;
            q.charge = 0f;
        }
    }

    /** 范围特效：角度 + 半径打包进一个 int 发给客户端 */
    void addArc(float x, float y, float deg, float radius, float halfDeg) {
        Arc a = new Arc();
        a.x = x; a.y = y;
        a.ang = deg; a.radius = radius; a.half = halfDeg;
        if (arcs.size() >= 10) arcs.remove(0);
        arcs.add(a);
    }

    /** 咕咕嘎嘎：朝枪口方向滑出去 */
    void startDash(P p, Weapon w) {
        addEvent(EV_ATK, p.x, p.y, Math.abs(p.weapon) % WEAPONS.length);
        p.dashT = 0.22f;
        p.dashVX = (float) Math.cos(p.facing) * 760f;
        p.dashVY = (float) Math.sin(p.facing) * 760f;
        p.hitMask = 0;
        p.fireCd = w.cd + w.recover;
        p.castMax = 0f;
        addEvent(EV_WAVE, p.x, p.y, 60);
    }

    /** 真正把弹体 / 榴弹发出去（前摇结束时调用，方向用当下的朝向） */
    void shoot(P p, Weapon w) {
        addEvent(EV_ATK, p.x, p.y, Math.abs(p.weapon) % WEAPONS.length);
        if (w.special == SP_SLASH) { doSlash(p, w, Math.min(1f, p.charge / CHARGE_MAX)); return; }
        boolean lob = w.special == SP_LOB || w.special == SP_SAUCE || w.special == SP_FISH;
        if (lob) {
            // 抛掷类：摇杆幅度决定落点，量化成 20 单位一档
            float ax = p.castAimX, ay = p.castAimY;
            float mag = (float) Math.sqrt(ax * ax + ay * ay);
            if (mag < 0.18f) mag = 0.62f;
            mag = Math.min(1f, mag);
            float minD = w.special == SP_SAUCE ? 80f : LOB_MIN;   // 酱板鸭可以贴脸扔
            float dist = minD + (LOB_MAX - minD) * mag;
            dist = Math.round(dist / 20f) * 20f;
            float ang = p.castFacing > -9f ? p.castFacing : p.facing;
            G g = new G();
            g.x0 = p.x;
            g.y0 = p.y;
            g.tx = p.x + (float) Math.cos(ang) * dist;
            g.ty = p.y + (float) Math.sin(ang) * dist;
            float ddx = g.tx - g.x0, ddy = g.ty - g.y0;
            float dd = (float) Math.sqrt(ddx * ddx + ddy * ddy);
            g.dur = 0.78f + dd / 1600f;
            g.owner = p.id;
            g.x = g.x0;
            g.y = g.y0;
            g.dmg = w.dmg;
            g.aoeR = w.aoeR;
            g.kind = Math.abs(p.weapon) % WEAPONS.length;
            g.special = w.special;
            g.slow = w.special == SP_SAUCE ? 3f : 0f;
            if (lobs.size() >= 12) lobs.remove(0);
            lobs.add(g);
            return;
        }
        // 叮咚鸡两发并排，不是散开
        boolean twin = w.special == SP_TWIN;
        float px = -(float) Math.sin(p.facing), py = (float) Math.cos(p.facing);
        for (int k = 0; k < w.pellets; k++) {
            float a = p.facing + (k - (w.pellets - 1) / 2f) * w.spread;
            float dx = (float) Math.cos(a), dy = (float) Math.sin(a);
            B b = new B();
            float off = twin ? (k == 0 ? -16f : 16f) : 0f;
            b.x = p.x + dx * (PLAYER_R + 10) + px * off;
            b.y = p.y + dy * (PLAYER_R + 10) + py * off;
            b.vx = dx * w.speed;
            b.vy = dy * w.speed;
            b.life = w.life;
            b.r = w.r;
            b.dmg = w.special == SP_CHARGE
                    ? w.dmg * Math.max(0f, Math.min(1f, p.charge)) : w.dmg;
            b.aoeR = w.aoeR;
            b.kind = Math.abs(p.weapon) % WEAPONS.length;
            b.pierce = w.pierce;
            b.knock = w.knock;
            b.special = w.special;
            b.owner = p.id;
            b.alive = true;
            if (w.special == SP_BALL) b.bounce = 2;
            if (bullets.size() < Proto.MAXB) bullets.add(b);
        }
    }

    /** 奶蛙松手：蓄力越久，波越远越宽越疼 */
    void releaseWave(P p, Weapon w, float charge) {
        addEvent(EV_ATK, p.x, p.y, Math.abs(p.weapon) % WEAPONS.length);
        float r = Math.max(0.22f, Math.min(1f, charge / CHARGE_MAX));
        Wv wv = new Wv();
        wv.x = p.x;
        wv.y = p.y;
        wv.ang = p.facing;
        wv.dist = 0f;
        wv.speed = 460f + 210f * r;
        wv.reach = 250f + 250f * r;
        wv.halfW = 38f + 34f * r;
        wv.dmg = 16f + 13f * r;
        wv.knock = 90f + 130f * r;
        wv.owner = p.id;
        wv.life = 0f;
        if (waves.size() >= 6) waves.remove(0);
        waves.add(wv);
        addEvent(EV_WAVE, p.x, p.y, (int) wv.reach);
    }

    /** 冲击波推进 + 命中判定（每个目标只吃一次） */
    void stepWaves(float dt) {
        for (int i = waves.size() - 1; i >= 0; i--) {
            Wv wv = waves.get(i);
            wv.dist += wv.speed * dt;
            wv.life += dt;
            float cx = (float) Math.cos(wv.ang), cy = (float) Math.sin(wv.ang);
            for (P q : players) {
                if (!q.alive || q.id == wv.owner) continue;
                if ((wv.hitMask & (1 << (q.id & 31))) != 0) continue;
                float dx = q.x - wv.x, dy = q.y - wv.y;
                float proj = dx * cx + dy * cy;
                if (proj < 0f) continue;      // 身后的不吃波
                if (proj > wv.dist) continue; // 波还没推到这里
                float lat = Math.abs(-dx * cy + dy * cx);
                if (lat > wv.halfW + PLAYER_R * 0.8f) continue;
                wv.hitMask |= 1 << (q.id & 31);
                damage(q, wv.dmg, wv.owner, q.x, q.y, false);
                if (wv.knock > 0f) knock(q, dx, dy, wv.knock);
                addEvent(EV_WAVE_HIT, q.x, q.y, wv.owner);
            }
            if (wv.dist >= wv.reach) waves.remove(i);
        }
    }

    /** 老牧师：持续自己回血 + 敌人贴脸就把他敲晕 */
    void stepSupport(P p, float dt) {
        Weapon w = WEAPONS[Math.abs(p.weapon) % WEAPONS.length];
        p.stunCd = Math.max(0f, p.stunCd - dt);
        if (w.special != SP_MARK) return;
        p.healT -= dt;
        if (p.healT <= 0f) {
            p.healT = 1.25f;
            if (p.hp < 100f) {
                p.hp = Math.min(100f, p.hp + 4f);
                addEvent(EV_HEAL, p.x, p.y, p.id);
            }
        }
        if (p.stunCd > 0f) return;
        for (P q : players) {
            if (!q.alive || q.id == p.id) continue;
            if (dist(p.x, p.y, q.x, q.y) < 132f) {
                q.stun = Math.max(q.stun, 0.8f);
                q.in.fire = false;
                p.stunCd = 5f;
                addEvent(EV_STUN, q.x, q.y, q.id);
                break;
            }
        }
    }

    /** 燃烧地面：每 0.4s 结算一次 */
    void stepFires(float dt) {
        for (int i = fires.size() - 1; i >= 0; i--) {
            F f = fires.get(i);
            f.life -= dt;
            f.tickAcc += dt;
            if (f.kind == 1) {
                // 酱汁 / 气味：站上去就变慢，不掉血
                for (P p : players) {
                    if (!p.alive) continue;
                    float dx = p.x - f.x, dy = p.y - f.y;
                    float rr = f.r + PLAYER_R * 0.3f;
                    if (dx * dx + dy * dy <= rr * rr) p.slowT = Math.max(p.slowT, 0.18f);
                }
            } else if (f.tickAcc >= 0.4f) {
                f.tickAcc -= 0.4f;
                for (P p : players) {
                    if (!p.alive || p.id == f.owner) continue;
                    float dx = p.x - f.x, dy = p.y - f.y;
                    float rr = f.r + PLAYER_R * 0.4f;
                    if (dx * dx + dy * dy > rr * rr) continue;
                    damage(p, 5f, f.owner, p.x, p.y, false);
                }
            }
            if (f.life <= 0f) fires.remove(i);
        }
    }

    void burnAt(float x, float y, int ownerId) {
        F f = null;
        for (F q : fires) {
            if (dist(q.x, q.y, x, y) < q.r * 0.6f) { f = q; break; }
        }
        if (f == null) {
            if (fires.size() >= 10) fires.remove(0);
            f = new F();
            f.r = 96f;
            f.maxLife = 2.4f;
            f.life = f.maxLife;
            f.x = x;
            f.y = y;
            f.owner = ownerId;
            fires.add(f);
        } else {
            f.life = f.maxLife;
        }
        addEvent(EV_BURN, x, y, (int) f.r);
    }

    /** 圆心能不能站在这里（四角 + 中心都不在墙里）；客户端本地预测也用这一份 */
    static boolean freeAt(float x, float y) {
        float r = PLAYER_R - 3f;
        return !MapData.solid(x - r, y - r) && !MapData.solid(x + r, y - r)
                && !MapData.solid(x - r, y + r) && !MapData.solid(x + r, y + r)
                && !MapData.solid(x, y);
    }

    boolean free(float x, float y) {
        return freeAt(x, y);
    }

    static float clampX(float x) {
        return Math.max(-FIELD + PLAYER_R, Math.min(FIELD - PLAYER_R, x));
    }

    static float clampY(float y) {
        return Math.max(-FIELD + PLAYER_R, Math.min(FIELD - PLAYER_R, y));
    }

    /**
     * 走位位移：分轴滑动 + 拐角辅助。
     * <p>
     * 以前只要「横着撞墙」就把纵向也一起取消，斜着贴墙走会整个人钉住；
     * 现在能走哪根轴就走哪根，两轴都堵时再沿垂直方向让半步绕开拐角，
     * 实在过不去才停（真被塞进墙里由 {@link #separate()} 末尾的检查弹出）。
     */
    boolean slideMove(P p, float nx, float ny) {
        float ox = p.x, oy = p.y;
        nx = clampX(nx);
        ny = clampY(ny);
        if (free(nx, ny)) {
            p.x = nx;
            p.y = ny;
            return true;
        }
        boolean okX = free(nx, p.y);
        boolean okY = free(p.x, ny);
        if (okX && okY) {
            // 斜着顶进内角：沿着位移大的那根轴滑过去
            if (Math.abs(nx - ox) >= Math.abs(ny - oy)) p.x = nx;
            else p.y = ny;
        } else if (okX) {
            p.x = nx;
        } else if (okY) {
            p.y = ny;
        } else {
            // 两轴都堵：贴着拐角时朝两边各让半步试试，能过就顺着滑进去
            float dx = nx - ox, dy = ny - oy;
            float l = (float) Math.sqrt(dx * dx + dy * dy);
            if (l > 0.001f) {
                float sx = -dy / l, sy = dx / l;        // 垂直方向
                for (float k = 2f; k <= 8f; k += 2f) {
                    float ax = clampX(nx + sx * k), ay = clampY(ny + sy * k);
                    if (free(ax, ay)) { p.x = ax; p.y = ay; return true; }
                    ax = clampX(nx - sx * k);
                    ay = clampY(ny - sy * k);
                    if (free(ax, ay)) { p.x = ax; p.y = ay; return true; }
                }
            }
        }
        return p.x != ox || p.y != oy;
    }

    /**
     * 位移技能（闪现 / 滑铲 / 闪身）的落点：允许位移直接踩进墙体，再“就近弹出”。
     *
     * 大多数位移一次跨得比一格墙还远，落点已经越过墙的中线，于是会从另一侧弹出来，
     * 长距离位移因此可以穿过墙体；只有位移刚好停在墙面附近时才会被推回原侧。
     * 找法：以落点为圆心一圈圈往外搜，第一个能站的位置就是“最近空地”，
     * 同距离时优先顺着位移方向（所以位移够长时自然从墙的另一侧出来）。
     */
    void phaseLand(P p, float ux, float uy) {
        if (free(p.x, p.y)) return;
        float l = (float) Math.sqrt(ux * ux + uy * uy);
        double start = l > 0.001f ? Math.atan2(uy, ux) : 0.0;   // 同距离时优先顺着位移方向出去
        for (float rr = 8f; rr <= 200f; rr += 8f) {
            int steps = 16 + (int) (rr / 8f) * 2;
            for (int i = 0; i < steps; i++) {
                double a = start + i * Math.PI * 2 / steps;
                float nx = clampX(p.x + (float) Math.cos(a) * rr);
                float ny = clampY(p.y + (float) Math.sin(a) * rr);
                if (free(nx, ny)) {
                    p.x = nx;
                    p.y = ny;
                    p.dashT = 0f;
                    return;
                }
            }
        }
        unstuck(p);
    }

    /** 平A时朝摇杆方向挪一小步；撞墙就沿墙滑，没推摇杆不动。返回是否真的挪了 */
    boolean attackStep(P p, float dist) {
        float mx = p.in.mx, my = p.in.my;
        float l = (float) Math.sqrt(mx * mx + my * my);
        if (l < 0.12f) return false;
        return slideMove(p, p.x + mx / l * dist, p.y + my / l * dist);
    }

    void separate() {
        if (mode == MODE_TRAINING) {
            for (int i = players.size() - 1; i >= 0; i--)
                if (players.get(i).bot) players.remove(i);
            boolean has = false;
            for (P q : players) if (q.dummy) has = true;
            if (!has) {
                P d = new P();
                d.id = 90;
                d.name = "木桩";
                d.dummy = true;
                d.bot = false;
                d.color = 0xFF9E9E9E;
                d.weapon = W_SNIPER;
                players.add(d);
            }
        }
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
                    // 挤开的时候也要避墙，不然两个人贴着墙互相顶就一起卡进去了
                    slideMove(a, a.x - ux * push, a.y - uy * push);
                    slideMove(b, b.x + ux * push, b.y + uy * push);
                }
            }
        }
        // 卡墙保护：被推开、滑铲、传送塞进墙里的，这一帧就弹到最近的空地
        // （起飞期间本来就允许穿墙，落地点由 flyT 结束时再纠正）
        for (int i = 0; i < n; i++) {
            P p = players.get(i);
            if (!p.alive || p.dummy || p.flyT > 0f || p.dashT > 0f) continue;
            if (!free(p.x, p.y)) unstuck(p);
        }
    }

    void stepBullets(float dt) {
        for (int i = bullets.size() - 1; i >= 0; i--) {
            B b = bullets.get(i);
            b.x += b.vx * dt;
            b.y += b.vy * dt;
            b.life -= dt;
            if (b.life <= 0 || Math.abs(b.x) > HALF || Math.abs(b.y) > HALF) {
                // 火球飞完射程也要在地上烧起来，不然远处打空就白扔
                if (b.special == SP_BURN) {
                    float bx = Math.max(-HALF + MapData.TILE, Math.min(HALF - MapData.TILE, b.x));
                    float by = Math.max(-HALF + MapData.TILE, Math.min(HALF - MapData.TILE, b.y));
                    burnAt(bx, by, b.owner);
                } else if (MapData.inWater(b.x, b.y)) {
                    addEvent(EV_SPLASH, b.x, b.y, -1);
                }
                bullets.remove(i);
                continue;
            }
            boolean hitBox = MapData.solid(b.x, b.y);
            if (hitBox) {
                if (b.special == SP_BALL && b.bounce > 0) {
                    // 篮球：撞墙弹回去，每弹一次更疼
                    float bx0 = b.x - b.vx * dt, by0 = b.y - b.vy * dt;
                    if (MapData.solid(bx0, by0)) {
                        // 上一帧就在墙里（贴边生成 / 高速穿进去）：别再弹了，直接消失
                        addEvent(EV_HIT, b.x, b.y, -1);
                        bullets.remove(i);
                        continue;
                    }
                    b.bounce--;
                    b.dmg *= 1.15f;
                    boolean hitX = MapData.solid(bx0, b.y);
                    boolean hitY = MapData.solid(b.x, by0);
                    if (hitX == hitY) { b.vx = -b.vx; b.vy = -b.vy; }
                    else if (hitX) b.vx = -b.vx;
                    else b.vy = -b.vy;
                    b.x = bx0;
                    b.y = by0;
                    b.hitMask = 0;
                    addEvent(EV_HIT, b.x, b.y, -1);
                    continue;
                }
                if (b.special == SP_LOB) explode(b);
                else if (b.special == SP_BURN) burnAt(b.x, b.y, b.owner);
                else addEvent(EV_HIT, b.x, b.y, -1);
                bullets.remove(i);
                continue;
            }
            if (b.special == SP_NONE || b.special == SP_MARK) {
                // 从水面飞过时冒水花（每颗子弹只报一次）
                if ((b.hitMask & (1 << 31)) == 0 && MapData.inWater(b.x, b.y)) {
                    b.hitMask |= 1 << 31;
                    addEvent(EV_SPLASH, b.x, b.y, -1);
                }
            }
            boolean consumed = false;
            for (P p : players) {
                if (!p.alive || p.id == b.owner) continue;
                float dx = p.x - b.x, dy = p.y - b.y;
                float rr = PLAYER_R + b.r;
                if (dx * dx + dy * dy > rr * rr) continue;
                if ((b.hitMask & (1 << (p.id & 31))) != 0) continue;
                consumed = true;
                // 正面格挡：子弹飞行方向 ≈ 与朝向相反
                boolean blocked = false;
                if (p.in.shield && b.special != SP_MARK) {
                    float bl = (float) Math.sqrt(b.vx * b.vx + b.vy * b.vy);
                    if (bl > 0.001f) {
                        float dot = (b.vx / bl) * (float) Math.cos(p.facing) + (b.vy / bl) * (float) Math.sin(p.facing);
                        if (dot < -0.45f) blocked = true;
                    }
                }
                if (blocked) {
                    addEvent(EV_BLOCK, b.x, b.y, p.id);
                } else if (b.special == SP_LOB) {
                    explode(b);
                } else if (b.special == SP_BURN) {
                    damage(p, b.dmg, b.owner, p.x, p.y, false);
                    burnAt(p.x, p.y, b.owner);
                } else if (b.special == SP_DISARM) {
                    // 蒜鸟：不掉血，只让他一秒开不了枪
                    p.disarmT = Math.max(p.disarmT, 1f);
                    p.castT = 0f;
                    addEvent(EV_STUN, p.x, p.y, p.id);
                } else if (b.special == SP_OIL) {
                    // 酱板鸭的油：伤害不高，但踩上就黏
                    damage(p, b.dmg, b.owner, b.x, b.y, false);
                    p.slowT = Math.max(p.slowT, 1.8f);
                    addEvent(EV_STUN, p.x, p.y, p.id);
                    b.hitMask |= 1 << (p.id & 31);
                    consumed = false;              // 穿人不减速地继续飞
                    continue;
                } else if (b.special == SP_HISS) {
                    // 哈基米：0.5 秒内连中越哈越疼
                    P owner = byId(b.owner);
                    float mul = 1f;
                    if (owner != null) {
                        owner.hitStreak = owner.hitStreakT <= 0.5f
                                ? Math.min(5, owner.hitStreak + 1) : 1;
                        owner.hitStreakT = 0f;
                        mul = 1f + 0.5f * (owner.hitStreak - 1);
                    }
                    damage(p, b.dmg * mul, b.owner, b.x, b.y, false);
                    b.hitMask |= 1 << (p.id & 31);   // 哈气只打一个人
                } else if (b.special == SP_TWIN) {
                    // 叮咚鸡：音波打中人，留下一只虚影一起打
                    damage(p, b.dmg, b.owner, b.x, b.y, false);
                    if (b.knock > 0f) knock(p, b.vx, b.vy, b.knock);
                    b.hitMask |= 1 << (p.id & 31);
                    P ow = byId(b.owner);
                    if (ow != null) summonPhantom(ow);
                } else if (b.special == SP_MARK) {
                    // 圣光弹不造成伤害，只叠印记（也不吃盾）
                    addMark(p, b.owner);
                    addEvent(EV_MARK, p.x, p.y, p.mark);
                } else {
                    damage(p, b.dmg, b.owner, b.x, b.y, false);
                    if (b.knock > 0f) knock(p, b.vx, b.vy, b.knock);
                    b.hitMask |= 1 << (p.id & 31);
                    if (b.pierce > 0) {
                        b.pierce--;
                        consumed = false;   // 继续飞
                        continue;
                    }
                }
                break;
            }
            if (consumed) bullets.remove(i);
        }
    }

    /** 命中/爆炸结算，统一走这里（伤害、击杀、事件） */
    void damage(P p, float dmg, int ownerId, float x, float y, boolean boom) {
        if (p.invulT > 0f) return;                   // 召唤师技能「盾」
        if (p.dashT > 0f && Math.abs(p.weapon) % WEAPONS.length == W_PENGUIN) return;  // 滑铲无敌
        if (p.reviveT > 0f) return;                  // 刚爬起来无敌一下
        int wid = Math.abs(p.weapon) % WEAPONS.length;
        if (wid == W_GARLIC) dmg *= 0.8f;             // 蒜鸟：都别打了
        p.hurtT = 0f;
        addEvent(boom ? EV_BOOM : EV_HIT, x, y, p.id);
        addEvent(EV_DMG, x, y, Math.round(dmg));
        if (Math.abs(p.weapon) % WEAPONS.length == W_FISH) p.fishCalm = Math.max(p.fishCalm, 1.6f);
        if (p.tempHp > 0f) {
            float absorb = Math.min(p.tempHp, dmg);
            p.tempHp -= absorb;
            dmg -= absorb;
            if (dmg <= 0f) return;
        }
        p.hp -= dmg;
        P owner = byId(ownerId);
        if (owner != null) owner.dmg += Math.round(dmg);
        // 草丛里攻击：只有真的打到人才会露头（开枪/放技能本身不暴露）
        if (owner != null && owner.grassIdx >= 0) owner.revealT = Math.max(owner.revealT, REVEAL_T);
        // 咕咕嘎嘎：谁打它谁眼前一黑
        if (wid == W_PENGUIN && owner != null) owner.blindT = Math.max(owner.blindT, 0.5f);
        if (p.hp <= 0) {
            // 酱板鸭：第一次倒下会再爬起来
            if (wid == W_SAUCE && !p.reviveUsed) {
                p.reviveUsed = true;
                p.hp = 30f;
                p.reviveT = 1.2f;
                p.slowT = 0f;
                addEvent(EV_HEAL, p.x, p.y, p.id);
                addEvent(EV_JUDGE, p.x, p.y, 200);
                for (P q : players) {
                    if (!q.alive || q.id == p.id) continue;
                    if (dist(q.x, q.y, p.x, p.y) < 900f) q.revealT = Math.max(q.revealT, 1.5f);
                }
                return;
            }
            p.hp = 0;
            p.alive = false;
            p.deathT = time;
            if (mode != MODE_POISON) p.respawnT = p.dummy ? 1.5f : 3f;
            addEvent(EV_DEATH, p.x, p.y, p.id);
            if (owner != null) addEvent(EV_KILL, p.x, p.y, owner.id);
            if (owner != null) owner.kills++;
        }
    }

    /** 老牧师印记：叠到第 3 层立刻引爆，打一发大的 */
    void addMark(P p, int ownerId) {
        if (p.markCd > 0f) return;          // 同一瞬间飞来的多发子弹只算一层
        p.markCd = 0.24f;
        p.mark++;
        addEvent(EV_MARK, p.x, p.y, p.mark);
        if (p.mark < 3) return;
        p.mark = 0;
        addEvent(EV_JUDGE, p.x, p.y, p.id);
        damage(p, JUDGE_DMG, ownerId, p.x, p.y, true);
        for (P q : players) {
            if (!q.alive || q == p || q.id == ownerId) continue;
            if (dist(q.x, q.y, p.x, p.y) < 76f) damage(q, 12f, ownerId, p.x, p.y, false);
        }
    }

    /** 击退：只推位置，撞到箱子会被挡住 */
    /** 叮咚鸡命中后召唤虚影：0.5 秒最多一只，同时最多 5 只 */
    void summonPhantom(P ow) { summonPhantom(ow, false); }

    /** force = 不等冷却（长鸣这种一次性结算用） */
    void summonPhantom(P ow, boolean force) {
        if (!force && ow.phantomCd > 0f) return;
        int mine = 0;
        for (Ph ph : phantoms) if (ph.owner == ow.id) mine++;
        if (mine >= PH_MAX) return;
        ow.phantomCd = PH_CD;
        Ph ph = new Ph();
        ph.owner = ow.id;
        ph.x = ow.x - (float) Math.cos(ow.facing) * 46f;
        ph.y = ow.y - (float) Math.sin(ow.facing) * 46f;
        ph.life = PH_LIFE;
        ph.fireCd = 0.35f;
        if (phantoms.size() < 60) phantoms.add(ph);
        addEvent(EV_VFX, ph.x, ph.y, Fx.pack(Fx.RING, 0.85f));
        addEvent(EV_SHOUT, ph.x, ph.y, ow.id);
    }

    /** 虚影：绕着主人站位，每 0.8 秒对着最近的敌人打一发小音波 */
    void updatePhantoms(float dt) {
        for (int i = phantoms.size() - 1; i >= 0; i--) {
            Ph ph = phantoms.get(i);
            ph.life -= dt;
            P ow = byId(ph.owner);
            if (ph.life <= 0f || ow == null || !ow.alive) {
                if (ow != null) addEvent(EV_VFX, ph.x, ph.y, Fx.pack(Fx.RING, 0.6f));
                phantoms.remove(i);
                continue;
            }
            // 跟随：按序号分一个固定的方位角，围成一圈不打架
            float ang = (ph.owner * 1.9f + i * 1.256f);
            float tx = ow.x + (float) Math.cos(ang) * 54f;
            float ty = ow.y + (float) Math.sin(ang) * 54f;
            float k = Math.min(1f, dt * 6f);
            float nx = ph.x + (tx - ph.x) * k;
            float ny = ph.y + (ty - ph.y) * k;
            if (free(nx, ny)) {
                ph.x = nx;
                ph.y = ny;
            }
            // 一起普攻：方向跟主人摇杆（朝向）一致，不再自己转头索敌
            ph.fireCd -= dt;
            if (ph.fireCd > 0f) continue;
            boolean hasTarget = false;
            for (P q : players) {
                if (!q.alive || q.id == ph.owner) continue;
                float dx = q.x - ph.x, dy = q.y - ph.y;
                float d = (float) Math.sqrt(dx * dx + dy * dy);
                if (d > 520f) continue;
                if (d > 1f) {
                    float dot = (dx * (float) Math.cos(ow.facing) + dy * (float) Math.sin(ow.facing)) / d;
                    if (dot < 0.5f) continue;          // 只打正面 ±60°
                }
                hasTarget = true;
                break;
            }
            if (!hasTarget) continue;
            ph.fireCd = 0.8f;
            float a = ow.facing;                        // 跟摇杆同向
            B b = new B();
            b.x = ph.x + (float) Math.cos(a) * 14f;
            b.y = ph.y + (float) Math.sin(a) * 14f;
            b.vx = (float) Math.cos(a) * 700f;
            b.vy = (float) Math.sin(a) * 700f;
            b.life = 0.6f;
            b.r = 7f;
            b.dmg = 3f;
            b.kind = W_PING;
            b.special = SP_TWIN;      // 虚影打中的也算命中，也会再召一只（受 5 只上限约束）
            b.owner = ph.owner;
            b.alive = true;
            if (bullets.size() < Proto.MAXB) bullets.add(b);
        }
    }

    void knock(P p, float vx, float vy, float amount) {
        float l = (float) Math.sqrt(vx * vx + vy * vy);
        if (l < 0.001f) return;
        amount *= 0.5f;                       // 统一减半：所有击退都走这里
        p.x += vx / l * amount;
        p.y += vy / l * amount;
        p.x = Math.max(-FIELD, Math.min(FIELD, p.x));
        p.y = Math.max(-FIELD, Math.min(FIELD, p.y));
        pushOutOfBox(p);
    }

    /** 榴弹爆炸：范围内所有敌人吃伤害（举盾只挡弹体，不挡爆风） */
    void explode(B b) {
        explodeAt(b.x, b.y, b.aoeR, b.dmg, b.owner);
    }

    void explodeAt(float x, float y, float aoeR, float dmg, int ownerId) {
        addEvent(EV_BOOM, x, y, (int) aoeR);
        for (P p : players) {
            if (!p.alive || p.id == ownerId) continue;
            float dx = p.x - x, dy = p.y - y;
            float rr = aoeR + PLAYER_R * 0.5f;
            if (dx * dx + dy * dy > rr * rr) continue;
            damage(p, dmg, ownerId, x, y, false);
        }
    }

    /** 抛掷中的榴弹：到点才炸，飞行途中客户端画落点警示 */
    void stepLobs(float dt) {
        for (int i = lobs.size() - 1; i >= 0; i--) {
            G g = lobs.get(i);
            g.t += dt;
            float k = Math.min(1f, g.t / g.dur);
            g.p = k;
            g.x = g.x0 + (g.tx - g.x0) * k;
            g.y = g.y0 + (g.ty - g.y0) * k;
            if (k >= 1f) {
                explodeAt(g.tx, g.ty, g.aoeR, g.dmg, g.owner);
                if (g.slow > 0f) {
                    F f = new F();
                    f.x = g.tx;
                    f.y = g.ty;
                    f.r = g.aoeR * 1.05f;
                    f.maxLife = g.slow;
                    f.life = g.slow;
                    f.owner = g.owner;
                    f.kind = 1;
                    f.slow = 0.62f;
                    if (fires.size() >= Snap.MAXF) fires.remove(0);
                    fires.add(f);
                }
                lobs.remove(i);
            }
        }
    }

    void applyPoison(float dt) {
        for (P p : players) {
            if (!p.alive) continue;
            float dx = p.x - cx, dy = p.y - cy;
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d > radius) {
                p.hurtT = 0f;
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

    void stepDummy(P p, float dt) {
        p.revealT = Math.max(0f, p.revealT - dt);
        p.x = 180f;
        p.y = 0f;
        p.facing = (float) Math.PI;
    }

    /** 卡进墙里时把自己挪到最近的空地；站得住就不动（免得被当成闪现用）。 */
    boolean unstuck(P p) {
        if (p == null || !p.alive || p.dummy) return false;
        if (free(p.x, p.y)) return false;
        // 1) 只是蹭进去一点：沿最短方向推出来，最多几像素，看不出瞬移
        for (int pass = 0; pass < 6; pass++) {
            pushOutOfBox(p);
            if (free(p.x, p.y)) {
                p.dashT = 0f;
                p.castT = 0f;
                addEvent(EV_VFX, p.x, p.y, Fx.pack(Fx.SMOKE, 0.6f));
                return true;
            }
        }
        // 2) 真的埋在里面：螺旋找最近的一块空地
        for (float rr = 20f; rr <= 420f; rr += 20f) {
            int steps = 12 + (int) (rr / 20f) * 4;
            double off = Math.random() * Math.PI * 2;
            for (int i = 0; i < steps; i++) {
                double a = off + i * Math.PI * 2 / steps;
                float x = p.x + (float) Math.cos(a) * rr;
                float y = p.y + (float) Math.sin(a) * rr;
                if (x < -FIELD + PLAYER_R || x > FIELD - PLAYER_R) continue;
                if (y < -FIELD + PLAYER_R || y > FIELD - PLAYER_R) continue;
                if (!free(x, y)) continue;
                p.x = x;
                p.y = y;
                p.dashT = 0f;
                p.castT = 0f;
                addEvent(EV_VFX, p.x, p.y, Fx.pack(Fx.SMOKE, 0.7f));
                return true;
            }
        }
        return false;
    }

    void respawn(P p) {
        if (mode == MODE_CAPTURE && !p.dummy) {
            // 单人模式：从据点外圈随机一处复活，谁也别想守着半边
            for (int tries = 0; tries < 30; tries++) {
                double ang = Math.random() * Math.PI * 2;
                float rr = zoneR + 140f + (float) Math.random() * 140f;
                float x = zoneX + (float) Math.cos(ang) * rr;
                float y = zoneY + (float) Math.sin(ang) * rr;
                if (free(x, y)) { p.x = x; p.y = y; break; }
            }
            p.alive = true;
            p.hp = 100f;
            p.tempHp = 0f;
            p.reviveT = 1.2f;
            p.stun = 0f;
            p.mark = 0;
            p.slowT = 0f;
            p.disarmT = 0f;
            p.blindT = 0f;
            p.castT = 0f;
            p.charge = 0f;
            p.fireCd = 0f;
            p.revealT = 0f;
            addEvent(EV_HEAL, p.x, p.y, p.id);
            return;
        }
        if (p.dummy) {
            p.x = 180f; p.y = 0f;
            p.alive = true;
            p.hp = 300f;
            p.reviveT = 0.6f;
            addEvent(EV_HEAL, p.x, p.y, p.id);
            return;
        }
        for (int tries = 0; tries < 40; tries++) {
            float x = (float) (Math.random() * 2 - 1) * (radius * 0.7f);
            float y = (float) (Math.random() * 2 - 1) * (radius * 0.7f);
            if (!free(x, y)) continue;
            if (dist(x, y, p.x, p.y) < 200f) continue;
            p.x = x;
            p.y = y;
            break;
        }
        p.alive = true;
        p.hp = 100f;
        p.tempHp = 0f;
        p.reviveT = 1.2f;
        p.stun = 0f;
        p.mark = 0;
        p.slowT = 0f;
        p.disarmT = 0f;
        p.blindT = 0f;
        p.castT = 0f;
        p.charge = 0f;
        p.fireCd = 0f;
        p.revealT = 0f;
        addEvent(EV_HEAL, p.x, p.y, p.id);
    }

    void stepCapture(float dt) {
        // 单人模式：站圈里就给自己攒分，1 秒 +1，谁先到 60 谁赢
        int best = 0, second = 0;
        for (P p : players) {
            if (!p.alive || p.dummy) continue;
            if (dist(p.x, p.y, zoneX, zoneY) <= zoneR) {
                p.capAcc += dt;
                if (p.capAcc >= 1f) {
                    int add = (int) p.capAcc;
                    p.capScore += add;
                    p.capAcc -= add;
                    scorePulse = 0.25f;
                }
            }
            if (p.capScore > best) {
                second = best;
                best = p.capScore;
            } else if (p.capScore > second) {
                second = p.capScore;
            }
        }
        // sa/sb 仍给老客户端留个“前两名”的对照，官网和本机 HUD 用每人自己的分
        scoreA = best;
        scoreB = second;
    }

    int aliveCount() {
        int c = 0;
        for (P p : players) if (p.alive) c++;
        return c;
    }

    void checkEnd() {
        if (mode == MODE_POISON) {
            if (aliveCount() <= 1 || time > MATCH_MAX) state = OVER;
            return;
        }
        if (mode == MODE_TRAINING) return;             // 训练营不结束，自己点退出
        if (scoreA >= 60 || time > MATCH_MAX) state = OVER;
    }

    /** 视野：不在草丛里谁都看得见；在草丛里只有同丛的人看得见（开枪会短暂暴露） */
    public boolean canSee(P viewer, P target) {
        if (target.revealT > 0f) return true;
        if (target.grassIdx < 0) return true;
        return viewer.grassIdx == target.grassIdx;
    }

    // ---------- BOT ----------
    // 每个角色偏好的交战距离（越大越喜欢远射）
    static final float[] BOT_PREF = {420f, 640f, 165f, 360f, 320f, 260f, 330f,
            380f, 300f, 150f, 115f, 380f, 340f, 140f, 120f};

    /** 随机游走目标：一半概率去钻草丛，一半概率在安全区里瞎逛 */
    void pickWanderTarget(P p) {
        if (mode == MODE_CAPTURE) {
            for (int tries = 0; tries < 20; tries++) {
                double a = Math.random() * Math.PI * 2;
                float d = (float) Math.sqrt(Math.random()) * zoneR * 0.7f;
                float wx = zoneX + (float) Math.cos(a) * d;
                float wy = zoneY + (float) Math.sin(a) * d;
                if (MapData.solid(wx, wy) || MapData.inWater(wx, wy)) continue;
                p.wanderX = wx;
                p.wanderY = wy;
                return;
            }
            p.wanderX = zoneX;
            p.wanderY = zoneY;
            return;
        }
        for (int tries = 0; tries < 14; tries++) {
            if (Math.random() < 0.5f) {
                for (int k = 0; k < 30; k++) {
                    int tx = (int) (Math.random() * MapData.W);
                    int ty = (int) (Math.random() * MapData.H);
                    if (MapData.tile[ty * MapData.W + tx] != MapData.T_GRASS) continue;
                    float wx = tx * MapData.TILE - HALF + MapData.TILE / 2f;
                    float wy = ty * MapData.TILE - HALF + MapData.TILE / 2f;
                    if (dist(wx, wy, cx, cy) > radius * 0.9f) continue;
                    p.wanderX = wx;
                    p.wanderY = wy;
                    return;
                }
            }
            double a = Math.random() * Math.PI * 2;
            float d = (float) Math.sqrt(Math.random()) * radius * 0.65f;
            float wx = cx + (float) Math.cos(a) * d;
            float wy = cy + (float) Math.sin(a) * d;
            if (Math.abs(wx) > HALF - 90 || Math.abs(wy) > HALF - 90) continue;
            if (MapData.solid(wx, wy) || MapData.inWater(wx, wy)) continue;
            p.wanderX = wx;
            p.wanderY = wy;
            return;
        }
        p.wanderX = cx + (float) (Math.random() - 0.5) * 300;
        p.wanderY = cy + (float) (Math.random() - 0.5) * 300;
    }

    // ---------- 机器人：感知 → 状态机 → 寻路 → 开火 ----------
    static final int AI_ROAM = 0, AI_CHASE = 1, AI_ENGAGE = 2, AI_KITE = 3,
            AI_RETREAT = 4, AI_INVESTIGATE = 5;

    final float[] steerOut = new float[2];

    void botThink(P p, float dt) {
        Weapon wp = WEAPONS[Math.abs(p.weapon) % WEAPONS.length];
        float prefer = BOT_PREF[Math.abs(p.weapon) % BOT_PREF.length];
        // 有些角色弹速为 0（近战 / 吼 / 抛掷），range() 会是 0；不单独给它们
        // 一个交手距离，机器人就会一直不还手。
        float fireRange;
        switch (wp.special) {
            case SP_WAVE: fireRange = 430f; break;
            case SP_SLASH: fireRange = 120f; break;
            case SP_SHOUT: fireRange = 155f; break;
            case SP_DASH: fireRange = 165f; break;
            case SP_SAUCE: fireRange = 330f; break;
            case SP_FISH: fireRange = 330f; break;
            default: fireRange = Math.min(wp.range() * 0.85f, 900f);
        }
        if (fireRange < 90f) fireRange = 90f;

        p.botT -= dt;
        if (p.botT <= 0) {
            p.botT = 0.12f + (float) Math.random() * 0.1f;
            p.botErr = (float) ((Math.random() - 0.5) * 0.34);
        }

        // ---- 感知：最近的可视敌人 ----
        P tgt = null;
        float bd = 1e9f;
        for (P q : players) {
            if (q == p || !q.alive || q.dummy) continue;
            if (!canSee(p, q)) continue;
            float d = dist(p.x, p.y, q.x, q.y);
            if (d < bd) { bd = d; tgt = q; }
        }
        if (tgt != null) {
            p.lastSeenX = tgt.x;
            p.lastSeenY = tgt.y;
            p.lastSeenT = 3.5f;
        } else {
            p.lastSeenT = Math.max(0f, p.lastSeenT - dt);
        }

        // ---- 目标区域 ----
        float objX, objY;
        boolean outside;
        if (mode == MODE_CAPTURE) {
            objX = zoneX; objY = zoneY;
            outside = dist(p.x, p.y, zoneX, zoneY) > zoneR * 0.8f;
        } else {
            objX = cx; objY = cy;
            outside = dist(p.x, p.y, cx, cy) > radius - 70f;
        }
        boolean lowHp = p.hp < 30f;

        // ---- 状态机（交战三态之间留滞回，别每帧来回切）----
        int want;
        if (tgt != null) {
            if (lowHp) want = AI_RETREAT;
            else if (bd > fireRange * 1.2f) want = AI_CHASE;
            else if (bd < prefer * 0.6f) want = AI_KITE;
            else want = AI_ENGAGE;
        } else if (lowHp) {
            want = AI_RETREAT;
        } else if (p.lastSeenT > 0.4f) {
            want = AI_INVESTIGATE;
        } else {
            want = AI_ROAM;
        }
        if (want != p.aiState) {
            boolean fight = want >= AI_CHASE && want <= AI_KITE;
            boolean wasFight = p.aiState >= AI_CHASE && p.aiState <= AI_KITE;
            if (!(fight && wasFight && p.aiT < 0.5f)) {
                p.aiState = want;
                p.aiT = 0f;
                p.navPath = null;
                p.navT = 0f;
            }
        }
        p.aiT += dt;

        // ---- 每个状态要去的点 ----
        float gx = objX, gy = objY;
        switch (p.aiState) {
            case AI_RETREAT: {
                if (tgt != null) {
                    float dx = p.x - tgt.x, dy = p.y - tgt.y;
                    float l = Math.max(1f, (float) Math.sqrt(dx * dx + dy * dy));
                    gx = p.x + dx / l * 320f;
                    gy = p.y + dy / l * 320f;
                }
                if (mode == MODE_POISON && dist(gx, gy, cx, cy) > radius * 0.75f) {
                    gx = cx; gy = cy;                 // 别退进毒里
                }
                if (mode == MODE_CAPTURE && dist(gx, gy, zoneX, zoneY) > zoneR * 0.9f) {
                    gx = zoneX; gy = zoneY;
                }
                break;
            }
            case AI_CHASE:
                gx = tgt.x; gy = tgt.y;
                break;
            case AI_KITE: {
                float dx = p.x - tgt.x, dy = p.y - tgt.y;
                float l = Math.max(1f, (float) Math.sqrt(dx * dx + dy * dy));
                gx = tgt.x + dx / l * prefer * 1.1f;
                gy = tgt.y + dy / l * prefer * 1.1f;
                break;
            }
            case AI_ENGAGE: {
                // 侧向拉枪线，距离不合适就顺带前后顶一下
                float dx = tgt.x - p.x, dy = tgt.y - p.y;
                float l = Math.max(1f, (float) Math.sqrt(dx * dx + dy * dy));
                float ux = dx / l, uy = dy / l;
                float push = (bd - prefer) / Math.max(60f, prefer);
                gx = p.x + (-uy * p.botStrafe + ux * push) * 260f;
                gy = p.y + (ux * p.botStrafe + uy * push) * 260f;
                break;
            }
            case AI_INVESTIGATE:
                gx = p.lastSeenX; gy = p.lastSeenY;
                break;
            default: {                                    // AI_ROAM
                if (outside) {
                    gx = objX; gy = objY;
                } else {
                    p.wanderT -= dt;
                    if (p.wanderT <= 0f || dist(p.x, p.y, p.wanderX, p.wanderY) < 60f) {
                        pickWanderTarget(p);
                        p.wanderT = 3.5f + (float) Math.random() * 4f;
                    }
                    gx = p.wanderX; gy = p.wanderY;
                }
            }
        }

        // ---- 走位：A* 路点（交战/撤退时也走，绕石头不再靠瞎撞）----
        float[] mv = steer(p, gx, gy, dt);
        float mvx = mv[0], mvy = mv[1];

        // 卡住：作废路径 + 随机绕行
        float moved = dist(p.x, p.y, p.prevX, p.prevY);
        p.stuckT = (moved < 0.35f && (mvx != 0 || mvy != 0)) ? p.stuckT + dt : 0f;
        if (p.stuckT > 0.5f) {
            p.stuckT = 0f;
            p.navPath = null;
            p.navT = 0f;
            p.detourA = (float) (Math.random() * Math.PI * 2);
            p.detourT = 0.7f;
        }
        if (p.detourT > 0f) {
            p.detourT -= dt;
            mvx = (float) Math.cos(p.detourA);
            mvy = (float) Math.sin(p.detourA);
        }
        p.prevX = p.x;
        p.prevY = p.y;

        p.in.mx = mvx;
        p.in.my = mvy;

        // ---- 开火 ----
        if (tgt != null) {
            float dx = tgt.x - p.x, dy = tgt.y - p.y;
            float l = Math.max(1f, (float) Math.sqrt(dx * dx + dy * dy));
            // 预判（弹速越慢提前量越大）
            float lead = wp.speed > 1f ? Math.min(0.5f, bd / wp.speed) * 0.85f : 0f;
            float px = tgt.x + (tgt.in.mx * SPEED * lead);
            float py = tgt.y + (tgt.in.my * SPEED * lead);
            float a = (float) Math.atan2(py - p.y, px - p.x) + p.botErr;
            if (bd < fireRange) {
                float mag = 1f;
                if (wp.special == SP_LOB || wp.special == SP_SAUCE || wp.special == SP_FISH) {
                    float want2 = Math.max(LOB_MIN + 20, bd - 30);
                    mag = Math.max(0.15f, Math.min(1f,
                            (want2 - LOB_MIN) / (LOB_MAX - LOB_MIN)));
                }
                p.in.ax = (float) Math.cos(a) * mag;
                p.in.ay = (float) Math.sin(a) * mag;
                if (wp.special == SP_WAVE || wp.special == SP_SLASH || wp.special == SP_SHOUT
                        || wp.special == SP_CHARGE) {
                    // 蓄力类：攒到差不多就松手，别一直按着（否则永远不会出手）
                    float want2 = wp.special == SP_CHARGE ? 1f
                            : wp.special == SP_WAVE ? 0.75f : CHARGE_MAX * 0.9f;
                    p.in.fire = p.charge < want2;
                } else {
                    p.in.fire = true;
                }
            } else {
                p.in.ax = 0;
                p.in.ay = 0;
                p.in.fire = false;
            }
        } else {
            p.in.ax = 0;
            p.in.ay = 0;
            p.in.fire = false;
        }

        // ---- 技能：有目标且够得着就找机会放；残血时也放（多半是保命/回血）----
        if (p.skillCd <= 0f) {
            boolean inRange = tgt != null && bd < fireRange * 1.15f;
            if ((inRange && Math.random() < dt * 0.9f)
                    || (lowHp && Math.random() < dt * 1.5f)) {
                p.in.skill = 1;
            }
        }

        // ---- 躲子弹 ----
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
        // 快被打到就开召唤师盾（机器人统一带「盾」）
        if (danger && p.sumCd <= 0f && p.in.summoner == 0 && Math.random() < 0.4f)
            p.in.summoner = 1;
        p.in.shield = false;
    }

    /** 朝目标点走一步：必要时重算 A* 路径，返回单位方向 */
    float[] steer(P p, float gx, float gy, float dt) {
        p.navT -= dt;
        boolean need = p.navPath == null || p.navT <= 0f
                || dist(p.navGoalX, p.navGoalY, gx, gy) > 110f;
        if (need) {
            p.navPath = Nav.find(p.x, p.y, gx, gy);
            p.navIdx = 0;
            p.navGoalX = gx;
            p.navGoalY = gy;
            p.navT = 0.7f + (float) Math.random() * 0.5f;
        }
        float tx = gx, ty = gy;
        float[] path = p.navPath;
        if (path != null && path.length >= 2) {
            while (p.navIdx + 1 < path.length
                    && dist(p.x, p.y, path[p.navIdx], path[p.navIdx + 1]) < 30f) {
                p.navIdx += 2;
            }
            if (p.navIdx + 1 < path.length) {
                tx = path[p.navIdx];
                ty = path[p.navIdx + 1];
            }
        }
        float dx = tx - p.x, dy = ty - p.y;
        float l = (float) Math.sqrt(dx * dx + dy * dy);
        if (l < 1.5f) {
            steerOut[0] = 0f;
            steerOut[1] = 0f;
            return steerOut;
        }
        float ux = dx / l, uy = dy / l;
        // 直线上有水就斜着绕一点（A* 已经给水加过价，这里只处理最后一段）
        if (MapData.inWater(p.x + ux * 70f, p.y + uy * 70f)) {
            float a = (float) Math.atan2(uy, ux) + 0.9f;
            ux = (float) Math.cos(a);
            uy = (float) Math.sin(a);
        }
        steerOut[0] = ux;
        steerOut[1] = uy;
        return steerOut;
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
            r.score = p.capScore;
            r.color = p.color;
            r.survival = (p.alive || mode != MODE_POISON) ? time : p.deathT;
            rs.add(r);
        }
        // 毒圈：存活优先；据点：攒分优先；其它：击杀优先
        final boolean byCap = mode == MODE_CAPTURE;
        final boolean byKill = mode != MODE_POISON && !byCap;
        java.util.Collections.sort(rs, new java.util.Comparator<Result>() {
            @Override
            public int compare(Result a, Result b) {
                if (byCap && a.score != b.score) return a.score > b.score ? -1 : 1;
                if (byKill && a.kills != b.kills) return a.kills > b.kills ? -1 : 1;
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
        buildSnap(s, false);
    }

    public void buildSnap(Snap s, boolean withMap) {
        s.mapVer = mapVer;
        s.hasMap = withMap;
        if (withMap) {
            s.tiles = MapData.tile;
        }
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
        s.mode = mode;
        s.scoreA = scoreA;
        s.scoreB = scoreB;
        if (mode == MODE_CAPTURE) {          // 结算后 stepCapture 不再跑，这里保证显示的最高分是实时值
            int best = 0, second = 0;
            for (P p : players) {
                if (p.capScore > best) { second = best; best = p.capScore; }
                else if (p.capScore > second) second = p.capScore;
            }
            s.scoreA = best;
            s.scoreB = second;
        }
        s.zoneX = zoneX;
        s.zoneY = zoneY;
        s.zoneR = zoneR;
        s.nA = Math.min(arcs.size(), Snap.MAXA);
        for (int i = 0; i < s.nA; i++) {
            Arc a = arcs.get(i);
            s.aX[i] = a.x; s.aY[i] = a.y;
            s.aAng[i] = a.ang; s.aR[i] = a.radius;
            s.aHalf[i] = a.half; s.aT[i] = a.t;
        }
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
            s.cap[i] = (short) Math.min(32767, p.capScore);
            s.fly[i] = p.flyT > 0f;
            s.color[i] = p.color;
            s.weapon[i] = p.weapon;
            s.reveal[i] = p.revealT > 0f;
            s.mark[i] = (byte) p.mark;
            s.stun[i] = p.stun;
            s.cast[i] = p.castMax > 0.01f ? Math.max(0f, p.castT / p.castMax) : 0f;
            s.charge[i] = Math.min(1f, p.charge / CHARGE_MAX);
            s.combo[i] = (byte) Math.min(3, p.combo);
            s.disarm[i] = Math.max(0f, p.disarmT);
            s.blind[i] = p.blindT > 0f;
            s.summoner[i] = (byte) (Math.abs(p.summoner) % 4);
            s.sumCd[i] = Math.max(0f, p.sumCd);
            s.invul[i] = p.invulT > 0f;
            s.skillCd[i] = Math.max(0f, p.skillCd);
            s.respawnT[i] = Math.max(0f, p.respawnT);
            s.respawnT[i] = Math.max(0f, p.respawnT);
            s.tempHp[i] = Math.max(0f, p.tempHp);
            s.swingT[i] = Math.max(0f, p.swingT);
            s.swingMax[i] = Math.max(0f, p.swingMax);
            s.swingCh[i] = (byte) Math.round(Math.min(1f, p.swingCharge) * 100f);
            s.team[i] = (byte) p.team;
            s.dummy[i] = p.dummy;
            s.streak[i] = (byte) Math.min(6, p.hitStreak);
            s.fireCd[i] = Math.max(0f, p.fireCd);
        }
        s.nPh = Math.min(phantoms.size(), Snap.MAXPH);
        for (int i = 0; i < s.nPh; i++) {
            Ph ph = phantoms.get(i);
            s.phX[i] = ph.x;
            s.phY[i] = ph.y;
            s.phOwner[i] = (byte) ph.owner;
            s.phLife[i] = ph.life;
        }
        s.nW = Math.min(waves.size(), Snap.MAXW);
        for (int i = 0; i < s.nW; i++) {
            Wv wv = waves.get(i);
            s.wwx[i] = wv.x;
            s.wwy[i] = wv.y;
            s.wang[i] = wv.ang;
            s.wdist[i] = wv.dist;
            s.whalf[i] = wv.halfW;
            s.wreach[i] = wv.reach;
            s.wowner[i] = (byte) wv.owner;
        }
        s.nF = Math.min(fires.size(), Snap.MAXF);
        for (int i = 0; i < s.nF; i++) {
            F f = fires.get(i);
            s.fx[i] = f.x;
            s.fy[i] = f.y;
            s.fr[i] = f.kind == 1 ? -f.r : f.r;
            s.fp[i] = Math.max(0f, f.life / Math.max(0.01f, f.maxLife));
        }
        s.nG = Math.min(lobs.size(), Snap.MAXG);
        for (int i = 0; i < s.nG; i++) {
            G g = lobs.get(i);
            s.gx[i] = g.x;
            s.gy[i] = g.y;
            s.gtx[i] = g.tx;
            s.gty[i] = g.ty;
            s.gp[i] = g.p;
            s.gowner[i] = (byte) g.owner;
        }
        s.nb = Math.min(bullets.size(), Proto.MAXB);
        for (int i = 0; i < s.nb; i++) {
            B b = bullets.get(i);
            s.bx[i] = b.x;
            s.by[i] = b.y;
            s.bvx[i] = b.vx;
            s.bvy[i] = b.vy;
            s.bowner[i] = (byte) b.owner;
            s.bkind[i] = (byte) b.kind;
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
