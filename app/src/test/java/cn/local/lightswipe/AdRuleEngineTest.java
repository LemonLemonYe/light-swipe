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
}
