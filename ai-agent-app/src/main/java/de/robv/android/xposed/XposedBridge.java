package de.robv.android.xposed;

import java.lang.reflect.Member;

public class XposedBridge {
    public static void log(String text) {
    }

    public static void log(Throwable t) {
    }

    public static Object hookMethod(Member hookMethod, XC_MethodHook callback) {
        return null;
    }
}
