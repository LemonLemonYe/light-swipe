package cn.local.lightswipe;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The preview and the accessibility window use the same pill and touch geometry. */
final class OverlayCapsule extends LinearLayout {
    static final int MIN_PERCENT = 75, MAX_PERCENT = 150, STEP = 5, DEFAULT_PERCENT = 100;
    private final TextView status;
    private final TextView toggle;
    private final GradientDrawable fill = new GradientDrawable();
    int windowWidth, windowHeight;
    private int appliedPercent;

    OverlayCapsule(Context context) {
        super(context);
        setGravity(Gravity.CENTER_VERTICAL);
        status = glyph();
        toggle = glyph();
        addView(status, new LayoutParams(0, -1, 1));
        addView(toggle, new LayoutParams(-2, -1));
        applyAppearance();
    }
    private TextView glyph() {
        TextView v = new TextView(getContext());
        v.setGravity(Gravity.CENTER);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }
    private int dp(float value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }
    void applyAppearance() {
        fill.setColor(AppState.overlayColor(getContext()));
        int percent = AppState.overlayPercent(getContext());
        if (appliedPercent == percent) return;
        appliedPercent = percent;
        float scale = percent / 100f;
        windowWidth = dp(96 * scale);
        int visibleHeight = dp(32 * scale);
        windowHeight = Math.max(dp(48), visibleHeight);
        int inset = (windowHeight - visibleHeight) / 2;
        fill.setCornerRadius(visibleHeight / 2f);
        fill.setStroke(Math.max(1,dp(.6f)), Color.argb(102,255,255,255));
        setBackground(new InsetDrawable(fill, 0, inset, 0, windowHeight-visibleHeight-inset));
        setPadding(dp(10 * scale), 0, dp(9 * scale), 0);
        status.setTextSize(11 * scale);
        toggle.setTextSize(15 * scale);
        toggle.setLayoutParams(new LayoutParams(dp(20 * scale), -1));
    }
    void show(String text, boolean paused, int ink) {
        status.setText(text);
        toggle.setText(paused ? "▶" : "Ⅱ");
        int halo = ink == Color.WHITE ? 0xd2141e28 : 0xe6ffffff;
        status.setTextColor(ink);
        toggle.setTextColor(ink);
        status.setShadowLayer(dp(.7f),0,0,halo);
        toggle.setShadowLayer(dp(.7f),0,0,halo);
    }
}
