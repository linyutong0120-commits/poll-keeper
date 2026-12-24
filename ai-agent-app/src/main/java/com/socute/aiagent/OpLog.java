package com.socute.aiagent;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class OpLog {
    public static final String PATH = "/data/local/tmp/aiagent-log.txt";

    public static void log(String kind, String detail) {
        // 豆包等外部进程内不写日志：避免经执行通道与命令结果竞态
        if (Shell.context != null && !"com.socute.aiagent".equals(Shell.context.getPackageName())) return;
        new Thread(() -> {
            try {
                String ts = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
                String line = "[" + ts + "] " + kind + " " + detail.replace("\n", " ⏎ ") + "\n";
                // 经 root 追加，App 与 LSP 常驻部分共用同一份日志
                String esc = line.replace("'", "'\\''");
                Shell.runRoot("printf '%s' '" + esc + "' >> " + PATH
                        + "; tail -c 262144 " + PATH + " > " + PATH + ".tmp && mv " + PATH + ".tmp " + PATH, 15);
            } catch (Exception ignored) {}
        }).start();
    }

    public static String read() {
        return Shell.runRoot("cat " + PATH + " 2>/dev/null | tail -n 300", 15);
    }

    public static String exportToDownload() {
        String name = "aiagent-log-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(new Date()) + ".txt";
        String out = Shell.runRoot("cp " + PATH + " /sdcard/Download/" + name + " && echo OK", 15);
        return out.contains("OK") ? "/sdcard/Download/" + name : null;
    }
}
