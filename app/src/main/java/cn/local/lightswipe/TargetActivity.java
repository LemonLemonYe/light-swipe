package cn.local.lightswipe;

import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class TargetActivity extends SheetActivity {
    private final Map<String,String> installed=new LinkedHashMap<>();
    private final Set<String> pinned=new HashSet<>();
    private final Map<String,Integer> labelCounts=new LinkedHashMap<>();
    private Set<String> favorites;
    private int restoreScroll;
    private static final int PICK=1;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        createPage();
        if(saved!=null) restoreScroll=saved.getInt("scroll");
    }
    @Override public void onResume() {
        super.onResume();
        page.removeAllViews();installed.clear();labelCounts.clear();pinned.clear();
        favorites=AppState.favoriteTargets(this);
        Intent launcher=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps=getPackageManager().queryIntentActivities(launcher,0);
        apps.sort(new ResolveInfo.DisplayNameComparator(getPackageManager()));
        for(ResolveInfo app:apps) {
            String pkg=app.activityInfo.packageName;
            if(!pkg.equals(getPackageName())) installed.putIfAbsent(pkg,app.loadLabel(getPackageManager()).toString());
        }
        for(String name:installed.values()) labelCounts.merge(name,1,Integer::sum);
        for(String keyword:new String[]{"红果","抖音"}) {
            List<String> candidates=matches(keyword);
            if(candidates.size()==1) pinned.add(candidates.get(0));
        }
        String filter=getIntent().getStringExtra("filter");
        if(filter==null) showShortcuts(); else showInstalled(filter);
        if(restoreScroll>0) {int y=restoreScroll;restoreScroll=0;scroll.post(()->scroll.scrollTo(0,y));}
    }

    private void showShortcuts() {
        heading("首页","选择应用");
        groupTitle("常用应用");
        LinearLayout common=card(page,5);
        preset(common,"红果短剧","红果");divider(common);preset(common,"抖音","抖音");
        for(String pkg:favorites) {
            if(installed.containsKey(pkg) && !pinned.contains(pkg)) {
                divider(common);appRow(common,pkg,false);
            }
        }
        row(card(page,14),"其他已安装应用","管理常用",()->openList(""));
        append(page,label("每个应用独立保存广告跳过规则。",13,MUTED,false),8);
    }

    private List<String> matches(String filter) {
        List<String> result=new ArrayList<>();
        for(Map.Entry<String,String> entry:installed.entrySet())
            if(entry.getValue().contains(filter)) result.add(entry.getKey());
        return result;
    }

    private void preset(LinearLayout card,String title,String filter) {
        List<String> matches=matches(filter);
        String selected=AppState.target(this);
        String detail=matches.contains(selected)?"已选择　✓":matches.isEmpty()?"未安装":"";
        row(card,title,detail,()->{
            if(matches.size()==1) select(matches.get(0));
            else if(matches.isEmpty()) {
                Toast.makeText(this,"未找到"+title+"，可选择其他已安装应用",Toast.LENGTH_SHORT).show();
                openList("");
            } else openList(filter);
        });
    }

    private void openList(String filter) {
        startActivityForResult(new Intent(this,TargetActivity.class).putExtra("filter",filter),PICK);
    }
    private void showInstalled(String filter) {
        heading("选择应用",filter.isEmpty()?"其他已安装应用":"选择"+filter+"应用");
        List<String> matches=matches(filter);
        append(page,label("点名称切换应用，点星标添加或移除常用。",13,MUTED,false),6);
        LinearLayout list=card(page,12);
        if(matches.isEmpty()) append(list,label("未找到可选择的应用",15,MUTED,false),5);
        for(int i=0;i<matches.size();i++) {
            if(i>0) divider(list);
            appRow(list,matches.get(i),true);
        }
    }
    private void appRow(LinearLayout card,String pkg,boolean manage) {
        String label=installed.get(pkg);
        String name=labelCounts.get(label)>1?label+" ("+pkg+")":label;
        String selected=pkg.equals(AppState.target(this))?"已选择　✓":"";
        if(!manage) {row(card,name,selected,()->select(pkg));return;}
        LinearLayout line=horizontal();append(card,line,0);
        LinearLayout choice=horizontal();weighted(line,choice);
        choice.setMinimumHeight(dp(48));choice.setFocusable(true);
        choice.setOnClickListener(v->select(pkg));
        weighted(choice,label(name,15,INK,false));
        if(!selected.isEmpty()) choice.addView(label(selected,13,MUTED,false));
        if(pinned.contains(pkg)) {
            TextView fixed=label("内置",12,MUTED,false);fixed.setGravity(Gravity.CENTER);
            line.addView(fixed,dp(48),dp(48));return;
        }
        ImageButton star=new ImageButton(this);
        android.util.TypedValue ripple=new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless,ripple,true);
        star.setBackgroundResource(ripple.resourceId);pad(star,13,13,13,13);
        line.addView(star,dp(48),dp(48));
        updateStar(star,name,favorites.contains(pkg));
        star.setOnClickListener(v->{
            boolean add=!favorites.contains(pkg);
            AppState.favoriteTarget(this,pkg,add);
            if(add) favorites.add(pkg);else favorites.remove(pkg);
            updateStar(star,name,add);
        });
    }
    private void updateStar(ImageButton star,String name,boolean added) {
        star.setImageResource(added?R.drawable.favorite_on:R.drawable.favorite_off);
        star.setSelected(added);
        star.setContentDescription((added?"移除常用：":"添加常用：")+name);
    }
    private void select(String pkg) {
        if(getPackageManager().getLaunchIntentForPackage(pkg)==null) {
            Toast.makeText(this,"应用已不可用，请重新选择",Toast.LENGTH_SHORT).show();
            recreate();return;
        }
        if(!pkg.equals(AppState.target(this)) && SwipeService.instance!=null) SwipeService.instance.targetChanged();
        AppState.target(this,pkg,installed.get(pkg));setResult(RESULT_OK);finish();
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==PICK && result==RESULT_OK) {setResult(RESULT_OK);finish();}
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);state.putInt("scroll",scroll.getScrollY());
    }
}
