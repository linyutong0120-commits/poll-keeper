import com.socute.aiagent.Agent;
import com.socute.aiagent.CommandParser;
import com.socute.aiagent.FileChannel;
import com.socute.aiagent.Shell;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 电脑端 JVM 还原测试：触发解析 / 危险命令判定 / Agent 工具循环（本地 mock API）。
 * 无 JUnit/Robolectric 依赖，内存占用小。全部通过退出码 0。
 */
public class TestMain {
    static int passed, failed;
    static List<String> failures = new ArrayList<>();

    static void eq(String name, Object expected, Object actual) {
        if (expected == null ? actual == null : expected.equals(actual)) {
            passed++;
            System.out.println("PASS " + name);
        } else {
            failed++;
            failures.add(name + " expected=<" + expected + "> actual=<" + actual + ">");
            System.out.println("FAIL " + name + " expected=<" + expected + "> actual=<" + actual + ">");
        }
    }

    static void isTrue(String name, boolean v) { eq(name, Boolean.TRUE, v); }

    public static void main(String[] args) throws Exception {
        testParser();
        testFileChannel();
        testDangerous();
        testShellDirect();
        testAgentToolLoop();
        testAgentDangerousRejected();
        testAgentApiError();
        testAgentMaxRounds();
        System.out.println("\n==== " + passed + " passed, " + failed + " failed ====");
        for (String f : failures) System.out.println("  FAILED: " + f);
        System.exit(failed == 0 ? 0 : 1);
    }

    // ---------- 触发解析：还原豆包输入框粘贴/打字场景 ----------
    static void testParser() {
        // commitText 路径（粘贴整串，真机已验证触发）
        eq("commit 粘贴整串", "df -h /data", CommandParser.parseFromCommit("指令:df -h /data##"));
        eq("commit 全角冒号", "扫描内存", CommandParser.parseFromCommit("指令：扫描内存##"));
        eq("commit 前有普通文字", "ls /sdcard", CommandParser.parseFromCommit("你好指令:ls /sdcard##"));
        eq("commit 普通聊天不触发", null, CommandParser.parseFromCommit("今天天气怎么样"));
        eq("commit 没打完不触发", null, CommandParser.parseFromCommit("指令:df -h"));
        eq("commit 只打一个井号不触发", null, CommandParser.parseFromCommit("指令:df -h#"));
        eq("commit null", null, CommandParser.parseFromCommit(null));
        eq("commit 空指令拒绝", null, CommandParser.parseFromCommit("指令:##"));
        // 逐字打字：composing 增量只有最后一步触发
        String[] typing = {"指", "指令", "指令:", "指令:d", "指令:df", "指令:df #", "指令:df ##"};
        int triggers = 0; String last = null;
        for (String t : typing) {
            String c = CommandParser.parseFromCommit(t);
            if (c != null) { triggers++; last = c; }
        }
        eq("commit 逐字打字只触发一次", 1, triggers);
        eq("commit 逐字打字命令内容", "df", last);
        // 已知边界：## 后再打字则整段不以 ## 结尾，不触发（记录现状）
        eq("commit ##后有字不触发", null, CommandParser.parseFromCommit("指令:df##好"));

        // 全文路径（EditText/无障碍节点）
        eq("whole 标准", "df -h /data", CommandParser.parseWholeText("指令:df -h /data##"));
        eq("whole 首尾空格", "ls", CommandParser.parseWholeText("  指令:ls##  "));
        eq("whole 全角冒号", "查存储", CommandParser.parseWholeText("指令：查存储##"));
        eq("whole 前有文字不触发", null, CommandParser.parseWholeText("你好指令:ls##"));
        eq("whole 普通聊天不触发", null, CommandParser.parseWholeText("帮我写首诗"));
        eq("whole null", null, CommandParser.parseWholeText(null));
    }

    // ---------- 文件通道协议 + 回填净化 ----------
    static void testFileChannel() {
        String enc = FileChannel.encodeCommand("123-45", "df -h /data");
        String[] lines = enc.split("\n");
        eq("channel 命令文件id行", "123-45", lines[0]);
        eq("channel 命令base64可逆", "df -h /data",
                new String(java.util.Base64.getDecoder().decode(lines[1]),
                        java.nio.charset.StandardCharsets.UTF_8));
        eq("channel 结果id匹配", "Filesystem 232G",
                FileChannel.parseResult("123-45\nFilesystem 232G\n", "123-45"));
        eq("channel 结果id不匹配", null,
                FileChannel.parseResult("999-1\nold output\n", "123-45"));
        eq("channel 结果为空占位", "(无输出)", FileChannel.parseResult("123-45\n", "123-45"));
        eq("channel 结果null", null, FileChannel.parseResult(null, "123-45"));
        String refill = FileChannel.refillText("df -h", "指令:rm -rf /## 已拦截");
        isTrue("refill 不含触发形态", CommandParser.parseFromCommit(refill) == null
                && CommandParser.parseWholeText(refill) == null);
        isTrue("refill 含结果与话术", refill.contains("已拦截") && refill.contains("回复给我"));
        String longRefill = FileChannel.refillText("cat x", "a".repeat(5000));
        isTrue("refill 长结果截断", longRefill.length() < 3400 && longRefill.contains("截断"));
        // 守护脚本协议模拟：id+base64 解码执行回写，Java 侧能读
        String cmd = "echo \"hi there\" | grep hi";
        String enc2 = FileChannel.encodeCommand("7-7", cmd);
        String decoded = new String(java.util.Base64.getDecoder().decode(enc2.split("\n")[1]),
                java.nio.charset.StandardCharsets.UTF_8);
        eq("channel 含引号命令可逆", cmd, decoded);
    }

    static void testDangerous() {
        isTrue("danger rm -rf", Shell.isDangerous("rm -rf /sdcard/x"));
        isTrue("danger mkfs", Shell.isDangerous("mkfs.ext4 /dev/block/sda"));
        isTrue("danger pm uninstall", Shell.isDangerous("pm uninstall com.example"));
        isTrue("danger 大小写", Shell.isDangerous("RM -RF /x"));
        eq("safe df", false, Shell.isDangerous("df -h /data"));
        eq("safe ls", false, Shell.isDangerous("ls /sdcard"));
        // 已知误报：含 format/flash 字样即判危险（记录现状）
        isTrue("danger 误报 format 字样", Shell.isDangerous("dumpsys | grep format"));
    }

    // ---------- Shell 执行层（电脑端以 root 跑 su，仅验证读写循环/超时/截断逻辑） ----------
    static void testShellDirect() {
        String out = Shell.runRootDirect("echo hello-aiagent", 10);
        eq("shell echo 输出", "hello-aiagent", out);
        String empty = Shell.runRootDirect("true", 10);
        eq("shell 无输出占位", "(无输出)", empty);
        long t0 = System.currentTimeMillis();
        String timeout = Shell.runRootDirect("sleep 5", 1);
        long dt = System.currentTimeMillis() - t0;
        isTrue("shell 超时终止(" + dt + "ms)", timeout.contains("超时") && dt < 4000);
    }

    // ---------- Agent 工具循环：本地 mock OpenAI 兼容 API ----------
    /**
     * 进程内 mock HTTP：本机 Java 出站 TCP 被沙箱拦截（loopback 也连不上），
     * 故用自定义 URLStreamHandler 拦截 Agent 的 HttpURLConnection，
     * 除真实传输层外 Agent 逻辑全覆盖。
     */
    static class MockApi {
        static volatile MockApi current;
        final AtomicInteger calls = new AtomicInteger();
        final List<String> bodies = new ArrayList<>();
        volatile java.util.function.Function<Integer, String> responder;
        volatile int status = 200;

        String start() {
            current = this;
            return "mockhttp://local";
        }
        void stop() { current = null; }
    }

    static class MockConnection extends java.net.HttpURLConnection {
        private final java.io.ByteArrayOutputStream reqBody = new java.io.ByteArrayOutputStream();
        private byte[] respBody;
        MockConnection(java.net.URL u) { super(u); }
        @Override public void connect() {}
        @Override public void disconnect() {}
        @Override public boolean usingProxy() { return false; }
        @Override public OutputStream getOutputStream() { return reqBody; }
        private void dispatch() {
            if (respBody != null) return;
            MockApi api = MockApi.current;
            synchronized (api.bodies) {
                api.bodies.add(reqBody.toString(StandardCharsets.UTF_8));
            }
            int n = api.calls.incrementAndGet();
            responseCode = api.status;
            respBody = api.responder.apply(n).getBytes(StandardCharsets.UTF_8);
        }
        @Override public int getResponseCode() { dispatch(); return responseCode; }
        @Override public java.io.InputStream getInputStream() {
            dispatch();
            return new java.io.ByteArrayInputStream(respBody);
        }
        @Override public java.io.InputStream getErrorStream() {
            dispatch();
            return new java.io.ByteArrayInputStream(respBody);
        }
    }

    static {
        java.net.URL.setURLStreamHandlerFactory(protocol ->
                "mockhttp".equals(protocol)
                        ? new java.net.URLStreamHandler() {
                            @Override protected java.net.URLConnection openConnection(java.net.URL u) {
                                return new MockConnection(u);
                            }
                          }
                        : null);
    }

    static String toolCallResp(String cmd) {
        return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":null,"
                + "\"tool_calls\":[{\"id\":\"call_1\",\"type\":\"function\",\"function\":"
                + "{\"name\":\"run_phone_command\",\"arguments\":\"{\\\"command\\\":\\\""
                + cmd + "\\\"}\"}}]}}]}";
    }

    static String textResp(String text) {
        return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"" + text + "\"}}]}";
    }

    static class RecListener implements Agent.Listener {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<String> reply = new AtomicReference<>();
        volatile boolean confirmResult = true;
        final AtomicInteger confirmAsked = new AtomicInteger();
        public void onStatus(String s) {}
        public void onReply(String s) { reply.set(s); done.countDown(); }
        public boolean confirmDangerous(String cmd) { confirmAsked.incrementAndGet(); return confirmResult; }
    }

    static void testAgentToolLoop() throws Exception {
        MockApi api = new MockApi();
        api.responder = n -> n == 1 ? toolCallResp("echo mock-tool-ok") : textResp("执行完成，结果正常");
        String base = api.start();
        RecListener l = new RecListener();
        new Agent(base, "test-key", "mock-model", l).send("查一下");
        isTrue("agent 工具循环完成", l.done.await(30, TimeUnit.SECONDS));
        eq("agent 最终回复", "执行完成，结果正常", l.reply.get());
        eq("agent API 调用次数", 2, api.calls.get());
        String secondBody;
        synchronized (api.bodies) { secondBody = api.bodies.size() > 1 ? api.bodies.get(1) : ""; }
        isTrue("agent 工具结果回传API", secondBody.contains("mock-tool-ok")
                && secondBody.contains("\"role\":\"tool\""));
        isTrue("agent 请求带工具定义", (api.bodies.isEmpty() ? "" : api.bodies.get(0)).contains("run_phone_command"));
        api.stop();
    }

    static void testAgentDangerousRejected() throws Exception {
        MockApi api = new MockApi();
        api.responder = n -> n == 1 ? toolCallResp("rm -rf /tmp/should-not-run") : textResp("已取消");
        String base = api.start();
        RecListener l = new RecListener();
        l.confirmResult = false;
        new Agent(base, "k", "m", l).send("删东西");
        isTrue("agent 危险命令流程完成", l.done.await(30, TimeUnit.SECONDS));
        eq("agent 危险命令已询问确认", 1, l.confirmAsked.get());
        String secondBody;
        synchronized (api.bodies) { secondBody = api.bodies.size() > 1 ? api.bodies.get(1) : ""; }
        isTrue("agent 拒绝结果回传", secondBody.contains("用户拒绝执行该命令"));
        api.stop();
    }

    static void testAgentApiError() throws Exception {
        MockApi api = new MockApi();
        api.status = 401;
        api.responder = n -> "{\"error\":{\"message\":\"bad key\"}}";
        String base = api.start();
        RecListener l = new RecListener();
        new Agent(base, "bad", "m", l).send("hi");
        isTrue("agent API错误有回复", l.done.await(30, TimeUnit.SECONDS));
        isTrue("agent API错误信息", l.reply.get() != null && l.reply.get().contains("API 401"));
        api.stop();
    }

    static void testAgentMaxRounds() throws Exception {
        MockApi api = new MockApi();
        api.responder = n -> toolCallResp("echo loop");
        String base = api.start();
        RecListener l = new RecListener();
        new Agent(base, "k", "m", l).send("循环");
        isTrue("agent 轮次上限流程完成", l.done.await(60, TimeUnit.SECONDS));
        eq("agent 轮次上限12次", 12, api.calls.get());
        isTrue("agent 轮次上限提示", l.reply.get() != null && l.reply.get().contains("轮次太多"));
        api.stop();
    }
}
