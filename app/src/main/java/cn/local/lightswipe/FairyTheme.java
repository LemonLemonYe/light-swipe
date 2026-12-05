package cn.local.lightswipe;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ScrollView;

/** Continuous paper garden with independent transparent storybook elements. */
final class FairyTheme {
    static final int INK=Color.rgb(48,77,48), MUTED=Color.rgb(70,89,63), ACCENT=Color.rgb(76,119,67);
    static final int PAPER=Color.rgb(241,247,233), CARD=Color.argb(200,248,253,239), SECONDARY=Color.argb(230,219,237,202);
    static void installPage(Activity activity, ScrollView scroll) {
        FrameLayout root=new FrameLayout(activity);root.setBackgroundColor(PAPER);
        ImageView backdrop=art(activity,R.drawable.garden_backdrop);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(backdrop,new FrameLayout.LayoutParams(-1,-1));
        scroll.setBackgroundColor(Color.TRANSPARENT);
        root.addView(scroll,new FrameLayout.LayoutParams(-1,-1));activity.setContentView(root);
    }
    static GradientDrawable rounded(int color,float radius) {
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(radius);return d;
    }
    static GradientDrawable paperCard(float density) {
        GradientDrawable d=rounded(CARD,26*density);
        d.setStroke(Math.max(1,Math.round(density)),Color.argb(200,255,255,255));return d;
    }
    static ImageView art(Activity activity,int resource) {
        ImageView image=new ImageView(activity);image.setImageResource(resource);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return image;
    }
}
