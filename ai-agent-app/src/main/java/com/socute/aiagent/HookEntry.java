package com.socute.aiagent;

import android.app.Application;
import android.content.Context;
import android.util.Base64;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * LSP 常驻部分：注入 SystemUI 后读取 /data/local/tmp/aiagent-config.txt
 * （bridge_base / bridge_token 两行），有配置就每秒轮询信箱并以 root 执行。
 * 没配置则什么都不做，只保证模块启用状态可见。
 */
public class HookEntry implements IXposedHookLoadPackage {
    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if ("com.larus.nova".equals(lp.packageName) && lp.processName.equals(lp.packageName)) {
            try {
                XposedBridge.hookMethod(android.app.Activity.class.getDeclaredMethod("onResume"),
                        new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                try {
                                    new NativeInputHook((android.app.Activity) param.thisObject).start();
                                } catch (Throwable t) { XposedBridge.log(t); }
                            }
                        });
            } catch (Throwable t) { XposedBridge.log(t); }
            return;
        }
        if (!"com.android.systemui".equals(lp.packageName)) return;
        if (!lp.processName.equals(lp.packageName)) return;
        try {
            XposedBridge.hookMethod(Application.class.getDeclaredMethod("onCreate"), new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                new Thread(HookEntry::pollLoopPublic, "aiagent-poll").start();
            }
            });
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    private static String[] readConfig() {
        try {
            File f = new File("/data/local/tmp/aiagent-config.txt");
            if (!f.exists()) return null;
            String base = null, token = null;
            try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.startsWith("bridge_base=")) base = line.substring(12).trim();
                    if (line.startsWith("bridge_token=")) token = line.substring(13).trim();
                }
            }
            if (base == null || base.isEmpty() || token == null || token.isEmpty()) return null;
            return new String[]{base.replaceAll("/+$", ""), token};
        } catch (Exception e) {
            return null;
        }
    }

    static void pollLoopPublic() {
        while (true) {
            try {
                String[] cfg = readConfig();
                if (cfg == null) { Thread.sleep(5000); continue; }
                String cmd = httpGet(cfg[0] + "/v1/poll", cfg[1]);
                if (cmd != null && !cmd.isEmpty() && !cmd.startsWith("#SCAN:")) {
                    OpLog.log("远程命令", cmd);
                    String out = Shell.runRoot(cmd, 120);
                    OpLog.log("远程结果", out.length() > 500 ? out.substring(0, 500) + "…" : out);
                    String b64 = Base64.encodeToString(out.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
                    httpPost(cfg[0] + "/v1/cmd", cfg[1], "#SCAN:" + b64);
                }
                Thread.sleep(1000);
            } catch (Exception e) {
                try { Thread.sleep(3000); } catch (Exception ignored) {}
            }
        }
    }

    private static String httpGet(String url, String token) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setRequestProperty("Authorization", "Bearer " + token);
        BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        return new JSONObject(sb.toString()).optString("cmd", "");
    }

    private static void httpPost(String url, String token, String line) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setRequestProperty("Authorization", "Bearer " + token);
        c.setRequestProperty("Content-Type", "application/json");
        c.setDoOutput(true);
        try (OutputStream os = c.getOutputStream()) {
            os.write(new JSONObject().put("line", line).toString().getBytes(StandardCharsets.UTF_8));
        }
        c.getResponseCode();
    }
}
