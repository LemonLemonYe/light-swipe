package cn.local.lightswipe;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.GestureDetector;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;

import cn.local.lightswipe.AdRuleEngine.CountdownArea;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public final class SwipeService extends AccessibilityService {
    public static SwipeService instance;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AdRuleEngine engine = new AdRuleEngine();
    // Created, replaced and closed only on the OCR worker.
    private TextRecognizer recognizer;
    private static final long OCR_TIMEOUT_MS=6000;
    private static final String SECURE_PAGE="画面受保护";
    private WindowManager wm;
    private OverlayCapsule overlay;
    private boolean draggingOverlay;
    // uptimeMillis excludes deep sleep. Periodically persist so process death cannot add idle time.
    private long activeSince = -1;
    private void trackTime(boolean eligible) {
        long now = SystemClock.uptimeMillis();
        if (activeSince >= 0 && (!eligible || now-activeSince >= 15_000)) {
            AppState.addAssistanceMs(this, now-activeSince);
            activeSince = -1;
        }
        if (eligible && activeSince < 0) activeSince = now;
    }
    long assistanceMs() {
        return AppState.assistanceMs(this) + (activeSince < 0 ? 0 : SystemClock.uptimeMillis()-activeSince);
    }
    private int overlayInk=Color.BLACK;
    private WindowManager.LayoutParams overlayParams;
    private boolean monitoring, paused = true, busy, destroyed;
    private int targetWindow=-1;
    private long generation, suppressUntil;
    // Only the main thread claims a pending screenshot. A late callback must not
    // release the next capture or process a frame after its deadline.
    private Runnable screenshotDeadline;
    private boolean claimScreenshot(Runnable deadline) {
        if(screenshotDeadline!=deadline) return false;
        main.removeCallbacks(deadline);screenshotDeadline=null;
        return true;
    }
    private int lastRotation = -1, errors;
    private String recoveryCause;
    private long retryAt;
    private String status = "尚未开始";
    private String lastKind = "NONE";
    private long lastFrameMs;
    private AdRuleEngine.Hold pendingHold;
    private long holdSince;
    private boolean holdRecorded;

    private void observeHold(AdRuleEngine.Hold reason, long now, boolean landscape) {
        if (reason!=pendingHold) {
            pendingHold=reason; holdSince=now; holdRecorded=false;
        }
        if (reason==null || holdRecorded) return;
        // Do not fill the history with single-frame OCR misses before a valid swipe.
        if ((reason==AdRuleEngine.Hold.MISSING_BADGE || reason==AdRuleEngine.Hold.MISSING_HINT
                || reason==AdRuleEngine.Hold.WAIT) && now-holdSince<2500) return;
        AppState.recordHold(this,landscape,reason);
        holdRecorded=true;
    }


    @Override public void onServiceConnected() {
        instance = this;
        AppState.serviceConnected(this);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        main.removeCallbacks(tick);
        // Never restart automation silently after a service/process restart.
        monitoring = false; paused = true;
        main.post(tick);
    }

    public boolean isMonitoring() { return monitoring; }
    public boolean isPaused() { return paused; }
    public String status() { return status; }
    public String diagnostics() {
        return "轻滑助手 "+getString(R.string.release_version)+"\n机型：" + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL
                + "\nAndroid：" + android.os.Build.VERSION.RELEASE
                + "\n目标：" + AppState.target(this) + "\n状态：" + status
                + "\n判断：" + lastKind + "\n识别耗时：" + lastFrameMs + " ms"
                + "\n累计完成手势：" + AppState.count(this);
    }

    public void startMonitoring() {
        if (AppState.target(this).isEmpty() || !AppState.consent(this)) return;
        generation++; finishRecovery("重新开始辅助"); engine.invalidate();
        monitoring = true; paused = false; suppressUntil = SystemClock.elapsedRealtime() + 1000;
        setStatus("已开启 · 请打开目标应用");
    }
    private void togglePause() {
        generation++; engine.invalidate();
        paused = !paused;
        finishRecovery(paused?"已暂停辅助":"手动继续辅助");
        if (paused) trackTime(false);
        suppressUntil = SystemClock.elapsedRealtime() + 1000;
        setStatus(paused ? "已暂停" : "识别中 · 等待广告");
        updateOverlay();
    }
    public void stopMonitoring() {
        generation++; engine.invalidate(); monitoring = false; paused = true;
        finishRecovery("本次辅助已结束");
        trackTime(false); setStatus("已停止"); removeOverlay();
    }
    public void rulesChanged() {
        generation++;
        engine.invalidate();
        if (!AppState.rulesReady(this)) stopMonitoring();
    }

    public void targetChanged() { stopMonitoring(); engine.reset(); }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (destroyed) return;
            try { poll(); }
            catch (RuntimeException e) { fail("扫描页面异常"); }
            if (!destroyed) main.postDelayed(this, 850);
        }
    };

    private void poll() {
        if (!monitoring) { removeOverlay(); return; }
        int window=foregroundTargetWindow();
        trackTime(window>=0 && !paused);
        if (window!=targetWindow) {
            generation++; engine.invalidate(); targetWindow=window;
        }
        if (window<0) {
            removeOverlay();
            if (!paused) setStatus("等待目标应用前台 · 其他页面不操作");
            return;
        }
        showOverlay();
        // Keep the visible clock moving even when a capture is still in flight.
        if (status.startsWith("等待倒计时")) updateOverlay();
        int rotation = wm.getDefaultDisplay().getRotation();
        if (rotation != lastRotation) {
            pendingHold=null;
            lastRotation = rotation; generation++; engine.invalidate();
            suppressUntil = SystemClock.elapsedRealtime() + 1200;
            repositionOverlay();
        }
        if (paused || draggingOverlay || busy || SystemClock.elapsedRealtime() < Math.max(suppressUntil,retryAt)) return;
        CloudUsage.recordActive(this);
        capture(generation, rotation);
    }

    private int foregroundTargetWindow() {
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        KeyguardManager keyguard = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (!power.isInteractive() || keyguard.isKeyguardLocked()) return -1;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return -1;
        CharSequence pkg = root.getPackageName();
        boolean matches = pkg != null && pkg.toString().equals(AppState.target(this));
        Rect bounds = new Rect(); root.getBoundsInScreen(bounds);
        DisplayMetrics display = new DisplayMetrics(); wm.getDefaultDisplay().getRealMetrics(display);
        // Screen-relative gestures are supported only for a full-screen target, not split-screen/pop-up windows.
        matches &= bounds.width() >= display.widthPixels * .85f && bounds.height() >= display.heightPixels * .65f;
        int window=matches?root.getWindowId():-1;
        root.recycle();
        return window;
    }

    private boolean current(long token, int rotation) {
        return !destroyed && monitoring && !paused && !draggingOverlay && generation == token
                && wm.getDefaultDisplay().getRotation() == rotation && targetWindow>=0 && foregroundTargetWindow()==targetWindow;
    }

    private void capture(long token, int rotation) {
        busy = true;
        long started = SystemClock.elapsedRealtime();
        Runnable deadline=()->{
            screenshotDeadline=null;busy=false;
            if(current(token,rotation)) fail("截屏响应超时");
        };
        screenshotDeadline=deadline;
        main.postDelayed(deadline,6000);
        try {
            TakeScreenshotCallback callback=new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult result) {
                    Bitmap frame = null;
                    try (HardwareBuffer buffer = result.getHardwareBuffer()) {
                        Bitmap hardware = Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace());
                        if (hardware != null) {
                            try { frame = hardware.copy(Bitmap.Config.ARGB_8888, true); }
                            finally { hardware.recycle(); }
                        }
                        if (frame == null) throw new IllegalStateException("No frame");
                        Bitmap ready = frame;
                        main.post(() -> {
                            if(!claimScreenshot(deadline)) { ready.recycle();return; }
                            try { recognize(ready,token,rotation,started); }
                            catch(RuntimeException e) {
                                ready.recycle();busy=false;
                                if(current(token,rotation)) fail("截屏预处理失败");
                            }
                        });
                    } catch (RuntimeException e) {
                        if (frame != null && !frame.isRecycled()) frame.recycle();
                        main.post(() -> {
                            if(!claimScreenshot(deadline)) return;
                            busy=false;
                            if(current(token,rotation)) fail("屏幕读取失败");
                        });
                    }
                }
                @Override public void onFailure(int code) {
                    main.post(() -> {
                        if(!claimScreenshot(deadline)) return;
                        busy=false;
                        if(!current(token,rotation)) return;
                        switch(code) {
                        case ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT:
                            fail("截屏请求过于频繁");break;
                        case ERROR_TAKE_SCREENSHOT_SECURE_WINDOW:
                            skipPage(SECURE_PAGE);break;
                        case ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS:
                            fail("系统暂不允许截屏，请查看无障碍服务状态");break;
                        default:
                            fail("截屏暂时失败（"+code+"）");
                        }
                    });
                }
            };
            if(android.os.Build.VERSION.SDK_INT>=34) takeScreenshotOfWindow(targetWindow,worker,callback);
            else takeScreenshot(Display.DEFAULT_DISPLAY,worker,callback);
        } catch (RuntimeException e) {
            claimScreenshot(deadline);busy=false;fail("截屏暂时失败");
        }
    }

    private void recognize(Bitmap frame, long token, int rotation, long started) {
        if (!current(token, rotation)) { frame.recycle(); busy = false; return; }
        // The user can drag our overlay anywhere. Never let our own status text become OCR evidence.
        if (overlay != null) {
            Rect cover = overlayBounds();
            DisplayMetrics m = new DisplayMetrics(); wm.getDefaultDisplay().getRealMetrics(m);
            float sx=frame.getWidth()/(float)m.widthPixels, sy=frame.getHeight()/(float)m.heightPixels;
            adaptOverlayInk(frame,cover,sx,sy);
            // Window capture excludes accessibility overlays; only display capture needs a mask.
            if(android.os.Build.VERSION.SDK_INT<34) {
                Canvas canvas=new Canvas(frame);
                Paint mask=new Paint(); mask.setColor(Color.BLACK);
                canvas.drawRect((cover.left-dp(6))*sx,(cover.top-dp(6))*sy,
                        (cover.right+dp(6))*sx,(cover.bottom+dp(6))*sy,mask);
            }
        }
        processFrame(frame, token, rotation, started);
    }

    private void processFrame(Bitmap frame, long token, int rotation, long started) {
        java.util.Set<String> words=AppState.enabledTerms(this,AppState.Group.WORD);
        java.util.Set<String> phrases=AppState.enabledTerms(this,AppState.Group.FULL);
        CountdownArea area=AppState.countdownArea(this);
        boolean landscape=frame.getWidth()>frame.getHeight();
        worker.execute(()->{
            try {
                if(recognizer==null) recognizer=TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
                List<AdRuleEngine.Line> lines=readFrame(recognizer,frame,words,phrases,area);
                // Older display capture APIs can redact a secure window without an error.
                boolean unreadable=lines.isEmpty() && isBlackFrame(frame);
                main.post(()->{
                    try {
                        if (!current(token,rotation)) return;
                        if(unreadable) { skipPage("截屏无可读画面");return; }
                        lines.addAll(readNativeLabels());
                        long now=SystemClock.elapsedRealtime();
                        lastFrameMs=now-started;
                        if (lastFrameMs>2200 || !current(token,rotation)) {
                            engine.invalidate();setStatus("识别较慢 · 等待新画面");return;
                        }
                        finishRecovery("已从新画面恢复识别");
                        AdRuleEngine.Observation seen=AdRuleEngine.inspect(lines,words,phrases,landscape,area);
                        AdRuleEngine.Decision decision=engine.accept(seen,now,AppState.rule(this,"timer"),AppState.rule(this,"direct"));
                        observeHold(decision.hold,now,landscape);
                        lastKind=decision.kind.name();setStatus(decision.message);
                        if(decision.kind==AdRuleEngine.Kind.SWIPE) swipe(token,rotation);
                    } catch(RuntimeException e) {
                        if(current(token,rotation)) fail("页面判断失败");
                    } finally { busy=false; }
                });
            } catch (Exception e) {
                closeRecognizer();
                String reason=e instanceof TimeoutException?"文字识别超时":"文字识别失败";
                main.post(()->{busy=false;if(current(token,rotation))fail(reason);});
            } finally { frame.recycle(); }
        });
    }

    // Run on a worker. The full display supplies countdown vetoes even when the hint needs a closer look.
    static List<AdRuleEngine.Line> readFrame(TextRecognizer reader,Bitmap original,java.util.Set<String> words,
                                              java.util.Set<String> phrases) throws Exception {
        return readFrame(reader,original,words,phrases,CountdownArea.ORIGINAL);
    }

    static List<AdRuleEngine.Line> readFrame(TextRecognizer reader,Bitmap original,java.util.Set<String> words,
                                              java.util.Set<String> phrases,CountdownArea area) throws Exception {
        int w=original.getWidth(), h=original.getHeight();
        float scale=Math.min(1,2200f/Math.max(w,h));
        Bitmap frame=Bitmap.createScaledBitmap(original,Math.round(w*scale),Math.round(h*scale),true);
        // ML Kit may still use its input after a timeout. Give it independent pixels.
        if(frame==original) frame=original.copy(Bitmap.Config.ARGB_8888,false);
        long deadline=SystemClock.elapsedRealtime()+OCR_TIMEOUT_MS;
        int width=frame.getWidth(), height=frame.getHeight();
        List<AdRuleEngine.Line> lines=toLines(readBitmap(reader,frame,deadline),width,height);
        boolean wide=w>h;
        AdRuleEngine.Observation seen=AdRuleEngine.inspect(lines,words,phrases,wide,area);
        if (seen.waiting || seen.fullHint || (seen.ad && seen.prompt)) return lines;
        if (!phrases.isEmpty()) {
            Rect region = wide ? new Rect(w/2,0,w,h/4) : new Rect(w/8,(int)(h*.86f),w*7/8,h);
            readRegion(reader,original,region,deadline,lines,words,phrases,area,false);
            seen=AdRuleEngine.inspect(lines,words,phrases,wide,area);
        }
        if (!wide || seen.waiting || seen.fullHint || (seen.ad && seen.prompt)) return lines;

        // Red fruit's landscape prompt and badge are adjacent. Read them separately
        // only on a miss with evidence of a prompt, not on every frame of the drama.
        boolean hintNearby = lines.stream().anyMatch(l -> l.cy()<=.25f && l.right>=.5f &&
                (l.text.contains("上滑") || l.text.contains("继续观") || l.text.contains("继续看")));
        if (!phrases.isEmpty() && hintNearby) {
            readRegion(reader,original,new Rect((int)(w*.655f),(int)(h*.05f),
                    (int)(w*.83f),(int)(h*.17f)),deadline,lines,words,phrases,area,false);
            seen=AdRuleEngine.inspect(lines,words,phrases,true,area);
        }
        if (!seen.waiting && !seen.ad && seen.prompt && !seen.fullHint && !words.isEmpty()) {
            int left=(int)(w*.84f), top=(int)(h*.045f);
            Rect badge=new Rect(left,top,left+(int)(w*.085f),top+(int)(h*.13f));
            readRegion(reader,original,badge,deadline,lines,words,phrases,area,true);
        }
        return lines;
    }

    private static void readRegion(TextRecognizer reader, Bitmap original, Rect region, long deadline,
                                   List<AdRuleEngine.Line> lines, java.util.Set<String> words,
                                   java.util.Set<String> phrases, CountdownArea area, boolean badgeOnly) throws Exception {
        int w=original.getWidth(), h=original.getHeight();
        if (region.width()<2 || region.height()<2) return;
        Bitmap crop=Bitmap.createBitmap(original,region.left,region.top,region.width(),region.height());
        // Small landscape badges can merge with the adjacent menu at lower
        // resolutions. Enlarge just this retry and map its boxes back below.
        if (badgeOnly && region.width()<200) {
            float scale=region.width()<180 ? 2f : 1.5f;
            Bitmap enlarged=Bitmap.createScaledBitmap(crop,Math.round(crop.getWidth()*scale),
                    Math.round(crop.getHeight()*scale),true);
            crop.recycle();
            crop=enlarged;
        }
        int cw=crop.getWidth(), ch=crop.getHeight();
        float sx=region.width()/(float)cw, sy=region.height()/(float)ch;
        Text text=readBitmap(reader,crop,deadline);
        for(Text.TextBlock block:text.getTextBlocks()) for(Text.Line line:block.getLines()) {
            Rect r=line.getBoundingBox();
            if(r==null)continue;
            AdRuleEngine.Line mapped=new AdRuleEngine.Line(line.getText(),(r.left*sx+region.left)/w,
                    (r.top*sy+region.top)/h,(r.right*sx+region.left)/w,(r.bottom*sy+region.top)/h);
            // A clipped line can veto a swipe, but must never grant one.
            boolean inside=r.left*sx>1 && r.top*sy>1 && (cw-r.right)*sx>1 && (ch-r.bottom)*sy>1;
            AdRuleEngine.Observation part=AdRuleEngine.inspect(java.util.Collections.singletonList(mapped),words,phrases,w>h,area);
            if (part.waiting || AdRuleEngine.negativeFragment(mapped)
                    || (inside && (badgeOnly ? part.ad && !part.prompt : part.fullHint))) lines.add(mapped);
        }
    }

    private static Text readBitmap(TextRecognizer reader, Bitmap owned, long deadline) throws Exception {
        com.google.android.gms.tasks.Task<Text> task=null;
        try {
            long remaining=deadline-SystemClock.elapsedRealtime();
            if(remaining<=0) throw new TimeoutException();
            task=reader.process(InputImage.fromBitmap(owned,0));
            return com.google.android.gms.tasks.Tasks.await(task,remaining,TimeUnit.MILLISECONDS);
        } finally {
            if(task==null || task.isComplete()) owned.recycle();
            else task.addOnCompleteListener(Runnable::run,ignored->owned.recycle());
        }
    }

    private void closeRecognizer() {
        if(recognizer!=null) {
            recognizer.close();
            recognizer=null;
        }
    }

    static List<AdRuleEngine.Line> toLines(Text text, int width, int height) {
        List<AdRuleEngine.Line> out = new ArrayList<>();
        for (Text.TextBlock block : text.getTextBlocks()) for (Text.Line line : block.getLines()) {
            addLine(out, line.getText(), line.getBoundingBox(), width, height);
            // A separate “广告” badge can be merged into a longer OCR line; elements recover that badge.
            // Other elements are deliberately excluded so partial phrases cannot bypass waiting rules.
            for (Text.Element element : line.getElements()) {
                if (AdRuleEngine.normalize(element.getText()).equals("广告"))
                    addLine(out, element.getText(), element.getBoundingBox(), width, height);
            }
        }
        return out;
    }
    private static void addLine(List<AdRuleEngine.Line> out, String text, Rect r, int w, int h) {
        if (r != null) out.add(new AdRuleEngine.Line(text, r.left/(float)w, r.top/(float)h,
                r.right/(float)w, r.bottom/(float)h));
    }

    private List<AdRuleEngine.Line> readNativeLabels() {
        List<AdRuleEngine.Line> out=new ArrayList<>();
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(root==null)return out;
        if(root.getPackageName()==null || !root.getPackageName().toString().equals(AppState.target(this))) {
            root.recycle();return out;
        }
        DisplayMetrics m=new DisplayMetrics();wm.getDefaultDisplay().getRealMetrics(m);
        ArrayDeque<AccessibilityNodeInfo> queue=new ArrayDeque<>();queue.add(root);
        int visited=0;
        try {
            while(!queue.isEmpty() && visited++<500) {
                AccessibilityNodeInfo node=queue.removeFirst();
                try {
                    if(node.isVisibleToUser()) {
                        Rect bounds=new Rect();node.getBoundsInScreen(bounds);
                        if(bounds.intersects(0,0,m.widthPixels,m.heightPixels)) {
                            CharSequence value=node.getText(),description=node.getContentDescription();
                            if(value!=null)addLine(out,value.toString(),bounds,m.widthPixels,m.heightPixels);
                            if(description!=null)addLine(out,description.toString(),bounds,m.widthPixels,m.heightPixels);
                        }
                    }
                    int children=Math.min(node.getChildCount(),500-visited-queue.size());
                    for(int i=0;i<children;i++) {AccessibilityNodeInfo child=node.getChild(i);if(child!=null)queue.addLast(child);}
                } finally {node.recycle();}
            }
        } finally {while(!queue.isEmpty())queue.removeFirst().recycle();}
        return out;
    }

    private void swipe(long token, int rotation) {
        if (!current(token, rotation)) { engine.invalidate(); return; }
        DisplayMetrics metrics = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(metrics);
        boolean wide=metrics.widthPixels>metrics.heightPixels;
        float x = metrics.widthPixels * .40f;
        if (overlay != null) {
            Rect cover=overlayBounds();
            for(float fraction:new float[]{.40f,.25f,.60f,.75f}) {
                float candidate=metrics.widthPixels*fraction;
                if(candidate < cover.left-dp(12) || candidate > cover.right+dp(12)) { x=candidate; break; }
            }
            if(x >= cover.left-dp(12) && x <= cover.right+dp(12)) {
                AppState.recordHold(this,wide,AdRuleEngine.Hold.COVERED);
                engine.invalidate(); setStatus("请将悬浮按钮移到屏幕边缘"); return;
            }
        }
        Path path = new Path();
        path.moveTo(x, metrics.heightPixels * .70f);
        path.lineTo(x, metrics.heightPixels * .28f);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 420)).build();
        engine.markSwipe(SystemClock.elapsedRealtime());
        suppressUntil = SystemClock.elapsedRealtime() + 1700;
        boolean accepted = dispatchGesture(gesture, new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription g) {
                AppState.increment(SwipeService.this);
                if (generation == token && monitoring && !paused) setStatus("已上滑 · 确认页面变化");
            }
            @Override public void onCancelled(GestureDescription g) {
                if (generation == token && monitoring && !paused) {
                    AppState.recordHold(SwipeService.this,wide,AdRuleEngine.Hold.INTERRUPTED);
                    setStatus("上滑被打断 · 请手动处理本次广告");
                }
            }
        }, main);
        if (!accepted) {
            AppState.recordHold(this,wide,AdRuleEngine.Hold.REJECTED);
            setStatus("系统未执行上滑 · 请手动处理本次广告");
        }
    }

    private static boolean isBlackFrame(Bitmap frame) {
        // Sample inside the content, excluding status/navigation bars. A native label
        // alone must never authorize a gesture on an unreadable black capture.
        for(int row=1;row<=12;row++) for(int col=1;col<=12;col++) {
            int pixel=frame.getPixel(frame.getWidth()*col/13,frame.getHeight()*row/13);
            if(Color.red(pixel)>12 || Color.green(pixel)>12 || Color.blue(pixel)>12) return false;
        }
        return true;
    }

    private void skipPage(String reason) {
        engine.invalidate();
        if(!reason.equals(recoveryCause)) AppState.recordServiceIssue(this,reason+" · 已跳过");
        recoveryCause=reason; errors=0; retryAt=SystemClock.elapsedRealtime()+5000;
        setStatus(reason+" · 请手动上滑");
    }

    private void fail(String message) {
        if(!monitoring || paused || destroyed) return;
        engine.invalidate();
        recoveryCause=message;
        errors++;
        if(errors>3) {
            paused=true; generation++; trackTime(false);
            finishRecovery("三次重试后仍失败 · 已暂停");
            setStatus(message+" · 已暂停");
            return;
        }
        long delay=2000L << (errors-1);
        retryAt=SystemClock.elapsedRealtime()+delay;
        AppState.recordServiceIssue(this,message+" · "+delay/1000+" 秒后重试");
        setStatus("恢复中 · "+message);
    }

    private void finishRecovery(String outcome) {
        if(recoveryCause!=null) AppState.recordServiceIssue(this,recoveryCause+" · "+outcome);
        recoveryCause=null; errors=0; retryAt=0;
    }
    private void setStatus(String message) {
        if (!monitoring || paused || targetWindow<0) pendingHold=null;
        status = message;
        updateOverlay();
    }

    private void showOverlay() {
        if (overlay != null) return;
        overlay = new OverlayCapsule(this);
        overlay.setOnClickListener(v -> togglePause());
        GestureDetector gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            int originX, originY;
            @Override public boolean onDown(MotionEvent e) {
                if (overlayParams == null) return false;
                originX=overlayParams.x; originY=overlayParams.y;
                draggingOverlay=true; generation++; engine.invalidate();
                return true;
            }
            @Override public boolean onScroll(MotionEvent first, MotionEvent current, float dx, float dy) {
                if (overlay == null || first == null) return false;
                overlayParams.x=originX+(int)(current.getRawX()-first.getRawX());
                overlayParams.y=originY+(int)(current.getRawY()-first.getRawY());
                clampOverlay(); wm.updateViewLayout(overlay,overlayParams); return true;
            }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                if (overlay != null) overlay.performClick(); return true;
            }
        });
        overlay.setOnTouchListener((v,e) -> {
            gestures.onTouchEvent(e);
            if (e.getActionMasked()==MotionEvent.ACTION_UP || e.getActionMasked()==MotionEvent.ACTION_CANCEL) {
                draggingOverlay=false; suppressUntil=SystemClock.elapsedRealtime()+1200;
            }
            return true;
        });
        overlayParams = new WindowManager.LayoutParams(overlay.windowWidth, overlay.windowHeight,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        // Physical screen coordinates in both orientations; clamp explicitly to safe insets.
        // Otherwise WindowManager offsets/clips the initial landscape x for the display cutout,
        // making the first drag jump instead of following the finger.
        overlayParams.setFitInsetsTypes(0);
        overlayParams.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        overlayParams.gravity = Gravity.TOP | Gravity.LEFT;
        DisplayMetrics m = new DisplayMetrics(); wm.getDefaultDisplay().getRealMetrics(m);
        overlayParams.x = m.widthPixels - (overlay.windowWidth+dp(8));
        overlayParams.y = m.heightPixels/2 - overlay.windowHeight/2;
        clampOverlay(); wm.addView(overlay, overlayParams); updateOverlay();
    }
    private void updateOverlay() {
        if (overlay == null) return;
        overlay.show(compactStatus(),paused,overlayInk);
        overlay.setContentDescription("轻滑助手："+status+(paused ? "；点按继续" : "；点按暂停")+"；拖动移动");
    }
    public void refreshAppearance() {
        if (overlay == null) return;
        overlay.applyAppearance();
        if (overlayParams.width == overlay.windowWidth && overlayParams.height == overlay.windowHeight) return;
        generation++;
        engine.invalidate();
        overlayParams.width = overlay.windowWidth;
        overlayParams.height = overlay.windowHeight;
        clampOverlay();
        wm.updateViewLayout(overlay,overlayParams);
    }
    private void adaptOverlayInk(Bitmap frame,Rect cover,float sx,float sy) {
        // Reuse the already-authorized frame before masking our capsule. Sample above/below
        // the glyphs; no additional capture is made, and paused mode never reads the screen.
        double[] values=new double[14];int n=0;
        for(float fy:new float[]{.28f,.72f}) for(int i=0;i<7;i++) {
            int x=Math.round((cover.left+cover.width()*(.2f+i*.1f))*sx);
            int y=Math.round((cover.top+cover.height()*fy)*sy);
            if(x<0 || y<0 || x>=frame.getWidth() || y>=frame.getHeight())continue;
            int pixel=frame.getPixel(x,y);
            values[n++]=.2126*linear(Color.red(pixel))+.7152*linear(Color.green(pixel))+.0722*linear(Color.blue(pixel));
        }
        if(n==0)return;
        java.util.Arrays.sort(values,0,n);double brightness=values[n/2];
        // Hysteresis avoids toggling glyph colors on every minor video brightness change.
        int next=overlayInk==Color.WHITE ? (brightness>.185?Color.BLACK:Color.WHITE)
                : (brightness<.175?Color.WHITE:Color.BLACK);
        if(next!=overlayInk){overlayInk=next;updateOverlay();}
    }
    private static double linear(int channel) {
        double value=channel/255.0;return value<=.04045 ? value/12.92 : Math.pow((value+.055)/1.055,2.4);
    }
    private String compactStatus() {
        if (paused) return "已暂停";
        if (errors>0) return "恢复中";
        if (status.contains("手动") || status.contains("打断") || status.contains("未执行")) return "本次手动";
        if (status.contains("移到")) return "请移开";
        if (status.contains("禁止上滑")) return "暂不可滑";
        int remaining = engine.remainingSeconds(SystemClock.elapsedRealtime());
        if (remaining > 0) return "等" + remaining + "秒";
        if (status.startsWith("等待倒计时")) return "等提示";
        if (status.contains("等待提示")) return "等提示";
        if (status.contains("已滑") || status.contains("已上滑")) return "已上滑";
        if (status.contains("看剧中")) return "看剧中";
        return "识别中";
    }
    private Rect overlayBounds() {
        int[] location=new int[2]; overlay.getLocationOnScreen(location);
        return new Rect(location[0],location[1],location[0]+overlay.getWidth(),location[1]+overlay.getHeight());
    }
    private void clampOverlay() {
        DisplayMetrics m = new DisplayMetrics(); wm.getDefaultDisplay().getRealMetrics(m);
        WindowInsets insets=wm.getCurrentWindowMetrics().getWindowInsets();
        android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars());
        android.graphics.Insets cutout=insets.getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout());
        int left=Math.max(bars.left,cutout.left)+dp(8), right=Math.max(bars.right,cutout.right)+dp(8);
        int top=Math.max(bars.top,cutout.top)+dp(8), bottom=Math.max(bars.bottom,cutout.bottom)+dp(8);
        overlayParams.x=Math.max(left,Math.min(overlayParams.x,m.widthPixels-right-overlay.windowWidth));
        overlayParams.y=Math.max(top,Math.min(overlayParams.y,m.heightPixels-bottom-overlay.windowHeight));
    }
    private void repositionOverlay() {
        if (overlay == null) return;
        DisplayMetrics m = new DisplayMetrics(); wm.getDefaultDisplay().getRealMetrics(m);
        overlayParams.x=m.widthPixels-(overlay.windowWidth+dp(8)); overlayParams.y=m.heightPixels/2-overlay.windowHeight/2;
        clampOverlay(); wm.updateViewLayout(overlay, overlayParams);
    }
    private void removeOverlay() {
        if (overlay != null) {
            try { wm.removeView(overlay); } catch (IllegalArgumentException ignored) { }
            draggingOverlay = false; overlay = null; overlayParams = null;
        }
    }
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private boolean isPageScroll(AccessibilityEvent event) {
        // Ignore carousels, nested ad lists and small scrolls. Some pagers
        // announce a page change with indices instead of a pixel delta.
        int dx=Math.abs(event.getScrollDeltaX()), dy=Math.abs(event.getScrollDeltaY());
        if (dx>1 && dx>=dy) return false;
        AccessibilityNodeInfo source=event.getSource();
        if (source==null) return false;
        Rect bounds=new Rect();
        try {
            if (!source.isVisibleToUser() || !source.isScrollable()) return false;
            source.getBoundsInScreen(bounds);
        } finally { source.recycle(); }
        DisplayMetrics m=new DisplayMetrics();wm.getDefaultDisplay().getRealMetrics(m);
        if (bounds.width()<m.widthPixels*.8f || bounds.height()<m.heightPixels*.7f) return false;
        return dy>=m.heightPixels*.2f ||
                (event.getFromIndex()>=0 && event.getFromIndex()==event.getToIndex() && event.getItemCount()>1);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        // Requesting content-change events keeps Android's node cache fresh. They don't schedule extra OCR.
        if(event.getEventType()==AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)return;
        if(event.getEventType()==AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            if (!monitoring || paused || targetWindow<0 || event.getWindowId()!=targetWindow ||
                    !android.text.TextUtils.equals(AppState.target(this),event.getPackageName())) return;
            long now=SystemClock.elapsedRealtime();
            generation++;
            suppressUntil=Math.max(suppressUntil,now+800);
            engine.targetScrolled(now,isPageScroll(event));
            return;
        }
        // Invalidate an in-flight capture immediately when focus leaves the target application.
        if (monitoring && foregroundTargetWindow()!=targetWindow) { generation++; engine.invalidate(); trackTime(false); removeOverlay(); }
    }
    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        generation++; engine.invalidate(); suppressUntil=SystemClock.elapsedRealtime()+1200;
        if (wm != null) repositionOverlay();
    }
    @Override public void onInterrupt() {
        if(monitoring) AppState.recordServiceIssue(this,"系统中断了本次辅助，可回首页重新开始");
        stopMonitoring();
    }
    @Override public boolean onUnbind(Intent intent) {
        if(instance==this) instance=null;
        stopMonitoring();
        AppState.serviceDisconnected(this);
        return super.onUnbind(intent);
    }
    @Override public void onDestroy() {
        screenshotDeadline=null;
        trackTime(false); destroyed = true; generation++; monitoring = false; paused = true;
        main.removeCallbacksAndMessages(null); removeOverlay();
        if (instance == this) instance = null;
        worker.execute(this::closeRecognizer);
        worker.shutdown(); super.onDestroy();
    }
}
