package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.provider.Settings;
import java.util.ArrayList;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowKeyguardManager;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class GeminiAssistantTest {
    private static final String GOOGLE = "com.google.android.googlequicksearchbox/com.google.android.voiceinteraction.GsaVoiceInteractionService";
    private static final String POWER = "com.vivo.intent.action.WAKEUP_AGENT_BY_POWER";

    @Test public void requiresMatchingGoogleComponents() {
        assertTrue(GeminiAssistant.googleSelected(GOOGLE, GOOGLE));
        assertFalse(GeminiAssistant.googleSelected(null, GOOGLE));
        assertFalse(GeminiAssistant.googleSelected(GOOGLE, ""));
        assertFalse(GeminiAssistant.googleSelected(GOOGLE, "com.google.android.googlequicksearchbox/.Other"));
        assertFalse(GeminiAssistant.googleSelected("com.vivo.ai.copilot/.Service", "com.vivo.ai.copilot/.Service"));
    }

    @Test public void onlyExplicitWakeupsAreEligible() {
        assertEquals(6, GeminiAssistant.invocation(POWER));
        assertEquals(5, GeminiAssistant.invocation("com.vivo.action.copilot.WAKEUP_AGENT_BY_HOMEKEY"));
        assertEquals(1, GeminiAssistant.invocation("com.vivo.intent.action.WAKEUP_AGENT_BY_SLIP_UP"));
        assertEquals(8, GeminiAssistant.invocation("com.vivo.ai.copilot.action.ACTION_SYSTEM_BAR_CALL_PANEL"));
        assertEquals(3, GeminiAssistant.invocation("com.vivo.agent.action.wakeup_by_voice"));
        for (String action : new String[]{null, POWER + "_CHARGE_START", POWER + "_CHARGE_CANCEL",
                "com.vivo.ai.copilot.action.VIS_PREWARM_MAIN", "com.vivo.ai.copilot.action.START_CIRCLE2SEARCH",
                "com.vivo.action.copilot.WAKEUP_AGENT_BY_TIME_TASK", Intent.ACTION_SEND}) {
            assertEquals(0, GeminiAssistant.invocation(action));
        }
    }

    @Test public void dispatchOnlyOnceWithCleanArgsAfterOptInAndSystemSelection() {
        Context context = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = context.getSharedPreferences("assistant", 0);
        GeminiAssistant assistant = new GeminiAssistant();
        ArrayList<Bundle> requests = new ArrayList<>();
        GeminiAssistant.Session session = (manager, args) -> requests.add(args);
        Intent power = new Intent(POWER).putExtra("private", "unrelated content");
        assertFalse(assistant.redirect(context, prefs, power, session));
        prefs.edit().putBoolean(GeminiAssistant.ENABLED, true).commit();
        assertFalse(assistant.redirect(context, prefs, power, session));
        Settings.Secure.putString(context.getContentResolver(), "assistant", GOOGLE);
        Settings.Secure.putString(context.getContentResolver(), "voice_interaction_service", GOOGLE);
        ShadowKeyguardManager lock = Shadow.extract(context.getSystemService(KeyguardManager.class));
        lock.setKeyguardLocked(true);
        assertFalse(assistant.redirect(context, prefs, power, session));
        lock.setKeyguardLocked(false);
        assertFalse(assistant.redirect(context, prefs, power, (m, b) -> { throw new SecurityException(); }));
        assertTrue(requests.isEmpty());
        assertTrue(assistant.redirect(context, prefs, power, session));
        assertTrue(assistant.redirect(context, prefs, power, session));
        assertEquals(1, requests.size());
        assertEquals(1, requests.get(0).size());
        assertEquals(6, requests.get(0).getInt("invocation_type"));
        assertEquals("unrelated content", power.getStringExtra("private"));
        prefs.edit().putBoolean(GeminiAssistant.ENABLED, false).commit();
        assertFalse(assistant.redirect(context, prefs, power, session));
    }

    static class Engine {
        static void x(Context context, Intent intent) {}
        static void b(Context context, String data) {}
    }
    static class Ambiguous {
        static void a(Context context, Intent intent) {}
        static void b(Context context, Intent intent) {}
    }

    @Test public void findsObfuscatedDispatcherOnlyWhenUnambiguous() throws Exception {
        assertEquals("x", GeminiAssistant.findDispatch(Engine.class).getName());
        assertThrows(NoSuchMethodException.class, () -> GeminiAssistant.findDispatch(Ambiguous.class));
        assertThrows(NoSuchMethodException.class, () -> GeminiAssistant.findDispatch(Object.class));
    }
}
