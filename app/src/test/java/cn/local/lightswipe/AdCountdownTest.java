package cn.local.lightswipe;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static cn.local.lightswipe.AdRuleEngine.Kind.*;
import static org.junit.Assert.*;

public class AdCountdownTest {
    private AdRuleEngine.Observation frame(boolean wide, String... texts) {
        float top = wide ? .09f : .91f;
        List<AdRuleEngine.Line> lines = new ArrayList<>();
        for (String t : texts) lines.add(new AdRuleEngine.Line(t, .60f, top, .88f, top + .04f));
        return AdRuleEngine.inspect(lines, Collections.singleton("上滑"),
                Collections.singleton("上滑继续观看剧集"), wide);
    }

    @Test public void onlyValuesOverThreeMinutesAreExcluded() {
        for (boolean wide : new boolean[]{true,false}) {
            for (String text : Arrays.asList("180秒","剩余 １８０Ｓ","倒计时03:00","3分钟后可上滑","00:03:00后可上滑")) {
                AdRuleEngine.Observation o = frame(wide, text, "上滑继续观看剧集");
                assertTrue(text, o.waiting);
                assertEquals(text,180,o.seconds);
            }
            for (String text : Arrays.asList("181秒","倒计时：181秒","剩余03:01","3分01秒后可上滑",
                    "00:03:01后可上滑","999999999秒后可上滑")) {
                AdRuleEngine e = new AdRuleEngine();
                AdRuleEngine.Observation o = frame(wide, text, "上滑继续观看剧集");
                assertFalse(text,o.waiting);
                assertEquals(text,CONFIRM,e.accept(o,0,false,true).kind);
                assertEquals(text,SWIPE,e.accept(o,850,false,true).kind);
                assertFalse(text,frame(wide,"广告",text).prompt);
            }
        }
    }

    @Test public void ignoreOnlyTheMarketingClock() {
        for (String label : Arrays.asList("100:59:18 后礼包消失","18后礼包消失","活动倒计时 00:25",
                "活动4秒后结束","00:10后活动结束","优惠券剩余10秒后失效","礼包倒计时：12秒")) {
            AdRuleEngine.Observation ready = frame(true,label,"广告","上滑");
            assertFalse(label,ready.waiting);
            assertFalse(label,frame(true,label).hasText);
            assertFalse(label,frame(true,label,"上滑").ad);
            assertEquals(label,4,frame(true,label+" 4秒后可上滑","广告").seconds);
            assertTrue(label,frame(false,label,"禁止上滑","上滑继续观看剧集").waiting);
        }
        assertEquals(4,frame(true,"倒计时181秒 4秒后可上滑").seconds);
        assertTrue(frame(true,"181秒","暂不可上滑").waiting);
    }

    @Test public void correctTwoConsistentReadingsButStillRequireFreshHints() {
        AdRuleEngine e = new AdRuleEngine();
        e.accept(frame(true,"广告","120秒后可上滑"),0);
        e.accept(frame(true,"4秒后可上滑"),850);
        assertTrue(e.remainingSeconds(850)>100);
        e.accept(frame(true,"3秒后可上滑"),1700);
        assertTrue(e.remainingSeconds(1700)<=4);
        AdRuleEngine.Observation ready = frame(true,"上滑继续观看剧集");
        assertEquals(WAIT,e.accept(ready,4900).kind);
        assertEquals(CONFIRM,e.accept(ready,5100).kind);
        assertEquals(SWIPE,e.accept(ready,5950).kind);
        e.markSwipe(5950);
        assertEquals(LATCHED,e.accept(ready,15000).kind);
    }

    @Test public void interruptedFlatOrUnrelatedReadingsCannotShortenWait() {
        for (String mode : Arrays.asList("invalidate","gap","missing","same","jump")) {
            AdRuleEngine e = new AdRuleEngine();
            e.accept(frame(true,"120秒后可上滑"),0);
            e.accept(frame(true,"4秒"),850);
            if (mode.equals("invalidate")) e.invalidate();
            if (mode.equals("missing")) e.accept(frame(true),1300);
            long next = mode.equals("gap") ? 3500 : 1700;
            e.accept(frame(true,mode.equals("same") ? "4秒" : mode.equals("jump") ? "1秒" : "3秒"),next);
            assertTrue(mode,e.remainingSeconds(next)>100);
        }
    }

    @Test public void stableDisplayThroughMissingDigitsAndDuplicateFrames() {
        AdRuleEngine e = new AdRuleEngine();
        e.accept(frame(true,"广告","4秒后可上滑"),0);
        e.accept(frame(true,"4秒后可上滑"),850);
        AdRuleEngine.Decision blank = e.accept(frame(true),1700);
        assertEquals(WAIT,blank.kind);
        assertEquals("等待倒计时 · 3 秒",blank.message);
        assertEquals("等待倒计时 · 2 秒",e.accept(frame(true,"稍后"),2550).message);
        assertEquals(1,e.remainingSeconds(4000));
        assertEquals(0,e.remainingSeconds(4250));
        assertEquals(CONFIRM,e.accept(frame(true,"上滑继续观看剧集"),4250).kind);
    }

    @Test public void excludedTimeCannotOverrideRealWaitOrDisabledRules() {
        AdRuleEngine e = new AdRuleEngine();
        AdRuleEngine.Observation label = frame(true,"181秒","上滑继续观看剧集");
        assertEquals(UNCERTAIN,e.accept(label,0,true,false).kind);
        e.accept(frame(true,"4秒"),850);
        assertEquals(WAIT,e.accept(label,1700).kind);
        assertEquals(UNCERTAIN,e.accept(label,6000,false,true).kind);
        e.reset();
        assertEquals(0,e.remainingSeconds(2000));
    }
}
