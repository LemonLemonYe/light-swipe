package cn.local.lightswipe;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static cn.local.lightswipe.AdRuleEngine.CountdownArea.*;
import static cn.local.lightswipe.AdRuleEngine.Kind.*;
import static org.junit.Assert.*;

public class CountdownAreaTest {
    private static final String HINT = "上滑继续观看剧集";

    private static AdRuleEngine.Line at(String text,float x,float y) {
        return new AdRuleEngine.Line(text,x-.05f,y-.01f,x+.05f,y+.01f);
    }

    private static AdRuleEngine.Observation see(AdRuleEngine.CountdownArea area,boolean wide,
                                                 AdRuleEngine.Line... lines) {
        return AdRuleEngine.inspect(Arrays.asList(lines),Collections.singleton("上滑"),
                Collections.singleton(HINT),wide,area);
    }

    @Test public void smartFollowsOrientationAndIncludesBoundaries() {
        AdRuleEngine.Line left=at("倒计时5秒",.2f,.25f);
        assertEquals(5,see(SMART,false,left).seconds);
        assertFalse(see(SMART,true,left).waiting);
        assertEquals(5,see(SMART,true,at("倒计时5秒",.5f,.25f)).seconds);
        for (boolean wide:new boolean[]{true,false}) {
            assertEquals(5,see(SMART,wide,at("5秒",.2f,.75f)).seconds);
            assertEquals(5,see(SMART,wide,at("剩余5秒",.8f,.1f)).seconds);
            for (float y:new float[]{.26f,.5f,.74f}) {
                AdRuleEngine.Observation o=see(SMART,wide,at("倒计时5秒",.8f,y));
                assertFalse(o.waiting);
                assertFalse(o.hasText);
                assertEquals(0,o.seconds);
            }
        }
    }

    @Test public void originalKeepsExistingLimits() {
        for (boolean wide:new boolean[]{true,false}) {
            assertTrue(see(ORIGINAL,wide,at("5秒",.1f,.31f)).waiting);
            assertTrue(see(ORIGINAL,wide,at("倒计时5秒",.6f,.64f)).waiting);
            assertFalse(see(ORIGINAL,wide,at("倒计时5秒",.6f,.66f)).waiting);
            assertFalse(see(ORIGINAL,wide,at("5秒",.6f,.76f)).waiting);
            assertTrue(see(ORIGINAL,wide,at("5秒",.6f,.79f)).waiting);
        }
    }

    @Test public void centralRestrictionsStillVetoValidHints() {
        for (boolean wide:new boolean[]{true,false}) {
            AdRuleEngine.Line hint=at(HINT,.7f,wide?.1f:.94f);
            for (String text:Arrays.asList("观看5秒后继续","4秒后可上滑","暂不可上滑","禁止上滑",
                    "请勿上滑","倒计时结束后即可上滑","等待3秒后跳过","活动4秒后结束 禁止上滑")) {
                AdRuleEngine.Observation o=see(SMART,wide,at(text,.5f,.5f),hint);
                assertTrue(text,o.fullHint);
                assertEquals(text,WAIT,new AdRuleEngine().accept(o,0).kind);
            }
            assertTrue(see(SMART,wide,at("禁止",.4f,.5f),at("上滑",.51f,.5f),hint).waiting);
            assertEquals(5,see(SMART,wide,at("观看5秒后继续",.5f,.5f),hint).seconds);
        }
    }

    @Test public void ignoringTimerDoesNotSupplySwipePermissionOrReleaseLatch() {
        for (boolean wide:new boolean[]{true,false}) {
            AdRuleEngine.Line middle=at("倒计时30秒",.5f,.5f);
            AdRuleEngine.Line hint=at(HINT,.7f,wide?.1f:.94f);
            assertFalse(see(SMART,wide,middle,at(HINT,.5f,.5f)).prompt);
            AdRuleEngine engine=new AdRuleEngine();
            assertEquals(UNCERTAIN,engine.accept(see(SMART,wide,middle,at("上滑",.7f,.1f)),0).kind);
            AdRuleEngine.Observation ready=see(SMART,wide,middle,hint,at("18秒后礼包消失",.8f,.1f));
            assertEquals(CONFIRM,engine.accept(ready,900).kind);
            assertEquals(SWIPE,engine.accept(ready,1800).kind);
            engine.markSwipe(1800);
            for (int i=1;i<=4;i++) engine.accept(see(SMART,wide,middle),1800+i*900);
            assertEquals(LATCHED,engine.accept(ready,6300).kind);
        }
    }

    @Test public void changingAreaDiscardsCandidateButKeepsConfirmedDeadline() {
        AdRuleEngine engine=new AdRuleEngine();
        AdRuleEngine.Line hint=at(HINT,.75f,.12f);
        assertEquals(WAIT,engine.accept(see(ORIGINAL,true,at("倒计时3秒",.4f,.5f),hint),0).kind);
        engine.invalidate();
        AdRuleEngine.Observation ready=see(SMART,true,hint);
        assertEquals(WAIT,engine.accept(ready,1000).kind);
        assertEquals(CONFIRM,engine.accept(ready,3400).kind);
        engine.invalidate();
        assertEquals(CONFIRM,engine.accept(ready,4300).kind);
    }
}
