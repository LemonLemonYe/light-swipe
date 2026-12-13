package cn.local.lightswipe.qa;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.widget.FrameLayout;
import android.widget.TextView;

/** Separate QA-only application. Never packaged inside the delivered APK. */
public class FixtureActivity extends Activity {
    private final Handler handler=new Handler();
    private TextView hint, badge, title, count;
    private int swipes, seconds=4;
    private boolean drama, light;
    private String mode;
    private long started;
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        mode=getIntent().getStringExtra("mode"); if(mode==null) mode="ready";
        if ("secure".equals(mode)) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        light=getIntent().getBooleanExtra("light",false);
        started=android.os.SystemClock.elapsedRealtime(); report();
        setRequestedOrientation(getIntent().getBooleanExtra("freeRotate",false)?ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED:
                getIntent().getBooleanExtra("landscape",false)?ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        getWindow().setDecorFitsSystemWindows(false);
        FrameLayout root=new FrameLayout(this); root.setBackgroundColor(light?Color.rgb(244,237,228):Color.rgb(36,43,53)); setContentView(root);
        getWindow().getInsetsController().hide(WindowInsets.Type.systemBars());
        badge=label(root,"广告",Gravity.TOP|Gravity.RIGHT,18,22,22);
        hint=label(root,"上滑继续观看剧集",Gravity.TOP|Gravity.LEFT,18,25,22);
        if(getIntent().hasExtra("hint"))hint.setText(getIntent().getStringExtra("hint"));
        title=label(root,"广告测试画面",Gravity.CENTER,24,0,0);
        if (mode.equals("centralTimer")) title.setText("倒计时15秒");
        if (mode.equals("centralWait")) title.setText("观看5秒后继续");
        if (mode.equals("gift")) title.setText("100:59:18 后礼包消失");
        count=label(root,"手势次数 0",Gravity.BOTTOM|Gravity.LEFT,17,25,35);
        label(root,"这是用于验证识别和手势的测试页面",Gravity.BOTTOM|Gravity.RIGHT,12,25,35);
        if(mode.equals("wait")) { hint.setText("4s 后可继续上滑观看");handler.postDelayed(countdown,1000); }
        if(mode.equals("negative")) hint.setText("倒计时结束后即可上滑");
        if(mode.equals("normal")) {badge.setText("");hint.setText("测试剧集 第78集");title.setText("对白：这个广告说上滑就能继续");}
        if (mode.equals("splitBan")) {
            hint.setText("上滑继续观看剧集");
            label(root,"禁止",Gravity.TOP|Gravity.START,18,25,52);
        }
        if (mode.equals("pager") || mode.equals("trailing")) {
            root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            root.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View v,AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(v,info);
                    info.setScrollable(true);
                }
            });
        }
        if(mode.equals("photo")) {
            android.graphics.Bitmap image=android.graphics.BitmapFactory.decodeFile(
                    new java.io.File(getFilesDir(),"scene.jpg").getPath());
            if(image==null) throw new IllegalStateException("Missing QA scene.jpg");
            root.removeAllViews();
            android.widget.ImageView photo=new android.widget.ImageView(this);
            photo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            photo.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
            photo.setImageBitmap(image);root.addView(photo,new FrameLayout.LayoutParams(-1,-1));
        }
        root.setOnTouchListener(new View.OnTouchListener(){
            float start;
            public boolean onTouch(View v,MotionEvent e){
                if(e.getAction()==MotionEvent.ACTION_DOWN){start=e.getY();return true;}
                if(e.getAction()==MotionEvent.ACTION_UP){
                    if(start-e.getY()>v.getHeight()*.2f){
                        swipes++; count.setText("手势次数 "+swipes);
                        report();
                        if (mode.equals("pager") || mode.equals("trailing")) {
                            pageAttempt(root);
                        } else if(!mode.equals("stuck")) {
                            drama=true;badge.setText("");hint.setText("测试剧集 第78集");title.setText("已返回剧集");
                        }
                    }
                    v.performClick();return true;
                }
                return true;
            }
        });
    }
    // First gesture bounces on the ad. The test's manual swipe then turns the
    // page, leaving a subtitle-free interval before the next identical prompt.
    private void pageAttempt(FrameLayout root) {
        if (swipes==2) {
            handler.postDelayed(()->{
                for (int i=0;i<root.getChildCount();i++) root.getChildAt(i).setVisibility(View.INVISIBLE);
            },mode.equals("trailing")?1650:0);
            handler.postDelayed(()->{
                for (int i=0;i<root.getChildCount();i++) root.getChildAt(i).setVisibility(View.VISIBLE);
            },6500);
        }
        AccessibilityEvent event=AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_SCROLLED);
        event.setScrollDeltaY(root.getHeight());
        event.setScrollDeltaX(0);
        root.sendAccessibilityEventUnchecked(event);
    }
    private final Runnable countdown=new Runnable(){public void run(){
        if(drama)return;
        seconds--;hint.setText(seconds>0?seconds+"s 后可继续上滑观看":"上滑继续观看剧集");
        if(seconds>0)handler.postDelayed(this,1000);
    }};
    private void report(){getSharedPreferences("qa",0).edit().putInt("swipes",swipes).putString("mode",mode)
            .putLong("delay",android.os.SystemClock.elapsedRealtime()-started).commit();}
    private TextView label(FrameLayout root,String s,int gravity,int size,int x,int y){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(light?Color.rgb(40,45,50):Color.WHITE);t.setTextSize(size);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,gravity);
        lp.leftMargin=dp(x);lp.rightMargin=dp(x);lp.topMargin=dp(y);lp.bottomMargin=dp(y);root.addView(t,lp);return t;
    }
    private int dp(int v){return (int)(v*getResources().getDisplayMetrics().density);}
    @Override public void onDestroy(){handler.removeCallbacksAndMessages(null);super.onDestroy();}
}
