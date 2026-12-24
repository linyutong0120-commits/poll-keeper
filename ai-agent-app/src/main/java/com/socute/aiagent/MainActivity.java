package com.socute.aiagent;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends Activity implements Agent.Listener {
    private LinearLayout chatBox;
    private ScrollView scroll;
    private TextView status;
    private EditText input;
    private Agent agent;
    private SharedPreferences prefs;
    private LinearLayout rootLayout;
    private TextView titleView;
    private Button settingsBtn, sendBtn;
    // theme: 0 液态玻璃, 1 毛玻璃, 2 纯色
    private int theme() { return prefs.getInt("theme", 0); }
    private int bubbleMine() { return theme() == 2 ? 0xFF7C4DFF : 0xCCFF7FB8; }
    private int bubbleOther() { return theme() == 0 ? 0x66FFFFFF : theme() == 1 ? 0x55CBB8E8 : 0xFF2E2E3A; }
    private int textOther() { return theme() == 2 ? 0xFFF3E9FF : 0xFF2A1B3D; }

    private static GradientDrawable bg(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("cfg", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        rootLayout = root;
        root.setOrientation(LinearLayout.VERTICAL);
        applyThemeBackground(root);
        root.setPadding(36, 48, 36, 36);

        TextView title = new TextView(this);
        titleView = title;
        title.setText("AI 智能体");
        title.setTextColor(theme() == 2 ? 0xFFFFD6EC : 0xFF3A2358);
        title.setTextSize(26);
        root.addView(title);

        status = new TextView(this);
        status.setText("未配置，先点设置填 API");
        status.setTextColor(theme() == 2 ? 0xFFB9A8D9 : 0xFF6B558F);
        status.setTextSize(13);
        root.addView(status);

        scroll = new ScrollView(this);
        chatBox = new LinearLayout(this);
        chatBox.setOrientation(LinearLayout.VERTICAL);
        chatBox.setPadding(0, 24, 0, 24);
        scroll.addView(chatBox);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button settings = new Button(this);
        settingsBtn = settings;
        settings.setText("设置");
        settings.setTextColor(Color.WHITE);
        settings.setBackground(bg(theme() == 2 ? 0xFF4A3566 : 0x88FFFFFF, 40));
        settings.setTextColor(theme() == 2 ? Color.WHITE : 0xFF3A2358);
        settings.setOnClickListener(v -> showSettings());
        row.addView(settings);
        Button logBtn = new Button(this);
        logBtn.setText("日志");
        logBtn.setTextColor(theme() == 2 ? Color.WHITE : 0xFF3A2358);
        logBtn.setBackground(bg(theme() == 2 ? 0xFF4A3566 : 0x88FFFFFF, 40));
        logBtn.setOnClickListener(v -> showLog());
        row.addView(logBtn);

        input = new EditText(this);
        input.setHint("跟它说话…");
        input.setHintTextColor(theme() == 2 ? 0xFF8E7FB8 : 0xFF8E7FB8);
        input.setTextColor(theme() == 2 ? Color.WHITE : 0xFF2A1B3D);
        input.setBackground(bg(theme() == 0 ? 0x66FFFFFF : theme() == 1 ? 0x55CBB8E8 : 0xFF2A1E42, 40));
        input.setPadding(36, 24, 36, 24);
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1));

        Button send = new Button(this);
        sendBtn = send;
        send.setText("发送");
        send.setTextColor(Color.WHITE);
        send.setBackground(bg(bubbleMine(), 40));
        send.setOnClickListener(v -> {
            String text = input.getText().toString().trim();
            if (text.isEmpty()) return;
            if (!ensureAgent()) return;
            addBubble(text, true);
            OpLog.log("用户", text);
            input.setText("");
            agent.send(text);
        });
        row.addView(send);
        root.addView(row);
        setContentView(root);

        addBubble("你好，我是本机智能体。先在设置里填 API 地址、密钥和模型名，"
                + "然后直接让我查存储、打开应用、清缓存，我会自己执行。\n"
                + "LSP 里勾选启用后，填了信箱配置还能常驻接远程指令。", false);
        ensureAgent();
    }

    private void applyThemeBackground(LinearLayout root) {
        if (theme() == 0) {
            root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFFFFC7E3, 0xFFB8D8FF, 0xFFD9C7FF, 0xFFFFE3C7}));
        } else if (theme() == 1) {
            root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0xFFE8DFF5, 0xFFD8CCE8, 0xFFC9B8DE}));
        } else {
            root.setBackgroundColor(0xFF14101F);
        }
    }

    private boolean ensureAgent() {
        String base = prefs.getString("api_base", "");
        String key = prefs.getString("api_key", "");
        String model = prefs.getString("model", "");
        if (base.isEmpty() || key.isEmpty() || model.isEmpty()) {
            status.setText("未配置，先点设置填 API");
            return false;
        }
        agent = new Agent(base, key, model, this);
        status.setText("就绪 · " + model);
        return true;
    }

    private void showLog() {
        status.setText("读取日志…");
        new Thread(() -> {
            String content = OpLog.read();
            runOnUiThread(() -> {
                status.setText("就绪");
                TextView tv = new TextView(this);
                tv.setText(content);
                tv.setTextSize(12);
                tv.setPadding(48, 24, 48, 24);
                ScrollView sv = new ScrollView(this);
                sv.addView(tv);
                new AlertDialog.Builder(this)
                        .setTitle("操作日志")
                        .setView(sv)
                        .setPositiveButton("导出到 Download", (d, w) -> new Thread(() -> {
                            String path = OpLog.exportToDownload();
                            runOnUiThread(() -> Toast.makeText(this,
                                    path != null ? "已导出: " + path : "导出失败",
                                    Toast.LENGTH_LONG).show());
                        }).start())
                        .setNegativeButton("关闭", null)
                        .show();
            });
        }).start();
    }

    private void showSettings() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(48, 24, 48, 0);
        EditText apiBase = field(form, "API 地址，如 https://ark.cn-beijing.volces.com/api/v3",
                prefs.getString("api_base", ""));
        EditText apiKey = field(form, "API 密钥", prefs.getString("api_key", ""));
        EditText model = field(form, "模型名", prefs.getString("model", ""));
        EditText bridgeBase = field(form, "信箱地址（可选，LSP 常驻用）",
                prefs.getString("bridge_base", ""));
        EditText bridgeToken = field(form, "信箱令牌（可选）",
                prefs.getString("bridge_token", ""));
        TextView themeLabel = new TextView(this);
        themeLabel.setText("界面主题");
        themeLabel.setPadding(0, 32, 0, 8);
        form.addView(themeLabel);
        android.widget.RadioGroup themeGroup = new android.widget.RadioGroup(this);
        themeGroup.setOrientation(LinearLayout.HORIZONTAL);
        String[] names = {"液态玻璃", "毛玻璃", "纯色"};
        for (int i = 0; i < names.length; i++) {
            android.widget.RadioButton rb = new android.widget.RadioButton(this);
            rb.setText(names[i]);
            rb.setId(1000 + i);
            themeGroup.addView(rb);
        }
        themeGroup.check(1000 + theme());
        form.addView(themeGroup);
        new AlertDialog.Builder(this)
                .setTitle("设置")
                .setView(form)
                .setPositiveButton("保存", (d, w) -> {
                    prefs.edit()
                            .putString("api_base", apiBase.getText().toString().trim())
                            .putString("api_key", apiKey.getText().toString().trim())
                            .putString("model", model.getText().toString().trim())
                            .putString("bridge_base", bridgeBase.getText().toString().trim())
                            .putString("bridge_token", bridgeToken.getText().toString().trim())
                            .putInt("theme", themeGroup.getCheckedRadioButtonId() - 1000)
                            .apply();
                    recreate();
                    writeBridgeConfig(bridgeBase.getText().toString().trim(),
                            bridgeToken.getText().toString().trim());
                    writeApiConfig(apiBase.getText().toString().trim(),
                            apiKey.getText().toString().trim(),
                            model.getText().toString().trim());
                    ensureAgent();
                    Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private EditText field(LinearLayout parent, String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine(true);
        parent.addView(e);
        return e;
    }

    private void writeBridgeConfig(String base, String token) {
        new Thread(() -> Shell.runRoot(
                "printf 'bridge_base=%s\\nbridge_token=%s\\n' '" + base + "' '" + token
                        + "' > /data/local/tmp/aiagent-config.txt; chmod 600 /data/local/tmp/aiagent-config.txt",
                15)).start();
    }

    private void writeApiConfig(String base, String key, String model) {
        new Thread(() -> Shell.runRoot(
                "printf 'api_base=%s\napi_key=%s\nmodel=%s\ntheme=%s\n' '" + base + "' '" + key
                        + "' '" + model + "' '" + theme()
                        + "' > /data/local/tmp/aiagent-api.txt; chmod 600 /data/local/tmp/aiagent-api.txt",
                15)).start();
    }

    private void addBubble(String text, boolean mine) {
        runOnUiThread(() -> {
            TextView tv = new TextView(this);
            tv.setText(text);
            tv.setTextColor(mine ? Color.WHITE : textOther());
            tv.setTextSize(15);
            tv.setPadding(36, 24, 36, 24);
            tv.setBackground(bg(mine ? bubbleMine() : bubbleOther(), 44));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.gravity = mine ? Gravity.END : Gravity.START;
            lp.setMargins(mine ? 120 : 0, 10, mine ? 0 : 120, 10);
            chatBox.addView(tv, lp);
            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    @Override public void onStatus(String s) { runOnUiThread(() -> status.setText(s)); }
    @Override public void onReply(String s) { addBubble(s, false); }

    @Override
    public boolean confirmDangerous(String cmd) {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean result = new AtomicBoolean(false);
        runOnUiThread(() -> new AlertDialog.Builder(this)
                .setTitle("危险命令确认")
                .setMessage(cmd)
                .setPositiveButton("执行", (d, w) -> { result.set(true); latch.countDown(); })
                .setNegativeButton("拒绝", (d, w) -> latch.countDown())
                .setOnCancelListener(d -> latch.countDown())
                .show());
        return Agent.awaitConfirm(latch, result);
    }
}
