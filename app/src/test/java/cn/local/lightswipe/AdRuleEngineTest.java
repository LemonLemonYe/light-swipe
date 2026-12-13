package cn.local.lightswipe;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;
import static cn.local.lightswipe.AdRuleEngine.Kind.*;

public class AdRuleEngineTest {
    private AdRuleEngine.Line line(String s, float y) { return new AdRuleEngine.Line(s,.6f,y,.95f,y+.04f); }
    private AdRuleEngine.Observation scene(String... messages) {
        List<AdRuleEngine.Line> out=new ArrayList<>();
        for(String s:messages) out.add(line(s,.08f));
        return AdRuleEngine.inspect(out);
    }
    private void assertSafe(AdRuleEngine.Observation frame) {
        AdRuleEngine e=new AdRuleEngine();
        for(int n=0;n<12;n++) assertNotEquals(SWIPE,e.accept(frame,n*900).kind);
    }
    @Test public void waitsForFourSecondVideoExample() {
        AdRuleEngine e=new AdRuleEngine();
        assertEquals(WAIT,e.accept(scene("广告","4s 后可继续上滑观看"),0).kind);
        assertEquals(WAIT,e.accept(scene("广告","2s 后可继续上滑观看"),2000).kind);
        assertEquals(WAIT,e.accept(scene("广告","上滑继续观看剧集"),4000).kind);
        assertEquals(CONFIRM,e.accept(scene("广告","上滑继续观看剧集"),4500).kind);
        assertEquals(SWIPE,e.accept(scene("广告","上滑继续观看剧集"),5400).kind);
    }
    @Test public void supportsDifferentUpSwipeWording() {
        for(String hint:Arrays.asList("上滑","上滑继续观看剧集","上滑继续看剧","上滑观看下一集","向上滑动继续","上 滑 继 续","上滑后可继续观看")) {
            AdRuleEngine e=new AdRuleEngine();
            assertEquals(hint,CONFIRM,e.accept(scene("广告",hint),0).kind);
            assertEquals(hint,SWIPE,e.accept(scene("广告",hint),900).kind);
        }
    }
    @Test public void fullWidthCountdownAndUppercaseSBlock() { assertSafe(scene("广告","４Ｓ 后可继续上滑观看")); }
    @Test public void separateNumericBadgeBlocks() { assertSafe(scene("广告","上滑继续观看","3秒")); }
    @Test public void separateRemainingOrAfterBadgeBlocks() {
        assertSafe(scene("广告","上滑继续观看","剩余4秒"));
        assertSafe(scene("广告","上滑继续观看","4秒后"));
    }
    @Test public void zeroWithWaitTextStillWaits() { assertSafe(scene("广告","0s后可继续上滑观看")); }
    @Test public void missingAdMarkerCannotSwipe() { assertSafe(scene("上滑继续观看剧集")); }
    @Test public void missingPromptCannotSwipe() { assertSafe(scene("广告","进入小游戏")); }
    @Test public void countdownDisappearanceAloneCannotSwipe() {
        AdRuleEngine e=new AdRuleEngine();e.accept(scene("广告","1秒后可上滑"),0);
        assertNotEquals(SWIPE,e.accept(scene("广告"),5000).kind);
    }
    @Test public void recordingTimerDoesNotBecomeCountdown() {
        AdRuleEngine e=new AdRuleEngine();
        e.accept(scene("广告","上滑继续观看剧集","00:03"),0);
        assertEquals(SWIPE,e.accept(scene("广告","上滑继续观看剧集","00:04"),900).kind);
    }
    @Test public void expiryIsNotASkipCountdownOrPermissionToSwipe() {
        for (String expiry:Arrays.asList("优惠券 00:29:47 后失效","优憲券００：２９：４７后失效","03:27后过期")) {
            AdRuleEngine e=new AdRuleEngine();
            AdRuleEngine.Observation ready=scene("广告","上滑继续观看短剧",expiry);
            assertFalse(ready.waiting);
            assertEquals(CONFIRM,e.accept(ready,0,false,true).kind);
            assertEquals(SWIPE,e.accept(ready,850,false,true).kind);
            assertSafe(scene("广告",expiry));
            assertSafe(scene("上滑",expiry));
            assertSafe(scene("广告","上滑",expiry+" 4秒后可上滑"));
            assertSafe(scene("广告","上滑",expiry,"暂不可上滑"));
            assertSafe(scene("广告","上滑",expiry,"3秒"));
        }
        assertSafe(scene("广告","上滑","00:04后可上滑"));
        assertSafe(scene("广告","上滑","4后可继续观看"));
    }

    @Test public void scrollAndSustainedSubtitleFreeExitAllowOnlyAFreshAd() {
        AdRuleEngine e=new AdRuleEngine();
        AdRuleEngine.Observation ad=scene("广告","上滑继续观看剧集");
        e.markSwipe(0);
        assertEquals(LATCHED,e.accept(ad,8000).kind);
        e.targetScrolled(9000,true);
        e.targetScrolled(9150,false);
        assertEquals(LATCHED,e.accept(scene(),9900).kind);
        assertEquals(LATCHED,e.accept(scene(),10750).kind);
        assertEquals(LATCHED,e.accept(scene(),11600).kind);
        assertEquals(NO_AD,e.accept(scene(),12450).kind);
        assertEquals(CONFIRM,e.accept(ad,13300).kind);
        assertEquals(SWIPE,e.accept(ad,14150).kind);
        e.markSwipe(14150);
        assertEquals(LATCHED,e.accept(ad,23000).kind);
    }

    @Test public void scrollBounceAndInterruptedOrStaleExitCannotUnlock() {
        for (String interruption:Arrays.asList("广告","上滑","3秒","invalidate","gap","expired")) {
            AdRuleEngine e=new AdRuleEngine();
            e.markSwipe(0);
            e.targetScrolled(8000,true);
            long now=interruption.equals("expired")?15000:8900;
            assertEquals(LATCHED,e.accept(scene(),now).kind);
            if (interruption.equals("invalidate")) e.invalidate();
            else if (interruption.equals("gap")) now+=2500;
            else if (!interruption.equals("expired")) e.accept(scene(interruption),now+850);
            for(int i=2;i<9;i++) assertEquals(interruption,LATCHED,e.accept(scene(),now+i*850).kind);
            assertEquals(LATCHED,e.accept(scene("广告","上滑"),now+8500).kind);
        }
    }

    @Test public void damagedAdTextCanBlockRearmingButNeverTriggerASwipe() {
        for (AdRuleEngine.Line fragment:Arrays.asList(
                line("进入小游戏",.85f),new AdRuleEngine.Line("广告更手动",.85f,.07f,.99f,.14f),
                line("上滑继续观着剧集",.1f))) {
            AdRuleEngine.Observation partial=AdRuleEngine.inspect(Arrays.asList(fragment),
                    java.util.Collections.emptySet(),java.util.Collections.singleton("上滑继续观看剧集"),true);
            assertSafe(partial);
            AdRuleEngine e=new AdRuleEngine();
            e.markSwipe(0);
            e.targetScrolled(8000,true);
            for (int i=1;i<=7;i++) assertEquals(LATCHED,e.accept(partial,8000+i*900).kind);
            assertEquals(LATCHED,e.accept(scene("广告","上滑"),16000).kind);
        }
    }
    @Test public void nestedScrollDoesNotUnlockSubtitleFreeFrames() {
        AdRuleEngine e=new AdRuleEngine();
        e.markSwipe(0);
        e.targetScrolled(8000,false);
        for(int i=1;i<9;i++) assertEquals(LATCHED,e.accept(scene(),8000+i*850).kind);
    }
    @Test public void scrollCannotShortenARealCountdown() {
        AdRuleEngine e=new AdRuleEngine();
        assertEquals(WAIT,e.accept(scene("广告","6秒后可上滑"),0).kind);
        e.targetScrolled(500,true);
        for(int i=1;i<=4;i++) assertNotEquals(SWIPE,e.accept(scene(),i*1000).kind);
        assertEquals(WAIT,e.accept(scene("广告","上滑"),5000).kind);
        assertEquals(CONFIRM,e.accept(scene("广告","上滑"),6300).kind);
    }
    @Test public void centralCaptionCannotTrigger() {
        assertSafe(AdRuleEngine.inspect(Arrays.asList(line("广告",.08f),line("上滑继续观看",.55f))));
    }
    @Test public void centralWaitToastVetoesPositiveHint() {
        assertSafe(AdRuleEngine.inspect(Arrays.asList(line("广告",.08f),line("上滑继续观看",.08f),line("倒计时结束后即可滑动",.5f))));
    }
    @Test public void normalDramaAdDialogueIsNotMarker() { assertSafe(scene("这是广告","上滑继续")); }
    @Test public void adBadgeChevronOcrIsSupported() {
        AdRuleEngine e=new AdRuleEngine();e.accept(scene("广告 V","上滑"),0);
        assertEquals(SWIPE,e.accept(scene("广告 V","上滑"),900).kind);
    }
    @Test public void negativeUpSwipeWordingCannotTrigger() {
        for(String s:Arrays.asList("暂不可上滑","不能上滑","请勿上滑","不要上滑","稍后上滑","3秒后上滑","倒计时结束后即可上滑","上滑不可跳过")) assertSafe(scene("广告",s));
    }
    @Test public void bottomPortraitPromptIsSupported() {
        AdRuleEngine.Observation frame=AdRuleEngine.inspect(Arrays.asList(line("广告",.09f),line("上滑继续观看",.86f)));
        AdRuleEngine e=new AdRuleEngine();e.accept(frame,0);assertEquals(SWIPE,e.accept(frame,900).kind);
    }
    @Test public void mergedAdAndPromptIsSupported() {
        AdRuleEngine e=new AdRuleEngine();e.accept(scene("上滑继续观看剧集 广告⌄"),0);
        assertEquals(SWIPE,e.accept(scene("上滑继续观看剧集 广告⌄"),900).kind);
    }
    @Test public void onlyOneSwipePerVisibleAd() {
        AdRuleEngine e=new AdRuleEngine();e.accept(scene("广告","上滑"),0);
        assertEquals(SWIPE,e.accept(scene("广告","上滑"),900).kind);e.markSwipe(900);
        for(int n=2;n<50;n++) assertEquals(LATCHED,e.accept(scene("广告","上滑"),n*900).kind);
    }
    @Test public void blankFramesDoNotRearm() {
        AdRuleEngine e=new AdRuleEngine();e.markSwipe(0);
        for(int n=1;n<8;n++) assertEquals(LATCHED,e.accept(scene(),n*900).kind);
        assertEquals(LATCHED,e.accept(scene("广告","上滑"),9000).kind);
    }
    @Test public void recordingClockAloneDoesNotRearm() {
        AdRuleEngine e=new AdRuleEngine();e.markSwipe(0);
        for(int n=1;n<8;n++) assertEquals(LATCHED,e.accept(scene("00:04","65%"),n*900).kind);
    }
    @Test public void oneMissingMarkerDoesNotRearm() {
        AdRuleEngine e=new AdRuleEngine();e.markSwipe(0);e.accept(scene("剧情对白"),900);
        assertEquals(LATCHED,e.accept(scene("广告","上滑"),1800).kind);
    }
    @Test public void subsequentAdAfterConfirmedExitWorks() {
        AdRuleEngine e=new AdRuleEngine();e.markSwipe(0);
        e.accept(scene("第78集"),1800);e.accept(scene("第78集"),2700);
        assertEquals(NO_AD,e.accept(scene("第78集"),3600).kind);
        e.accept(scene("广告","上滑"),4500);
        assertEquals(SWIPE,e.accept(scene("广告","上滑"),5400).kind);
    }
    @Test public void rotationRequiresFreshConfirmation() {
        AdRuleEngine e=new AdRuleEngine();e.accept(scene("广告","上滑"),0);e.invalidate();
        assertEquals(CONFIRM,e.accept(scene("广告","上滑"),900).kind);
        assertEquals(SWIPE,e.accept(scene("广告","上滑"),1800).kind);
    }
    @Test public void rotationCannotClearLatchOrCountdown() {
        AdRuleEngine e=new AdRuleEngine();e.markSwipe(0);e.invalidate();
        assertEquals(LATCHED,e.accept(scene("广告","上滑"),900).kind);
        e.reset();e.accept(scene("广告","5s后可上滑"),0);e.invalidate();
        assertEquals(WAIT,e.accept(scene("广告","上滑"),1800).kind);
    }
    @Test public void slowOrInterruptedRecognitionNeedsFreshConfirmation() {
        AdRuleEngine e=new AdRuleEngine();e.accept(scene("广告","上滑"),0);
        assertEquals(CONFIRM,e.accept(scene("广告","上滑"),3000).kind);
    }
    @Test public void uncertainFrameBreaksConfirmation() {
        AdRuleEngine e=new AdRuleEngine();e.accept(scene("广告","上滑"),0);e.accept(scene(),900);
        assertEquals(CONFIRM,e.accept(scene("广告","上滑"),1800).kind);
    }
    @Test public void countdownCannotBeBypassedByAdjacentPositiveLine() { assertSafe(scene("广告","上滑继续观看","倒计时结束后即可滑动")); }
    @Test public void obscuredBadgeDoesNotEraseCountdownDeadline() {
        AdRuleEngine e=new AdRuleEngine();assertEquals(WAIT,e.accept(scene("4s后可上滑"),0).kind);
        assertEquals(WAIT,e.accept(scene("广告","上滑"),900).kind);
        assertEquals(CONFIRM,e.accept(scene("广告","上滑"),4500).kind);
        assertEquals(SWIPE,e.accept(scene("广告","上滑"),5400).kind);
    }
    @Test public void exactNativeTextCanComplementMisreadOcr() {
        AdRuleEngine e=new AdRuleEngine();
        e.accept(scene("广告","土滑继续观看剧集","上滑继续观看剧集"),0);
        assertEquals(SWIPE,e.accept(scene("广告","土滑继续观看剧集","上滑继续观看剧集"),900).kind);
    }
    @Test public void nativePositiveNeverOverridesOcrCountdown() {assertSafe(scene("广告","上滑继续观看","4s后可上滑"));}

    @Test public void customHintsReplaceDefaultsAndRespectNegativeLanguage() {
        java.util.Set<String> terms=java.util.Collections.singleton("继续看剧");
        assertFalse(AdRuleEngine.inspect(Arrays.asList(line("广告",.08f),line("上滑",.08f)),terms).prompt);
        assertTrue(AdRuleEngine.inspect(Arrays.asList(line("广告",.08f),line("继续看剧",.08f)),terms).prompt);
        assertTrue(AdRuleEngine.inspect(Arrays.asList(line("广告",.08f),line("请勿继续看剧",.08f)),terms).waiting);
    }
    @Test public void timerSwitchAppliesAfterCountdownTextDisappears() {
        AdRuleEngine e=new AdRuleEngine();
        e.accept(scene("广告","2秒后可上滑"),0,false,true);
        e.invalidate();
        for(int i=3;i<9;i++) assertNotEquals(SWIPE,e.accept(scene("广告","上滑"),i*1000,false,true).kind);
        for(int i=9;i<13;i++) e.accept(scene("剧集字幕"),i*1000,false,true);
        assertEquals(CONFIRM,e.accept(scene("广告","上滑"),13000,false,true).kind);
        assertEquals(SWIPE,e.accept(scene("广告","上滑"),14000,false,true).kind);
    }
    @Test public void timerOnlyRequiresObservedCountdown() {
        AdRuleEngine e=new AdRuleEngine();
        e.accept(scene("广告","上滑"),0,true,false);
        assertNotEquals(SWIPE,e.accept(scene("广告","上滑"),900,true,false).kind);
        e.accept(scene("广告","1秒后可上滑"),1200,true,false);
        assertEquals(CONFIRM,e.accept(scene("广告","上滑"),3000,true,false).kind);
        assertEquals(SWIPE,e.accept(scene("广告","上滑"),3900,true,false).kind);
    }
    @Test public void completeAndOrdinaryHintsHaveDifferentScopes() {
        java.util.Set<String> full=java.util.Collections.singleton("上滑继续看短剧");
        java.util.Set<String> words=java.util.Collections.singleton("上滑");
        java.util.List<AdRuleEngine.Line> bottom=Arrays.asList(line("︽ 上滑继续看短剧",.9f));
        AdRuleEngine.Observation observation=AdRuleEngine.inspect(bottom,words,full,false);
        assertTrue(observation.fullHint);
        AdRuleEngine engine=new AdRuleEngine();
        assertEquals(CONFIRM,engine.accept(observation,0).kind);
        assertEquals(SWIPE,engine.accept(observation,850).kind);
        assertSafe(AdRuleEngine.inspect(bottom,words,java.util.Collections.emptySet(),false));
        assertSafe(AdRuleEngine.inspect(bottom,words,full,true));
        assertSafe(AdRuleEngine.inspect(Arrays.asList(line("提醒你上滑继续看短剧",.9f)),words,full,false));
        assertSafe(AdRuleEngine.inspect(Arrays.asList(line("上滑",.9f)),words,java.util.Collections.singleton("上滑"),false));
        assertTrue(AdRuleEngine.inspect(Arrays.asList(line("上滑继续看短剧",.1f)),words,full,true).fullHint);
        assertSafe(AdRuleEngine.inspect(Arrays.asList(line("上滑继续看短剧",.9f),line("3秒",.1f)),words,full,false));
    }

    @Test public void oneTrailingAdFrameAndLateScrollTailAllowConfirmedExit() {
        AdRuleEngine e=new AdRuleEngine();
        AdRuleEngine.Observation ad=scene("广告","上滑继续观看剧集");
        e.markSwipe(0);
        e.targetScrolled(9000,true);
        e.targetScrolled(9900,false);
        assertEquals(LATCHED,e.accept(ad,10800).kind);
        for (long t:new long[]{11650,12500,13350}) assertEquals(LATCHED,e.accept(scene(),t).kind);
        assertEquals(NO_AD,e.accept(scene(),14200).kind);
        assertEquals(CONFIRM,e.accept(ad,15050).kind);
        assertEquals(SWIPE,e.accept(ad,15900).kind);
    }

    @Test public void repeatedOldFramesAndAutoGestureBounceKeepLock() {
        for(long scroll:new long[]{450,9000}) {
            AdRuleEngine e=new AdRuleEngine();
            AdRuleEngine.Observation ad=scene("广告","上滑");
            e.markSwipe(0);
            e.targetScrolled(scroll,true);
            assertEquals(LATCHED,e.accept(ad,scroll+1350).kind);
            if(scroll>1000) assertEquals(LATCHED,e.accept(ad,scroll+2200).kind);
            for(int i=0;i<4;i++) assertEquals(LATCHED,e.accept(scene(),scroll+2800+i*850).kind);
            assertEquals(LATCHED,e.accept(ad,scroll+6350).kind);
        }
    }

    @Test public void negativeFragmentsVetoAdjacentHintsInEitherOrder() {
        for(boolean wide:new boolean[]{true,false}) {
            for(String ban:Arrays.asList("禁止","请勿","暂时不能","不要","不支持","暂不可","无法","不允许")) {
                AdRuleEngine.Line hint=line("上滑继续观看剧集",wide?.105f:.92f);
                AdRuleEngine.Line prefix=line(ban,wide?.035f:.85f);
                for (List<AdRuleEngine.Line> pair:Arrays.asList(Arrays.asList(prefix,hint),Arrays.asList(hint,prefix))) {
                    AdRuleEngine.Observation o=AdRuleEngine.inspect(pair,java.util.Collections.emptySet(),
                            java.util.Collections.singleton("上滑继续观看剧集"),wide);
                    assertTrue(ban,o.waiting);
                    assertSafe(o);
                }
            }
        }
        assertSafe(scene("广告","请勿","上滑"));
        AdRuleEngine.Observation custom=AdRuleEngine.inspect(Arrays.asList(line("广告",.08f),
                line("禁止",.07f),line("继续看剧",.13f)),java.util.Collections.singleton("继续看剧"));
        assertSafe(custom);
        assertFalse(AdRuleEngine.inspect(Arrays.asList(line("广告",.1f),line("禁止",.6f),line("上滑",.1f))).waiting);
    }

    @Test public void marketingCannotImplyCountdownExitOrSwipe() {
        for (String label:Arrays.asList("80后的回忆","90后青春","300金币","优惠券剩余00:29:47后失效",
                "优惠券剩余：29:47后过期","商家推荐","精彩应用")) {
            assertSafe(scene(label));
            AdRuleEngine e=new AdRuleEngine();
            AdRuleEngine.Observation ready=scene("广告",label,"上滑");
            assertEquals(label,CONFIRM,e.accept(ready,0,false,true).kind);
            assertEquals(SWIPE,e.accept(ready,850,false,true).kind);
            e.markSwipe(850);
            for(int i=2;i<12;i++) assertEquals(label,LATCHED,e.accept(scene(label),i*850).kind);
            assertEquals(LATCHED,e.accept(ready,11000).kind);
        }
        for(String timer:Arrays.asList("剩余4秒","10后可上滑","00:10后可上滑","4秒后可上滑","暂不可上滑")) {
            assertSafe(scene("广告","上滑","优惠券剩余00:29:47后失效"+timer));
        }
    }

    @Test public void aBanDoesNotReclassifyAnAdOrEnableDisabledRules() {
        AdRuleEngine e=new AdRuleEngine();
        AdRuleEngine.Observation ready=scene("广告","上滑");
        assertEquals(WAIT,e.accept(scene("禁止","上滑"),0,true,false).kind);
        assertEquals(UNCERTAIN,e.accept(ready,850,true,false).kind);
        assertEquals(UNCERTAIN,e.accept(ready,1700,true,false).kind);
        e.reset();
        assertEquals(WAIT,e.accept(scene("禁止","上滑","3秒"),0,false,true).kind);
        assertEquals(WAIT,e.accept(ready,1700,false,true).kind);
        assertEquals(UNCERTAIN,e.accept(ready,4000,false,true).kind);
        assertEquals(UNCERTAIN,e.accept(ready,4850,false,true).kind);
    }
}
