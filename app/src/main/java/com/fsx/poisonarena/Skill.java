package com.fsx.poisonarena;

/**
 * 一个主动技能的纯数据描述（不可变）。
 * <p>
 * 设计思路参考「技能 = 释放方式 + 范围形状 + 数值 + 效果位 + 特效」的职业做法：
 * 加一个新技能只要在 {@link Skills#ALL} 里加一行数据，
 * 服务端由 {@code World.castSkill} 的通用执行器解释，客户端由 {@code GameView} 的
 * 范围预览和 {@link Fx} 特效库自动跟上，不需要再写散落的 switch。
 */
public final class Skill {

    // ---------- 释放方式 ----------
    public static final int MODE_AREA = 0;        // 范围生效：以自己 / 前方一点为中心
    public static final int MODE_PROJECTILE = 1;  // 打出一组弹体（扇形 / 环绕）
    public static final int MODE_LOB = 2;         // 抛物线群
    public static final int MODE_ZONE = 3;        // 在面前铺地面区域
    public static final int MODE_BLINK = 4;       // 瞬移 + 落点范围
    public static final int MODE_DASH = 5;        // 位移冲刺（撞人伤害）

    // ---------- 范围形状 ----------
    public static final int SHAPE_SELF = 0;       // 以自己为圆心
    public static final int SHAPE_FAN = 1;        // 前方扇形（用 half 做半角）
    public static final int SHAPE_POINT = 2;      // 前方 range 处为圆心
    public static final int SHAPE_RADIAL = 3;     // 以自己为中心向四周均匀撒

    // ---------- 效果位 ----------
    public static final int E_DMG = 1;
    public static final int E_KNOCK = 2;
    public static final int E_SLOW = 4;
    public static final int E_STUN = 8;
    public static final int E_DISARM = 16;
    public static final int E_HEAL = 32;
    public static final int E_MARK = 64;
    public static final int E_REVEAL = 128;
    public static final int E_INTERRUPT = 256;
    public static final int E_ZONE = 512;
    public static final int E_FLY = 1024;

    public final int role;            // 角色 id（World.W_*）
    public final String name, desc;
    public final float cd;

    public final int mode, shape;
    public final float range;         // 半径 / 长度 / 位移距离
    public final float rangeStep;     // 多发时每发的距离步进（火墙 / 三连炮）
    public final float half;          // 扇形半角（度）
    public final float dmg, knock;
    public final int effects;
    public final int tint;            // 特效主色
    public final int vfx;             // Fx 库里的特效编号
    public final float recover;       // 放完后的自身后摇（秒）

    // 弹体参数
    public final int shots;
    public final float spread;        // 相邻两发的角度间隔（弧度）
    public final float speed, life, radius;
    public final int pierce, bounce;
    public final int bulletSpecial;   // World.SP_*

    // 附加数值
    public final float heal, slowT, revealT, zoneR, zoneT, zoneSlow, dashT, flyT;
    public final int mark, stunT01, disarmT01;

    private Skill(Builder b) {
        role = b.role; name = b.name; desc = b.desc; cd = b.cd;
        mode = b.mode; shape = b.shape; range = b.range; rangeStep = b.rangeStep; half = b.half;
        dmg = b.dmg; knock = b.knock; effects = b.effects; tint = b.tint;
        vfx = b.vfx; recover = b.recover;
        shots = b.shots; spread = b.spread; speed = b.speed; life = b.life; radius = b.radius;
        pierce = b.pierce; bounce = b.bounce; bulletSpecial = b.bulletSpecial;
        heal = b.heal; slowT = b.slowT; revealT = b.revealT;
        zoneR = b.zoneR; zoneT = b.zoneT; zoneSlow = b.zoneSlow;
        mark = b.mark; stunT01 = b.stunT01; disarmT01 = b.disarmT01; dashT = b.dashT; flyT = b.flyT;
    }

    public boolean has(int effect) {
        return (effects & effect) != 0;
    }

    /** 走弹体还是近身判定 */
    public boolean shoots() {
        return mode == MODE_PROJECTILE || mode == MODE_LOB;
    }

    public static final class Builder {
        final int role;
        final String name, desc;
        float cd = 10f;
        int mode = MODE_AREA, shape = SHAPE_SELF;
        float range = 160f, rangeStep = 0f, half = 180f, dmg = 0f, knock = 0f;
        int effects = 0, tint = 0xFFFFC857, vfx = Fx.CAST;
        float recover = 0f;
        int shots = 1;
        float spread = 0f, speed = 900f, life = 1f, radius = 5f;
        int pierce = 0, bounce = 0, bulletSpecial = World.SP_NONE;
        float heal = 0f, slowT = 0f, revealT = 0f, zoneR = 0f, zoneT = 0f, zoneSlow = 1f, dashT = 0f;
        float flyT = 0f;
        int mark = 0, stunT01 = 0, disarmT01 = 0;

        public Builder(int role, String name, String desc, float cd) {
            this.role = role;
            this.name = name;
            this.desc = desc;
            this.cd = cd;
        }

        public Builder mode(int v) { mode = v; return this; }
        public Builder shape(int v) { shape = v; return this; }
        public Builder range(float v) { range = v; return this; }
        public Builder step(float v) { rangeStep = v; return this; }
        public Builder half(float v) { half = v; return this; }
        public Builder dmg(float v) { dmg = v; effects |= E_DMG; return this; }
        public Builder knock(float v) { knock = v; effects |= E_KNOCK; return this; }
        public Builder effects(int v) { effects = v; return this; }
        public Builder tint(int v) { tint = v; return this; }
        public Builder vfx(int v) { vfx = v; return this; }
        public Builder recover(float v) { recover = v; return this; }
        public Builder shots(int v) { shots = v; return this; }
        public Builder spread(float v) { spread = v; return this; }
        public Builder speed(float v) { speed = v; return this; }
        public Builder life(float v) { life = v; return this; }
        public Builder radius(float v) { radius = v; return this; }
        public Builder pierce(int v) { pierce = v; return this; }
        public Builder bounce(int v) { bounce = v; return this; }
        public Builder bullet(int v) { bulletSpecial = v; return this; }
        public Builder heal(float v) { heal = v; effects |= E_HEAL; return this; }
        public Builder slow(float v) { slowT = v; effects |= E_SLOW; return this; }
        public Builder reveal(float v) { revealT = v; effects |= E_REVEAL; return this; }
        public Builder zone(float r, float t) { zoneR = r; zoneT = t; effects |= E_ZONE; return this; }
        public Builder zoneSlow(float v) { zoneSlow = v; return this; }
        public Builder mark(int v) { mark = v; effects |= E_MARK; return this; }
        public Builder stun(float v) { stunT01 = Math.round(v * 100f); effects |= E_STUN; return this; }
        public Builder disarm(float v) { disarmT01 = Math.round(v * 100f); effects |= E_DISARM; return this; }
        public Builder interrupt() { effects |= E_INTERRUPT; return this; }
        public Builder dash(float t) { dashT = t; return this; }
        public Builder fly(float t) { flyT = t; effects |= E_FLY; return this; }

        public Skill build() { return new Skill(this); }
    }
}
