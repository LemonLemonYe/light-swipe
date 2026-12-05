package cn.local.lightswipe;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

final class AppState {
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("settings", Context.MODE_PRIVATE); }
    static void recordServiceIssue(Context c,String message) {
        appendServiceEvent(c,message,prefs(c).edit());
    }
    static void serviceDisconnected(Context c) {
        appendServiceEvent(c,"无障碍服务已断开",prefs(c).edit().putBoolean("awaitingReconnect",true));
    }
    static void serviceConnected(Context c) {
        if(prefs(c).getBoolean("awaitingReconnect",false))
            appendServiceEvent(c,"无障碍服务已重新连接 · 等待手动开始",prefs(c).edit().remove("awaitingReconnect"));
    }
    private static synchronized void appendServiceEvent(Context c,String message,SharedPreferences.Editor edit) {
        String time=java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm:ss"));
        String previous=serviceHistory(c);
        java.util.List<String> lines=new java.util.ArrayList<>();
        lines.add(time+"　"+message);
        if(!previous.isEmpty()) {
            for(String line:previous.split("\n")) {
                if(lines.size()==12) break;
                lines.add(line);
            }
        }
        edit.putString("serviceHistory",String.join("\n",lines)).remove("lastServiceIssue").apply();
    }
    static String serviceHistory(Context c) {
        return prefs(c).getString("serviceHistory",prefs(c).getString("lastServiceIssue",""));
    }
    static String target(Context c) { return prefs(c).getString("target", ""); }
    static String targetName(Context c) { return prefs(c).getString("targetName", "未选择"); }
    static void target(Context c, String pkg, String label) {
        prefs(c).edit().putString("target", pkg).putString("targetName", label).apply();
    }
    static Set<String> favoriteTargets(Context c) {
        Set<String> names=new LinkedHashSet<>();
        Collections.addAll(names,prefs(c).getString("favoriteTargets","").split("\n"));
        names.remove("");return names;
    }
    static void favoriteTarget(Context c,String pkg,boolean add) {
        Set<String> targets=favoriteTargets(c);
        if(add) targets.add(pkg); else targets.remove(pkg);
        prefs(c).edit().putString("favoriteTargets",String.join("\n",targets)).apply();
    }
    static boolean consent(Context c) { return prefs(c).getBoolean("consent", false); }
    static void consent(Context c, boolean value) { prefs(c).edit().putBoolean("consent", value).apply(); }
    static final String[] PALETTE_NAMES={"冰晶蓝","薄荷绿","奶油白","樱花粉"};
    static final int[] PALETTE_COLORS={0xFFBDE7FF,0xFFCAF2DC,0xFFFFF2D4,0xFFFFD3E5};
    static int palette(Context c) { return Math.max(0,Math.min(3,prefs(c).getInt("overlayPalette",0))); }
    static void palette(Context c,int value) { prefs(c).edit().putInt("overlayPalette",Math.max(0,Math.min(3,value))).apply(); }
    static int transparency(Context c) { return prefs(c).getInt("overlayTransparency",80); }
    static void transparency(Context c,int value) { prefs(c).edit().putInt("overlayTransparency",value).apply(); }
    static int overlayPercent(Context c) {
        return Math.max(OverlayCapsule.MIN_PERCENT, Math.min(OverlayCapsule.MAX_PERCENT,
                prefs(c).getInt("overlaySizePercent",OverlayCapsule.DEFAULT_PERCENT)));
    }
    static void overlayPercent(Context c,int value) {
        prefs(c).edit().putInt("overlaySizePercent",value).apply();
    }
    static long assistanceMs(Context c) { return prefs(c).getLong("assistanceMs",0); }
    static void addAssistanceMs(Context c,long delta) {
        prefs(c).edit().putLong("assistanceMs",assistanceMs(c)+delta).apply();
    }
    static int overlayColor(Context c) {
        int alpha=Math.round((100-transparency(c))*2.55f);
        return (alpha<<24) | (PALETTE_COLORS[palette(c)] & 0x00ffffff);
    }
    private static String ruleKey(Context c,String field) { return "rules."+target(c)+"."+field; }
    static boolean rule(Context c,String field) { return prefs(c).getBoolean(ruleKey(c,field),true); }
    static void rule(Context c,String field,boolean value) {
        prefs(c).edit().putBoolean(ruleKey(c,field),value).apply();
    }
    enum Group {
        FULL("fullTerms","fullOn","完整提示"), WORD("terms","wordOn","普通关键词");
        final String termsKey, enabledKey, title;
        Group(String termsKey,String enabledKey,String title) {
            this.termsKey=termsKey;this.enabledKey=enabledKey;this.title=title;
        }
    }
    private static final Set<String> FULL_DEFAULTS = Collections.unmodifiableSet(new LinkedHashSet<>(
            java.util.Arrays.asList("上滑继续看短剧","上滑继续观看短剧","上滑继续观看剧集")));

    static Set<String> terms(Context c, Group group) {
        SharedPreferences p=prefs(c);
        // A customized legacy list must retain its original (badge-required) behavior.
        // Snapshot this once, before the first edit in the new UI.
        String key=ruleKey(c,Group.FULL.termsKey);
        if(!p.contains(key)) {
            Set<String> initial=p.contains(ruleKey(c,Group.WORD.termsKey)) ? Collections.emptySet() : FULL_DEFAULTS;
            p.edit().putStringSet(key,new LinkedHashSet<>(initial)).apply();
        }
        return new LinkedHashSet<>(p.getStringSet(ruleKey(c,group.termsKey),Collections.singleton("上滑")));
    }
    static void terms(Context c, Group group, Set<String> values) {
        terms(c,Group.FULL);
        prefs(c).edit().putStringSet(ruleKey(c,group.termsKey),new LinkedHashSet<>(values)).apply();
    }
    static Set<String> enabledTerms(Context c,Group group) {
        return rule(c,group.enabledKey) ? terms(c,group) : Collections.emptySet();
    }
    static void resetRules(Context c) {
        SharedPreferences.Editor edit=prefs(c).edit();
        for(Group group: Group.values()) edit.remove(ruleKey(c,group.termsKey)).remove(ruleKey(c,group.enabledKey));
        edit.remove(ruleKey(c,"timer")).remove(ruleKey(c,"direct")).apply();
    }
    static boolean rulesReady(Context c) {
        return (rule(c,"timer") || rule(c,"direct")) &&
                (!enabledTerms(c,Group.FULL).isEmpty() || !enabledTerms(c,Group.WORD).isEmpty());
    }
    static int count(Context c) { return prefs(c).getInt("count", 0); }
    static void increment(Context c) { prefs(c).edit().putInt("count", count(c) + 1).apply(); }
}
