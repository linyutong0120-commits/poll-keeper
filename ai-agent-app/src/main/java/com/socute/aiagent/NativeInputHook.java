package com.socute.aiagent;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 不加任何按钮：监听豆包原生输入框。
 * 输入以「指令:」开头并以「##」结尾时，拦截为智能体指令执行，
 * 结果弹窗显示；其余内容照常是豆包原生聊天。
 */
public class NativeInputHook implements Agent.Listener {
    private final Activity activity;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Agent agent;
    // 每次触发都 new 实例，防重入与扫描线程必须 static
    private static final AtomicBoolean BUSY = new AtomicBoolean(false);
    private static final AtomicBoolean SCAN_STARTED = new AtomicBoolean(false);
    private static volatile String lastCmd = "";
    /** 输入法连接，commitText hook 时保存，用于把结果塞回原生输入框 */
    public static volatile java.lang.ref.WeakReference<android.view.inputmethod.InputConnection> lastInputConnection;

    public NativeInputHook(Activity activity) { this.activity = activity; Shell.context = activity; }

    public void start() {
        ui.post(() -> Toast.makeText(activity, "AI 智能体已注入", Toast.LENGTH_SHORT).show());
        ui.postDelayed(this::findAndAttach, 800);
        // Compose 输入框不是 EditText：轮询无障碍节点树找可编辑文本（单例）
        if (!SCAN_STARTED.compareAndSet(false, true)) return;
        new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(300);
                    if (BUSY.get()) continue;
                    ui.post(this::scanAccessibility);
                } catch (Exception ignored) {}
            }
        }, "aiagent-scan").start();
    }

    private void scanAccessibility() {
        try {
            android.view.View decor = activity.getWindow().getDecorView();
            android.view.accessibility.AccessibilityNodeInfo root = decor.createAccessibilityNodeInfo();
            if (root == null) return;
            android.view.accessibility.AccessibilityNodeInfo hit = findCommandNode(root);
            if (hit != null && !BUSY.get()) {
                String cmd = CommandParser.parseWholeText(
                        hit.getText() != null ? hit.getText() : hit.getContentDescription());
                if (cmd == null) return;
                android.os.Bundle args = new android.os.Bundle();
                args.putCharSequence(
                        android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "");
                hit.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, args);
                BUSY.set(true);
                runCommand(cmd);
            }
        } catch (Throwable ignored) {}
    }

    private android.view.accessibility.AccessibilityNodeInfo findCommandNode(
            android.view.accessibility.AccessibilityNodeInfo node) {
        if (node == null) return null;
        CharSequence t = node.getText();
        if (t == null) t = node.getContentDescription();
        if (t != null && CommandParser.parseWholeText(t) != null) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            android.view.accessibility.AccessibilityNodeInfo r = findCommandNode(node.getChild(i));
            if (r != null) return r;
        }
        return null;
    }

    private void findAndAttach() {
        try {
            View decor = activity.getWindow().getDecorView();
            EditText target = findEditText(decor);
            if (target == null) {
                ui.postDelayed(this::findAndAttach, 2000);
                return;
            }
            if ("aiagent-hooked".equals(target.getTag())) return;
            target.setTag("aiagent-hooked");
            target.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void afterTextChanged(Editable s) {
                    if (BUSY.get()) return;
                    String cmd = CommandParser.parseWholeText(s);
                    if (cmd != null) {
                        BUSY.set(true);
                        target.setText("");
                        runCommand(cmd);
                    }
                }
            });
        } catch (Throwable ignored) {
            ui.postDelayed(this::findAndAttach, 2000);
        }
    }

    private EditText findEditText(View v) {
        if (v instanceof EditText) {
            CharSequence hint = ((EditText) v).getHint();
            if (hint != null && hint.toString().contains("发消息")) return (EditText) v;
            return (EditText) v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            EditText fallback = null;
            for (int i = 0; i < g.getChildCount(); i++) {
                EditText r = findEditText(g.getChildAt(i));
                if (r != null) {
                    CharSequence hint = r.getHint();
                    if (hint != null && hint.toString().contains("发消息")) return r;
                    if (fallback == null) fallback = r;
                }
            }
            return fallback;
        }
        return null;
    }

    private String[] readApiConfig() {
        try {
            File f = new File("/data/local/tmp/aiagent-api.txt");
            if (!f.exists()) return null;
            String base = "", key = "", model = "";
            try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.startsWith("api_base=")) base = line.substring(9).trim();
                    if (line.startsWith("api_key=")) key = line.substring(8).trim();
                    if (line.startsWith("model=")) model = line.substring(6).trim();
                }
            }
            if (base.isEmpty() || key.isEmpty() || model.isEmpty()) return null;
            return new String[]{base, key, model};
        } catch (Exception e) { return null; }
    }

    /** 发送按钮点击时拦截：输入框是指令就阻止原生发送，本机执行 */
    public boolean interceptSendClick() {
        try {
            android.view.View decor = activity.getWindow().getDecorView();
            android.view.accessibility.AccessibilityNodeInfo root = decor.createAccessibilityNodeInfo();
            if (root == null) return false;
            android.view.accessibility.AccessibilityNodeInfo hit = findCommandNode(root);
            if (hit == null || BUSY.get()) return false;
            String cmd = CommandParser.parseWholeText(
                    hit.getText() != null ? hit.getText() : hit.getContentDescription());
            if (cmd == null) return false;
            BUSY.set(true);
            runCommand(cmd);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public void runExternal(String cmd) {
        if (cmd == null || cmd.isEmpty()) return;
        if (!BUSY.compareAndSet(false, true)) return;
        ui.post(() -> runCommand(cmd));
    }

    private void runCommand(String cmd) {
        lastCmd = cmd;
        String[] cfg = readApiConfig();
        if (cfg == null) {
            // 测试模式：没填 API 时直接把指令当 shell 命令本机执行，验证原生框注入
            OpLog.log("测试模式命令", cmd);
            Toast.makeText(activity, "测试模式执行中…", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                if (Shell.isDangerous(cmd) && !confirmDangerous(cmd)) {
                    onReply("用户拒绝执行该命令");
                    return;
                }
                String out = Shell.runRoot(cmd, 60);
                OpLog.log("测试模式结果", out);
                onReply(out);
            }).start();
            return;
        }
        if (agent == null) agent = new Agent(cfg[0], cfg[1], cfg[2], this);
        OpLog.log("豆包原生框指令", cmd);
        Toast.makeText(activity, "指令执行中…", Toast.LENGTH_SHORT).show();
        agent.send(cmd);
    }

    @Override public void onStatus(String s) {}

    @Override
    public void onReply(String s) {
        BUSY.set(false);
        ui.post(() -> {
            if (!refillAndSend(s)) {
                new AlertDialog.Builder(activity)
                        .setTitle("指令结果")
                        .setMessage(s)
                        .setPositiveButton("好", null)
                        .show();
            }
        });
    }

    /** 把结果塞回豆包原生输入框并尝试自动发送，让豆包在聊天里回复详情。 */
    private boolean refillAndSend(String result) {
        try {
            java.lang.ref.WeakReference<android.view.inputmethod.InputConnection> ref = lastInputConnection;
            android.view.inputmethod.InputConnection ic = ref == null ? null : ref.get();
            if (ic == null) return false;
            ic.deleteSurroundingText(10000, 10000);
            boolean ok = ic.commitText(FileChannel.refillText(lastCmd, result), 1);
            if (!ok) return false;
            Toast.makeText(activity, "结果已填回输入框", Toast.LENGTH_SHORT).show();
            ui.postDelayed(this::clickSendButton, 600);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void clickSendButton() {
        try {
            android.view.View decor = activity.getWindow().getDecorView();
            android.view.accessibility.AccessibilityNodeInfo root = decor.createAccessibilityNodeInfo();
            if (root == null) return;
            android.view.accessibility.AccessibilityNodeInfo btn = findSendButton(root);
            if (btn != null) {
                btn.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);
            } else {
                Toast.makeText(activity, "点一下发送，豆包就会回复详情", Toast.LENGTH_LONG).show();
            }
        } catch (Throwable ignored) {}
    }

    private android.view.accessibility.AccessibilityNodeInfo findSendButton(
            android.view.accessibility.AccessibilityNodeInfo node) {
        if (node == null) return null;
        CharSequence desc = node.getContentDescription();
        CharSequence text = node.getText();
        boolean looksSend = (desc != null && desc.toString().contains("发送"))
                || (text != null && "发送".equals(text.toString().trim()));
        if (looksSend && node.isClickable()) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            android.view.accessibility.AccessibilityNodeInfo r = findSendButton(node.getChild(i));
            if (r != null) return r;
        }
        return null;
    }

    @Override
    public boolean confirmDangerous(String cmd) {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean result = new AtomicBoolean(false);
        ui.post(() -> new AlertDialog.Builder(activity)
                .setTitle("危险命令确认")
                .setMessage(cmd)
                .setPositiveButton("执行", (d, w) -> { result.set(true); latch.countDown(); })
                .setNegativeButton("拒绝", (d, w) -> latch.countDown())
                .setOnCancelListener(d -> latch.countDown())
                .show());
        return Agent.awaitConfirm(latch, result);
    }
}
