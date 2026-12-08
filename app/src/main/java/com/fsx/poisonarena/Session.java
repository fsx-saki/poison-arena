package com.fsx.poisonarena;

import java.util.List;

/** 游戏会话抽象：房主(本地服务端)或远程客户端. */
public interface Session {
    Snap snap();

    int myId();

    void sendInput(Input in);

    boolean isOver();

    List<Result> results();

    List<String> lobbyNames();

    String error();

    void close();
}
