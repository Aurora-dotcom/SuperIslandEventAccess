package com.islandblock.superisland;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * 调试日志：写入应用私有 files/bridge.log，并保留最近若干行供本机 HTTP 调试口读取。
 * 不写入公共 Download 目录，避免通知标题等私密信息泄露。
 */
final class BridgeLog {
    private static final String TAG = "StarBridge";
    private static final int MAX_MEMORY_LINES = 400;
    private static final long MAX_FILE_BYTES = 2_000_000L;
    private static final int TAIL_READ_BYTES = 256 * 1024;
    private static final int SIZE_CHECK_INTERVAL = 128;
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();
    private static final SimpleDateFormat TIME =
            new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);
    private static volatile Context appContext;
    private static File logFile;
    private static int writesSinceSizeCheck;

    private BridgeLog() {
    }

    static void init(Context context) {
        if (context == null) return;
        if (appContext == null) appContext = context.getApplicationContext();
        if (logFile == null) {
            synchronized (BridgeLog.class) {
                if (logFile == null) {
                    logFile = new File(appContext.getFilesDir(), "bridge.log");
                    loadTail();
                }
            }
        }
    }

    static void i(String message) {
        write("I", message, null);
    }

    static void e(String message, Throwable error) {
        write("E", message, error);
    }

    static String recent() {
        synchronized (BridgeLog.class) {
            StringBuilder sb = new StringBuilder();
            for (String line : LINES) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        }
    }

    private static void write(String level, String message, Throwable error) {
        String text = message == null ? "" : message;
        if (error != null) text += " : " + error;
        Log.i(TAG, level + " " + text);
        synchronized (BridgeLog.class) {
            String line = TIME.format(new Date()) + " " + level + " " + text;
            LINES.addLast(line);
            while (LINES.size() > MAX_MEMORY_LINES) LINES.removeFirst();
            if (logFile == null || appContext == null) return;
            try {
                if (++writesSinceSizeCheck >= SIZE_CHECK_INTERVAL) {
                    writesSinceSizeCheck = 0;
                    if (logFile.length() > MAX_FILE_BYTES) {
                        trimLogFileLocked();
                    }
                }
                try (FileOutputStream out = new FileOutputStream(logFile, true)) {
                    out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                }
            } catch (Throwable t) {
                Log.e(TAG, "bridge log write failed", t);
            }
        }
    }

    private static void loadTail() {
        try {
            if (!logFile.exists()) return;
            ArrayDeque<String> tail = readTail(logFile, MAX_MEMORY_LINES);
            LINES.addAll(tail);
            if (logFile.length() > MAX_FILE_BYTES) {
                writeTailLocked(tail);
            }
        } catch (Throwable t) {
            Log.e(TAG, "bridge log load failed", t);
        }
    }

    /**
     * 从文件末尾读取少量字节，避免日志异常变大时把整个文件读入内存。
     */
    private static ArrayDeque<String> readTail(File file, int maxLines) throws IOException {
        ArrayDeque<String> tail = new ArrayDeque<>();
        long length = file.length();
        if (length <= 0 || maxLines <= 0) return tail;
        int toRead = (int) Math.min(length, (long) TAIL_READ_BYTES);
        long start = length - toRead;
        byte[] bytes = new byte[toRead];
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            raf.seek(start);
            raf.readFully(bytes);
        }
        String[] lines = new String(bytes, StandardCharsets.UTF_8).split("\\r?\\n", -1);
        int first = start > 0 ? 1 : 0; // 丢弃从中间截断的首行
        int last = lines.length;
        if (last > first && lines[last - 1].isEmpty()) last--;
        for (int i = first; i < last; i++) {
            tail.addLast(lines[i]);
            while (tail.size() > maxLines) tail.removeFirst();
        }
        return tail;
    }

    private static void trimLogFileLocked() {
        try {
            ArrayDeque<String> tail = readTail(logFile, MAX_MEMORY_LINES);
            writeTailLocked(tail);
        } catch (Throwable t) {
            Log.e(TAG, "bridge log trim failed", t);
        }
    }

    private static void writeTailLocked(ArrayDeque<String> tail) throws IOException {
        try (FileOutputStream out = new FileOutputStream(logFile, false)) {
            for (String line : tail) {
                out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
            }
        }
    }
}
