package com.fsx.poisonarena;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    FrameLayout root;
    final Handler ui = new Handler(Looper.getMainLooper());
    SharedPreferences prefs;
    String myName = "";

    GameServer server;
    GameClient client;
    Session session;
    GameView gv;

    TextView lobbyPlayers, lobbyInfo, lobbyHint;
    boolean inLobby;
    Runnable lobbyPoll;
    boolean inGame;
    boolean resultShown;
    Runnable resultPoll;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        android.os.StrictMode.setThreadPolicy(new android.os.StrictMode.ThreadPolicy.Builder().permitAll().build());
        prefs = getSharedPreferences("pa", MODE_PRIVATE);
        myName = prefs.getString("name", "玩家" + (100 + (int) (Math.random() * 800)));
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0B0F14);
        setContentView(root);
        immerse();
        showMenu();
    }

    void immerse() {
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) immerse();
    }

    // ---------------- 菜单 ----------------
    void clearRoot() {
        inLobby = false;
        inGame = false;
        root.removeAllViews();
    }

    LinearLayout panel(int widthDp) {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setGravity(Gravity.CENTER_HORIZONTAL);
        p.setPadding(Ui.dp(this, 26), Ui.dp(this, 24), Ui.dp(this, 26), Ui.dp(this, 24));
        p.setBackground(Ui.round(0xF0141A21, Ui.dp(this, 28)));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Ui.dp(this, widthDp), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        p.setLayoutParams(lp);
        return p;
    }

    void showMenu() {
        stopSession();
        clearRoot();

        LinearLayout p = panel(380);

        TextView title = Ui.text(this, "毒圈竞技场", 34, 0xFF3DDC84, true);
        title.setGravity(Gravity.CENTER);
        p.addView(title);
        TextView sub = Ui.text(this, "局域网 · 俯视 2.5D · 举盾 / 射击 / 缩圈", 13, 0xFF8B97A6, false);
        sub.setGravity(Gravity.CENTER);
        p.addView(sub);
        p.addView(Ui.spacer(this, 20));

        final EditText nameField = Ui.input(this, "昵称", myName);
        p.addView(nameField, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52)));
        p.addView(Ui.spacer(this, 14));

        TextView host = Ui.button(this, "创建房间", 0xFF3DDC84, 0xFF06210F);
        host.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                myName = sanitize(nameField.getText().toString());
                prefs.edit().putString("name", myName).apply();
                startHost();
            }
        });
        p.addView(host, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 58)));
        p.addView(Ui.spacer(this, 10));

        TextView join = Ui.button(this, "加入房间", 0xFF2E6DF6, 0xFFFFFFFF);
        join.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                myName = sanitize(nameField.getText().toString());
                prefs.edit().putString("name", myName).apply();
                showJoin();
            }
        });
        p.addView(join, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 58)));

        p.addView(Ui.spacer(this, 14));
        TextView hint = Ui.text(this, "同一 WiFi 下 2~8 人 · 一人建房其余加入", 12, 0xFF6B7684, false);
        hint.setGravity(Gravity.CENTER);
        p.addView(hint);

        root.addView(p);
    }

    String sanitize(String s) {
        s = s == null ? "" : s.trim();
        if (s.length() > 10) s = s.substring(0, 10);
        if (s.isEmpty()) s = "玩家" + (100 + (int) (Math.random() * 800));
        return s;
    }

    void startHost() {
        server = new GameServer();
        try {
            server.start(myName);
        } catch (IOException e) {
            server = null;
            toast("创建失败：" + e.getMessage() + "（端口被占用？）");
            return;
        }
        session = server;
        showLobby(true);
    }

    // ---------------- 加入 ----------------
    void showJoin() {
        clearRoot();
        LinearLayout p = panel(520);

        TextView title = Ui.text(this, "加入房间", 28, 0xFFE6EDF3, true);
        title.setGravity(Gravity.CENTER);
        p.addView(title);
        p.addView(Ui.spacer(this, 8));
        TextView tip = Ui.text(this, "自动扫描同一 WiFi 下正在等待的房间", 12, 0xFF8B97A6, false);
        tip.setGravity(Gravity.CENTER);
        p.addView(tip);
        p.addView(Ui.spacer(this, 12));

        final LinearLayout listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        ScrollView sc = new ScrollView(this);
        sc.addView(listBox);
        p.addView(sc, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 150)));

        p.addView(Ui.spacer(this, 10));
        final EditText ipField = Ui.input(this, "房主 IP，例如 192.168.1.23", "");
        p.addView(ipField, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52)));
        p.addView(Ui.spacer(this, 12));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView back = Ui.ghostButton(this, "返回", 0xFFB8C2CE);
        TextView scan = Ui.ghostButton(this, "重新扫描", 0xFFB8C2CE);
        TextView go = Ui.button(this, "连接", 0xFF3DDC84, 0xFF06210F);
        LinearLayout.LayoutParams w1 = new LinearLayout.LayoutParams(0, Ui.dp(this, 54), 1f);
        LinearLayout.LayoutParams w2 = new LinearLayout.LayoutParams(0, Ui.dp(this, 54), 1.3f);
        row.addView(back, w1);
        row.addView(scan, w1);
        row.addView(go, w2);
        p.addView(row);
        root.addView(p);

        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showMenu(); }
        });
        go.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                String ip = ipField.getText().toString().trim();
                if (ip.isEmpty()) { toast("请输入房主 IP"); return; }
                connectTo(ip);
            }
        });
        scan.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { doScan(listBox, ipField); }
        });
        doScan(listBox, ipField);
    }

    void doScan(final LinearLayout listBox, final EditText ipField) {
        listBox.removeAllViews();
        final TextView loading = Ui.text(this, "扫描中…", 14, 0xFF8B97A6, false);
        listBox.addView(loading);
        new Thread(new Runnable() {
            public void run() {
                final List<GameClient.Room> rooms = GameClient.discover(1500);
                ui.post(new Runnable() {
                    public void run() {
                        listBox.removeAllViews();
                        if (rooms.isEmpty()) {
                            listBox.addView(Ui.text(MainActivity.this, "没扫到房间，可手动输入房主 IP", 14, 0xFF8B97A6, false));
                            return;
                        }
                        for (final GameClient.Room r : rooms) {
                            String label = r.name + "  " + r.players + "人  " + r.ip
                                    + (r.state == World.LOBBY ? "  · 等待中" : "  · 已开始");
                            TextView t = Ui.ghostButton(MainActivity.this, label, 0xFFE6EDF3);
                            t.setTextSize(14);
                            t.setOnClickListener(new View.OnClickListener() {
                                public void onClick(View v) {
                                    ipField.setText(r.ip);
                                    connectTo(r.ip);
                                }
                            });
                            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(MainActivity.this, 46));
                            lp.bottomMargin = Ui.dp(MainActivity.this, 6);
                            listBox.addView(t, lp);
                        }
                    }
                });
            }
        }).start();
    }

    void connectTo(final String ip) {
        toast("连接 " + ip + " …");
        new Thread(new Runnable() {
            public void run() {
                GameClient c = new GameClient();
                try {
                    c.connect(ip, myName);
                } catch (Exception e) {
                    ui.post(new Runnable() {
                        public void run() { toast("连接失败，检查是否同一 WiFi / IP 是否正确"); }
                    });
                    return;
                }
                client = c;
                session = c;
                ui.post(new Runnable() {
                    public void run() { showLobby(false); }
                });
            }
        }).start();
    }

    // ---------------- 房间 ----------------
    void showLobby(final boolean isHost) {
        clearRoot();
        inLobby = true;
        LinearLayout p = panel(500);

        TextView title = Ui.text(this, isHost ? "房间已创建" : "已加入房间", 26, 0xFFE6EDF3, true);
        title.setGravity(Gravity.CENTER);
        p.addView(title);
        p.addView(Ui.spacer(this, 6));

        String ipText = isHost ? ("本机 IP  " + GameClient.localIp() + "   端口 " + Proto.PORT_TCP)
                : "已连接房主";
        lobbyInfo = Ui.text(this, ipText, 13, 0xFF8B97A6, false);
        lobbyInfo.setGravity(Gravity.CENTER);
        p.addView(lobbyInfo);
        p.addView(Ui.spacer(this, 10));

        lobbyPlayers = Ui.text(this, "", 15, 0xFFE6EDF3, false);
        lobbyPlayers.setGravity(Gravity.START);
        lobbyPlayers.setPadding(Ui.dp(this, 18), Ui.dp(this, 12), Ui.dp(this, 18), Ui.dp(this, 12));
        lobbyPlayers.setBackground(Ui.round(0xFF10161D, Ui.dp(this, 16)));
        p.addView(lobbyPlayers, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 118)));
        p.addView(Ui.spacer(this, 8));

        lobbyHint = Ui.text(this, isHost ? "等人进来后点开始。人少可以补机器人。" : "等待房主开始…",
                13, 0xFF6B7684, false);
        lobbyHint.setGravity(Gravity.CENTER);
        p.addView(lobbyHint);
        p.addView(Ui.spacer(this, 12));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        if (isHost) {
            TextView bot = Ui.ghostButton(this, "+ 机器人", 0xFFB8C2CE);
            bot.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    server.addBot();
                    refreshLobby();
                }
            });
            TextView start = Ui.button(this, "开始游戏", 0xFF3DDC84, 0xFF06210F);
            start.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    server.startMatch();
                }
            });
            row.addView(bot, new LinearLayout.LayoutParams(0, Ui.dp(this, 54), 1f));
            row.addView(start, new LinearLayout.LayoutParams(0, Ui.dp(this, 54), 1.4f));
        } else {
            TextView leave = Ui.ghostButton(this, "离开", 0xFFB8C2CE);
            leave.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { showMenu(); }
            });
            row.addView(leave, new LinearLayout.LayoutParams(0, Ui.dp(this, 54), 1f));
        }
        p.addView(row);
        p.addView(Ui.spacer(this, 8));

        TextView quit = Ui.ghostButton(this, isHost ? "解散房间" : "离开房间", 0xFF8B97A6);
        quit.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showMenu(); }
        });
        p.addView(quit, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48)));

        root.addView(p);
        refreshLobby();

        lobbyPoll = new Runnable() {
            public void run() {
                if (!inLobby) return;
                refreshLobby();
                if (session != null) {
                    String err = session.error();
                    if (err != null) {
                        toast(err);
                        showMenu();
                        return;
                    }
                    Snap s = session.snap();
                    if (s != null && s.state != World.LOBBY) {
                        startGameView();
                        return;
                    }
                }
                ui.postDelayed(this, 350);
            }
        };
        ui.postDelayed(lobbyPoll, 350);
    }

    void refreshLobby() {
        if (session == null || lobbyPlayers == null) return;
        List<String> names = session.lobbyNames();
        StringBuilder sb = new StringBuilder();
        int i = 1;
        for (String n : names) {
            sb.append(i++).append(".  ").append(n);
            if (session.myId() >= 0) {
                // 自己不加标记，避免和名字冲突
            }
            sb.append('\n');
        }
        if (names.isEmpty()) sb.append("连接中…\n");
        lobbyPlayers.setText(sb.toString().trim());
        if (lobbyHint != null) {
            lobbyHint.setText(names.size() + " / " + Proto.MAXP + " 人"
                    + (server != null ? " · 点开始进入对局" : " · 等待房主开始"));
        }
    }

    // ---------------- 对局 ----------------
    void startGameView() {
        inLobby = false;
        inGame = true;
        resultShown = false;
        if (gv != null) {
            gv.stop();
            gv = null;
        }
        root.removeAllViews();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        gv = new GameView(this, session, new GameView.Listener() {
            public void onMatchOver() { showResults(); }

            public void onDisconnected(String msg) {
                if (inGame) {
                    toast(msg);
                    showMenu();
                }
            }
        });
        root.addView(gv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    void showResults() {
        if (resultShown || root == null) return;
        resultShown = true;
        final boolean isHost = server != null;

        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(0xE60A0E13);
        LinearLayout p = panel(600);
        p.setPadding(Ui.dp(this, 22), Ui.dp(this, 14), Ui.dp(this, 22), Ui.dp(this, 14));

        TextView title = Ui.text(this, "对局结算", 24, 0xFFFFD54F, true);
        title.setGravity(Gravity.CENTER);
        p.addView(title);
        p.addView(Ui.spacer(this, 4));
        TextView sub = Ui.text(this, "按存活时间排序，时间相同看伤害", 11, 0xFF8B97A6, false);
        sub.setGravity(Gravity.CENTER);
        p.addView(sub);
        p.addView(Ui.spacer(this, 10));

        final LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.addView(resultHeader());
        ScrollView sc = new ScrollView(this);
        sc.addView(rows);
        p.addView(sc, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 158)));

        TextView refreshHint = Ui.text(this, "正在统计…", 11, 0xFF6B7684, false);
        refreshHint.setGravity(Gravity.CENTER);
        p.addView(refreshHint);
        p.addView(Ui.spacer(this, 10));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView back = Ui.ghostButton(this, isHost ? "解散房间" : "离开房间", 0xFFB8C2CE);
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showMenu(); }
        });
        row.addView(back, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f));
        if (isHost) {
            TextView again = Ui.button(this, "再来一局", 0xFF3DDC84, 0xFF06210F);
            again.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    server.startMatch();
                    startGameView();
                }
            });
            row.addView(again, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1.2f));
        } else {
            TextView again = Ui.button(this, "回到对局", 0xFF3DDC84, 0xFF06210F);
            again.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { startGameView(); }
            });
            row.addView(again, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1.2f));
        }
        p.addView(row);
        overlay.addView(p);
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final TextView hintRef = refreshHint;
        resultPoll = new Runnable() {
            public void run() {
                if (!resultShown) return;
                List<Result> rs = session.results();
                if (rs != null) {
                    fillResults(rows, rs, session.myId());
                    hintRef.setText("");
                }
                // 房主开了下一局 → 自动回到对局（tick 会被 startMatch 归零，不能靠 tick 判断）
                Snap s = session.snap();
                if (s != null && s.state != World.OVER) {
                    resultShown = true;
                    startGameView();
                    return;
                }
                ui.postDelayed(this, 400);
            }
        };
        ui.postDelayed(resultPoll, 200);
    }

    LinearLayout resultHeader() {
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setPadding(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 4));
        TextView a = Ui.text(this, "排名", 10, 0xFF6B7684, false);
        a.setWidth(Ui.dp(this, 44));
        TextView nm = Ui.text(this, "玩家", 10, 0xFF6B7684, false);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        TextView st = Ui.text(this, "存活", 10, 0xFF6B7684, false);
        st.setWidth(Ui.dp(this, 74));
        TextView dm = Ui.text(this, "伤害", 10, 0xFF6B7684, false);
        dm.setWidth(Ui.dp(this, 62));
        TextView kl = Ui.text(this, "击杀", 10, 0xFF6B7684, false);
        kl.setWidth(Ui.dp(this, 50));
        line.addView(a);
        line.addView(nm, nlp);
        line.addView(st);
        line.addView(dm);
        line.addView(kl);
        return line;
    }

    void fillResults(LinearLayout rows, List<Result> rs, int myId) {
        rows.removeAllViews();
        rows.addView(resultHeader());
        int rank = 1;
        for (Result r : rs) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
            if (r.id == myId) line.setBackground(Ui.round(0x223DDC84, Ui.dp(this, 10)));
            TextView a = Ui.text(this, "#" + rank, 14, rank == 1 ? 0xFFFFD54F : 0xFFB8C2CE, rank == 1);
            a.setWidth(Ui.dp(this, 44));
            TextView nm = Ui.text(this, r.name, 14, 0xFFE6EDF3, r.id == myId);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            TextView st = Ui.text(this, String.format("%.1fs", r.survival), 13, 0xFF8B97A6, false);
            st.setWidth(Ui.dp(this, 74));
            TextView dm = Ui.text(this, String.valueOf(r.damage), 13,
                    r.damage > 0 ? 0xFFE6EDF3 : 0xFF8B97A6, false);
            dm.setWidth(Ui.dp(this, 62));
            TextView kl = Ui.text(this, String.valueOf(r.kills), 13, 0xFF8B97A6, false);
            kl.setWidth(Ui.dp(this, 50));
            line.addView(a);
            line.addView(nm, nlp);
            line.addView(st);
            line.addView(dm);
            line.addView(kl);
            rows.addView(line);
            rank++;
        }
    }

    // ---------------- 收尾 ----------------
    void stopSession() {
        inLobby = false;
        if (lobbyPoll != null) ui.removeCallbacks(lobbyPoll);
        if (resultPoll != null) ui.removeCallbacks(resultPoll);
        if (gv != null) {
            gv.stop();
            gv = null;
        }
        if (session != null) {
            session.close();
            session = null;
        }
        server = null;
        client = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onBackPressed() {
        if (inGame) {
            showMenu();
        } else if (inLobby) {
            showMenu();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (lobbyPoll != null) ui.removeCallbacks(lobbyPoll);
        if (resultPoll != null) ui.removeCallbacks(resultPoll);
        if (gv != null) gv.stop();
        if (session != null) session.close();
    }
}
