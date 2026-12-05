package cn.local.lightswipe;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Shared type, spacing and surfaces for the home and settings screens. */
abstract class SheetActivity extends Activity {
    static final int INK=0xff393e60, MUTED=0xff606986, PAPER=0xfff4f5fb, LINE=0xffe1e4f0;
    LinearLayout page;
    ScrollView scroll;

    void createPage() {
        scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xffe9ebfa,0xfff5f6fc,PAPER}));
        android.widget.FrameLayout viewport=new android.widget.FrameLayout(this);
        viewport.setBackgroundColor(PAPER);
        viewport.addView(scroll);
        viewport.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets b=insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(b.left,b.top,b.right,b.bottom);
            return WindowInsets.CONSUMED;
        });
        page=column();
        page.setFocusableInTouchMode(true);
        pad(page,20,16,20,8);
        scroll.addView(page);
        setContentView(viewport);
    }
    void heading(String parent,String title) {
        Button back=button("‹ "+parent,false,this::finish);
        back.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);pad(back,0,0,0,0);
        append(page,back,0);append(page,label(title,26,INK,true),5);
    }
    void groupTitle(String title) { append(page,label(title,13,MUTED,false),16); }
    int dp(float value) { return Math.round(getResources().getDisplayMetrics().density*value); }
    void pad(View v,int l,int t,int r,int b) { v.setPadding(dp(l),dp(t),dp(r),dp(b)); }
    LinearLayout column() {
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }
    LinearLayout horizontal() {
        LinearLayout box=new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        return box;
    }
    void append(LinearLayout parent,View v,int top) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(top);
        parent.addView(v,lp);
    }
    void weighted(LinearLayout parent,View v) { parent.addView(v,new LinearLayout.LayoutParams(0,-2,1)); }
    TextView label(String text,float size,int color,boolean bold) {
        TextView v=new TextView(this);
        v.setText(text);v.setTextSize(size);v.setTextColor(color);
        if(bold) v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        return v;
    }
    GradientDrawable surface(int color,int radius,boolean border) {
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(color);bg.setCornerRadius(dp(radius));
        if(border) bg.setStroke(dp(1),LINE);
        return bg;
    }
    LinearLayout card(LinearLayout parent,int margin) {
        LinearLayout box=column();
        box.setBackground(surface(Color.WHITE,17,true));
        pad(box,16,8,16,8);append(parent,box,margin);
        return box;
    }
    Button button(String text,boolean filled,Runnable click) {
        Button b=new Button(this);
        b.setAllCaps(false);b.setText(text);b.setTextSize(15);b.setTextColor(filled?Color.WHITE:INK);
        b.setStateListAnimator(null);b.setBackground(surface(filled?0xff6477ad:Color.TRANSPARENT,11,false));
        b.setMinHeight(dp(44));b.setMinimumHeight(dp(44));b.setMinWidth(0);b.setMinimumWidth(0);
        pad(b,10,4,10,4);b.setOnClickListener(v->click.run());return b;
    }
    TextView row(LinearLayout box,String name,String detail,Runnable click) {
        LinearLayout line=horizontal();line.setMinimumHeight(dp(46));
        weighted(line,label(name,15,INK,false));
        TextView value=label(detail,14,MUTED,false);line.addView(value);
        line.addView(label("  ›",16,MUTED,false));line.setOnClickListener(v->click.run());
        line.setFocusable(true);append(box,line,0);return value;
    }
    void divider(LinearLayout box) {
        View v=new View(this);v.setBackgroundColor(LINE);
        box.addView(v,new LinearLayout.LayoutParams(-1,dp(1)));
    }
}
