package com.socute.aiagent;

import android.app.Activity;
import android.os.Bundle;

import java.io.File;
import java.io.FileWriter;

public class ExecActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String cmd = getIntent().getStringExtra("cmd");
        new Thread(() -> {
            String out = Shell.runRootDirect(cmd == null ? "" : cmd, 60);
            OpLog.log("豆包指令执行", cmd + " -> " + out);
            try {
                File dir = new File("/sdcard/Download");
                File f = new File(dir, "aiagent-result.txt");
                try (FileWriter w = new FileWriter(f)) { w.write(out); }
            } catch (Exception ignored) {}
            runOnUiThread(this::finish);
        }).start();
    }
}
