package com.fsx.poisonarena;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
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
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    /** 主界面显示的版本号，用来确认装的是哪一版 */
    public static final String VERSION = "v2.6.5";
    FrameLayout root;
    final Handler ui = new Handler(Looper.getMainLooper());
    SharedPreferences prefs;
    String myName = "";
    EditText nameField;         // 主界面昵称输入框，进公开房前用它覆盖旧昵称

    GameServer server;
    GameClient client;
    Session session;
    GameView gv;

    // 首页（在线房间列表）
    boolean menuAlive;
    LinearLayout onlineRooms;
    TextView onlineStatus;
    Runnable roomPoll;
    String onlineRoom = "";

    TextView lobbyPlayers, lobbyInfo, lobbyHint, modeLabel;
    LinearLayout modeRow;
    boolean hostMode;
    boolean inLobby, inSelect;
    TextView readyBtn, selectHint, selectCount, confirmBtn;
    View selectList;
    LinearLayout selectInfo;
    PortraitView portrait;
    SelectBg selectBg;
    View[] cardViews;
    int selKind = -1;
    int sumKind = 0;
    View[] sumViews;
    String inSelectKey = "";
    Runnable lobbyPoll;
    boolean inGame;
    boolean resultShown;
    Runnable resultPoll;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        android.os.StrictMode.setThreadPolicy(new android.os.StrictMode.ThreadPolicy.Builder().permitAll().build());
        // 调试：只带 --ez grassdemo true 启动时才用演示地图，否则一律正常随机图
        World.demoGrass = getIntent() != null
                && getIntent().getBooleanExtra("grassdemo", false);
        prefs = getSharedPreferences("pa", MODE_PRIVATE);
        Audio.init(this);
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
    protected void onPause() {
        super.onPause();
        Audio.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Audio.onResume();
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

    /** 右上角设置齿轮：任何界面都能点开，调 BGM / 音效音量 */
    void addGear(int rightDp) {
        if (root == null) return;
        TextView g = new TextView(this);
        g.setText("⚙");
        g.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 17);
        g.setTextColor(0xFFC8D2DD);
        g.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable bg = Ui.round(0xB3121A23, Ui.dp(this, 22));
        bg.setStroke(Ui.dp(this, 1), 0x33FFFFFF);
        g.setBackground(bg);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Ui.dp(this, 40), Ui.dp(this, 40));
        lp.gravity = Gravity.TOP | Gravity.END;
        lp.topMargin = Ui.dp(this, 10);
        lp.rightMargin = Ui.dp(this, rightDp);
        g.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Audio.click();
                showSettings();
            }
        });
        root.addView(g, lp);
    }

    void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 22), Ui.dp(this, 16), Ui.dp(this, 22), Ui.dp(this, 4));

        final TextView bgmLab = Ui.text(this, "背景音乐  " + Audio.bgmVolume() + "%", 14, 0xFFE6EDF3, true);
        box.addView(bgmLab);
        SeekBar bgm = new SeekBar(this);
        bgm.setMax(100);
        bgm.setProgress(Audio.bgmVolume());
        box.addView(bgm);
        box.addView(Ui.spacer(this, 10));

        final TextView sfxLab = Ui.text(this, "音效  " + Audio.sfxVolume() + "%", 14, 0xFFE6EDF3, true);
        box.addView(sfxLab);
        SeekBar sfx = new SeekBar(this);
        sfx.setMax(100);
        sfx.setProgress(Audio.sfxVolume());
        box.addView(sfx);

        SeekBar.OnSeekBarChangeListener l = new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int v, boolean fromUser) {
                Audio.setVolumes(bgm.getProgress(), sfx.getProgress());
                bgmLab.setText("背景音乐  " + bgm.getProgress() + "%");
                sfxLab.setText("音效  " + sfx.getProgress() + "%");
                if (fromUser && sb == sfx) Audio.click();
            }

            public void onStartTrackingTouch(SeekBar sb) {
            }

            public void onStopTrackingTouch(SeekBar sb) {
            }
        };
        bgm.setOnSeekBarChangeListener(l);
        sfx.setOnSeekBarChangeListener(l);

        new AlertDialog.Builder(this)
                .setTitle("设置")
                .setView(box)
                .setPositiveButton("关闭", null)
                .show();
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
        Audio.menuMusic();
        stopSession();
        clearRoot();
        onlineRoom = "";
        menuAlive = true;

        LinearLayout p = panel(560);
        p.setPadding(Ui.dp(this, 24), Ui.dp(this, 18), Ui.dp(this, 24), Ui.dp(this, 16));

        // ---------- 标题 ----------
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.addView(Ui.text(this, "神人vs入机", 31, 0xFF3DDC84, true));
        titleCol.addView(Ui.text(this, "在线联机 · 局域网 · 12 个角色", 12, 0xFF8B97A6, false));
        head.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView badge = Ui.text(this, VERSION, 11, 0xFF06210F, true);
        badge.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
        badge.setBackground(Ui.round(0xFF3DDC84, Ui.dp(this, 12)));
        head.addView(badge);
        p.addView(head);
        p.addView(Ui.spacer(this, 14));

        // ---------- 昵称 ----------
        final EditText field = Ui.input(this, "昵称", myName);
        nameField = field;
        p.addView(field, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 50)));
        p.addView(Ui.spacer(this, 12));

        // ---------- 在线房间（主入口） ----------
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 12));
        card.setBackground(Ui.round(0xFF10161D, Ui.dp(this, 18)));

        LinearLayout cardHead = new LinearLayout(this);
        cardHead.setOrientation(LinearLayout.HORIZONTAL);
        cardHead.setGravity(Gravity.CENTER_VERTICAL);
        cardHead.addView(Ui.text(this, "在线房间", 18, 0xFFE6EDF3, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        onlineStatus = Ui.text(this, "连接中…", 11, 0xFF8B97A6, false);
        onlineStatus.setGravity(Gravity.END);
        cardHead.addView(onlineStatus);
        card.addView(cardHead);

        TextView onlineHint = Ui.text(this, "服务器上的公开房，随到随打；官网能实时观战", 11, 0xFF6B7684, false);
        card.addView(onlineHint);
        card.addView(Ui.spacer(this, 8));

        onlineRooms = new LinearLayout(this);
        onlineRooms.setOrientation(LinearLayout.VERTICAL);
        card.addView(onlineRooms);
        card.addView(Ui.spacer(this, 6));

        LinearLayout cardFoot = new LinearLayout(this);
        cardFoot.setOrientation(LinearLayout.HORIZONTAL);
        TextView refresh = Ui.ghostButton(this, "刷新", 0xFFB8C2CE);
        refresh.setTextSize(13);
        TextView site = Ui.ghostButton(this, "官网 / 观战", 0xFF9FD8E8);
        site.setTextSize(13);
        LinearLayout.LayoutParams f1 = new LinearLayout.LayoutParams(0, Ui.dp(this, 38), 1f);
        LinearLayout.LayoutParams f2 = new LinearLayout.LayoutParams(0, Ui.dp(this, 38), 1.4f);
        f1.setMargins(0, 0, Ui.dp(this, 6), 0);
        cardFoot.addView(refresh, f1);
        cardFoot.addView(site, f2);
        card.addView(cardFoot);
        p.addView(card);
        p.addView(Ui.spacer(this, 10));

        // ---------- 局域网 ----------
        LinearLayout lanRow = new LinearLayout(this);
        lanRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView host = Ui.button(this, "局域网开房", 0xFF3DDC84, 0xFF06210F);
        host.setTextSize(15);
        TextView join = Ui.button(this, "加入房间", 0xFF2E6DF6, 0xFFFFFFFF);
        join.setTextSize(15);
        LinearLayout.LayoutParams h1 = new LinearLayout.LayoutParams(0, Ui.dp(this, 50), 1f);
        LinearLayout.LayoutParams h2 = new LinearLayout.LayoutParams(0, Ui.dp(this, 50), 1f);
        h1.setMargins(0, 0, Ui.dp(this, 5), 0);
        h2.setMargins(Ui.dp(this, 5), 0, 0, 0);
        lanRow.addView(host, h1);
        lanRow.addView(join, h2);
        p.addView(lanRow);
        p.addView(Ui.spacer(this, 8));

        TextView training = Ui.ghostButton(this, "单机训练营（木桩 / 无限冷却）", 0xFFB8C2CE);
        training.setTextSize(14);
        p.addView(training, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 46)));

        p.addView(Ui.spacer(this, 12));
        TextView ver = Ui.text(this, "服务器 " + ArenaApi.HOST + ":" + ArenaApi.PORT + " · 官网友好，欢迎来观战",
                10, 0xFF4E5865, false);
        ver.setGravity(Gravity.CENTER);
        p.addView(ver);

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setGravity(Gravity.CENTER);
        holder.addView(p);
        sv.addView(holder);
        root.addView(sv);

        // ---------- 交互 ----------
        host.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                pullName();
                startHost();
            }
        });
        join.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                pullName();
                showJoin();
            }
        });
        training.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                pullName();
                startHost();
                if (server == null) return;
                server.setMode(World.MODE_TRAINING);
                server.setReady(true);
                refreshLobby();
            }
        });
        refresh.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { loadRooms(); }
        });
        site.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(ArenaApi.SITE)));
                } catch (Throwable e) {
                    toast("没有浏览器可以打开 " + ArenaApi.SITE);
                }
            }
        });

        loadRooms();
        addGear(8);
    }

    /** 一句话说清连不上的原因（给用户看，也方便反馈） */
    static String briefError(Object e) {
        if (e == null) return "";
        String s = e instanceof Throwable ? ((Throwable) e).toString() : String.valueOf(e);
        if (s == null) return "";
        if (s.contains("CLEARTEXT")) return "系统拦截了明文 HTTP（网络策略）";
        if (s.contains("ENETUNREACH") || s.contains("Network is unreachable")) return "手机没有可用网络";
        if (s.contains("timed out") || s.contains("Timeout") || s.contains("SocketTimeout")) return "连接超时，服务器或网络较慢";
        if (s.contains("ECONNREFUSED") || s.contains("Connection refused")) return "服务器没开这个端口";
        if (s.contains("Unable to resolve host") || s.contains("UnknownHost")) return "域名解析失败";
        if (s.length() > 90) s = s.substring(0, 90) + "…";
        return s;
    }

    /** 拉一次服务器房间列表并重画首页卡片 */
    void loadRooms() {
        final LinearLayout box = onlineRooms;
        final TextView status = onlineStatus;
        if (box == null) return;
        if (roomPoll != null) ui.removeCallbacks(roomPoll);
        boolean first = status.getText().toString().equals("连接中…");
        if (first || status.getText().length() == 0) status.setText("连接中…");
        new Thread(new Runnable() {
            public void run() {
                List<ArenaApi.Room> rs = null;
                String err = null;
                try {
                    rs = ArenaApi.rooms();
                } catch (Exception e) {
                    err = e.toString();
                }
                final List<ArenaApi.Room> fr = rs;
                final String fe = err;
                ui.post(new Runnable() {
                    public void run() {
                        if (!menuAlive || box != onlineRooms) return;
                        box.removeAllViews();
                        if (fr == null) {
                            status.setText("连不上服务器");
                            box.addView(Ui.text(MainActivity.this,
                                    "服务器暂时不可达，局域网模式不受影响", 12, 0xFF9AA4B2, false));
                            box.addView(Ui.text(MainActivity.this, briefError(fe), 10, 0xFF6B7684, false));
                            roomPoll = new Runnable() {
                                public void run() { if (menuAlive) loadRooms(); }
                            };
                            ui.postDelayed(roomPoll, 6000);
                            return;
                        }
                        int people = 0;
                        int open = 0;
                        for (ArenaApi.Room r : fr) {
                            people += r.players;
                            if (r.state == 0) open++;
                        }
                        status.setText(fr.isEmpty() ? "暂无房间"
                                : (open > 0 ? "在线 · " + open + " 间可进 · " + people + " 人"
                                : "在线 · " + people + " 人在打"));
                        if (fr.isEmpty()) {
                            box.addView(Ui.text(MainActivity.this,
                                    "现在没有开着的房间，先去局域网打一局", 12, 0xFF9AA4B2, false));
                        } else {
                            for (final ArenaApi.Room r : fr) box.addView(roomRow(r));
                        }
                        // 首页 6 秒轮一次，房间状态自己会变（离开首页就停）
                        roomPoll = new Runnable() {
                            public void run() { if (menuAlive) loadRooms(); }
                        };
                        ui.postDelayed(roomPoll, 6000);
                    }
                });
            }
        }).start();
    }

    /** 首页里的一行房间：名字 + 状态 + 进入按钮 */
    View roomRow(final ArenaApi.Room r) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(this, r.name, 14, 0xFFE6EDF3, true));
        String meta = World.MODE_NAME[Math.max(0, Math.min(3, r.mode))]
                + " · " + ArenaApi.stateName(r.state) + " · " + r.players + " 人";
        if (r.humans > 0) meta += "（真人 " + r.humans + "）";
        col.addView(Ui.text(this, meta, 11, 0xFF8B97A6, false));
        row.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        boolean joinable = r.state == 0;
        TextView btn = Ui.button(this, joinable ? "进入" : "进行中", 
                joinable ? 0xFF2E6DF6 : 0x332E6DF6,
                joinable ? 0xFFFFFFFF : 0xFF8B97A6);
        btn.setTextSize(13);
        btn.setPadding(Ui.dp(this, 18), Ui.dp(this, 8), Ui.dp(this, 18), Ui.dp(this, 8));
        btn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (r.state != 0) {
                    toast("这局正在进行，等它打完回大厅再进");
                    loadRooms();
                    return;
                }
                connectOnline(r);
            }
        });
        row.addView(btn, new LinearLayout.LayoutParams(
                Ui.dp(this, 96), Ui.dp(this, 36)));
        return row;
    }

    void connectOnline(final ArenaApi.Room room) {
        pullName();                 // 公开房也要用主界面刚输入的昵称，而不是启动时的旧名字
        toast("连接 " + room.name + " …");
        new Thread(new Runnable() {
            public void run() {
                GameClient c = new GameClient();
                try {
                    String name = URLEncoder.encode(myName, "UTF-8");
                    c.connectWs(ArenaApi.HOST, ArenaApi.PORT,
                            "/arena/ws?room=" + room.id + "&mode=play&name=" + name, myName);
                } catch (final Exception e) {
                    client = null;
                    ui.post(new Runnable() {
                        public void run() {
                            toast("进不去：" + room.name + "\n" + briefError(e));
                        }
                    });
                    return;
                }
                client = c;
                session = c;
                onlineRoom = room.name;
                ui.post(new Runnable() {
                    public void run() {
                        menuAlive = false;
                        showLobby(false);
                    }
                });
            }
        }).start();
    }

    /** 把主界面昵称框里的字同步到 myName 并存档；空着就沿用当前昵称，别每次随机一个新名 */
    void pullName() {
        if (nameField == null) return;
        String t = nameField.getText().toString().trim();
        if (!t.isEmpty()) myName = sanitize(t);
        prefs.edit().putString("name", myName).apply();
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
        TextView tip = Ui.text(this, "自动扫描同一 WiFi 里还在等人的房间", 12, 0xFF8B97A6, false);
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
        addGear(8);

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
                            listBox.addView(Ui.text(MainActivity.this, "没扫到，可以直接填房主 IP", 14, 0xFF8B97A6, false));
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
                        public void run() { toast("连不上，确认在同一个 WiFi、IP 没填错"); }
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
        Audio.menuMusic();          // 结算回大厅：C 渐弱退出，A 渐强接上
        if (gv != null) { gv.stop(); gv = null; }
        clearRoot();
        inLobby = true;
        inSelect = false;
        LinearLayout p = panel(560);
        p.setPadding(Ui.dp(this, 26), Ui.dp(this, 10), Ui.dp(this, 26), Ui.dp(this, 10));

        TextView title = Ui.text(this, isHost ? "房间已创建" : "已加入房间", 22, 0xFFE6EDF3, true);
        title.setGravity(Gravity.CENTER);
        p.addView(title);
        p.addView(Ui.spacer(this, 4));

        String ipText = isHost ? ("本机 IP  " + GameClient.localIp() + "   端口 " + Proto.PORT_TCP)
                : ((onlineRoom != null && onlineRoom.length() > 0)
                    ? ("在线房间 · " + onlineRoom + " · 服务器权威模拟")
                    : "已连接房主");
        lobbyInfo = Ui.text(this, ipText, 13, 0xFF8B97A6, false);
        hostMode = isHost;
        lobbyInfo.setGravity(Gravity.CENTER);
        p.addView(lobbyInfo);
        p.addView(Ui.spacer(this, 8));

        modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int m = 0; m < 4; m++) {
            final int mm = m;
            TextView chip = Ui.text(this, World.MODE_NAME[m], 12, 0xFFB8C2CE, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(0, Ui.dp(this, 9), 0, Ui.dp(this, 9));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, Ui.dp(this, 38), 1f);
            clp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
            chip.setLayoutParams(clp);
            modeRow.addView(chip);
            if (isHost) {
                chip.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        if (server != null) server.setMode(mm);
                        refreshLobby();
                    }
                });
            }
        }
        p.addView(modeRow);
        modeLabel = Ui.text(this, "", 12, 0xFF8B97A6, false);
        modeLabel.setGravity(Gravity.CENTER);
        p.addView(modeLabel);
        p.addView(Ui.spacer(this, 8));

        lobbyPlayers = Ui.text(this, "", 15, 0xFFE6EDF3, false);
        lobbyPlayers.setGravity(Gravity.START);
        lobbyPlayers.setPadding(Ui.dp(this, 18), Ui.dp(this, 12), Ui.dp(this, 18), Ui.dp(this, 12));
        lobbyPlayers.setBackground(Ui.round(0xFF10161D, Ui.dp(this, 16)));
        lobbyPlayers.setMinHeight(Ui.dp(this, 72));
        lobbyPlayers.setTextSize(14);
        lobbyPlayers.setLineSpacing(Ui.dp(this, 6), 1f);
        p.addView(lobbyPlayers, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        p.addView(Ui.spacer(this, 6));

        lobbyHint = Ui.text(this, "全部准备后进选角", 12, 0xFF6B7684, false);
        lobbyHint.setGravity(Gravity.CENTER);
        p.addView(lobbyHint);
        p.addView(Ui.spacer(this, 10));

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
            row.addView(bot, new LinearLayout.LayoutParams(0, Ui.dp(this, 56), 1f));
            row.addView(Ui.spacer(this, 6), new LinearLayout.LayoutParams(Ui.dp(this, 6), 1));
        }
        readyBtn = Ui.button(this, "准备", 0xFF3DDC84, 0xFF06210F);
        readyBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (session == null) return;
                session.setReady(!session.isReady());
                refreshLobby();
            }
        });
        row.addView(readyBtn, new LinearLayout.LayoutParams(0, Ui.dp(this, 56), 1.4f));
        p.addView(row);
        p.addView(Ui.spacer(this, 8));

        TextView quit = Ui.ghostButton(this, isHost ? "解散房间" : "离开房间", 0xFF8B97A6);
        quit.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showMenu(); }
        });
        p.addView(quit, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 50)));

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setGravity(Gravity.CENTER);
        holder.addView(p);
        sv.addView(holder);
        root.addView(sv);
        refreshLobby();

        lobbyPoll = new Runnable() {
            public void run() {
                if (!inLobby) return;
                if (session != null) {
                    String err = session.error();
                    if (err != null) {
                        toast(err);
                        showMenu();
                        return;
                    }
                    Snap s = session.snap();
                    boolean playing = s != null
                            && (s.state == World.COUNTDOWN_S || s.state == World.PLAYING);
                    if (playing) {
                        startGameView();
                        return;
                    }
                    int st = session.lobbyState();
                    if (s != null && s.state == World.SELECT) st = World.SELECT;
                    if (st == World.SELECT) {
                        if (!inSelect) showSelect();
                        else refreshSelect();
                    } else {
                        if (inSelect) showLobby(server != null);
                        else refreshLobby();
                    }
                }
                ui.postDelayed(this, 300);
            }
        };
        ui.postDelayed(lobbyPoll, 300);
        addGear(8);
    }

    // ---------- 选角色（王者荣耀式：左边大立绘，右边角色卡） ----------
    static final java.util.HashMap<Integer, android.graphics.Bitmap> memeCache = new java.util.HashMap<>();

    static android.graphics.Bitmap memeBitmap(Context ctx, int kind) {
        int k = Math.abs(kind) % World.WEAPONS.length;
        if (!World.isMeme(k)) return null;
        android.graphics.Bitmap b = memeCache.get(k);
        if (b != null && !b.isRecycled()) return b;
        try {
            int rid = ctx.getResources().getIdentifier(World.memePic(k), "drawable", ctx.getPackageName());
            if (rid == 0) return null;
            b = android.graphics.BitmapFactory.decodeResource(ctx.getResources(), rid);
            if (b != null) memeCache.put(k, b);
        } catch (Throwable e) {
            return null;
        }
        return b;
    }

    static int roleColor(int k) {
        switch (Math.abs(k) % World.WEAPONS.length) {
            case World.W_SNIPER: return 0xFF80D8FF;
            case World.W_GRENADE: return 0xFFA5D6A7;
            case World.W_FROG: return 0xFFFFE066;
            case World.W_PRIEST: return 0xFFFFF59D;
            case World.W_SAUCE: return 0xFFC97B4A;
            case World.W_GARLIC: return 0xFFB7DF6A;
            case World.W_DOGE: return 0xFFE0B060;
            case World.W_HAJIMI: return 0xFFF0B27A;
            case World.W_PING: return 0xFFFFF0A0;
            case World.W_BALL: return 0xFFF2A03C;
            case World.W_PENGUIN: return 0xFF9FD8E8;
            case World.W_FISH: return 0xFF7EA6E0;
            default: return 0xFFFFE082;
        }
    }

    void showSelect() {
        clearRoot();
        inLobby = true;
        inSelect = true;
        inSelectKey = "";
        selKind = -1;

        FrameLayout stage = new FrameLayout(this);
        root.addView(stage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        selectBg = new SelectBg(this);
        stage.addView(selectBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 22), Ui.dp(this, 10), Ui.dp(this, 22), Ui.dp(this, 10));
        stage.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 顶栏
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.text(this, "选择角色", 24, 0xFFFFFFFF, true);
        head.addView(title);
        View hs = new View(this);
        head.addView(hs, new LinearLayout.LayoutParams(0, 1, 1f));
        selectCount = Ui.text(this, "", 17, 0xFFB9C7D6, true);
        head.addView(selectCount);
        col.addView(head);

        // 主体
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        col.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setGravity(Gravity.CENTER_HORIZONTAL);
        // 左半边：大立绘 + 右侧信息栏（信息多了可以滚，立绘始终在）
        LinearLayout heroRow = new LinearLayout(this);
        heroRow.setOrientation(LinearLayout.HORIZONTAL);
        left.addView(heroRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        portrait = new PortraitView(this);
        portrait.setKind(selKind);
        heroRow.addView(portrait, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 0.80f));

        ScrollView infoScroll = new ScrollView(this);
        infoScroll.setFillViewport(false);
        infoScroll.setVerticalScrollBarEnabled(true);
        infoScroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
        selectInfo = new LinearLayout(this);
        selectInfo.setOrientation(LinearLayout.VERTICAL);
        selectInfo.setPadding(Ui.dp(this, 6), Ui.dp(this, 2), 0, Ui.dp(this, 2));
        infoScroll.addView(selectInfo, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        heroRow.addView(infoScroll, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1.46f));
        TextView sumLbl = Ui.text(this, "召唤师技能", 12, 0xFF8FA2B5, false);
        sumLbl.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 3));
        left.addView(sumLbl);
        LinearLayout sumRow = new LinearLayout(this);
        sumRow.setOrientation(LinearLayout.HORIZONTAL);
        sumViews = new View[4];
        for (int k = 0; k < 4; k++) {
            final int kk = k;
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.VERTICAL);
            chip.setGravity(Gravity.CENTER);
            TextView nmk = Ui.text(this, World.SUM_NAME[k], 14, 0xFFFFFFFF, true);
            nmk.setGravity(Gravity.CENTER);
            chip.addView(nmk);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, Ui.dp(this, 40), 1f);
            clp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
            sumRow.addView(chip, clp);
            sumViews[k] = chip;
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (session != null && session.iAmPicked()) { toast("已经确定了，不能改"); return; }
                    sumKind = kk;
                    styleSummoner();
                }
            });
        }
        left.addView(sumRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        body.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.05f));

        android.widget.GridLayout grid = new android.widget.GridLayout(this);
        grid.setColumnCount(4);
        grid.setPadding(Ui.dp(this, 10), 0, 0, 0);
        selectList = grid;

        cardViews = new View[World.WEAPONS.length];
        for (int i = 0; i < World.WEAPONS.length; i++) {
            View card = roleCard(i);
            cardViews[i] = card;
            android.widget.GridLayout.LayoutParams glp = new android.widget.GridLayout.LayoutParams();
            glp.width = 0;
            glp.height = Ui.dp(this, 54);
            glp.columnSpec = android.widget.GridLayout.spec(i % 4, 1f);
            glp.rowSpec = android.widget.GridLayout.spec(i / 4);
            glp.setMargins(Ui.dp(this, 2), Ui.dp(this, 2), Ui.dp(this, 2), Ui.dp(this, 2));
            grid.addView(card, glp);
        }
        body.addView(selectList, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.5f));

        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        foot.setPadding(0, Ui.dp(this, 4), 0, 0);

        selectHint = Ui.text(this, "", 13, 0xFF8FA2B5, false);
        selectHint.setGravity(Gravity.CENTER_VERTICAL);
        foot.addView(selectHint, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        confirmBtn = Ui.button(this, "确 定", 0xFF3DDC84, 0xFF06210F);
        confirmBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
        confirmBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (session == null || session.iAmPicked()) return;
                session.pick(selKind < 0 ? 0 : selKind, sumKind);
                inSelectKey = "";
                refreshSelect();
            }
        });
        foot.addView(confirmBtn, new LinearLayout.LayoutParams(
                Ui.dp(this, 132), Ui.dp(this, 46)));
        col.addView(foot);

        refreshSelect();
        addGear(8);
    }

    void refreshSelect() {
        if (selectList == null || session == null) return;
        int cur = Math.abs(session.myClass()) % World.WEAPONS.length;
        boolean picked = session.iAmPicked();
        int pc = session.pickedCount(), tc = session.playerCount();
        String key = cur + "/" + (picked ? 1 : 0) + "/" + pc + "/" + tc + "/" + selKind;
        if (key.equals(inSelectKey)) return;
        inSelectKey = key;

        // 已经确定：锁定显示自己那一张；还没确定就跟着当前浏览走
        if (picked) selKind = cur;
        if (selKind < 0) selKind = cur;

        if (selectCount != null) {
            selectCount.setText("已选 " + pc + " / " + tc);
        }
        selectHint.setText(picked
                ? "已确定，等其他人选完就开打（机器人随机选）"
                : "点卡片预览，按右下「确定」锁定，锁定后不能改");
        if (confirmBtn != null) {
            confirmBtn.setText(picked ? "已确定" : "确 定");
            confirmBtn.setBackground(Ui.round(picked ? 0xFF1B2A22 : 0xFF3DDC84, Ui.dp(this, 26)));
            confirmBtn.setTextColor(picked ? 0xFF6F8A7C : 0xFF06210F);
        }

        if (picked) sumKind = session.mySummoner();
        styleSummoner();
        if (portrait != null) portrait.setKind(selKind);
        if (selectBg != null) selectBg.setKind(selKind);
        buildInfo(selKind, picked && selKind == cur);

        for (int i = 0; i < cardViews.length; i++) {
            styleCard(cardViews[i], i, picked && i == cur, i == selKind && !picked);
        }
    }

    void styleSummoner() {
        if (sumViews == null) return;
        for (int k = 0; k < sumViews.length; k++) {
            boolean on = k == sumKind;
            LinearLayout chip = (LinearLayout) sumViews[k];
            android.graphics.drawable.GradientDrawable bg = Ui.round(
                    on ? 0xFF1E3A56 : 0x9922303C, Ui.dp(this, 10));
            bg.setStroke(Ui.dp(this, on ? 2 : 1), on ? 0xFF6FC3FF : 0x22FFFFFF);
            chip.setBackground(bg);
            chip.setAlpha(on ? 1f : 0.72f);
        }
    }

    /** 左下角：名字 + 普攻数值 + 命中效果 + 技能数值 + 被动（不画意义不明的条条） */
    void buildInfo(int kind, boolean locked) {
        World.Weapon w = World.WEAPONS[kind];
        Skill sk = Skills.of(kind);
        selectInfo.removeAllViews();
        int col = roleColor(kind);

        // 图标 + 名字 + 定位
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        RoleIcon icon = new RoleIcon(this);
        icon.kind = kind;
        head.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34)));
        LinearLayout ncol = new LinearLayout(this);
        ncol.setOrientation(LinearLayout.VERTICAL);
        ncol.setPadding(Ui.dp(this, 7), 0, 0, 0);
        LinearLayout nmRow = new LinearLayout(this);
        nmRow.setOrientation(LinearLayout.HORIZONTAL);
        nmRow.setGravity(Gravity.CENTER_VERTICAL);
        nmRow.addView(Ui.text(this, w.name, 21, col, true));
        nmRow.addView(Ui.text(this, "  " + shortDesc(kind), 10, 0xFF8FA2B5, false));
        if (locked) nmRow.addView(Ui.text(this, "  已锁定", 10, 0xFF3DDC84, true));
        ncol.addView(nmRow);
        ncol.addView(Ui.text(this, fireModeText(kind), 10, 0xFF7BD88F, false));
        head.addView(ncol);
        selectInfo.addView(head);

        // ---- 普攻数值：两列 ----
        addSectionTitle("普攻", 0xFFEDF3F9);
        String dmgText = w.pellets > 1
                ? num(w.dmg * w.pellets) + "（" + w.pellets + "×" + num(w.dmg) + "）"
                : num(w.dmg);
        String cdText = num(w.cd) + "s/次" + (w.windup > 0.01f ? "（起手 " + num(w.windup) + "s）" : "");
        addStatPair("伤害", dmgText, "出手", cdText);
        String speedText = w.speed > 0f ? String.valueOf((int) w.speed) : "近身";
        addStatPair("射程", rangeText(w), "弹速", speedText);
        String extra = "";
        if (w.knock > 0f) extra += "击退 " + num(w.knock / 2f);
        if (w.pierce > 0) extra += (extra.isEmpty() ? "" : " · ") + "穿透 " + w.pierce + " 人";
        if (!extra.isEmpty()) addNoteQuiet(extra);
        addNote(w.desc);

        // ---- 技能 ----
        addSectionTitle("技能 · " + sk.name + "（" + (int) sk.cd + " 秒）", 0xFFFFC857);
        addNote(sk.desc);
        addSkillNumbers(sk);

        // ---- 补充 ----
        String hit = hitText(kind);
        if (hit != null) addNote("命中：" + hit);
        String pas = passiveText(kind);
        if (pas != null) addNote("被动：" + pas);
    }

    /** 普攻的出手方式，一句话说清 */
    String fireModeText(int kind) {
        World.Weapon w = World.WEAPONS[kind];
        if (w.auto) {
            if (w.special == World.SP_OIL) return "按住一直喷";
            if (w.special == World.SP_HISS) return "按住一直哈";
            return "按住连射";
        }
        if (w.special == World.SP_WAVE) return "按住蓄力，松手推波";
        if (w.special == World.SP_SHOUT) return "按住蓄力，松手汪";
        if (w.special == World.SP_SLASH) return "按住蓄力，松手挥";
        if (w.special == World.SP_CHARGE) return "按住蓄力 1 秒，松手打一发";
        if (w.special == World.SP_LOB) return "拖动定落点，松手扔";
        return "松手打一发";
    }

    String num(float v) {
        if (Math.abs(v - Math.round(v)) < 0.01f) return String.valueOf((int) Math.round(v));
        return String.format(java.util.Locale.US, "%.2f", v).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    /** 普攻射程：投掷/冲击波写区间，其余按弹速 × 存活算 */
    String rangeText(World.Weapon w) {
        if (w.special == World.SP_LOB) return "220 ~ 520（摇杆控制）";
        if (w.special == World.SP_WAVE) return "250 ~ 500（蓄力）";
        if (w.aoeR > 0f && w.speed <= 0f) return (int) w.aoeR + "（范围）";
        if (w.speed <= 0f) return (int) w.aoeR + "（近身）";
        return String.valueOf((int) (w.speed * w.life));
    }

    /** 普攻命中之后到底会发生什么 */
    String hitText(int kind) {
        World.Weapon w = World.WEAPONS[kind];
        switch (w.special) {
            case World.SP_LOB:
                return "落点爆炸，半径 " + (int) w.aoeR + "，范围内全吃 " + num(w.dmg) + " 伤并击退 " + num(w.knock) + "。";
            case World.SP_BURN:
                return "火球命中（或撞墙、飞完射程）留一片火场：半径 96，2.4 秒内每 0.4 秒烧 5 点。";
            case World.SP_WAVE:
                return "扇形冲击波只打正面，身后和侧面不吃；伤害和击退都随蓄力变强。";
            case World.SP_MARK:
                return "圣光本身不掉血，只给对手挂 1 层「审判」，叠到 3 层引爆 34 伤；举盾也挡不住。";
            case World.SP_OIL:
                return "每发 3 伤，不会被敌人挡住（一串穿过去），打中的减速 1.8 秒。";
            case World.SP_DISARM:
                return "蒜头弹本身不掉血，命中直接缴械 1 秒：这 1 秒里对方普攻和技能都按不出来。";
            case World.SP_SHOUT:
                return "命中叠 1 层（3 秒内有效），叠满 3 层后下一声变爆发：半径 280、24 伤、击退 110，并打断对方前摇。";
            case World.SP_HISS:
                return "0.5 秒内连续命中越哈越疼，每层 +50%（最多 5 层）；哈满 3 下再哈一次会「炸毛」，半径 200 炸 18 伤并把自己弹开。";
            case World.SP_TWIN:
                return "召一只虚影：跟你跑、按你的朝向打小音波，5 秒，0.5s 冷却，最多 5 只（虚影打中也算）。";
            case World.SP_BALL:
                return "篮球撞墙反弹（最多 2 次），每弹一次伤害 +15%；球钻进墙里会直接消失。";
            case World.SP_DASH:
                return "滑铲撞到人 8 伤 + 眩晕 1.5 秒 + 减速，滑铲期间自己无敌。";
            case World.SP_SLASH:
                return "蓄得越久范围越大、伤害越高；挥砍瞬间还会朝摇杆方向挪半步。";
            default:
                return w.knock > 0f ? "命中把人推开 " + num(w.knock / 2f) + "。" : null;
        }
    }

    /** 角色被动（有才显示） */
    String passiveText(int kind) {
        switch (kind) {
            case World.W_SAUCE: return "第一次被击杀不会死，原地爬起来（30 血 + 1.2 秒无敌），同时照出全场敌人；第二次才真死。";
            case World.W_GARLIC: return "身边 240 内的敌人开枪间隔 ×1.15（射速变慢）；自己受到的伤害 -20%。";
            case World.W_HAJIMI: return "基础移速 +10%，在草丛里再 +15%。";
            case World.W_PENGUIN: return "谁打它，谁眼前一黑 0.5 秒（屏幕变黑）。";
            case World.W_FISH: return "满血泡在水里会攒白色临时血（最多 40），先扣临时血；出水、挥砍、挨打都会慢慢掉。";
            case World.W_PRIEST: return "每 1.25 秒给自己回 4 血；敌人贴到 132 内自动敲晕 0.8 秒（5 秒冷却）。";
            case World.W_PING: return "每 6 秒鸣笛：420 内敌人暴露 1.2 秒。";
            default: return null;
        }
    }

    void addSkillNumbers(Skill s) {
        StringBuilder sb = new StringBuilder();
        if (s.has(Skill.E_DMG) && s.dmg > 0f) {
            String v = s.shots > 1 ? num(s.dmg * s.shots) + "（" + s.shots + " 发）" : num(s.dmg);
            append(sb, "伤害 " + v);
        }
        if (s.range > 0f) append(sb, "范围 " + (int) s.range);
        if (s.flyT > 0f) append(sb, "起飞 " + num(s.flyT) + " 秒（穿墙+加速）");
        if (s.has(Skill.E_HEAL) && s.heal > 0f) append(sb, "回血 " + (int) s.heal);
        if (s.has(Skill.E_SLOW) && s.slowT > 0f) append(sb, "减速 " + num(s.slowT) + " 秒");
        if (s.has(Skill.E_STUN) && s.stunT01 > 0) append(sb, "眩晕 " + num(s.stunT01 / 100f) + " 秒");
        if (s.has(Skill.E_DISARM) && s.disarmT01 > 0) append(sb, "缴械 " + num(s.disarmT01 / 100f) + " 秒");
        if (s.has(Skill.E_MARK) && s.mark > 0) append(sb, "印记 " + s.mark + " 层");
        if (s.has(Skill.E_REVEAL) && s.revealT > 0f) append(sb, "显形 " + num(s.revealT) + " 秒");
        if (s.zoneR > 0f) append(sb, "留地 " + (int) s.zoneR + " / " + num(s.zoneT) + " 秒");
        if (s.pierce > 0) append(sb, "穿透 " + s.pierce + " 人");
        if (s.bounce > 0) append(sb, "反弹 " + s.bounce + " 次");
        if (s.knock > 0f) append(sb, "击退 " + num(s.knock / 2f));
        if (sb.length() > 0) {
            TextView t = Ui.text(this, sb.toString(), 10, 0xFFDCE6F2, true);
            selectInfo.addView(t);
        }
    }

    void append(StringBuilder sb, String part) {
        if (sb.length() > 0) sb.append(" · ");
        sb.append(part);
    }

    /** 一行两组「标签 数值」，用来省竖排空间 */
    void addStatPair(String l1, String v1, String l2, String v2) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(statCell(l1, v1), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(statCell(l2, v2), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        selectInfo.addView(row);
    }

    View statCell(String label, String value) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        TextView l = Ui.text(this, label, 10, 0xFF8FA2B5, false);
        TextView v = Ui.text(this, value, 10, 0xFFDCE6F2, true);
        c.addView(l, new LinearLayout.LayoutParams(Ui.dp(this, 30), ViewGroup.LayoutParams.WRAP_CONTENT));
        c.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return c;
    }

    void addNoteQuiet(String text) {
        TextView t = Ui.text(this, text, 10, 0xFF8FA2B5, false);
        selectInfo.addView(t);
    }

    void addSectionTitle(String text, int color) {
        TextView t = Ui.text(this, text, 11, color, true);
        t.setPadding(0, Ui.dp(this, 3), 0, 0);
        selectInfo.addView(t);
    }

    /** 一行「左边标签，右边数值」 */
    void addStatRow(String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView l = Ui.text(this, label, 11, 0xFF8FA2B5, false);
        TextView v = Ui.text(this, value, 11, 0xFFDCE6F2, true);
        v.setGravity(Gravity.RIGHT);
        row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        selectInfo.addView(row);
    }

    /** 一段说明文字 */
    void addNote(String text) {
        TextView t = Ui.text(this, text, 9, 0xFFA9B7C6, false);
        t.setLineSpacing(0f, 0.96f);
        selectInfo.addView(t);
    }

    /** 右侧一张角色卡（图标 + 名字 + 一句话 + 已选标记） */
    View roleCard(final int idx) {
        final World.Weapon w = World.WEAPONS[idx];
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 6), Ui.dp(this, 3), Ui.dp(this, 4), Ui.dp(this, 3));

        RoleIcon icon = new RoleIcon(this);
        icon.kind = idx;
        row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30)));

        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.setPadding(Ui.dp(this, 6), 0, 0, 0);
        TextView nm = Ui.text(this, w.name, 12, 0xFFEDF3F9, true);
        nm.setSingleLine(true);
        nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView sub = Ui.text(this, shortDesc(idx), 9, 0xFF8FA0B2, false);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        txt.addView(nm);
        txt.addView(sub);
        row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView badge = Ui.text(this, "", 10, 0xFF7CF5B0, true);
        badge.setGravity(Gravity.CENTER);
        row.addView(badge, new LinearLayout.LayoutParams(Ui.dp(this, 0), Ui.dp(this, 18)));
        row.setTag(badge);

        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (session == null || session.iAmPicked()) {
                    if (session != null && session.iAmPicked()) toast("已经确定了，不能改");
                    return;
                }
                Audio.selectVoice(idx);
                selKind = idx;
                inSelectKey = "";
                refreshSelect();
            }
        });
        return row;
    }

    static String shortDesc(int idx) {
        switch (idx) {
            case World.W_SNIPER: return "远程穿透";
            case World.W_GRENADE: return "摇杆投掷";
            case World.W_FROG: return "蓄力冲击波";
            case World.W_PRIEST: return "三层印记引爆";
            case World.W_SAUCE: return "砸完留酱";
            case World.W_GARLIC: return "缴械两秒";
            case World.W_DOGE: return "扇面吼";
            case World.W_HAJIMI: return "哈三下炸毛";
            case World.W_PING: return "鸣笛照草";
            case World.W_BALL: return "拐角弹球";
            case World.W_PENGUIN: return "滑铲撞人";
            case World.W_FISH: return "水里回血";
            default: return "";
        }
    }

    void styleCard(View v, int idx, boolean mine, boolean viewing) {
        android.graphics.drawable.GradientDrawable bg = Ui.round(
                mine ? 0xFF143726 : viewing ? 0xFF1A2330 : 0xCC131A22, Ui.dp(this, 14));
        if (mine) bg.setStroke(Ui.dp(this, 2), 0xFF3DDC84);
        else if (viewing) bg.setStroke(Ui.dp(this, 1), roleColor(idx) & 0x66FFFFFF);
        else bg.setStroke(Ui.dp(this, 1), 0x22FFFFFF);
        v.setBackground(bg);
        Object tag = v.getTag();
        if (tag instanceof TextView) {
            TextView badge = (TextView) tag;
            badge.setText(mine ? "已选" : "");
        }
    }

    void refreshLobby() {
        if (session == null || lobbyPlayers == null) return;
        List<String> names = session.lobbyNames();
        StringBuilder sb = new StringBuilder();
        int i = 1;
        for (String n : names) {
            sb.append(i++).append(".  ").append(n).append('\n');
        }
        if (names.isEmpty()) sb.append("连接中…\n");
        lobbyPlayers.setText(sb.toString().trim());
        if (lobbyHint != null) {
            lobbyHint.setText(session.readyCount() + " / " + session.playerCount()
                    + " 已准备 · 全部准备后进选角");
        }
        if (readyBtn != null) {
            boolean r = session.isReady();
            readyBtn.setText(r ? "取消准备" : "准备");
            readyBtn.setBackground(Ui.round(r ? 0xFF2A3340 : 0xFF3DDC84, Ui.dp(this, 26)));
            readyBtn.setTextColor(r ? 0xFFB8C2CE : 0xFF06210F);
        }
        int m = session.lobbyMode() % 4;
        if (modeLabel != null) modeLabel.setText(World.MODE_DESC[m]);
        if (modeRow != null) {
            for (int k = 0; k < modeRow.getChildCount(); k++) {
                TextView chip = (TextView) modeRow.getChildAt(k);
                boolean on = k == m;
                android.graphics.drawable.GradientDrawable bg = Ui.round(
                        on ? 0xFF143726 : 0xCC131A22, Ui.dp(this, 10));
                bg.setStroke(Ui.dp(this, on ? 2 : 1), on ? 0xFF3DDC84 : 0x22FFFFFF);
                chip.setBackground(bg);
                chip.setTextColor(on ? 0xFF7CF5B0 : 0xFF7E8A96);
            }
        }
    }

    // ---------------- 对局 ----------------
    void startGameView() {
        Audio.stopVoice();          // 一进倒数界面就把选人语音掐掉，别带进对局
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
        addGear(106);            // 避开右上角小地图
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
        TextView sub = Ui.text(this, "按存活时间排，时间一样看伤害", 11, 0xFF8B97A6, false);
        sub.setGravity(Gravity.CENTER);
        p.addView(sub);
        p.addView(Ui.spacer(this, 10));

        final LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.addView(resultHeader(World.MODE_POISON));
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
                    server.rematch();
                    showLobby(true);
                }
            });
            row.addView(again, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1.2f));
        } else {
            TextView again = Ui.button(this, "回大厅", 0xFF3DDC84, 0xFF06210F);
            again.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { showLobby(false); }
            });
            row.addView(again, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1.2f));
        }
        p.addView(row);
        overlay.addView(p);
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addGear(8);

        final TextView hintRef = refreshHint;
        resultPoll = new Runnable() {
            public void run() {
                if (!resultShown) return;
                Snap s = session.snap();
                int md = s == null ? 0 : s.mode;
                List<Result> rs = session.results();
                if (rs != null) {
                    fillResults(rows, rs, session.myId(), md);
                    hintRef.setText("");
                }
                // 房主点了再来一局 → 回大厅重新准备 / 选人
                if (s != null && s.state == World.LOBBY) {
                    resultShown = false;
                    inGame = false;
                    if (gv != null) { gv.stop(); gv = null; }
                    showLobby(server != null);
                    return;
                }
                ui.postDelayed(this, 400);
            }
        };
        ui.postDelayed(resultPoll, 200);
    }

    LinearLayout resultHeader(int mode) {
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setPadding(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 4));
        TextView a = Ui.text(this, "排名", 10, 0xFF6B7684, false);
        a.setWidth(Ui.dp(this, 44));
        TextView nm = Ui.text(this, "玩家", 10, 0xFF6B7684, false);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        TextView st = Ui.text(this, mode == World.MODE_CAPTURE ? "据点分" : "存活", 10, 0xFF6B7684, false);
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

    void fillResults(LinearLayout rows, List<Result> rs, int myId, int mode) {
        rows.removeAllViews();
        rows.addView(resultHeader(mode));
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
            TextView st = Ui.text(this, mode == World.MODE_CAPTURE
                    ? r.score + "分" : String.format("%.1fs", r.survival), 13, 0xFF8B97A6, false);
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
        Audio.onDestroy();
        super.onDestroy();
        if (lobbyPoll != null) ui.removeCallbacks(lobbyPoll);
        if (resultPoll != null) ui.removeCallbacks(resultPoll);
        if (gv != null) gv.stop();
        if (session != null) session.close();
    }

    // ==================== 选角色界面用到的自绘控件 ====================

    static int lerpColor(int a, int b, float f) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = (int) (ar + (br - ar) * f);
        int g = (int) (ag + (bg - ag) * f);
        int bl = (int) (ab + (bb - ab) * f);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    /** 背景：深色 + 角色色的柔光，随选中角色变色 */
    static class SelectBg extends View {
        int kind = 0;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        RadialGradient grad;
        int gw = -1, gh = -1, gk = -1;

        SelectBg(Context c) { super(c); }

        void setKind(int k) { if (k != kind) { kind = k; invalidate(); } }

        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            c.drawColor(0xFF070A0E);
            if (grad == null || gw != w || gh != h || gk != kind) {
                int rgb = roleColor(kind) & 0xFFFFFF;
                grad = new RadialGradient(w * 0.33f, h * 0.70f, Math.max(w, h) * 0.62f,
                        new int[]{(rgb | 0x66000000), (rgb | 0x26000000), 0x00000000},
                        new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP);
                gw = w; gh = h; gk = kind;
            }
            p.setShader(grad);
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            p.setColor(0x88000000);
            c.drawRect(0, 0, w, h * 0.12f, p);
            c.drawRect(0, h * 0.88f, w, h, p);
        }
    }

    /** 大立绘：梗角色优先用贴图；无贴图时用几何图形。 */
    static class PortraitView extends View {
        int kind = 0;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF rect = new RectF();

        PortraitView(Context c) { super(c); }

        void setKind(int k) { if (k != kind) { kind = k; invalidate(); } }

        void rr(Canvas c, float x0, float y0, float x1, float y1, float r, int col) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(col);
            rect.set(x0, y0, x1, y1);
            c.drawRoundRect(rect, r, r, p);
        }

        void circle(Canvas c, float x, float y, float r, int col) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(col);
            c.drawCircle(x, y, r, p);
        }

        void line(Canvas c, float x0, float y0, float x1, float y1, float wd, int col) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(wd);
            p.setColor(col);
            c.drawLine(x0, y0, x1, y1, p);
            p.setStrokeCap(Paint.Cap.BUTT);
        }

        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w < 40 || h < 40) return;
            long now = SystemClock.uptimeMillis();
            float cx = w * 0.48f;
            float by = h * 0.95f;
            float u = Math.min(w * 0.23f, h * 0.27f);
            int col = roleColor(kind);

            // 背后的柱状柔光
            p.setStyle(Paint.Style.FILL);
            for (int i = 7; i >= 1; i--) {
                float k = i / 7f;
                p.setColor(((int) (14 + 8 * (1 - k))) << 24 | (col & 0xFFFFFF));
                rect.set(cx - u * 2.4f * k, by - u * 4.2f * k, cx + u * 2.4f * k, by);
                c.drawOval(rect, p);
            }
            // 脚下光圈
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x88000000);
            rect.set(cx - u * 1.6f, by - u * 0.30f, cx + u * 1.6f, by + u * 0.30f);
            c.drawOval(rect, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1.6f, u * 0.045f));
            p.setColor((col & 0xFFFFFF) | 0xBB000000);
            c.drawOval(rect, p);

            android.graphics.Bitmap mb = memeBitmap(getContext(), kind);
            if (mb != null) {
                float th = u * (kind == World.W_SAUCE ? 2.1f : 3.5f);
                float tw = th * mb.getWidth() / mb.getHeight();
                float bob = (float) Math.sin(now * 0.0022f) * u * 0.05f;
                p.setStyle(Paint.Style.FILL);
                p.setFilterBitmap(true);
                rect.set(cx - tw / 2f, by - u * 0.28f - th + bob, cx + tw / 2f, by - u * 0.28f + bob);
                c.drawBitmap(mb, null, rect, p);
            } else {
                drawBody(c, cx, by, u, col, now);
            }
            postInvalidateDelayed(90);
        }

        void drawBody(Canvas c, float cx, float by, float u, int col, long now) {
            int headCol = lerpColor(col, 0xFFFFFFFF, 0.34f);
            int dark = 0xFF11161D;

            // 腿
            rr(c, cx - u * 0.44f, by - u * 0.64f, cx - u * 0.06f, by, u * 0.16f,
                    lerpColor(col, dark, 0.6f));
            rr(c, cx + u * 0.06f, by - u * 0.64f, cx + u * 0.44f, by, u * 0.16f,
                    lerpColor(col, dark, 0.6f));
            // 身体
            float bw = 0.90f;
            rr(c, cx - u * bw, by - u * 2.02f, cx + u * bw, by - u * 0.46f, u * 0.44f, col);
            // 头
            circle(c, cx, by - u * 2.44f, u * 0.56f, headCol);
            // 眼睛
            circle(c, cx - u * 0.20f, by - u * 2.48f, u * 0.075f, dark);
            circle(c, cx + u * 0.20f, by - u * 2.48f, u * 0.075f, dark);

            switch (kind) {
                case World.W_PRIEST: {
                    // 头顶光环
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(u * 0.09f);
                    p.setColor(0xCCFFF59D);
                    rect.set(cx - u * 0.58f, by - u * 3.04f, cx + u * 0.58f, by - u * 2.70f);
                    c.drawOval(rect, p);
                    // 法杖 + 十字光
                    line(c, cx + u * 1.02f, by - u * 0.20f, cx + u * 1.02f, by - u * 2.20f,
                            u * 0.09f, 0xFF6D5A3A);
                    line(c, cx + u * 1.02f, by - u * 2.36f, cx + u * 1.02f, by - u * 1.96f,
                            u * 0.08f, 0xFFFFF59D);
                    line(c, cx + u * 0.84f, by - u * 2.16f, cx + u * 1.20f, by - u * 2.16f,
                            u * 0.08f, 0xFFFFF59D);
                    circle(c, cx + u * 1.02f, by - u * 2.16f, u * 0.34f, 0x33FFD54F);
                    break;
                }
                default:
                    break;
            }
        }

    }

    /** 数值条：左标签 + 右进度 */
    static class StatBar extends View {
        String label = "";
        float value = 0.5f;
        int color = 0xFFFFFFFF;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF rect = new RectF();

        StatBar(Context c) { super(c); }

        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w < 30 || h < 8) return;
            p.setStyle(Paint.Style.FILL);
            p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            p.setTextSize(h * 0.60f);
            p.setColor(0xFFC3CFDC);
            c.drawText(label, 0, h * 0.74f, p);
            float x0 = h * 1.85f;
            float bh = h * 0.40f;
            float y = (h - bh) / 2f;
            p.setColor(0x33FFFFFF);
            rect.set(x0, y, w, y + bh);
            c.drawRoundRect(rect, bh / 2f, bh / 2f, p);
            p.setColor(color);
            rect.set(x0, y, x0 + Math.max(bh, (w - x0) * value), y + bh);
            c.drawRoundRect(rect, bh / 2f, bh / 2f, p);
        }
    }

    /** 角色卡左侧的小圆图标：有贴图用贴图，否则用几何图形。 */
    static class RoleIcon extends View {
        int kind;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF rect = new RectF();

        RoleIcon(Context c) { super(c); }

        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w < 8) return;
            float cx = w / 2f, cy = h / 2f, r = Math.min(w, h) / 2f;
            int col = roleColor(kind);
            android.graphics.Bitmap mb = memeBitmap(getContext(), kind);
            if (mb != null) {
                p.setStyle(Paint.Style.FILL);
                p.setColor((col & 0xFFFFFF) | 0x44000000);
                c.drawCircle(cx, cy, r, p);
                android.graphics.Path clip = new android.graphics.Path();
                p.setFilterBitmap(true);
                if (World.isPhoto(kind)) {
                    // 实拍方图：方形裁切，不抠图
                    float side = r * 1.92f;
                    float l = cx - side / 2f, t = cy - side / 2f;
                    clip.addRoundRect(new android.graphics.RectF(l, t, l + side, t + side),
                            side * 0.16f, side * 0.16f, android.graphics.Path.Direction.CW);
                    c.save();
                    c.clipPath(clip);
                    float k = side / Math.min(mb.getWidth(), mb.getHeight());
                    float bw = mb.getWidth() * k, bh = mb.getHeight() * k;
                    rect.set(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f, cy + bh / 2f);
                    c.drawBitmap(mb, null, rect, p);
                    c.restore();
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(Math.max(1f, r * 0.08f));
                    p.setColor((col & 0xFFFFFF) | 0xCC000000);
                    rect.set(l, t, l + side, t + side);
                    c.drawRoundRect(rect, side * 0.16f, side * 0.16f, p);
                    return;
                }
                clip.addCircle(cx, cy, r * 0.96f, android.graphics.Path.Direction.CW);
                c.save();
                c.clipPath(clip);
                float k = Math.min(w, h) * 1.02f / Math.max(mb.getWidth(), mb.getHeight());
                float bw = mb.getWidth() * k, bh = mb.getHeight() * k;
                rect.set(cx - bw / 2f, cy - bh / 2f + bh * 0.06f, cx + bw / 2f, cy + bh / 2f + bh * 0.06f);
                c.drawBitmap(mb, null, rect, p);
                c.restore();
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f, r * 0.08f));
                p.setColor((col & 0xFFFFFF) | 0xCC000000);
                c.drawCircle(cx, cy, r * 0.94f, p);
                return;
            }
            p.setStyle(Paint.Style.FILL);
            p.setColor((col & 0xFFFFFF) | 0x33000000);
            c.drawCircle(cx, cy, r, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, r * 0.08f));
            p.setColor((col & 0xFFFFFF) | 0xCC000000);
            c.drawCircle(cx, cy, r * 0.94f, p);

            p.setStyle(Paint.Style.FILL);
            p.setColor(col);
            float u = r * 0.46f;
            p.setStrokeCap(Paint.Cap.ROUND);
            switch (kind) {
                case World.W_FROG:
                    c.drawCircle(cx - u * 0.42f, cy - u * 0.15f, u * 0.36f, p);
                    c.drawCircle(cx + u * 0.42f, cy - u * 0.15f, u * 0.36f, p);
                    p.setColor(0xFF10240C);
                    c.drawCircle(cx - u * 0.42f, cy - u * 0.15f, u * 0.15f, p);
                    c.drawCircle(cx + u * 0.42f, cy - u * 0.15f, u * 0.15f, p);
                    break;
                case World.W_PRIEST:
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(u * 0.30f);
                    c.drawLine(cx, cy - u * 0.7f, cx, cy + u * 0.7f, p);
                    c.drawLine(cx - u * 0.55f, cy - u * 0.1f, cx + u * 0.55f, cy - u * 0.1f, p);
                    break;
                default:
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(u * 0.28f);
                    c.drawLine(cx - u * 0.85f, cy + u * 0.3f, cx + u * 0.8f, cy - u * 0.2f, p);
                    break;
            }
            p.setStrokeCap(Paint.Cap.BUTT);
        }
    }
}
