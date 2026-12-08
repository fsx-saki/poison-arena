package com.fsx.poisonarena;

/** 玩家一帧操作：移动摇杆 + 瞄准摇杆 + 举盾. */
public final class Input {
    public float mx, my;   // 移动方向 [-1,1]
    public float ax, ay;   // 瞄准方向 [-1,1]
    public boolean fire;   // 开火键
    public boolean shield; // 老版本举盾（保留字段，不再使用）
    public int summoner;   // 召唤师技能：1 = 这一帧按下了
    public int skill;      // 角色技能：1 = 这一帧按下了
    public boolean aimSnap;  // 这一帧朝向直接对准 aim，不做转身过渡

    public void set(Input o) {
        mx = o.mx; my = o.my; ax = o.ax; ay = o.ay; fire = o.fire; shield = o.shield;
        summoner = o.summoner;
        skill = o.skill;
        aimSnap = o.aimSnap;
    }

    public void clear() {
        mx = 0; my = 0; ax = 0; ay = 0; fire = false; shield = false; summoner = 0;
    }
}
