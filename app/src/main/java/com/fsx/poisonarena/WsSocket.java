package com.fsx.poisonarena;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Random;

/**
 * 极简 WebSocket 客户端（RFC 6455，无第三方依赖）。
 * <p>
 * 目的只有一个：把一条 WS 连接当成**字节流**用，让原来的长度前缀帧协议
 * （{@link Proto}）原样跑在上面。这样服务端和局域网模式共用同一套协议，
 * 在线联机不需要另写一套。
 * <p>
 * 只做客户端需要的那部分：握手、二进制帧、ping→pong、close。
 * 不做扩展协商（permessage-deflate 客户端可以不主动提）。
 */
public class WsSocket {
    private static final int MAX_FRAME = 1 << 20;

    final Socket sock;
    private final InputStream rin;
    private final OutputStream rout;
    private final Object wlock = new Object();
    private final Random rnd = new Random();

    private byte[] buf = new byte[8192];
    private int bufOff, bufLen;
    private volatile boolean closed;

    public WsSocket(String host, int port, String path) throws IOException {
        sock = new Socket();
        sock.setTcpNoDelay(true);
        sock.connect(new InetSocketAddress(host, port), 6000);
        rin = new java.io.BufferedInputStream(sock.getInputStream(), 8192);
        rout = new java.io.BufferedOutputStream(sock.getOutputStream(), 4096);

        String key = base64(newKey());
        String req = "GET " + path + " HTTP/1.1\r\n"
                + "Host: " + host + ":" + port + "\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + key + "\r\n"
                + "Sec-WebSocket-Version: 13\r\n"
                + "\r\n";
        rout.write(req.getBytes("UTF-8"));
        rout.flush();

        // 读到空行为止（响应头一定很小）
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int matched = 0;
        while (true) {
            int c = rin.read();
            if (c < 0) throw new IOException("握手被关闭");
            head.write(c);
            if ((matched == 0 || matched == 2) && c == '\r') matched++;
            else if ((matched == 1 || matched == 3) && c == '\n') matched++;
            else matched = 0;
            if (matched == 4) break;
            if (head.size() > 8192) throw new IOException("握手响应异常");
        }
        String h = new String(head.toByteArray(), "UTF-8");
        if (!h.startsWith("HTTP/1.1 101") && !h.startsWith("HTTP/1.0 101")) {
            throw new IOException("WS 被拒绝：" + firstLine(h));
        }
    }

    static String firstLine(String h) {
        int i = h.indexOf('\r');
        return i > 0 ? h.substring(0, i) : h;
    }

    private static byte[] newKey() {
        byte[] b = new byte[16];
        new Random().nextBytes(b);
        return b;
    }

    /** 手写 base64：Android 21 上没有 java.util.Base64 */
    static String base64(byte[] d) {
        final char[] T = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
        StringBuilder sb = new StringBuilder((d.length + 2) / 3 * 4);
        int i = 0;
        while (i + 2 < d.length) {
            int n = ((d[i] & 0xFF) << 16) | ((d[i + 1] & 0xFF) << 8) | (d[i + 2] & 0xFF);
            sb.append(T[(n >> 18) & 63]).append(T[(n >> 12) & 63])
                    .append(T[(n >> 6) & 63]).append(T[n & 63]);
            i += 3;
        }
        int rest = d.length - i;
        if (rest == 1) {
            int n = (d[i] & 0xFF) << 16;
            sb.append(T[(n >> 18) & 63]).append(T[(n >> 12) & 63]).append("==");
        } else if (rest == 2) {
            int n = ((d[i] & 0xFF) << 16) | ((d[i + 1] & 0xFF) << 8);
            sb.append(T[(n >> 18) & 63]).append(T[(n >> 12) & 63])
                    .append(T[(n >> 6) & 63]).append('=');
        }
        return sb.toString();
    }

    /** 读取一帧，返回负载长度；-1 = 对端关闭 */
    private int readFrame() throws IOException {
        int b0 = rin.read();
        if (b0 < 0) return -1;
        int b1 = rin.read();
        if (b1 < 0) return -1;
        int op = b0 & 0x0F;
        long n = b1 & 0x7F;
        if (n == 126) {
            n = ((rin.read() & 0xFF) << 8) | (rin.read() & 0xFF);
        } else if (n == 127) {
            n = 0;
            for (int i = 0; i < 8; i++) n = (n << 8) | (rin.read() & 0xFF);
        }
        if (n < 0 || n > MAX_FRAME) throw new IOException("WS 帧过大 " + n);
        if (buf.length < n) buf = new byte[(int) n];
        int got = 0;
        while (got < n) {
            int r = rin.read(buf, got, (int) n - got);
            if (r < 0) throw new IOException("WS 断开");
            got += r;
        }
        if (op == 0x8) return -1;                      // close
        if (op == 0x9) {                               // ping → pong
            sendFrame(0x8A, buf, 0, (int) n);
            return readFrame();
        }
        if (op == 0xA) return readFrame();             // pong，忽略
        bufOff = 0;
        bufLen = (int) n;
        return bufLen;
    }

    private void sendFrame(int b0, byte[] d, int off, int len) throws IOException {
        synchronized (wlock) {
            rout.write(b0);
            if (len < 126) {
                rout.write(0x80 | len);
            } else if (len < 65536) {
                rout.write(0x80 | 126);
                rout.write((len >> 8) & 0xFF);
                rout.write(len & 0xFF);
            } else {
                rout.write(0x80 | 127);
                long v = len;
                for (int i = 7; i >= 0; i--) rout.write((int) ((v >>> (8 * i)) & 0xFF));
            }
            byte[] mask = new byte[4];
            rnd.nextBytes(mask);
            rout.write(mask);
            byte[] tmp = new byte[len];
            for (int i = 0; i < len; i++) tmp[i] = (byte) (d[off + i] ^ mask[i & 3]);
            rout.write(tmp, 0, len);
            rout.flush();
        }
    }

    public InputStream in() {
        return new InputStream() {
            @Override
            public int read() throws IOException {
                if (bufOff >= bufLen && readFrame() < 0) return -1;
                return buf[bufOff++] & 0xFF;
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                if (len <= 0) return 0;
                if (bufOff >= bufLen && readFrame() < 0) return -1;
                int n = Math.min(len, bufLen - bufOff);
                System.arraycopy(buf, bufOff, b, off, n);
                bufOff += n;
                return n;
            }

            @Override
            public int available() {
                return bufLen - bufOff;
            }
        };
    }

    public OutputStream out() {
        return new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                write(new byte[] { (byte) b }, 0, 1);
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                if (closed) throw new IOException("WS 已关闭");
                sendFrame(0x82, b, off, len);
            }
        };
    }

    public void close() {
        closed = true;
        try { sock.close(); } catch (IOException ignored) {}
    }
}
