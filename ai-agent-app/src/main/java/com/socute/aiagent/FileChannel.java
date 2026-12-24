package com.socute.aiagent;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * 与 poll-keeper root 守护进程之间的文件通道协议（纯逻辑，可 JVM 单测）。
 * 命令文件 /sdcard/Download/aiagent-cmd.txt：
 *   第一行唯一 id，第二行命令的 base64（避免引号/换行转义问题）。
 * 结果文件 /sdcard/Download/aiagent-result.txt：
 *   第一行同一 id，其余为命令输出原文。
 * 守护进程以 root 执行，绕开 app uid 的 su 被拒问题。
 */
public final class FileChannel {
    public static final String CMD_PATH = "/sdcard/Download/aiagent-cmd.txt";
    public static final String RESULT_PATH = "/sdcard/Download/aiagent-result.txt";

    private FileChannel() {}

    public static String newId() {
        return System.currentTimeMillis() + "-" + (int) (Math.random() * 100000);
    }

    public static String encodeCommand(String id, String cmd) {
        return id + "\n" + Base64.getEncoder().encodeToString(cmd.getBytes(StandardCharsets.UTF_8)) + "\n";
    }

    /** 结果文件内容与期望 id 匹配时返回输出，否则 null（还没执行完/旧结果）。 */
    public static String parseResult(String content, String expectedId) {
        if (content == null || expectedId == null) return null;
        int nl = content.indexOf('\n');
        String first = (nl < 0 ? content : content.substring(0, nl)).trim();
        if (!first.equals(expectedId)) return null;
        String out = nl < 0 ? "" : content.substring(nl + 1).trim();
        return out.isEmpty() ? "(无输出)" : out;
    }

    /**
     * 结果回填输入框前的净化：去掉会再次触发指令的形态，
     * 并拼成让豆包回复详情的话术。
     */
    public static String refillText(String cmd, String result) {
        String safeCmd = sanitize(cmd);
        String safeResult = sanitize(result);
        if (safeResult.length() > 3000) safeResult = safeResult.substring(0, 3000) + "\n...(截断)";
        return "【本机指令已执行】\n命令：" + safeCmd + "\n执行结果：\n" + safeResult
                + "\n请根据上面的执行结果，用中文把详情回复给我。";
    }

    static String sanitize(String s) {
        if (s == null) return "";
        // 破坏「指令:...##」形态，防止回填文本自触发
        return s.replace("指令:", "指令 :").replace("指令：", "指令 ：");
    }
}
