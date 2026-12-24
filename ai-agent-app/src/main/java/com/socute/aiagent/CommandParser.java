package com.socute.aiagent;

/**
 * 「指令:...##」触发解析，纯逻辑无 Android 依赖，可在电脑端 JVM 单测。
 * 两种语义与原有两条监听路径保持一致：
 * - parseFromCommit：输入法 commitText/setComposingText 的增量文本，
 *   文中任意位置出现「指令:」且整段以 ## 结尾即触发（粘贴整串的场景）。
 * - parseWholeText：输入框全文（EditText/无障碍节点），trim 后必须
 *   以「指令:」开头、## 结尾才触发。
 */
public final class CommandParser {
    private CommandParser() {}

    public static String parseFromCommit(CharSequence text) {
        if (text == null) return null;
        String t = text.toString();
        if (!t.contains("指令:") && !t.contains("指令：")) return null;
        int start = Math.max(t.indexOf("指令:"), t.indexOf("指令："));
        String seg = t.substring(start);
        if (!seg.endsWith("##")) return null;
        String cmd = seg.substring(3, seg.length() - 2).trim();
        return cmd.isEmpty() ? null : cmd;
    }

    public static String parseWholeText(CharSequence text) {
        if (text == null) return null;
        String t = text.toString().trim();
        if (!(t.startsWith("指令:") || t.startsWith("指令：")) || !t.endsWith("##")) return null;
        String cmd = t.substring(3, t.length() - 2).trim();
        return cmd.isEmpty() ? null : cmd;
    }
}
