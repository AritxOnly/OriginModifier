package com.aritxonly.myhypermodifier;

import android.app.KeyguardManager;
import android.app.SearchManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Forward explicit OriginOS wake gestures to SystemUI's active voice interaction session. */
final class GeminiAssistant {
    static final String HOST = "com.vivo.ai.copilot";
    static final String ENABLED = "gemini_assistant";
    static final String POINT = "小 V 唤起转交系统助理";
    private static final String GOOGLE = "com.google.android.googlequicksearchbox";
    private static final String WAKEUP = HOST + ".framework.wakeup.";
    private long lastRequest = -1;

    static boolean googleSelected(Context context) {
        var resolver = context.getContentResolver();
        return googleSelected(Settings.Secure.getString(resolver, "assistant"),
                Settings.Secure.getString(resolver, "voice_interaction_service"));
    }

    static boolean googleSelected(String assistant, String service) {
        if (assistant == null || service == null) return false;
        ComponentName component = ComponentName.unflattenFromString(assistant);
        return component != null && GOOGLE.equals(component.getPackageName())
                && component.equals(ComponentName.unflattenFromString(service));
    }

    // AssistUtils.INVOCATION_TYPE_*. Ignore preload, cancel, circle search, scheduled
    // jobs and shared content. Never forward the incoming extras, URI or audio.
    static int invocation(String action) {
        if (action == null) return 0;
        return switch (action) {
            case "com.vivo.intent.action.WAKEUP_AGENT_BY_POWER" -> 6;
            case "com.vivo.action.copilot.WAKEUP_AGENT_BY_HOMEKEY",
                 "com.vivo.action.copilot.WAKEUP_AGENT_BY_HOMEKEY_MAIN" -> 5;
            case HOST + ".action.ACTION_SYSTEM_BAR_CALL_PANEL" -> 8;
            case "com.vivo.intent.action.WAKEUP_AGENT_BY_SLIP_UP" -> 1;
            case "com.vivo.agent.action.wakeup_by_voice", "com.vivo.agent.action.wakeup_by_lift",
                 Intent.ACTION_VOICE_COMMAND -> 3;
            case HOST + ".floating.manager_copilot_launcher" -> 7;
            default -> 0;
        };
    }

    void install(XposedModule module, ClassLoader loader) {
        try {
            SharedPreferences prefs = module.getRemotePreferences("origin");
            Class<?> engine = loader.loadClass(WAKEUP + "WakeupEngine");
            Method dispatch = findDispatch(engine);
            // SearchManager -> StatusBarManagerInternal -> SystemUI AssistManager.
            // SystemUI requests the session with the foreground app still on screen.
            Method launch = SearchManager.class.getMethod("launchAssist", Bundle.class);
            Session session = (search, args) -> launch.invoke(search, args);
            module.hook(dispatch).intercept(chain -> {
                if (chain.getArg(0) instanceof Context context && chain.getArg(1) instanceof Intent intent
                        && redirect(context, prefs, intent, session)) return null;
                return chain.proceed();
            });
            HookReport.installed(POINT);
            // Both the service and the navigation binder can inline the short dispatcher.
            deoptimize(module, loader, "WakeupService", "onStartCommand", Intent.class, int.class, int.class);
            deoptimize(module, loader, "utils.messenger.NavigationMessenger", "startSystemBarAction");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            HookReport.warn(POINT, e);
        }
    }

    static Method findDispatch(Class<?> engine) throws NoSuchMethodException {
        Method result = null;
        for (Method m : engine.getDeclaredMethods()) {
            if (!Modifier.isStatic(m.getModifiers()) || m.getReturnType() != void.class
                    || m.getParameterCount() != 2 || m.getParameterTypes()[0] != Context.class
                    || m.getParameterTypes()[1] != Intent.class) continue;
            if (result != null) throw new NoSuchMethodException("Ambiguous WakeupEngine dispatcher");
            result = m;
        }
        if (result == null) throw new NoSuchMethodException("WakeupEngine(Context, Intent)");
        return result;
    }

    private static void deoptimize(XposedModule module, ClassLoader loader, String owner,
                                   String method, Class<?>... args) {
        try {
            module.deoptimize(loader.loadClass(WAKEUP + owner).getDeclaredMethod(method, args));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            HookReport.warn("小 V · " + method, e);
        }
    }

    interface Session {
        void launch(SearchManager manager, Bundle args) throws ReflectiveOperationException;
    }

    boolean redirect(Context context, SharedPreferences prefs, Intent intent, Session session) {
        int type = invocation(intent.getAction());
        try {
            return type != 0 && prefs.getBoolean(ENABLED, false) && request(context, type, session);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            HookReport.warn(POINT, e);
            return false;
        }
    }

    private synchronized boolean request(Context context, int type, Session session)
            throws ReflectiveOperationException {
        if (!googleSelected(context)) {
            HookReport.hit(POINT, "Google 尚未成为系统助理，保留小 V");
            return false;
        }
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        PowerManager power = context.getSystemService(PowerManager.class);
        if (keyguard == null || keyguard.isKeyguardLocked() || power == null || !power.isInteractive()) {
            HookReport.hit(POINT, "锁屏或息屏，保留小 V");
            return false;
        }
        SearchManager search = context.getSystemService(SearchManager.class);
        if (search == null) return false;
        long now = SystemClock.elapsedRealtime();
        // The navigation binder may report the same gesture via two animation callbacks.
        if (lastRequest >= 0 && now - lastRequest < 450) return true;
        Bundle args = new Bundle();
        args.putInt("invocation_type", type);
        session.launch(search, args);
        lastRequest = now;
        HookReport.hit(POINT, "已请求 Google 助理会话");
        return true;
    }
}
