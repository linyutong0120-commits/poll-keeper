package com.socute.aiagent;

import android.app.Activity;
import android.app.Application;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

public class ModernEntry extends XposedModule {
    static android.app.Activity currentActivity() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("currentActivityThread").invoke(null);
            java.lang.reflect.Field f = at.getDeclaredField("mActivities");
            f.setAccessible(true);
            java.util.Map<?, ?> activities = (java.util.Map<?, ?>) f.get(thread);
            for (Object record : activities.values()) {
                java.lang.reflect.Field paused = record.getClass().getDeclaredField("paused");
                paused.setAccessible(true);
                if (!paused.getBoolean(record)) {
                    java.lang.reflect.Field act = record.getClass().getDeclaredField("activity");
                    act.setAccessible(true);
                    return (android.app.Activity) act.get(record);
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static void saveInputConnection(Object ic) {
        if (ic instanceof android.view.inputmethod.InputConnection) {
            NativeInputHook.lastInputConnection = new java.lang.ref.WeakReference<>(
                    (android.view.inputmethod.InputConnection) ic);
        }
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        String pkg = param.getPackageName();
        try {
            if ("com.larus.nova".equals(pkg)) {
                // 输入法提交文字拦截：粘贴/打字都走这里
                java.util.function.Consumer<CharSequence> onText = text -> {
                    String cmd = CommandParser.parseFromCommit(text);
                    if (cmd == null) return;
                    try {
                        android.app.Activity act = currentActivity();
                        if (act != null) {
                            NativeInputHook hook = new NativeInputHook(act);
                            hook.runExternal(cmd);
                        }
                    } catch (Throwable ignored) {}
                };
                try {
                    Class<?> bic = Class.forName("android.view.inputmethod.BaseInputConnection");
                    hook(bic.getDeclaredMethod("commitText", CharSequence.class, int.class))
                            .intercept(chain -> {
                                saveInputConnection(chain.getThisObject());
                                onText.accept((CharSequence) chain.getArg(0));
                                return chain.proceed();
                            });
                    hook(bic.getDeclaredMethod("setComposingText", CharSequence.class, int.class))
                            .intercept(chain -> {
                                saveInputConnection(chain.getThisObject());
                                onText.accept((CharSequence) chain.getArg(0));
                                return chain.proceed();
                            });
                } catch (Throwable ignored) {}
                hook(android.view.View.class.getDeclaredMethod("performClick")).intercept(chain -> {
                    try {
                        android.view.View v = (android.view.View) chain.getThisObject();
                        android.content.Context ctx = v.getContext();
                        while (ctx instanceof android.content.ContextWrapper
                                && !(ctx instanceof Activity)) {
                            ctx = ((android.content.ContextWrapper) ctx).getBaseContext();
                        }
                        if (ctx instanceof Activity) {
                            if (new NativeInputHook((Activity) ctx).interceptSendClick()) {
                                return true;
                            }
                        }
                    } catch (Throwable ignored) {}
                    return chain.proceed();
                });
                hook(Activity.class.getDeclaredMethod("onResume")).intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        new NativeInputHook((Activity) chain.getThisObject()).start();
                    } catch (Throwable t) { log(android.util.Log.ERROR, "aiagent", "inject", t); }
                    return result;
                });
            } else if ("com.android.systemui".equals(pkg)) {
                hook(Application.class.getDeclaredMethod("onCreate")).intercept(chain -> {
                    Object result = chain.proceed();
                    new Thread(HookEntry::pollLoopPublic, "aiagent-poll").start();
                    return result;
                });
            }
        } catch (Throwable t) {
            log(android.util.Log.ERROR, "aiagent", "hook", t);
        }
    }
}
