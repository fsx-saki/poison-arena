package com.fsx.poisonarena;

/** 一局结算的一行. */
public final class Result {
    public int id;
    public String name;
    public float survival;  // 存活秒数
    public int damage;      // 造成的总伤害
    public int kills;
    public int score;       // 据点模式攒到的分
    public int color;

    public Result() {
        name = "";
    }
}
