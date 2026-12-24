package com.socute.aiagent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class Agent {
    public interface Listener {
        void onStatus(String s);
        void onReply(String s);
        boolean confirmDangerous(String cmd);
    }

    private final String base, key, model;
    private final JSONArray messages = new JSONArray();
    private final Listener listener;

    public Agent(String base, String key, String model, Listener listener) {
        this.base = base.replaceAll("/+$", "");
        this.key = key;
        this.model = model;
        this.listener = listener;
        try {
            messages.put(new JSONObject()
                    .put("role", "system")
                    .put("content", "你是运行在用户安卓手机上的智能体。你有工具 run_phone_command，"
                            + "可以在本机以 root 执行 shell 命令。需要查状态或操作手机时自己调用工具，"
                            + "拿到结果后用中文简洁回复。禁止：刷镜像、改 boot、把系统分区挂成可写、格式化分区，"
                            + "这类请求直接拒绝。删除、卸载前先说明并等用户确认。不要编造结果。"));
        } catch (Exception ignored) {}
    }

    public void send(String userText) {
        new Thread(() -> {
            try {
                messages.put(new JSONObject().put("role", "user").put("content", userText));
                for (int round = 0; round < 12; round++) {
                    listener.onStatus("思考中…");
                    JSONObject resp = callApi();
                    JSONObject msg = resp.getJSONArray("choices").getJSONObject(0).getJSONObject("message");
                    messages.put(msg);
                    JSONArray calls = msg.optJSONArray("tool_calls");
                    if (calls == null || calls.length() == 0) {
                        OpLog.log("回复", msg.optString("content", ""));
                        listener.onReply(msg.optString("content", "(空回复)"));
                        listener.onStatus("就绪");
                        return;
                    }
                    for (int i = 0; i < calls.length(); i++) {
                        JSONObject call = calls.getJSONObject(i);
                        String args = call.getJSONObject("function").optString("arguments", "{}");
                        String cmd = new JSONObject(args).optString("command", "");
                        listener.onStatus("执行: " + cmd);
                        OpLog.log("命令", cmd);
                        String result;
                        if (Shell.isDangerous(cmd) && !listener.confirmDangerous(cmd)) {
                            result = "用户拒绝执行该命令";
                        } else {
                            result = Shell.runRoot(cmd, 60);
                        }
                        OpLog.log("结果", result.length() > 500 ? result.substring(0, 500) + "…" : result);
                        messages.put(new JSONObject()
                                .put("role", "tool")
                                .put("tool_call_id", call.optString("id"))
                                .put("content", result));
                    }
                }
                listener.onReply("轮次太多，先停一下，你再说具体点。");
                listener.onStatus("就绪");
            } catch (Exception e) {
                listener.onReply("出错了: " + e.getMessage());
                listener.onStatus("就绪");
            }
        }).start();
    }

    private JSONObject callApi() throws Exception {
        JSONObject tool = new JSONObject()
                .put("type", "function")
                .put("function", new JSONObject()
                        .put("name", "run_phone_command")
                        .put("description", "在本机以 root 执行 shell 命令，返回输出")
                        .put("parameters", new JSONObject()
                                .put("type", "object")
                                .put("properties", new JSONObject()
                                        .put("command", new JSONObject()
                                                .put("type", "string")
                                                .put("description", "要执行的 shell 命令")))
                                .put("required", new JSONArray().put("command"))));
        JSONObject body = new JSONObject()
                .put("model", model)
                .put("messages", messages)
                .put("tools", new JSONArray().put(tool));
        HttpURLConnection conn = (HttpURLConnection) new URL(base + "/chat/completions").openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(120000);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Authorization", "Bearer " + key);
        conn.setDoOutput(true);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        int code = conn.getResponseCode();
        BufferedReader br = new BufferedReader(new InputStreamReader(
                code >= 400 ? conn.getErrorStream() : conn.getInputStream(), StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        if (code >= 400) throw new Exception("API " + code + ": " + sb);
        return new JSONObject(sb.toString());
    }

    public static boolean awaitConfirm(CountDownLatch latch, AtomicBoolean result) {
        try { latch.await(120, TimeUnit.SECONDS); } catch (Exception ignored) {}
        return result.get();
    }
}
