package com.fsx.poisonarena;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/** 官网/服务器提供的房间列表（HTTP JSON），全部走标准库，没有第三方依赖。 */
public final class ArenaApi {

    public static final String HOST = "183.66.27.21";
    public static final int PORT = 21061;
    public static final String SITE = "http://" + HOST + ":" + PORT + "/arena/";

    public static class Room {
        public String id = "";
        public String name = "";
        public int state;      // 0 大厅 1 选人 2 倒计时 3 对局 4 结算
        public int mode;
        public int players;
        public int humans;
        public int time;
    }

    private ArenaApi() {
    }

    static String roomsUrl() {
        return "http://" + HOST + ":" + PORT + "/arena/api/rooms";
    }

    public static List<Room> rooms() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(roomsUrl()).openConnection();
        c.setConnectTimeout(4000);
        c.setReadTimeout(4000);
        c.setRequestProperty("Accept", "application/json");
        try {
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) > 0) bos.write(b, 0, n);
            in.close();
            return parse(new String(bos.toByteArray(), "UTF-8"));
        } finally {
            c.disconnect();
        }
    }

    static List<Room> parse(String json) throws Exception {
        List<Room> out = new ArrayList<Room>();
        JSONObject root = new JSONObject(json);
        JSONArray arr = root.optJSONArray("rooms");
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            Room r = new Room();
            r.id = o.optString("id");
            r.name = o.optString("name", r.id);
            r.state = o.optInt("state");
            r.mode = o.optInt("mode");
            r.players = o.optInt("players");
            r.humans = o.optInt("humans");
            r.time = o.optInt("time");
            if (r.id.length() > 0) out.add(r);
        }
        return out;
    }

    public static String stateName(int st) {
        switch (st) {
            case 0: return "等待中";
            case 1: return "选人中";
            case 2: return "倒计时";
            case 3: return "进行中";
            default: return "结算中";
        }
    }
}
