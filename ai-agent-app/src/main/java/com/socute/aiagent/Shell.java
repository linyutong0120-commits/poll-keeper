package com.socute.aiagent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

public class Shell {
    public static android.content.Context context;

    public static String runRoot(String cmd, int timeoutSec) {
        // app uid 直接 su 被拒（error=13）：走 poll-keeper root 守护的文件通道
        if (context != null) {
            return runViaFileChannel(cmd, timeoutSec);
        }
        return runRootDirect(cmd, timeoutSec);
    }

    /** 写命令文件，轮询结果文件（id 匹配才算完成）。 */
    static String runViaFileChannel(String cmd, int timeoutSec) {
        try {
            String id = FileChannel.newId();
            java.io.File cmdFile = new java.io.File(FileChannel.CMD_PATH);
            java.io.File tmp = new java.io.File(FileChannel.CMD_PATH + ".tmp");
            try (java.io.FileWriter w = new java.io.FileWriter(tmp)) {
                w.write(FileChannel.encodeCommand(id, cmd));
            }
            if (!tmp.renameTo(cmdFile)) {
                try (java.io.FileWriter w = new java.io.FileWriter(cmdFile)) {
                    w.write(FileChannel.encodeCommand(id, cmd));
                }
            }
            java.io.File result = new java.io.File(FileChannel.RESULT_PATH);
            long deadline = System.currentTimeMillis() + timeoutSec * 1000L;
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(300);
                if (!result.exists()) continue;
                StringBuilder sb = new StringBuilder();
                try (java.io.BufferedReader br = new java.io.BufferedReader(
                        new java.io.FileReader(result))) {
                    char[] buf = new char[4096];
                    int n;
                    while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
                } catch (Exception ignored) { continue; }
                String out = FileChannel.parseResult(sb.toString(), id);
                if (out != null) return out;
            }
            return "执行超时：守护进程没回结果，确认轮询守护模块已更新并在运行";
        } catch (Exception e) {
            return "执行失败: " + e.getMessage();
        }
    }

    public static String runRootDirect(String cmd, int timeoutSec) {
        Process p = null;
        try {
            String[] suPaths = {"su", "/system/bin/su", "/data/adb/ksu/bin/su",
                    "/data/adb/ap/bin/su", "/debug_ramdisk/su"};
            Exception last = null;
            for (String path : suPaths) {
                try { p = new ProcessBuilder(path).redirectErrorStream(true).start(); break; }
                catch (Exception e) { last = e; }
            }
            if (p == null) throw last != null ? last : new Exception("no su");
            OutputStream os = p.getOutputStream();
            os.write((cmd + "\nexit\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
            StringBuilder sb = new StringBuilder();
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
            long deadline = System.currentTimeMillis() + timeoutSec * 1000L;
            char[] buf = new char[4096];
            while (System.currentTimeMillis() < deadline) {
                if (br.ready()) {
                    int n = br.read(buf);
                    if (n < 0) break;
                    sb.append(buf, 0, n);
                    if (sb.length() > 20000) { sb.append("\n...(截断)"); break; }
                } else if (!p.isAlive()) {
                    int n;
                    while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
                    break;
                } else {
                    Thread.sleep(50);
                }
            }
            if (p.isAlive()) { p.destroyForcibly(); sb.append("\n(超时已终止)"); }
            String out = sb.toString().trim();
            return out.isEmpty() ? "(无输出)" : out;
        } catch (Exception e) {
            return "执行失败: " + e.getMessage();
        } finally {
            if (p != null) p.destroy();
        }
    }

    public static boolean isDangerous(String cmd) {
        String c = cmd.toLowerCase();
        String[] keys = {"rm -rf", "rm -r ", "mkfs", "dd if=", "format", "pm uninstall",
                "reboot", "setenforce 0", "chmod 777 /", ">/dev/block", "flash"};
        for (String k : keys) if (c.contains(k)) return true;
        return false;
    }
}
