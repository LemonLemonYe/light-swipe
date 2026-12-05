package cn.local.lightswipe;

import android.content.Intent;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

public final class MainActivity extends SheetActivity {
    private final Handler handler=new Handler(Looper.getMainLooper());
    private static final int TITLE=0xff404568, SECONDARY=0xff565d7d, ACCENT=0xff5a63a1;
    private TextView days, hours;
    private Button primary, target;
    private long installedAt;
    private final java.text.DecimalFormat hourFormat=new java.text.DecimalFormat("0.#");
    private final Runnable update=new Runnable() {
        public void run() { refresh(); handler.postDelayed(this,1000); }
    };

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        createPage();
        try {
            installedAt=getPackageManager().getPackageInfo(getPackageName(),0).firstInstallTime;
        } catch(android.content.pm.PackageManager.NameNotFoundException e) {
            installedAt=System.currentTimeMillis();
        }
        scroll.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xffe9e9fb,0xffe5e8fc,0xffeeeffa}));
        getWindow().setStatusBarColor(0xffe9e9fb);
        getWindow().setNavigationBarColor(0xffeeeffa);
        Configuration config=getResources().getConfiguration();
        boolean wide=config.orientation==Configuration.ORIENTATION_LANDSCAPE;
        pad(page,16,wide?4:12,16,4);
        LinearLayout summary=column(), controls=column();
        controls.setGravity(Gravity.CENTER);
        LinearLayout heroHost=wide?horizontal():column();
        heroHost.setGravity(wide?Gravity.CENTER:Gravity.TOP);
        if(!wide) pad(heroHost,0,12,0,0);
        page.addView(heroHost,new LinearLayout.LayoutParams(-1,-2,1));
        if(wide) {
            weighted(heroHost,controls);
            weighted(heroHost,summary);
            pad(summary,8,0,8,0);
        } else {
            append(heroHost,summary,0);append(heroHost,controls,8);
        }
        LinearLayout heading=horizontal();
        if(wide) page.addView(heading,0,new LinearLayout.LayoutParams(-1,-2));
        else append(summary,heading,0);
        ImageView logo=new ImageView(this);
        logo.setImageResource(R.drawable.mascot_icon);
        logo.setBackground(surface(Color.WHITE,30,false));logo.setClipToOutline(true);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        heading.addView(logo,dp(wide?40:48),dp(wide?40:48));
        LinearLayout titles=column();pad(titles,12,0,0,0);weighted(heading,titles);
        append(titles,label("轻滑助手",22,TITLE,true),0);
        append(titles,label("短剧广告 · 自动上滑",15,SECONDARY,false),2);
        LinearLayout stats=horizontal();append(summary,stats,wide?14:22);
        days=metric(stats,"陪伴天数");
        View separator=new View(this);separator.setBackgroundColor(0xffcad1e8);
        stats.addView(separator,dp(1),dp(28));
        hours=metric(stats,"累计辅助时长");

        int availableWidth=wide?config.screenWidthDp/2-28:config.screenWidthDp-32;
        int desiredHeight=wide?config.screenHeightDp-170:Math.round(config.screenHeightDp*.43f);
        int diameter=Math.min(availableWidth,Math.max(144,Math.min(420,desiredHeight)));
        FrameLayout orb=new FrameLayout(this);
        controls.addView(orb,new LinearLayout.LayoutParams(dp(diameter),dp(diameter)));
        ImageView art=new ImageView(this);art.setImageResource(R.drawable.home_orb);
        art.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        orb.addView(art,new FrameLayout.LayoutParams(-1,-1));
        primary=button("",false,this::next);
        primary.setTextSize(wide?20:24);primary.setTextColor(Color.WHITE);primary.setGravity(Gravity.CENTER);
        primary.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        primary.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3bffffff),null,surface(Color.WHITE,240,false)));
        int hit=dp(diameter*.68f);
        orb.addView(primary,new FrameLayout.LayoutParams(hit,hit,Gravity.CENTER));
        LinearLayout selector=horizontal();selector.setGravity(Gravity.CENTER);
        append(wide?summary:controls,selector,wide?14:0);
        target=button("",false,()->{
            if(AppState.target(this).isEmpty()) chooseTarget(); else openTarget();
        });
        target.setTextSize(wide?18:16);target.setTextColor(TITLE);
        target.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        target.setBackground(new RippleDrawable(ColorStateList.valueOf(0x165a63a1),null,surface(Color.WHITE,18,false)));
        target.setSingleLine(true);target.setEllipsize(android.text.TextUtils.TruncateAt.END);
        target.setMaxWidth(dp(Math.max(48,availableWidth-90)));
        target.setFocusable(true);target.setGravity(Gravity.CENTER);target.setMinHeight(dp(48));
        selector.addView(target);
        Button change=button("切换",false,this::chooseTarget);
        change.setTextColor(ACCENT);
        change.setBackground(new android.graphics.drawable.InsetDrawable(surface(0xffd9dff8,18,false),0,dp(8),0,dp(8)));
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(dp(62),dp(48));cp.leftMargin=dp(8);
        selector.addView(change,cp);

        LinearLayout nav=horizontal();nav.setGravity(Gravity.CENTER);append(page,nav,wide?0:10);
        navItem(nav,"首页",R.drawable.nav_home,true,()->scroll.smoothScrollTo(0,0));
        navItem(nav,"应用",R.drawable.nav_apps,false,this::chooseTarget);
        navItem(nav,"规则",R.drawable.nav_rules,false,()->settings("rules"));
        navItem(nav,"设置",R.drawable.nav_settings,false,()->settings("settings"));
        TextView credit=label("designed by 抖音 一只小柠檬吖",11,0xff606b84,false);
        credit.setGravity(Gravity.CENTER);append(page,credit,3);
        refresh();
    }
    private TextView metric(LinearLayout stats,String caption) {
        LinearLayout cell=column();cell.setGravity(Gravity.CENTER);weighted(stats,cell);
        TextView value=label("",24,TITLE,true);value.setGravity(Gravity.CENTER);cell.addView(value);
        TextView title=label(caption,14,SECONDARY,false);title.setGravity(Gravity.CENTER);
        cell.addView(title);return value;
    }
    private void navItem(LinearLayout nav,String name,int icon,boolean selected,Runnable action) {
        LinearLayout item=column();item.setGravity(Gravity.CENTER);item.setMinimumHeight(dp(48));
        ImageView image=new ImageView(this);image.setImageResource(icon);
        image.setColorFilter(selected?0xff797dc1:SECONDARY);
        item.addView(image,dp(24),dp(24));TextView title=label(name,12,selected?ACCENT:SECONDARY,selected);
        title.setGravity(Gravity.CENTER);item.addView(title);
        item.setContentDescription(name);item.setSelected(selected);item.setOnClickListener(v->action.run());
        item.setFocusable(true);weighted(nav,item);
    }
    private void settings(String screen) {
        if(screen.equals("rules") && AppState.target(this).isEmpty()) { chooseTarget();return; }
        startActivity(new Intent(this,PreferencesActivity.class).putExtra("screen",screen));
    }
    private void chooseTarget() {
        startActivity(new Intent(this,TargetActivity.class));
    }
    private void openTarget() {
        Intent launch=getPackageManager().getLaunchIntentForPackage(AppState.target(this));
        if(launch!=null) { try {startActivity(launch);return;} catch(android.content.ActivityNotFoundException ignored) {} }
        Toast.makeText(this,"未找到该应用，请重新选择",Toast.LENGTH_SHORT).show();chooseTarget();
    }
    private void next() {
        SwipeService service=SwipeService.instance;
        if(service!=null && service.isMonitoring()) service.stopMonitoring();
        else if(AppState.target(this).isEmpty()) chooseTarget();
        else if(service==null && AppState.consent(this) && SystemSetup.accessEnabled(this)) SystemSetup.explainDisconnected(this);
        else if(service==null || !AppState.consent(this)) SystemSetup.requestAccess(this);
        else if(!AppState.rulesReady(this)) settings("rules");
        else service.startMonitoring();
        refresh();
    }
    private void updateMetric(TextView view,String value,String unit) {
        String text=value+" "+unit;
        if(android.text.TextUtils.equals(view.getText(),text)) return;
        android.text.SpannableString styled=new android.text.SpannableString(text);
        styled.setSpan(new android.text.style.RelativeSizeSpan(.62f),value.length(),text.length(),0);
        view.setText(styled);
    }
    private void refresh() {
        boolean selected=!AppState.target(this).isEmpty();
        String name=AppState.targetName(this);
        if ("cn.local.lightswipe.qa".equals(AppState.target(this)) || "红果免费短剧".equals(name)) name="红果短剧";
        String targetTitle=selected?name:"选择目标应用";
        if(!android.text.TextUtils.equals(target.getText(),targetTitle)) target.setText(targetTitle);
        target.setContentDescription(selected?"打开"+name:"选择目标应用");
        SwipeService service=SwipeService.instance;
        java.time.ZoneId zone=java.time.ZoneId.systemDefault();
        long dayCount=java.time.temporal.ChronoUnit.DAYS.between(
                java.time.Instant.ofEpochMilli(installedAt).atZone(zone).toLocalDate(),java.time.LocalDate.now(zone))+1;
        updateMetric(days,Long.toString(Math.max(1,dayCount)),"天");
        long total=service==null?AppState.assistanceMs(this):service.assistanceMs();
        updateMetric(hours,hourFormat.format(total/3_600_000d),"小时");
        String action;
        if(service!=null && service.isMonitoring()) action="停止辅助";
        else if(!selected) action="选择目标应用";
        else if(service==null && AppState.consent(this) && SystemSetup.accessEnabled(this)) action="检查服务连接";
        else if(service==null || !AppState.consent(this)) action="开启上滑辅助";
        else if(!AppState.rulesReady(this)) action="设置广告跳过规则";
        else action="开始辅助";
        if(!android.text.TextUtils.equals(primary.getText(),action)) primary.setText(action);
    }
    @Override public void onResume(){super.onResume();CloudUsage.initialize(this);CloudUsage.retryRevocations(this);CloudUsage.recordActive(this);handler.post(update);}
    @Override public void onPause(){handler.removeCallbacks(update);super.onPause();}
}
