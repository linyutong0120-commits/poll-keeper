package com.socute.aiagent;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

/** 注入到豆包等 App 窗口内的悬浮按钮 + 对话面板。 */
public class InjectPanel implements Agent.Listener {
    private final Activity activity;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout chatBox;
    private ScrollView scroll;
    private TextView status;
    private Agent agent;
    private int theme = 0;

    public InjectPanel(Activity activity) { this.activity = activity; }

    private static GradientDrawable bg(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    public void attach() {
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        if (decor.findViewWithTag("aiagent-btn") != null) return;
        Button btn = new Button(activity);
        btn.setTag("aiagent-btn");
        btn.setText("指令");
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(12);
        btn.setBackground(bg(0xCCFF7FB8, 60));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(150, 150);
        lp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        lp.rightMargin = 12;
        btn.setOnClickListener(v -> showPanel());
        decor.addView(btn, lp);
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
                    if (line.startsWith("theme=")) theme = Integer.parseInt(line.substring(6).trim());
                }
            }
            if (base.isEmpty() || key.isEmpty() || model.isEmpty()) return null;
            return new String[]{base, key, model};
        } catch (Exception e) {
            return null;
        }
    }

    private void showPanel() {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(36, 24, 36, 24);
        if (theme == 0) {
            root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFFFFC7E3, 0xFFB8D8FF, 0xFFD9C7FF}));
        } else if (theme == 1) {
            root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0xFFE8DFF5, 0xFFC9B8DE}));
        } else {
            root.setBackgroundColor(0xFF14101F);
        }
        status = new TextView(activity);
        status.setText("AI 智能体 · 在豆包里发指令");
        status.setTextColor(theme == 2 ? 0xFFFFD6EC : 0xFF3A2358);
        status.setTextSize(15);
        root.addView(status);

        scroll = new ScrollView(activity);
        chatBox = new LinearLayout(activity);
        chatBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(chatBox);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 900));

        LinearLayout row = new LinearLayout(activity);
        EditText input = new EditText(activity);
        input.setHint("发指令或聊天…");
        input.setBackground(bg(theme == 2 ? 0xFF2A1E42 : 0x66FFFFFF, 40));
        input.setTextColor(theme == 2 ? Color.WHITE : 0xFF2A1B3D);
        input.setPadding(36, 24, 36, 24);
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        Button send = new Button(activity);
        send.setText("发送");
        send.setTextColor(Color.WHITE);
        send.setBackground(bg(theme == 2 ? 0xFF7C4DFF : 0xCCFF7FB8, 40));
        send.setOnClickListener(v -> {
            String text = input.getText().toString().trim();
            if (text.isEmpty()) return;
            String[] cfg = readApiConfig();
            if (cfg == null) {
                Toast.makeText(activity, "先打开 AI 智能体在设置里填 API 并保存", Toast.LENGTH_LONG).show();
                return;
            }
            if (agent == null) agent = new Agent(cfg[0], cfg[1], cfg[2], this);
            addBubble(text, true);
            OpLog.log("豆包内用户", text);
            input.setText("");
            agent.send(text);
        });
        row.addView(send);
        root.addView(row);

        addBubble("在这里说话就行，我会自己执行命令并回你。", false);
        new AlertDialog.Builder(activity)
                .setView(root)
                .setNegativeButton("关闭", null)
                .show();
    }

    private void addBubble(String text, boolean mine) {
        ui.post(() -> {
            if (chatBox == null) return;
            TextView tv = new TextView(activity);
            tv.setText(text);
            tv.setTextSize(14);
            tv.setPadding(32, 20, 32, 20);
            tv.setTextColor(mine ? Color.WHITE : theme == 2 ? 0xFFF3E9FF : 0xFF2A1B3D);
            tv.setBackground(bg(mine ? (theme == 2 ? 0xFF7C4DFF : 0xCCFF7FB8)
                    : theme == 2 ? 0xFF2E2E3A : 0x66FFFFFF, 40));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.gravity = mine ? Gravity.END : Gravity.START;
            lp.setMargins(mine ? 100 : 0, 8, mine ? 0 : 100, 8);
            chatBox.addView(tv, lp);
            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    @Override public void onStatus(String s) { ui.post(() -> { if (status != null) status.setText(s); }); }
    @Override public void onReply(String s) { addBubble(s, false); }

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
