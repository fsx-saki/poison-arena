package com.fsx.poisonarena;

import java.util.Locale;

/**
 * 平衡性采样：8 个机器人自由混战，跑若干局，统计每个角色的
 * 伤害 / 击杀 / 存活率。纯逻辑，不开模拟器。
 *
 *   javac -d out World.java MapData.java Snap.java Input.java Proto.java Result.java Skill.java Skills.java Fx.java tools/BalanceSim.java
 *   java -cp out com.fsx.poisonarena.BalanceSim [局数]
 *
 * 注意：机器人的强度不等于真人强度，这里只看「同一个机器人脑子换不同角色」
 * 的相对差距，用来找明显过强 / 过弱的角色。
 */
public final class BalanceSim {

    static final int SLOTS = 8;

    public static void main(String[] a) {
        int rounds = a.length > 0 ? Integer.parseInt(a[0]) : 15;
        int nw = World.WEAPONS.length;

        int[] games = new int[nw];
        double[] dmg = new double[nw];
        double[] kills = new double[nw];
        double[] alive = new double[nw];
        double[] survive = new double[nw];

        for (int r = 0; r < rounds; r++) {
            World w = new World();
            w.mode = World.MODE_POISON;
            w.reset();

            int[] weapon = new int[SLOTS];
            for (int i = 0; i < SLOTS; i++) {
                weapon[i] = (r * SLOTS + i) % nw;
                World.P p = w.addPlayer(i + 1, "B" + i, true);
                p.weapon = weapon[i];
            }
            w.enterSelect();
            for (int i = 0; i < SLOTS; i++) {
                World.P p = w.players.get(i);
                p.weapon = weapon[i];
                p.picked = true;
            }
            w.startMatch();

            int guard = 0;
            while (w.state != World.OVER && guard++ < 60 * 160) w.update(1f / 60f);

            for (int i = 0; i < SLOTS; i++) {
                World.P p = w.players.get(i);
                int k = weapon[i];
                games[k]++;
                dmg[k] += p.dmg;
                kills[k] += p.kills;
                if (p.alive) alive[k] += 1;
                survive[k] += Math.min(World.MATCH_MAX, p.alive ? World.MATCH_MAX : p.deathT);
            }
            System.out.printf(Locale.US, "round %2d  state=%d  t=%.0f%n", r + 1, w.state, w.time);
        }

        System.out.println();
        System.out.printf(Locale.US, "%-8s %5s %8s %7s %7s %8s%n",
                "角色", "局数", "均伤", "均杀", "存活率", "均存活");
        int order = 0;
        double[] score = new double[nw];
        for (int i = 0; i < nw; i++) {
            if (games[i] == 0) continue;
            score[i] = dmg[i] / games[i];
        }
        Integer[] idx = new Integer[nw];
        for (int i = 0; i < nw; i++) idx[i] = i;
        java.util.Arrays.sort(idx, new java.util.Comparator<Integer>() {
            public int compare(Integer x, Integer y) { return Double.compare(score[y], score[x]); }
        });
        for (int i : idx) {
            if (games[i] == 0) continue;
            System.out.printf(Locale.US, "%-8s %5d %8.1f %7.2f %6.0f%% %8.1f%n",
                    World.WEAPONS[i].name, games[i],
                    dmg[i] / games[i], kills[i] / games[i],
                    100.0 * alive[i] / games[i], survive[i] / games[i]);
        }
    }
}
