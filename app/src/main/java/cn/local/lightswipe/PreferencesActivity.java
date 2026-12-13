package cn.local.lightswipe;

import android.graphics.Color;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import cn.local.lightswipe.AdRuleEngine.CountdownArea;

import java.util.Set;
import java.util.TreeSet;

public final class PreferencesActivity extends SheetActivity {
    private final java.util.List<TermEditor> editors=new java.util.ArrayList<>();
    private TextView percent;
    private final OverlayCapsule[] samples=new OverlayCapsule[2];
    private TextView sizePercent;
    private SeekBar sizeSlider;
    private final Button[] swatches=new Button[AppState.PALETTE_NAMES.length];
    private final int[] scenes={0xffecedf2,0xff3b4251};
    private SeekBar slider;
    private String screen;
    private TextView appearanceSize;
    private boolean diagnosticsBuilt;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        screen=getIntent().getStringExtra("screen");
        if(screen==null) screen="rules";
        createPage();
        switch(screen) {
        case "settings": heading("首页","设置");buildSettings();break;
        case "appearance": heading("设置","悬浮外观");buildAppearance();break;
        case "more": heading("设置","更多");buildMore();break;
        case "diagnostics": break; // Refresh the report on returning to this screen.
        default:
            heading("首页","广告跳过规则");
            if(AppState.target(this).isEmpty()) {finish();return;}
            buildRules();
            if(state!=null) for(TermEditor editor:editors) editor.input.setText(state.getString(editor.group.termsKey,""));
        }
        if(state!=null) scroll.post(()->scroll.scrollTo(0,state.getInt("scroll")));
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        for(TermEditor editor:editors) state.putString(editor.group.termsKey,editor.input.getText().toString());
        state.putInt("scroll",scroll.getScrollY());
    }
    private void openScreen(String name) {
        startActivity(new Intent(this,PreferencesActivity.class).putExtra("screen",name));
    }
    @Override public void onResume() {
        super.onResume();
        if(appearanceSize!=null) appearanceSize.setText(AppState.overlayPercent(this)+"%");
        if("diagnostics".equals(screen)) buildDiagnostics();
    }
    private void buildDiagnostics() {
        if(diagnosticsBuilt) page.removeAllViews();
        diagnosticsBuilt=true;
        heading("设置","运行诊断");
        SwipeService service=SwipeService.instance;
        LinearLayout state=card(page,16);
        detail(state,"服务状态",SystemSetup.accessStatus(this));
        divider(state);detail(state,"辅助状态",service==null || !service.isMonitoring()?"未开始":service.isPaused()?"已暂停":"运行中");
        divider(state);detail(state,"目标应用",AppState.targetName(this));
        LinearLayout report=card(page,12);
        detail(report,"最近判断",service==null?"暂无":service.status());
        divider(report);
        String holds=AppState.holdHistory(this);
        append(report,label("最近未上滑原因",15,INK,false),8);
        append(report,label(holds.isEmpty()?"暂无记录":holds,13,MUTED,false),6);
        divider(report);
        append(report,label("最近故障与恢复",15,INK,false),8);
        String history=AppState.serviceHistory(this);
        append(report,label(history.isEmpty()?"暂无记录":history,13,MUTED,false),6);
        divider(report);detail(report,"系统平台","Android "+android.os.Build.VERSION.RELEASE);
        append(page,button("复制诊断信息",true,()->{
            SwipeService active=SwipeService.instance;
            String text=active==null?"轻滑助手 "+getString(R.string.release_version)+"\n"+SystemSetup.accessStatus(this)+"\n机型："+android.os.Build.MODEL:active.diagnostics();
            ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("轻滑助手",text+"\n最近未上滑原因\n"+AppState.holdHistory(this)+"\n最近故障与恢复\n"+AppState.serviceHistory(this)));
        }),12);
        if(service!=null && service.isMonitoring()) append(page,button("停止辅助",false,()->{
            if(SwipeService.instance!=null) SwipeService.instance.stopMonitoring();
            buildDiagnostics();
        }),8);
    }
    private void detail(LinearLayout parent,String key,String value) {
        LinearLayout line=horizontal();line.setMinimumHeight(dp(44));
        line.addView(label(key,15,INK,false));
        TextView text=label(value,14,MUTED,false);text.setGravity(Gravity.END);pad(text,12,0,0,0);
        weighted(line,text);append(parent,line,0);
    }
    private void buildSettings() {
        groupTitle("辅助设置");
        LinearLayout controls=card(page,5);
        appearanceSize=row(controls,"悬浮外观","",()->openScreen("appearance"));
        divider(controls);
        row(controls,"设置教程与后台运行","",()->startActivity(new Intent(this,SetupActivity.class)));
        groupTitle("支持");
        LinearLayout help=card(page,5);
        row(help,"运行诊断","",()->openScreen("diagnostics"));
        divider(help);
        row(help,"使用反馈","",()->startActivity(new Intent(this,FeedbackActivity.class)));
        divider(help);row(help,"更多","",()->openScreen("more"));
        TextView credit=label("designed by 抖音 一只小柠檬吖",11,MUTED,false);
        credit.setGravity(Gravity.CENTER);append(page,credit,18);
    }
    private void buildMore() {
        LinearLayout stats=card(page,14);
        Switch consent=new Switch(this);
        consent.setText("使用统计");consent.setTextSize(16);consent.setTextColor(INK);
        consent.setMinimumHeight(dp(48));consent.setChecked(CloudUsage.enabled(this));append(stats,consent,0);
        append(stats,label("统计应用的日活和月活。关闭后停止上报，并请求清除本安装编号的活跃记录。",14,MUTED,false),4);
        consent.setOnCheckedChangeListener((button,on)->{
            CloudUsage.setEnabled(this,on);
            if(on) CloudUsage.recordActive(this);
        });
    }
    private void buildRules() {
        append(page,label( "当前应用 · "+AppState.targetName(this),15,MUTED,false),4);
        LinearLayout rules=card(page,16);
        append(rules,label("自动处理",17,INK,true),6);
        Switch timer=option(rules,"有倒计时的广告","倒计时结束，出现可上滑提示后滑一次。","timer");
        divider(rules);
        Switch direct=option(rules,"没有倒计时的广告","识别到可上滑提示，就滑一次。","direct");
        append(page,label("关闭某一类后，该类广告由你手动上滑。更改自动保存。",13,MUTED,false),7);
        LinearLayout area=card(page,14);
        append(area,label("倒计时识别范围",17,INK,true),6);
        RadioGroup choices=new RadioGroup(this);
        choices.setOrientation(LinearLayout.VERTICAL);
        RadioButton smart=areaOption(choices,"智能区域（推荐）");
        RadioButton original=areaOption(choices,"原有识别范围");
        append(area,choices,4);
        TextView note=label("",13,MUTED,false);
        pad(note,0,0,0,6);
        append(area,note,2);
        choices.setOnCheckedChangeListener((group,id)->{
            CountdownArea value=id==smart.getId() ? CountdownArea.SMART : CountdownArea.ORIGINAL;
            note.setText(value==CountdownArea.SMART
                    ? "竖屏看顶部和底部，横屏看右上角和底部。明确的等待和禁止上滑提示仍全屏生效。"
                    : "识别顶部和底部的计时，也检查中间带「倒计时」的提示。");
            if (AppState.countdownArea(this)!=value) {
                AppState.countdownArea(this,value);
                rulesChanged();
            }
        });
        Runnable showArea=()->choices.check(AppState.countdownArea(this)==CountdownArea.SMART
                ? smart.getId() : original.getId());
        showArea.run();
        for(AppState.Group group:AppState.Group.values()) editors.add(new TermEditor(group));
        append(page,button("恢复默认规则",false,()->{
            AppState.resetRules(this);timer.setChecked(true);direct.setChecked(true);
            showArea.run();
            for(TermEditor editor:editors){editor.input.setText("");editor.toggle.setChecked(true);editor.showWords();}
            rulesChanged();
        }),10);
    }
    private RadioButton areaOption(RadioGroup group,String title) {
        RadioButton option=new RadioButton(this);
        option.setId(View.generateViewId());
        option.setText(title);option.setTextSize(15);option.setTextColor(INK);
        option.setMinimumHeight(dp(48));
        group.addView(option,new RadioGroup.LayoutParams(-1,-2));
        return option;
    }
    private Switch option(LinearLayout box,String name,String explanation,String key) {
        LinearLayout row=horizontal();pad(row,0,8,0,8);append(box,row,0);
        LinearLayout copy=column();weighted(row,copy);append(copy,label(name,15,INK,true),0);
        append(copy,label(explanation,13,MUTED,false),3);
        Switch toggle=new Switch(this);toggle.setContentDescription(name);toggle.setChecked(AppState.rule(this,key));
        row.addView(toggle);row.setOnClickListener(v->toggle.toggle());
        toggle.setOnCheckedChangeListener((b,on)->{AppState.rule(this,key,on);rulesChanged();});
        return toggle;
    }
    private void rulesChanged() {
        if(SwipeService.instance!=null) SwipeService.instance.rulesChanged();
    }
    private final class TermEditor {
        final AppState.Group group;
        final Switch toggle;
        final LinearLayout tags;
        final EditText input;
        final TextView feedback;

        TermEditor(AppState.Group group) {
            this.group=group;
            boolean full=group==AppState.Group.FULL;
            LinearLayout words=card(page,14);
            toggle=option(words,group.title,full
                    ? "竖屏底部或横屏右上角整句匹配，可直接上滑。"
                    : "屏幕提示包含任意一个词，并且有广告标识时上滑。",group.enabledKey);
            tags=column();append(words,tags,6);
            LinearLayout form=horizontal();append(words,form,8);
            input=new EditText(PreferencesActivity.this);
            input.setSingleLine(true);input.setTextSize(15);input.setHint(full?"输入完整提示句":"输入普通关键词");
            input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(40)});
            input.setBackground(surface(Color.WHITE,8,true));pad(input,10,0,8,0);
            input.setImeOptions(EditorInfo.IME_ACTION_DONE);
            input.setOnEditorActionListener((v,id,event)->{if(id!=EditorInfo.IME_ACTION_DONE)return false;addWord();return true;});
            scroll.addOnLayoutChangeListener((v,l,t,r,b,oldL,oldT,oldR,oldB)->{
                if(input.hasFocus() && b<oldB) form.post(()->form.requestRectangleOnScreen(
                        new android.graphics.Rect(0,0,form.getWidth(),form.getHeight()+dp(16)),true));
            });
            weighted(form,input);form.addView(new View(PreferencesActivity.this),dp(6),1);
            Button add=button("添加",true,this::addWord);add.setContentDescription("添加"+group.title);form.addView(add);
            feedback=label("",13,MUTED,false);feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            append(words,feedback,4);
            showWords();
        }
        private void addWord() {
            String word=AdRuleEngine.normalize(input.getText().toString());
            Set<String> terms=AppState.terms(PreferencesActivity.this,group);
            if(group==AppState.Group.FULL && word.equals("上滑")) {
                input.setError("「上滑」请添加到普通关键词");return;
            }
            if(word.isEmpty() || !terms.add(word)) {input.setError(word.isEmpty()?"请输入提示词":"已包含这个提示词");return;}
            AppState.terms(PreferencesActivity.this,group,terms);input.setText("");showWords();feedback.setText("已添加并保存");rulesChanged();
            ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(input.getWindowToken(),0);
            page.requestFocus();
        }
        private void showWords() {
            tags.removeAllViews();
            Set<String> terms=new TreeSet<>(AppState.terms(PreferencesActivity.this,group));
            feedback.setText(terms.isEmpty()?"本组暂无提示词。":"");
            LinearLayout line=null;
            int used=0, available=getResources().getDisplayMetrics().widthPixels-dp(80);
            for(String word:terms) {
                Button chip=button(word+"  ×",false,()->{
                    Set<String> updated=AppState.terms(PreferencesActivity.this,group);updated.remove(word);AppState.terms(PreferencesActivity.this,group,updated);
                    showWords();rulesChanged();
                });
                chip.setContentDescription("删除"+group.title+" "+word);chip.setAllCaps(false);
                chip.setBackground(surface(0xffeff1fc,8,false));chip.setMaxWidth(available);chip.setSingleLine(true);
                chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
                chip.measure(0,0);
                int width=Math.min(chip.getMeasuredWidth(),available);
                if(line==null || used+width>available) {line=horizontal();append(tags,line,4);used=0;}
                LinearLayout.LayoutParams bounds=new LinearLayout.LayoutParams(width,-2);
                bounds.rightMargin=dp(5);line.addView(chip,bounds);used+=width+dp(5);
            }
        }
    }
    private void buildAppearance() {
        append(page,label("颜色、透明度和大小会自动保存",15,MUTED,false),4);
        LinearLayout preview=card(page,16);
        append(preview,label("悬浮预览",17,INK,true),5);
        boolean stacked=getResources().getConfiguration().screenWidthDp < 440;
        LinearLayout tiles=stacked?column():horizontal();append(preview,tiles,10);
        for(int i=0;i<2;i++) {
            if(i!=0 && !stacked) tiles.addView(new View(this),dp(8),1);
            LinearLayout tile=column();pad(tile,10,9,10,14);tile.setBackground(surface(scenes[i],10,false));
            if(stacked) append(tiles,tile,i==0?0:6); else weighted(tiles,tile);
            append(tile,label(i==0?"浅色画面":"深色画面",12,i==0?INK:Color.WHITE,false),0);
            OverlayCapsule pill=new OverlayCapsule(this);
            samples[i]=pill;
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(pill.windowWidth,pill.windowHeight);
            params.topMargin=dp(4);params.gravity=Gravity.CENTER;
            tile.addView(pill,params);
        }
        LinearLayout sizing=card(page,14);
        LinearLayout sizeLine=horizontal();append(sizing,sizeLine,5);
        weighted(sizeLine,label("悬浮框大小",17,INK,true));
        sizePercent=label("",16,INK,true);sizeLine.addView(sizePercent);
        sizeSlider=new SeekBar(this);
        sizeSlider.setMax((OverlayCapsule.MAX_PERCENT-OverlayCapsule.MIN_PERCENT)/OverlayCapsule.STEP);
        sizeSlider.setProgress((AppState.overlayPercent(this)-OverlayCapsule.MIN_PERCENT)/OverlayCapsule.STEP);
        sizeSlider.setContentDescription("悬浮框大小");
        append(sizing,sizeSlider,12);
        sizeSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int progress,boolean fromUser){
                AppState.overlayPercent(PreferencesActivity.this,OverlayCapsule.MIN_PERCENT+progress*OverlayCapsule.STEP);
                paintPreview();
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        LinearLayout opacity=sizing;divider(opacity);LinearLayout line=horizontal();append(opacity,line,5);
        weighted(line,label("透明度",17,INK,true));percent=label("",16,INK,true);line.addView(percent);
        slider=new SeekBar(this);slider.setMax(100);slider.setProgress(AppState.transparency(this));slider.setContentDescription("透明度");
        append(opacity,slider,12);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int value,boolean fromUser) {
                AppState.transparency(PreferencesActivity.this,value);paintPreview();
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        LinearLayout ends=horizontal();append(opacity,ends,4);weighted(ends,label("不透明",12,MUTED,false));ends.addView(label("全透明",12,MUTED,false));
        LinearLayout color=card(page,14);append(color,label("胶囊颜色",17,INK,true),5);
        LinearLayout row=horizontal();append(color,row,10);
        for(int i=0;i<swatches.length;i++) {
            final int choice=i;
            if(i>0) row.addView(new View(this),dp(4),1);
            Button b=button(AppState.PALETTE_NAMES[i],false,()->{AppState.palette(this,choice);paintPreview();});
            pad(b,0,0,0,0);b.setTextSize(13);weighted(row,b);swatches[i]=b;
        }
        append(page,button("恢复默认",false,()->{AppState.overlayPercent(this,OverlayCapsule.DEFAULT_PERCENT);
            sizeSlider.setProgress((OverlayCapsule.DEFAULT_PERCENT-OverlayCapsule.MIN_PERCENT)/OverlayCapsule.STEP);
            AppState.palette(this,0);AppState.transparency(this,80);slider.setProgress(80);paintPreview();}),12);
        paintPreview();
    }
    private void paintPreview() {
        int choice=AppState.palette(this),fill=AppState.overlayColor(this);
        percent.setText(AppState.transparency(this)+"%");
        sizePercent.setText(AppState.overlayPercent(this)+"%");
        for(int i=0;i<swatches.length;i++) {
            android.graphics.drawable.GradientDrawable bg=surface(AppState.PALETTE_COLORS[i],9,false);
            if(i==choice) bg.setStroke(dp(2),INK);
            swatches[i].setBackground(bg);swatches[i].setSelected(i==choice);
        }
        for(int i=0;i<samples.length;i++) {
            int blended=androidx.core.graphics.ColorUtils.compositeColors(fill,scenes[i]);
            OverlayCapsule sample=samples[i];
            sample.applyAppearance();
            sample.show("看剧中",false,Color.luminance(blended)>.179?Color.BLACK:Color.WHITE);
            LinearLayout.LayoutParams bounds=(LinearLayout.LayoutParams)sample.getLayoutParams();
            bounds.width=sample.windowWidth;bounds.height=sample.windowHeight;
            sample.setLayoutParams(bounds);
        }
        if(SwipeService.instance!=null) SwipeService.instance.refreshAppearance();
    }
}
