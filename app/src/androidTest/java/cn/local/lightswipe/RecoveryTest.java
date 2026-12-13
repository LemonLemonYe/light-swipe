package cn.local.lightswipe;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.android.gms.tasks.TaskCompletionSource;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognizer;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.Scanner;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import static org.junit.Assert.*;

// Opt in on a disposable emulator with the separate QA fixture and the service enabled.
@RunWith(AndroidJUnit4.class)
public class RecoveryTest {
    private final Instrumentation inst=InstrumentationRegistry.getInstrumentation();
    private UiAutomation ui;
    private SwipeService service;
    private final CountDownLatch received=new CountDownLatch(1);
    private final TaskCompletionSource<Text> late=new TaskCompletionSource<>();

    @Before public void prepare() throws Exception {
        Assume.assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("recoveryFixture")));
        ui=inst.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        waitFor("service bound",()->SwipeService.instance!=null,15000);
        service=SwipeService.instance;
        inst.runOnMainSync(()->{
            service.targetChanged();
            AppState.target(service,"cn.local.lightswipe.qa","测试页");
            AppState.consent(service,true);
        });
    }

    @After public void stop() {
        if(service!=null) inst.runOnMainSync(service::stopMonitoring);
        late.trySetResult(new Text("",Collections.emptyList()));
    }

    private static Field field(String name) throws Exception {
        Field f=SwipeService.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private String shell(String command) throws Exception {
        try(Scanner scanner=new Scanner(new ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)))) {
            scanner.useDelimiter("\\A");
            return scanner.hasNext()?scanner.next():"";
        }
    }

    private void scene(String mode) throws Exception {
        scene(mode,true);
    }
    private void scene(String mode,boolean landscape) throws Exception {
        String output=shell("am start -S -W -n cn.local.lightswipe.qa/.FixtureActivity --es mode "+mode+" --ez landscape "+landscape);
        assertTrue(output,output.contains("Status: ok"));
    }

    private void stallRecognition() throws Exception {
        ExecutorService worker=(ExecutorService)field("worker").get(service);
        worker.submit(()->{
            Field slot=field("recognizer");
            TextRecognizer old=(TextRecognizer)slot.get(service);
            if(old!=null) old.close();
            slot.set(service,Proxy.newProxyInstance(TextRecognizer.class.getClassLoader(),
                    new Class<?>[]{TextRecognizer.class},(p,m,args)->{
                        if(m.getName().equals("process")) { received.countDown();return late.getTask(); }
                        if(m.getName().equals("close")) return null;
                        throw new AssertionError(m.getName());
                    }));
            return null;
        }).get(10,TimeUnit.SECONDS);
        scene("ready");
        inst.runOnMainSync(service::startMonitoring);
        assertTrue("OCR input submitted",received.await(12,TimeUnit.SECONDS));
    }

    private void waitFor(String label,BooleanSupplier condition,long limit) {
        long until=SystemClock.elapsedRealtime()+limit;
        while(SystemClock.elapsedRealtime()<until) {
            boolean[] match={false};
            inst.runOnMainSync(()->match[0]=condition.getAsBoolean());
            if(match[0]) return;
            SystemClock.sleep(60);
        }
        fail(label+"; "+(service==null?"no service":service.diagnostics()+"\n"+AppState.serviceHistory(service)));
    }

    private void expectRetry() {
        waitFor("visible retry after OCR timeout",()->service.status().startsWith("恢复中"),10000);
    }

    private void assertSwipes(int expected) throws Exception {
        String xml=shell("run-as cn.local.lightswipe.qa cat shared_prefs/qa.xml");
        assertTrue(xml,xml.contains("name=\"swipes\" value=\""+expected+"\""));
    }

    @Test public void landscapeCountdownRegions() throws Exception { checkAreas(true); }
    @Test public void portraitCountdownRegions() throws Exception { checkAreas(false); }
    private void checkAreas(boolean landscape) throws Exception {
        AdRuleEngine.CountdownArea previous=AppState.countdownArea(service);
        try {
            for (String mode:new String[]{"normal","centralWait","centralTimer","gift","wait"}) {
                startAreaScene(mode,landscape,AdRuleEngine.CountdownArea.SMART);
                if (mode.equals("normal") || mode.equals("centralWait")) {
                    waitFor(mode,()->service.status().contains(mode.equals("normal")?"看剧中":"等待倒计时"),10000);
                    SystemClock.sleep(2400);
                    assertSwipes(0);
                } else {
                    if (mode.equals("wait")) {
                        waitFor("real countdown",()->service.status().contains("等待倒计时"),6000);
                        assertSwipes(0);
                    }
                    waitFor(mode,()->service.status().startsWith("已上滑") || service.status().startsWith("已滑一次"),12000);
                    SystemClock.sleep(1600);
                    assertSwipes(1);
                    if (mode.equals("wait")) {
                        String xml=shell("run-as cn.local.lightswipe.qa cat shared_prefs/qa.xml");
                        java.util.regex.Matcher delay=java.util.regex.Pattern.compile("name=\"delay\" value=\"([0-9]+)\"").matcher(xml);
                        assertTrue(xml,delay.find());
                        assertTrue(xml,Long.parseLong(delay.group(1))>=4000);
                    }
                }
            }
            startAreaScene("centralTimer",landscape,AdRuleEngine.CountdownArea.ORIGINAL);
            waitFor("original central clock",()->service.status().contains("等待倒计时"),10000);
            SystemClock.sleep(2400);
            assertSwipes(0);
        } finally {
            inst.runOnMainSync(()->{service.targetChanged();AppState.countdownArea(service,previous);});
        }
    }
    private void startAreaScene(String mode,boolean landscape,AdRuleEngine.CountdownArea area) throws Exception {
        inst.runOnMainSync(()->{ service.targetChanged(); AppState.countdownArea(service,area); });
        scene(mode,landscape);
        inst.runOnMainSync(service::startMonitoring);
    }

    @Test public void landscapeManualPageTurnWithoutSubtitlesRearmsOnce() throws Exception {
        checkManualTurn("pager");
    }
    @Test public void landscapeOldAdDuringTransitionStillRearms() throws Exception {
        checkManualTurn("trailing");
    }
    private void checkManualTurn(String mode) throws Exception {
        scene(mode);
        inst.runOnMainSync(service::startMonitoring);
        waitFor("same ad still latched",()->service.status().contains("未确认离开"),18000);
        assertSwipes(1);
        assertEquals("本次手动",compact());
        assertTrue(AppState.holdHistory(service).contains("横屏 · 上滑后未确认翻页"));
        android.util.DisplayMetrics m=new android.util.DisplayMetrics();
        service.getSystemService(android.view.WindowManager.class).getDefaultDisplay().getRealMetrics(m);
        assertTrue(m.widthPixels>m.heightPixels);
        int x=m.widthPixels/3;
        shell("input swipe "+x+" "+(m.heightPixels*3/4)+" "+x+" "+(m.heightPixels/4)+" 380");
        waitFor("exit without subtitles",()->service.status().contains("看剧中"),6000);
        assertSwipes(2); // Includes the injected manual swipe.
        waitFor("next ad",()->service.status().startsWith("已上滑")||service.status().startsWith("已滑一次"),9000);
        SystemClock.sleep(3000);
        assertSwipes(3);
    }

    private String compact() throws Exception {
        java.lang.reflect.Method method=SwipeService.class.getDeclaredMethod("compactStatus");
        method.setAccessible(true);
        return (String)method.invoke(service);
    }
    @Test public void splitBanNeverSwipesOrSavesScreenText() throws Exception {
        scene("splitBan");
        inst.runOnMainSync(service::startMonitoring);
        waitFor("ban recognized",()->service.status().contains("禁止上滑"),10000);
        assertEquals("暂不可滑",compact());
        SystemClock.sleep(3500);
        assertSwipes(0);
        String history=AppState.holdHistory(service);
        assertTrue(history.contains("横屏 · 检测到禁止上滑提示"));
        assertFalse(history.contains("上滑继续观看剧集"));
    }
    @Test public void holdHistoryIsBoundedDeduplicatedAndPerTarget() {
        Context isolated=new ContextWrapper(service) {
            @Override public SharedPreferences getSharedPreferences(String key,int mode) {
                return super.getSharedPreferences("qa_hold",mode);
            }
        };
        isolated.getSharedPreferences("settings",0).edit().clear().commit();
        AppState.target(isolated,"qa.one","one");
        for(int i=0;i<10;i++) AppState.recordHold(isolated,true,AdRuleEngine.Hold.EXIT);
        assertEquals(1,AppState.holdHistory(isolated).split("\n").length);
        for(AdRuleEngine.Hold h:AdRuleEngine.Hold.values()) AppState.recordHold(isolated,false,h);
        String history=AppState.holdHistory(isolated);
        assertEquals(6,history.split("\n").length);
        assertTrue(history.split("\n")[0].contains("竖屏 · 悬浮框挡住手势路径"));
        AppState.target(isolated,"qa.two","two");
        assertEquals("",AppState.holdHistory(isolated));
        AppState.target(isolated,"qa.one","one");
        assertEquals(history,AppState.holdHistory(isolated));
    }

    @Test public void hungOcrRecoversFromFreshFrame() throws Exception {
        stallRecognition();
        expectRetry();
        assertSwipes(0);
        // The first SDK task remains unresolved while the replacement reads and swipes.
        waitFor("fresh frame triggered a gesture",()->service.status().startsWith("已上滑") ||
                service.status().contains("看剧中"),22000);
        assertSwipes(1);
        assertTrue(AppState.serviceHistory(service).contains("文字识别超时 · 已从新画面恢复识别"));
        late.setResult(new Text("",Collections.emptyList()));
        SystemClock.sleep(2500);
        assertSwipes(1);
    }

    private void tapOverlay() throws Exception {
        View overlay=(View)field("overlay").get(service);
        assertNotNull(overlay);
        inst.runOnMainSync(overlay::performClick);
    }

    @Test public void pauseDuringBackoffCancelsRetry() throws Exception {
        stallRecognition();
        expectRetry();
        tapOverlay();
        late.setResult(new Text("",Collections.emptyList()));
        SystemClock.sleep(5000);
        assertTrue(service.isMonitoring() && service.isPaused());
        assertSwipes(0);
        assertTrue(AppState.serviceHistory(service).contains("文字识别超时 · 已暂停辅助"));
    }

    @Test public void stopWhileOcrPendingIgnoresTimeoutAndLateResult() throws Exception {
        stallRecognition();
        inst.runOnMainSync(service::stopMonitoring);
        SystemClock.sleep(8500);
        late.setResult(new Text("",Collections.emptyList()));
        SystemClock.sleep(2500);
        assertFalse(service.isMonitoring());
        assertEquals("已停止",service.status());
        assertSwipes(0);
    }

    @Test public void stopDuringBackoffCancelsRetry() throws Exception {
        stallRecognition();
        expectRetry();
        inst.runOnMainSync(service::stopMonitoring);
        late.setResult(new Text("",Collections.emptyList()));
        SystemClock.sleep(5000);
        assertFalse(service.isMonitoring());
        assertSwipes(0);
        assertTrue(AppState.serviceHistory(service).contains("文字识别超时 · 本次辅助已结束"));
    }

    @Test public void pauseWhileOcrPendingIgnoresTimeoutAndLateResult() throws Exception {
        stallRecognition();
        tapOverlay();
        SystemClock.sleep(8500);
        late.setResult(new Text("",Collections.emptyList()));
        SystemClock.sleep(2500);
        assertTrue(service.isMonitoring() && service.isPaused());
        assertSwipes(0);
    }

    @Test public void historyMigratesBoundsAndRecordsReconnect() {
        Context context=new ContextWrapper(service) {
            @Override public SharedPreferences getSharedPreferences(String key,int mode) {
                return super.getSharedPreferences("qa_history",mode);
            }
        };
        SharedPreferences prefs=context.getSharedPreferences("settings",0);
        prefs.edit().clear().putString("lastServiceIssue","旧版故障").commit();
        try {
            AppState.recordServiceIssue(context,"新故障");
            assertTrue(AppState.serviceHistory(context).endsWith("旧版故障"));
            for(int i=0;i<15;i++) AppState.recordServiceIssue(context,"记录 "+i);
            AppState.serviceDisconnected(context);
            AppState.serviceConnected(context);
            String history=AppState.serviceHistory(context);
            assertEquals(12,history.split("\n").length);
            assertTrue(history.split("\n")[0].contains("重新连接"));
            assertTrue(history.split("\n")[1].contains("已断开"));
            AppState.serviceConnected(context);
            assertEquals(history,AppState.serviceHistory(context));
        } finally {service.deleteSharedPreferences("qa_history");}
    }

    @Test public void protectedPageCanBeLeftWithoutResumingManually() throws Exception {
        Assume.assumeTrue(android.os.Build.VERSION.SDK_INT>=34);
        scene("secure");
        inst.runOnMainSync(service::startMonitoring);
        waitFor("protected window detected",()->service.status().contains("画面受保护"),15000);
        SystemClock.sleep(6200);
        assertFalse(service.isPaused());
        assertSwipes(0);
        scene("ready");
        waitFor("new unprotected page recognized",()->service.status().startsWith("已上滑"),18000);
        assertSwipes(1);
    }
}
