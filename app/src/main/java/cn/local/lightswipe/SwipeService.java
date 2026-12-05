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

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SwipeService extends AccessibilityService {
    public static SwipeService instance;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AdRuleEngine engine = new AdRuleEngine();
    private TextRecognizer recognizer;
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
    private boolean monitoring, paused = true, busy, destroyed, wasTarget;
    private long generation, suppressUntil;
    private int lastRotation = -1, errors;
    private String status = "尚未开始";
    private String lastKind = "NONE";
    private long lastFrameMs;

    @Override public void onServiceConnected() {
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        recognizer = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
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
        generation++; errors = 0; engine.invalidate();
        monitoring = true; paused = false; suppressUntil = SystemClock.elapsedRealtime() + 1000;
        setStatus("已开启 · 请打开目标应用");
    }
    public void togglePause() {
        generation++; engine.invalidate();
        paused = !paused;
        if (paused) trackTime(false);
        suppressUntil = SystemClock.elapsedRealtime() + 1000;
        setStatus(paused ? "已暂停" : "识别中 · 等待广告");
        updateOverlay();
    }
    public void stopMonitoring() {
        generation++; engine.invalidate(); monitoring = false; paused = true;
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
            catch (RuntimeException e) { fail("识别异常，请暂停后重试"); }
            if (!destroyed) main.postDelayed(this, 850);
        }
    };

    private void poll() {
        if (!monitoring) { removeOverlay(); return; }
        boolean target = targetInForeground();
        trackTime(target && !paused);
        if (target != wasTarget) {
            generation++; engine.invalidate(); wasTarget = target;
        }
        if (!target) {
            removeOverlay();
            if (!paused) setStatus("等待目标应用前台 · 其他页面不操作");
            return;
        }
        showOverlay();
        int rotation = wm.getDefaultDisplay().getRotation();
        if (rotation != lastRotation) {
            lastRotation = rotation; generation++; engine.invalidate();
            suppressUntil = SystemClock.elapsedRealtime() + 1200;
            repositionOverlay();
        }
        if (paused || draggingOverlay || busy || SystemClock.elapsedRealtime() < suppressUntil) return;
        CloudUsage.recordActive(this);
        capture(generation, rotation);
    }

    private boolean targetInForeground() {
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        KeyguardManager keyguard = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (!power.isInteractive() || keyguard.isKeyguardLocked()) return false;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        CharSequence pkg = root.getPackageName();
        boolean matches = pkg != null && pkg.toString().equals(AppState.target(this));
        Rect bounds = new Rect(); root.getBoundsInScreen(bounds);
        DisplayMetrics display = new DisplayMetrics(); wm.getDefaultDisplay().getRealMetrics(display);
        // Screen-relative gestures are supported only for a full-screen target, not split-screen/pop-up windows.
        matches &= bounds.width() >= display.widthPixels * .85f && bounds.height() >= display.heightPixels * .65f;
        root.recycle();
        return matches;
    }

    private boolean current(long token, int rotation) {
        return !destroyed && monitoring && !paused && !draggingOverlay && generation == token
                && wm.getDefaultDisplay().getRotation() == rotation && targetInForeground();
    }

    private void capture(long token, int rotation) {
        busy = true;
        long started = SystemClock.elapsedRealtime();
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, worker, new TakeScreenshotCallback() {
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
                        main.post(() -> recognize(ready, token, rotation, started));
                    } catch (RuntimeException e) {
                        if (frame != null && !frame.isRecycled()) frame.recycle();
                        main.post(() -> { busy = false; if (current(token, rotation)) fail("屏幕读取失败，请重试"); });
                    }
                }
                @Override public void onFailure(int code) {
                    main.post(() -> {
                        busy = false;
                        if (current(token, rotation)) fail("无法读取屏幕（" + code + "），请检查无障碍权限");
                    });
                }
            });
        } catch (RuntimeException e) { busy = false; fail("无法读取屏幕，请重新开启无障碍服务"); }
    }

    private void recognize(Bitmap frame, long token, int rotation, long started) {
        if (!current(token, rotation)) { frame.recycle(); busy = false; return; }
        // The user can drag our overlay anywhere. Never let our own status text become OCR evidence.
        if (overlay != null) {
            Rect cover = overlayBounds();
            DisplayMetrics m = new DisplayMetrics(); wm.getDefaultDisplay().getRealMetrics(m);
            if (!frame.isMutable()) {
                Bitmap mutable = frame.copy(Bitmap.Config.ARGB_8888, true);
                frame.recycle(); frame = mutable;
            }
            Canvas canvas = new Canvas(frame); Paint paint = new Paint(); paint.setColor(Color.BLACK);
            float sx=frame.getWidth()/(float)m.widthPixels, sy=frame.getHeight()/(float)m.heightPixels;
            adaptOverlayInk(frame,cover,sx,sy);
            canvas.drawRect((cover.left-dp(6))*sx,(cover.top-dp(6))*sy,
                    (cover.right+dp(6))*sx,(cover.bottom+dp(6))*sy,paint);
        }
        processFrame(frame, token, rotation, started);
    }

    private void processFrame(Bitmap frame, long token, int rotation, long started) {
        java.util.Set<String> words=AppState.enabledTerms(this,AppState.Group.WORD);
        java.util.Set<String> phrases=AppState.enabledTerms(this,AppState.Group.FULL);
        boolean landscape=frame.getWidth()>frame.getHeight();
        worker.execute(()->{
            try {
                List<AdRuleEngine.Line> lines=readFrame(recognizer,frame,words,phrases);
                main.post(()->{
                    try {
                        if (!current(token,rotation)) return;
                        lines.addAll(readNativeLabels());
                        long now=SystemClock.elapsedRealtime();
                        lastFrameMs=now-started;
                        if (lastFrameMs>2200 || !current(token,rotation)) {
                            engine.invalidate();setStatus("识别较慢 · 等待新画面");return;
                        }
                        errors=0;
                        AdRuleEngine.Observation seen=AdRuleEngine.inspect(lines,words,phrases,landscape);
                        AdRuleEngine.Decision decision=engine.accept(seen,now,AppState.rule(this,"timer"),AppState.rule(this,"direct"));
                        lastKind=decision.kind.name();setStatus(decision.message);
                        if(decision.kind==AdRuleEngine.Kind.SWIPE) swipe(token,rotation);
                    } finally { busy=false; }
                });
            } catch (Exception e) {
                main.post(()->{busy=false;if(current(token,rotation))fail("文字识别失败，请暂停后重试");});
            } finally { frame.recycle(); }
        });
    }

    // Run on a worker. The full display supplies countdown vetoes even when the hint needs a closer look.
    static List<AdRuleEngine.Line> readFrame(TextRecognizer reader,Bitmap original,java.util.Set<String> words,
                                              java.util.Set<String> phrases) throws Exception {
        int w=original.getWidth(), h=original.getHeight();
        float scale=Math.min(1,2200f/Math.max(w,h));
        Bitmap frame=Bitmap.createScaledBitmap(original,Math.round(w*scale),Math.round(h*scale),true);
        List<AdRuleEngine.Line> lines;
        try {
            Text text=com.google.android.gms.tasks.Tasks.await(reader.process(InputImage.fromBitmap(frame,0)));
            lines=toLines(text,frame.getWidth(),frame.getHeight());
        } finally { if(frame!=original)frame.recycle(); }
        boolean wide=w>h;
        AdRuleEngine.Observation seen=AdRuleEngine.inspect(lines,words,phrases,wide);
        if(phrases.isEmpty() || seen.waiting || seen.fullHint || (seen.ad && seen.prompt)) return lines;
        int left=wide?w/2:w/8, right=wide?w:w*7/8, top=wide?0:(int)(h*.86f), bottom=wide?h/4:h;
        Bitmap crop=Bitmap.createBitmap(original,left,top,right-left,bottom-top);
        try {
            Text text=com.google.android.gms.tasks.Tasks.await(reader.process(InputImage.fromBitmap(crop,0)));
            for(Text.TextBlock block:text.getTextBlocks()) for(Text.Line line:block.getLines()) {
                Rect r=line.getBoundingBox();
                if(r==null)continue;
                AdRuleEngine.Line mapped=new AdRuleEngine.Line(line.getText(),(r.left+left)/(float)w,
                        (r.top+top)/(float)h,(r.right+left)/(float)w,(r.bottom+top)/(float)h);
                // Clipping a prefix at the crop boundary must not turn a longer sentence into an exact match.
                boolean inside=r.left>1 && r.top>1 && r.right<crop.getWidth()-1 && r.bottom<crop.getHeight()-1;
                if((inside && AdRuleEngine.fullHint(mapped,phrases,wide)) ||
                        AdRuleEngine.inspect(java.util.Collections.singletonList(mapped),words,phrases,wide).waiting) lines.add(mapped);
            }
        } finally {crop.recycle();}
        return lines;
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
        float x = metrics.widthPixels * .40f;
        if (overlay != null) {
            Rect cover=overlayBounds();
            for(float fraction:new float[]{.40f,.25f,.60f,.75f}) {
                float candidate=metrics.widthPixels*fraction;
                if(candidate < cover.left-dp(12) || candidate > cover.right+dp(12)) { x=candidate; break; }
            }
            if(x >= cover.left-dp(12) && x <= cover.right+dp(12)) {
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
                if (generation == token && monitoring && !paused)
                    setStatus("上滑被打断 · 请手动处理本次广告");
            }
        }, main);
        if (!accepted) setStatus("系统未执行上滑 · 请手动处理本次广告");
    }

    private void fail(String message) {
        engine.invalidate(); errors++;
        if (errors >= 3) { paused = true; trackTime(false); generation++; }
        setStatus(message + (paused ? " · 已暂停" : ""));
    }
    private void setStatus(String message) { status = message; updateOverlay(); }

    private void showOverlay() {
        if (overlay != null) return;
        overlay = new OverlayCapsule(this);
        overlay.setOnClickListener(v -> togglePause());
        overlay.setOnLongClickListener(v -> { stopMonitoring(); return true; });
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
            @Override public void onLongPress(MotionEvent e) {
                if (overlay != null) overlay.performLongClick();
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
        overlay.setContentDescription("轻滑助手："+status+(paused ? "；点按继续" : "；点按暂停")+"；拖动移动；长按停止");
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
        if (errors>0) return "识别异常";
        if (status.contains("手动") || status.contains("打断") || status.contains("未执行")) return "请手动";
        if (status.contains("移到")) return "请移开";
        if (status.startsWith("等待倒计时")) {
            java.util.regex.Matcher n=java.util.regex.Pattern.compile("[0-9]+").matcher(status);
            return n.find() ? "等"+n.group()+"秒" : "等待中";
        }
        if (status.contains("倒计时") || status.contains("等待提示")) return "等待中";
        if (status.contains("已滑") || status.contains("已上滑")) return "已上滑";
        if (status.contains("准备上滑") || status.contains("确认可上滑")) return "确认中";
        if (status.startsWith("广告中")) return "广告中";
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

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        // Requesting content-change events keeps Android's node cache fresh. They don't schedule extra OCR.
        if(event.getEventType()==AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)return;
        if(event.getEventType()==AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            generation++;engine.invalidate();suppressUntil=SystemClock.elapsedRealtime()+800;return;
        }
        // Invalidate an in-flight capture immediately when focus leaves the target application.
        if (monitoring && !targetInForeground()) { generation++; engine.invalidate(); trackTime(false); removeOverlay(); }
    }
    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        generation++; engine.invalidate(); suppressUntil=SystemClock.elapsedRealtime()+1200;
        if (wm != null) repositionOverlay();
    }
    @Override public void onInterrupt() { stopMonitoring(); }
    @Override public boolean onUnbind(Intent intent) { stopMonitoring(); return super.onUnbind(intent); }
    @Override public void onDestroy() {
        trackTime(false); destroyed = true; generation++; monitoring = false; paused = true;
        main.removeCallbacksAndMessages(null); removeOverlay();
        if (instance == this) instance = null;
        if (recognizer != null) recognizer.close();
        worker.shutdown(); super.onDestroy();
    }
}
