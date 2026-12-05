package cn.local.lightswipe;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class SetupActivity extends SheetActivity {
    private static final int INK=SheetActivity.INK, MUTED=SheetActivity.MUTED, GREEN=SheetActivity.INK;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private TextView connection;
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        createPage();
        heading("设置","设置教程与后台运行");
        LinearLayout body=page;
        add(body,text("适用于 iQOO / OriginOS；菜单名称可能随系统版本变化。所有开关都需你在系统页面亲自确认。",14,MUTED),10);
        LinearLayout intro=card(body,"先了解：怎样在后台使用");
        paragraph(intro,"助手可以在后台运行，目标应用需要保持全屏前台、亮屏且已解锁。开始辅助后，点首页的当前应用名即可打开它，不需要让助手首页一直开着，也不需要连接电脑。");
        paragraph(intro,"切到微信、桌面或锁屏时不操作；服务仍运行且未暂停时，回到目标应用会继续识别。当前不支持目标应用退到后台、息屏播放、分屏或小窗时自动上滑。");
        LinearLayout access=card(body,"1  必须 · 开启无障碍服务");
        connection=text("",14,GREEN);add(access,connection,10);
        paragraph(access,"点下方按钮 → 在系统的已下载应用 / 已安装服务中找到“轻滑助手” → 开启服务并确认系统提示 → 返回助手首页点“开始辅助”。");
        action(access,"打开无障碍设置",()->SystemSetup.requestAccess(this));
        paragraph(access,"若显示开关已开但服务未连接：先稍等；仍未连接时，在无障碍设置中关闭再开启轻滑助手，然后回首页重新开始。");
        LinearLayout restricted=card(body,"2  遇到提示再处理 · 受限设置");
        paragraph(restricted,"仅当系统不允许开启无障碍，并提示“受限设置”时：打开下方应用信息 → 右上角更多（⋮）→ 允许受限制的设置 → 完成系统验证，再回第 1 步。只有确认是自己安装的轻滑助手时再允许；没有此提示可跳过。");
        action(restricted,"打开轻滑助手应用信息",()->SystemSetup.open(this,new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()))));
        LinearLayout battery=card(body,"3  建议 · 允许助手后台运行");
        paragraph(battery,"在手机设置中搜索“后台耗电管理”或“后台高耗电” → 找到“轻滑助手” → 选择“允许后台高耗电”或相应的允许后台运行选项。常见入口在“设置 → 电池”下；以你手机显示为准。");
        action(battery,"打开电池设置",()->SystemSetup.open(this,new Intent(Intent.ACTION_POWER_USAGE_SUMMARY)));
        paragraph(battery,"按钮进入系统电池页面，不会替你打开开关。若入口名称不同，用下面的“打开手机设置”搜索。持续识别会增加耗电，用完可停止辅助。");
        paragraph(battery,"如果仍容易被清理：在设置中搜索“自启动”，若有该项，允许轻滑助手；最近任务中若有“锁定”选项，也可锁定助手卡片以减少一键清理的影响。使用时避免超级省电模式。无需给所有应用放开限制。");
        action(battery,"打开手机设置（搜索后台耗电 / 自启动）",()->SystemSetup.open(this,new Intent(Settings.ACTION_SETTINGS)));
        paragraph(battery,"OriginOS 的后台限制无法由本应用可靠读取，请手动核对。上述设置只能减少中断；手机重启、服务重连或被系统回收后，仍需回首页点“开始辅助”，不会自动开始滑动。");
        LinearLayout use=card(body,"4  开始使用与现场检查");
        paragraph(use,"返回首页 → 选择看剧应用 → 开始辅助 → 打开目标应用。进入目标应用后应出现半透明小胶囊，只显示“看剧中”等简短状态；轻点胶囊可暂停或继续，拖动可移动位置。看完回助手首页点「停止辅助」。运行详情见“设置 → 运行诊断”。在“设置 → 悬浮外观”可调大小、颜色和透明度，默认大小 100%、冰晶蓝、80% 透明。");
        paragraph(use,"首次使用观察一轮广告：有倒计时应等待结束，出现可上滑提示后再滑一次。正常剧集不应上滑。横竖屏切换后会重新确认画面，识别需要短暂等待。");
        paragraph(use,"悬浮框显示「已暂停」时，轻点它就能继续。如果没有悬浮框，先看助手首页：显示「开始辅助」就点一下；显示「停止辅助」说明辅助已经开始，请确认选中了正在看的应用，并切回全屏播放。");
        paragraph(use,"首页显示「检查服务连接」时，先稍等系统重连。一直未连接时，只需在无障碍设置中关闭再开启「轻滑助手」，再回首页点「开始辅助」。短暂的截屏或识别故障会显示「恢复中」，可继续看剧。若重试后仍失败，悬浮框会显示「已暂停」。可在“设置 → 运行诊断”查看最近的故障和恢复记录。");
        action(use,"返回首页，准备开始",()->{
            startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));finish();
        });
        LinearLayout other=card(body,"安装与其他权限");
        paragraph(other,"首次安装 APK 时，若提示不允许此来源安装，只需按系统引导临时允许你用于打开 APK 的文件管理器或浏览器；安装后可关闭该来源权限。");
        paragraph(other,"本版本不需要单独开启普通悬浮窗、录屏、相册、存储、通知或后台弹出界面权限。悬浮控制与屏幕识别由已授权的无障碍服务提供。无需 Root。");
        paragraph(other,"所有识别在本机完成，不保存、不上传屏幕图像。系统无障碍开关、后台设置都不能替代首页的“开始辅助”。");
    }
    private void refresh(){if(connection!=null)connection.setText(SystemSetup.accessStatus(this));}
    private final Runnable update=new Runnable(){public void run(){refresh();handler.postDelayed(this,1000);}};
    @Override public void onResume(){super.onResume();handler.post(update);}
    @Override public void onPause(){handler.removeCallbacks(update);super.onPause();}


    private TextView text(String value,int size,int color){TextView v=new TextView(this);v.setText(value);v.setTextSize(size);v.setTextColor(color);v.setLineSpacing(dp(4),1);return v;}
    private void add(LinearLayout p,View v,int top){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(top);p.addView(v,lp);}
    private GradientDrawable bg(int color){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(16));return d;}
    private LinearLayout card(LinearLayout body,String title){LinearLayout c=card(body,14);TextView t=text(title,17,INK);t.setTypeface(null,Typeface.BOLD);c.addView(t);return c;}
    private void paragraph(LinearLayout p,String value){add(p,text(value,14,MUTED),12);}
    private void action(LinearLayout p,String label,Runnable run){Button b=new Button(this);b.setText(label);b.setTextSize(14);b.setAllCaps(false);b.setStateListAnimator(null);b.setTextColor(GREEN);b.setBackground(bg(0xffeff1fc));b.setPadding(dp(12),dp(12),dp(12),dp(12));b.setMinHeight(dp(50));add(p,b,12);b.setOnClickListener(v->run.run());}
}
