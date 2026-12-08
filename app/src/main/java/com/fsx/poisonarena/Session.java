package com.fsx.poisonarena;

import java.util.List;

/** 游戏会话抽象：房主(本地服务端)或远程客户端. */
public interface Session {
    Snap snap();

    int myId();

    void sendInput(Input in);

    /** 大厅：准备 / 取消准备 */
    void setReady(boolean ready);

    boolean isReady();

    /** 选人界面：选好这个角色（同时标记为已选） */
    void pick(int weapon, int summoner);

    /** 自己是否已经确认选角 */
    boolean iAmPicked();

    /** 0=大厅 1=选人 2=倒计时 3=对局 4=结算 */
    int lobbyState();

    int readyCount();

    int pickedCount();

    int playerCount();

    void setClass(int weapon, int summoner);
    int mySummoner();
    void setMode(int mode);
    int lobbyMode();

    int myClass();

    boolean isOver();

    List<Result> results();

    List<String> lobbyNames();

    String error();

    void close();
}
