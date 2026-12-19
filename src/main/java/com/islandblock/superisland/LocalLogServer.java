package com.islandblock.superisland;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * 仅绑定 127.0.0.1 的调试接口：
 *   GET /log   最近日志
 *   GET /state 当前 SDK/监听状态
 * 方便在同一台手机的终端里排查桥接过程，不通过任何外部网络。
 */
final class LocalLogServer {
    static final int PORT = 18792;
    static final String MODULE_VERSION = "1.0.0";
    private static volatile Runnable testAction;
    private static volatile Runnable refreshAction;
    private static volatile Runnable restartAction = LocalLogServer::scheduleSelfRestart;
    private static volatile LocalLogServer instance;
    private volatile boolean running;
    private ServerSocket server;
    private Thread thread;

    static void setTestAction(Runnable action) {
        testAction = action;
    }

    static void setRefreshAction(Runnable action) {
        refreshAction = action;
    }

    /**
     * 模块一加载就先开诊断端口：即使桥接引擎启动失败，App 也能看到
     * /state（engineRunning=false）并确定 hook 本身已经加载。
     */
    static void startProbe() {
        getOrCreate();
    }

    static LocalLogServer getOrCreate() {
        LocalLogServer local = instance;
        if (local != null) return local;
        synchronized (LocalLogServer.class) {
            if (instance == null) {
                local = new LocalLogServer();
                instance = local;
                local.start();
            }
            return instance;
        }
    }

    private static void scheduleSelfRestart() {
        Thread thread = new Thread(() -> {
            try {
                Thread.sleep(350L);
            } catch (InterruptedException ignored) {
            }
            android.os.Process.killProcess(android.os.Process.myPid());
        }, "IslandSystemUiRestart");
        thread.setDaemon(true);
        thread.start();
    }

    void start() {
        if (running) return;
        try {
            ServerSocket socket = new ServerSocket();
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT));
            server = socket;
            running = true;
            thread = new Thread(this::acceptLoop, "StarBridgeLogHTTP");
            thread.setDaemon(true);
            thread.start();
            BridgeLog.i("local log endpoint http://127.0.0.1:" + PORT + "/log");
        } catch (Throwable t) {
            BridgeLog.e("local log server start failed", t);
        }
    }

    void stop() {
        running = false;
        try {
            if (server != null) server.close();
        } catch (Throwable ignored) {
        }
        if (thread != null) thread.interrupt();
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket socket = server.accept();
                Thread worker = new Thread(() -> handle(socket), "StarBridgeHTTP");
                worker.setDaemon(true);
                worker.start();
            } catch (Throwable t) {
                if (running) BridgeLog.e("local log server accept failed", t);
            }
        }
    }

    private void handle(Socket socket) {
        try (Socket ignored = socket) {
            socket.setSoTimeout(3000);
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                    socket.getInputStream(), StandardCharsets.UTF_8));
            String request = reader.readLine();
            if (request == null) return;
            // 读取并丢弃请求头
            String line;
            while ((line = reader.readLine()) != null && !line.isEmpty()) {
                // no-op
            }
            String path = request;
            if (path.startsWith("GET ")) {
                int end = path.indexOf(' ', 4);
                path = end > 0 ? path.substring(4, end) : path.substring(4);
            }
            String body;
            if (path.startsWith("/restart-systemui")) {
                Runnable action = restartAction;
                if (action == null) {
                    body = "unavailable\n";
                } else {
                    action.run();
                    body = "ok\n";
                }
            } else if (path.startsWith("/refresh")) {
                Runnable action = refreshAction;
                if (action == null) {
                    body = "unavailable\n";
                } else {
                    action.run();
                    body = "ok\n";
                }
            } else if (path.startsWith("/test")) {
                Runnable action = testAction;
                if (action == null) {
                    body = "unavailable\n";
                } else {
                    action.run();
                    body = "ok\n";
                }
            } else if (path.startsWith("/log")) {
                body = BridgeLog.recent();
            } else if (path.startsWith("/state")) {
                body = "moduleVersion=" + MODULE_VERSION
                        + "\nsdkState=" + BridgeStatus.sdkState
                        + "\nlistenerConnected=" + BridgeStatus.listenerConnected
                        + "\nengineRunning=" + BridgeStatus.engineRunning
                        + "\nkeepAliveRunning=" + BridgeStatus.keepAliveRunning
                        + "\nxposedPrefs=" + HookRuntime.isRemotePrefsAvailable()
                        + "\nlastEvent=" + oneLine(BridgeStatus.lastEvent)
                        + "\nlastResult=" + oneLine(BridgeStatus.lastResult)
                        + "\n";
            } else {
                body = "not found\n";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            String header = "HTTP/1.1 200 OK\r\n"
                    + "Content-Type: text/plain; charset=utf-8\r\n"
                    + "Content-Length: " + bytes.length + "\r\n"
                    + "Connection: close\r\n\r\n";
            OutputStream out = socket.getOutputStream();
            out.write(header.getBytes(StandardCharsets.UTF_8));
            out.write(bytes);
            out.flush();
        } catch (Throwable t) {
            // 调试口请求异常不写入 BridgeLog，避免自激日志。
            if (!(t instanceof IOException)) {
                try {
                    BridgeLog.e("local log request failed", t);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static String oneLine(String value) {
        if (value == null) return "";
        return value.replace('\n', ' ').replace('\r', ' ');
    }
}
