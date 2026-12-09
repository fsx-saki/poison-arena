package com.fsx.poisonarena;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * 服务器上的单个房间进程。
 * <p>
 * 每个房间独立一个 JVM：地图（{@link MapData}）是静态的，一进程一房间最省事、互不影响。
 * 启动示例：
 * <pre>
 * java -Xmx160m -cp arena-server.jar com.fsx.poisonarena.ArenaMain \
 *      --room arena1 --name "毒圈乱斗·公开房" --port 46001 --mode 0 --autostart 1
 * </pre>
 * 每 2 秒把房间概况写到 {@code <dir>/<room>.json}，官网网关负责合并。
 */
public final class ArenaMain {

    public static void main(String[] args) throws Exception {
        String id = arg(args, "--room", "arena1");
        String name = arg(args, "--name", "毒圈乱斗·公开房");
        int port = Integer.parseInt(arg(args, "--port", "46001"));
        int mode = Integer.parseInt(arg(args, "--mode", "0"));
        boolean auto = "1".equals(arg(args, "--autostart", "1"));
        int bots = Integer.parseInt(arg(args, "--bots", "4"));
        String dir = arg(args, "--dir", System.getProperty("arena.dir", "/tmp/arena"));

        final GameServer gs = new GameServer();
        gs.roomId = id;
        gs.roomName = name;
        gs.preBots = bots;
        gs.start(port, "服务器", true, auto);
        System.out.println("[arena] room=" + id + " port=" + port + " mode=" + mode
                + " autoStart=" + auto + " bots=" + bots);

        if (mode != 0) gs.setMode(mode);

        Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
            public void run() {
                System.out.println("[arena] shutting down " + gs.roomId);
                gs.close();
            }
        }));

        File d = new File(dir);
        d.mkdirs();
        File f = new File(d, id + ".json");
        File tmp = new File(d, id + ".json.tmp");
        while (true) {
            String json = snapshotJson(gs);
            try (OutputStream os = new FileOutputStream(tmp)) {
                os.write(json.getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(f)) {
                f.delete();
                tmp.renameTo(f);
            }
            Thread.sleep(2000);
        }
    }

    static String snapshotJson(GameServer gs) {
        String[] s = gs.summary();   // id, name, port, state, mode, players, humans, time, specs
        StringBuilder b = new StringBuilder(256);
        b.append("{\"id\":\"").append(s[0])
                .append("\",\"name\":\"").append(s[1])
                .append("\",\"port\":").append(s[2])
                .append(",\"state\":").append(s[3])
                .append(",\"mode\":").append(s[4])
                .append(",\"players\":").append(s[5])
                .append(",\"humans\":").append(s[6])
                .append(",\"time\":").append(s[7])
                .append(",\"spectators\":").append(s[8])
                .append(",\"updated\":").append(System.currentTimeMillis() / 1000)
                .append('}');
        return b.toString();
    }

    static String arg(String[] a, String key, String dflt) {
        for (int i = 0; i < a.length - 1; i++) if (a[i].equals(key)) return a[i + 1];
        return dflt;
    }

    private ArenaMain() {
    }
}
