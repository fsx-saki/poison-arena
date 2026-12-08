package com.fsx.poisonarena;

/**
 * 技能注册表：15 个角色的主动技能全在这里，一行一个。
 * <p>
 * 加技能的三步：
 * <ol>
 *   <li>在 {@link #ALL} 里按 {@link Skill.Builder} 写一行数据（挑 mode / shape / 数值 / 效果 / vfx）</li>
 *   <li>需要新特效就在 {@link Fx.TABLE} 加一条配方，客户端自动会画</li>
 *   <li>跑 {@code tools/logic-test.sh}，它会逐个角色放技能，确认数据没填歪</li>
 * </ol>
 * 常规的「伤害 / 击退 / 减速 / 眩晕 / 缴械 / 治疗 / 印记 / 显形 / 打断 / 留地面」
 * 都由通用执行器处理，只有真正新的机制才需要在 World 里加分支。
 */
public final class Skills {

    public static final Skill[] ALL = {
            // ---------- 枪械系 ----------
            new Skill.Builder(World.W_RIFLE, "压制", "向前方扫出五发子弹", 9f)
                    .mode(Skill.MODE_PROJECTILE).shape(Skill.SHAPE_FAN)
                    .shots(5).spread(0.11f).speed(1500f).life(0.6f).radius(4f)
                    .dmg(8f).vfx(Fx.LIGHT).recover(0.18f)
                    .build(),
            new Skill.Builder(World.W_SNIPER, "贯穿", "一发穿三人，伤害加倍", 10f)
                    .mode(Skill.MODE_PROJECTILE).shape(Skill.SHAPE_POINT)
                    .shots(1).speed(2200f).life(1.2f).radius(5f)
                    .dmg(45f).pierce(3).knock(60f).vfx(Fx.LIGHT).recover(0.35f)
                    .build(),
            new Skill.Builder(World.W_SHOTGUN, "双管", "两轮霰弹一起轰", 8f)
                    .mode(Skill.MODE_PROJECTILE).shape(Skill.SHAPE_FAN)
                    .shots(12).spread(0.062f).speed(760f).life(0.42f).radius(6f)
                    .dmg(7f).knock(90f).vfx(Fx.BURST).recover(0.22f)
                    .build(),
            new Skill.Builder(World.W_GRENADE, "三连炮", "连丢三颗小榴弹", 12f)
                    .mode(Skill.MODE_LOB).shape(Skill.SHAPE_FAN)
                    .shots(3).spread(0.16f).range(300f).step(90f)
                    .radius(70f).dmg(13f).vfx(Fx.FIRE).recover(0.25f)
                    .build(),
            new Skill.Builder(World.W_FLAME, "火墙", "在面前铺三道火墙", 12f)
                    .mode(Skill.MODE_ZONE).shape(Skill.SHAPE_POINT)
                    .shots(3).range(120f).step(85f).zone(96f, 2.4f)
                    .vfx(Fx.FIRE).recover(0.30f)
                    .build(),
            // ---------- 辅助系 ----------
            new Skill.Builder(World.W_FROG, "回春", "立刻回 35 血并推开身边人", 14f)
                    .mode(Skill.MODE_AREA).shape(Skill.SHAPE_SELF)
                    .range(160f).heal(35f).knock(120f).vfx(Fx.HEAL).recover(0.20f)
                    .build(),
            new Skill.Builder(World.W_PRIEST, "审判", "周围敌人直接挂两层印记", 12f)
                    .mode(Skill.MODE_AREA).shape(Skill.SHAPE_SELF)
                    .range(260f).mark(2).vfx(Fx.RING).recover(0.30f)
                    .build(),
            new Skill.Builder(World.W_SAUCE, "鸭油", "鸭油四溅，留一片酱", 11f)
                    .mode(Skill.MODE_AREA).shape(Skill.SHAPE_SELF)
                    .range(200f).dmg(12f).zone(200f, 3f).zoneSlow(0.62f)
                    .vfx(Fx.SMOKE).recover(0.25f)
                    .build(),
            new Skill.Builder(World.W_GARLIC, "蒜雾", "八个方向撒缴械蒜头", 13f)
                    .mode(Skill.MODE_PROJECTILE).shape(Skill.SHAPE_RADIAL)
                    .shots(8).spread((float) (Math.PI / 4)).speed(900f).life(0.6f).radius(10f)
                    .disarm(2f).bullet(World.SP_DISARM).vfx(Fx.SMOKE).recover(0.22f)
                    .build(),
            // ---------- 梗角色 ----------
            new Skill.Builder(World.W_DOGE, "狂吠", "不管连击，直接来一发爆发吼", 12f)
                    .mode(Skill.MODE_AREA).shape(Skill.SHAPE_FAN)
                    .range(280f).half(100f).dmg(24f).knock(220f).interrupt()
                    .vfx(Fx.SHOCK).recover(1.15f)
                    .build(),
            new Skill.Builder(World.W_HAJIMI, "炸毛冲", "向前猛冲，落地炸毛", 12f)
                    .mode(Skill.MODE_BLINK).shape(Skill.SHAPE_POINT)
                    .range(200f).radius(160f).dmg(14f).knock(150f)
                    .vfx(Fx.STAR).recover(0.20f)
                    .build(),
            new Skill.Builder(World.W_PING, "长鸣", "长鸣一声，大范围照出敌人并减速", 14f)
                    .mode(Skill.MODE_AREA).shape(Skill.SHAPE_SELF)
                    .range(520f).reveal(2f).slow(1.5f).vfx(Fx.RING).recover(0.35f)
                    .build(),
            new Skill.Builder(World.W_BALL, "花式运球", "八个方向运球，撞墙反弹", 12f)
                    .mode(Skill.MODE_PROJECTILE).shape(Skill.SHAPE_RADIAL)
                    .shots(8).spread((float) (Math.PI / 4)).speed(900f).life(1.6f).radius(9f)
                    .dmg(10f).bounce(2).bullet(World.SP_BALL).vfx(Fx.STAR).recover(0.20f)
                    .build(),
            new Skill.Builder(World.W_PENGUIN, "连滑", "连滑两段，撞到的都会被铲", 11f)
                    .mode(Skill.MODE_DASH).shape(Skill.SHAPE_POINT)
                    .shots(2).speed(640f).dash(0.42f).range(270f)
                    .vfx(Fx.TRACE).recover(0.25f)
                    .build(),
            new Skill.Builder(World.W_FISH, "跃水", "向前跃水，砸地回血", 13f)
                    .mode(Skill.MODE_BLINK).shape(Skill.SHAPE_POINT)
                    .range(220f).radius(160f).dmg(12f).heal(15f)
                    .vfx(Fx.WATER).recover(0.30f)
                    .build(),
    };

    public static final String[] NAME = new String[ALL.length];
    public static final String[] DESC = new String[ALL.length];
    public static final float[] CD = new float[ALL.length];

    static {
        // 注意：这里不能碰 World 的运行时字段，否则会踩到静态初始化顺序（World -> Skills -> World）
        for (Skill s : ALL) {
            if (s.role < 0 || s.role >= ALL.length) continue;
            NAME[s.role] = s.name;
            DESC[s.role] = s.desc;
            CD[s.role] = s.cd;
        }
        // 漏填的角色给个兜底数据，避免选人界面出现 null
        for (int i = 0; i < ALL.length; i++) {
            if (NAME[i] == null) {
                NAME[i] = "技能 " + i;
                DESC[i] = "（未配置）";
                CD[i] = 12f;
            }
        }
    }

    private Skills() {
    }

    public static Skill of(int role) {
        int k = Math.abs(role) % ALL.length;
        for (Skill s : ALL) if (s.role == k) return s;
        return ALL[0];
    }

    public static int count() {
        return ALL.length;
    }
}
