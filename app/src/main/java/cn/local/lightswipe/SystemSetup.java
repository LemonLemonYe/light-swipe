package cn.local.lightswipe;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.view.accessibility.AccessibilityManager;
import android.widget.Toast;

final class SystemSetup {
    static boolean accessEnabled(Context context) {
        ComponentName expected=new ComponentName(context,SwipeService.class);
        try {
            String enabled=Settings.Secure.getString(context.getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if(enabled!=null) {
                for(String id:enabled.split(":"))
                    if(expected.equals(ComponentName.unflattenFromString(id))) return true;
                return false;
            }
        } catch(SecurityException ignored) { /* Use the service list if this setting is inaccessible. */ }
        AccessibilityManager manager = (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        for (AccessibilityServiceInfo info : manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            android.content.pm.ServiceInfo service = info.getResolveInfo().serviceInfo;
            if (new ComponentName(service.packageName, service.name).equals(new ComponentName(context, SwipeService.class))) return true;
        }
        return false;
    }
    static String accessStatus(Context context) {
        if (SwipeService.instance != null) return "已连接";
        return accessEnabled(context) ? "系统开关已开 · 服务尚未连接" : "未开启 · 需要手动开启";
    }
    static void explainDisconnected(Activity activity) {
        new AlertDialog.Builder(activity).setTitle("开关已开，服务尚未连接")
            .setMessage("先返回首页稍等，连接恢复后点「开始辅助」。如果一直未连接，在系统无障碍设置里关闭再开启「轻滑助手」。")
            .setNegativeButton("返回首页",null)
            .setPositiveButton("打开无障碍设置",(d,w)->open(activity,new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
            .show();
    }
    static void open(Activity activity, Intent intent) {
        try { activity.startActivity(intent); }
        catch (android.content.ActivityNotFoundException | SecurityException e) {
            Toast.makeText(activity,"此系统未提供该入口，请在手机设置中搜索对应选项",Toast.LENGTH_LONG).show();
            try { activity.startActivity(new Intent(Settings.ACTION_SETTINGS)); }
            catch (android.content.ActivityNotFoundException | SecurityException ignored) { }
        }
    }
    static void requestAccess(Activity activity) {
        if (AppState.consent(activity)) {
            open(activity,new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); return;
        }
        new AlertDialog.Builder(activity).setTitle("允许轻滑助手辅助操作")
                .setMessage("请在系统的“无障碍”设置中找到“轻滑助手”并开启。授权后，轻滑助手会：\n\n• 检查当前是否在你选择的应用\n• 在本机识别屏幕中的广告、倒计时与“上滑”提示\n• 确认可滑动后执行一次向上滑动\n\n屏幕图像只在内存中处理，不保存、不上传。开启系统服务后，还需回到首页点击“开始辅助”。你可随时暂停或关闭服务。")
                .setNegativeButton("取消",null)
                .setPositiveButton("同意并前往设置",(d,w)->{
                    AppState.consent(activity,true);
                    open(activity,new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                }).show();
    }
}
