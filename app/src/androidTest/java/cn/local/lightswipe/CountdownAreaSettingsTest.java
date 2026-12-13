package cn.local.lightswipe;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static cn.local.lightswipe.AdRuleEngine.CountdownArea.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class CountdownAreaSettingsTest {
    private static final String STORE="qa_countdown_area";
    private final Context base=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final Context isolated=new ContextWrapper(base) {
        @Override public SharedPreferences getSharedPreferences(String name,int mode) {
            return base.getSharedPreferences(STORE,mode);
        }
    };

    @Before @After public void clean() { base.deleteSharedPreferences(STORE); }

    @Test public void freshInstallRemembersEachTargetAndResetsOnlyOne() {
        AppState.target(isolated,"a","A");
        assertEquals(SMART,AppState.countdownArea(isolated));
        AppState.countdownArea(isolated,ORIGINAL);
        AppState.target(isolated,"b","B");
        assertEquals(SMART,AppState.countdownArea(isolated));
        AppState.countdownArea(isolated,ORIGINAL);
        AppState.resetRules(isolated);
        assertEquals(SMART,AppState.countdownArea(isolated));
        AppState.target(isolated,"a","A");
        assertEquals(ORIGINAL,AppState.countdownArea(isolated));
    }

    @Test public void upgradeKeepsOldAreaAndDoesNotChangeRuleSwitches() {
        isolated.getSharedPreferences("settings",0).edit()
                .putString("target","a").putBoolean("rules.a.timer",false).apply();
        assertEquals(ORIGINAL,AppState.countdownArea(isolated));
        AppState.countdownArea(isolated,SMART);
        assertFalse(AppState.rule(isolated,"timer"));
        AppState.target(isolated,"b","B");
        assertEquals(ORIGINAL,AppState.countdownArea(isolated));
        AppState.target(isolated,"a","A");
        assertEquals(SMART,AppState.countdownArea(isolated));
        AppState.resetRules(isolated);
        assertEquals(ORIGINAL,AppState.countdownArea(isolated));
    }
}
