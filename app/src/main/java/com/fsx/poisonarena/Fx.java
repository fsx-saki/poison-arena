package com.fsx.poisonarena;

/**
 * 特效库（纯数据，不依赖 Android）。
 * <p>
 * 服务端只负责「在哪个点、放哪个特效、多大」（{@link #pack} 打包进一个 int 走事件），
 * 客户端按 {@link #TABLE} 里的配方去选贴图、染色、喷粒子。这样加一个新技能时
 * 特效不用两边各写一遍，也不会出现「伤害到了但没特效」。
 */
public final class Fx {

    // ---------- 贴图种类（客户端映射到具体 drawable） ----------
    public static final int S_GLOW = 0, S_RING = 1, S_SMOKE = 2, S_STAR = 3,
            S_SLASH = 4, S_TRACE = 5, S_RIPPLE = 6, S_BOOM = 7, S_SPARK = 8;

    // ---------- 特效编号 ----------
    public static final int CAST = 0;      // 通用施法圈
    public static final int BURST = 1;     // 小爆炸 / 冲击
    public static final int SLASH = 2;     // 斩击
    public static final int RING = 3;      // 扩散环（长鸣 / 审判）
    public static final int HEAL = 4;      // 治疗
    public static final int WATER = 5;     // 水花（跃水）
    public static final int SMOKE = 6;     // 烟 / 雾（蒜雾、鸭油）
    public static final int LIGHT = 7;     // 光弹 / 贯穿
    public static final int FIRE = 8;      // 火
    public static final int STAR = 9;      // 星点（炸毛 / 运球）
    public static final int TRACE = 10;    // 位移残影
    public static final int SHOCK = 11;    // 声波 / 吼
    public static final int COUNT = 12;

    public static final class Spec {
        public final int id;
        public final String name;
        public final int sprite;      // S_*
        public final float scale;     // 基础缩放
        public final int color;       // 主色
        public final int color2;      // 副色（粒子）
        public final int sparks;      // 粒子数量
        public final boolean ground;  // true = 贴地（按 TILT 压扁）

        Spec(int id, String name, int sprite, float scale, int color, int color2,
             int sparks, boolean ground) {
            this.id = id;
            this.name = name;
            this.sprite = sprite;
            this.scale = scale;
            this.color = color;
            this.color2 = color2;
            this.sparks = sparks;
            this.ground = ground;
        }
    }

    public static final Spec[] TABLE = {
            new Spec(CAST, "施法圈", S_RING, 0.85f, 0xFFFFC857, 0xFFFFE082, 10, true),
            new Spec(BURST, "爆发", S_BOOM, 0.75f, 0xFFFFB74D, 0xFFFFD54F, 14, true),
            new Spec(SLASH, "斩击", S_SLASH, 1.00f, 0xFFFFFFFF, 0xFFE3F2FD, 8, false),
            new Spec(RING, "扩散环", S_RING, 1.20f, 0xFF80D8FF, 0xFFB3E5FC, 10, true),
            new Spec(HEAL, "治疗", S_GLOW, 0.90f, 0xFF7CF5B0, 0xFFB9F6CA, 14, false),
            new Spec(WATER, "水花", S_RIPPLE, 1.10f, 0xFF9FE8FF, 0xFFE1F5FE, 16, true),
            new Spec(SMOKE, "烟雾", S_SMOKE, 1.10f, 0xFFB0BEC5, 0xFFCFD8DC, 8, false),
            new Spec(LIGHT, "光弹", S_GLOW, 0.70f, 0xFFFFF59D, 0xFFFFFDE7, 8, false),
            new Spec(FIRE, "火焰", S_SMOKE, 1.00f, 0xFFFF8A65, 0xFFFFB74D, 12, false),
            new Spec(STAR, "星点", S_STAR, 0.95f, 0xFFFFD54F, 0xFFFFF176, 12, false),
            new Spec(TRACE, "残影", S_TRACE, 1.00f, 0xFFB3E5FC, 0xFFE1F5FE, 6, false),
            new Spec(SHOCK, "声波", S_RING, 1.10f, 0xFFE1BEE7, 0xFFF3E5F5, 12, true),
    };

    private Fx() {
    }

    public static Spec of(int id) {
        if (id < 0 || id >= TABLE.length) return TABLE[CAST];
        return TABLE[id];
    }

    /**
     * 把一个特效压进事件的 int：低 4 位放编号（0~15），高 3 位放 0.5~4 倍的大小。
     * 客户端解包用 {@link #idOf} / {@link #scaleOf}。
     */
    public static int pack(int id, float scale) {
        int q = Math.round(scale * 2f);
        if (q < 1) q = 1;
        if (q > 7) q = 7;
        return (id & 15) | (q << 4);
    }

    public static int idOf(int packed) {
        return packed & 15;
    }

    public static float scaleOf(int packed) {
        return ((packed >> 4) & 7) / 2f;
    }

    /** 特效编号对应的默认大小（按技能半径换算成 0.5~3.5 倍） */
    public static int packForRadius(int id, float radius) {
        return pack(id, Math.max(0.5f, Math.min(3.5f, radius / 160f)));
    }
}
