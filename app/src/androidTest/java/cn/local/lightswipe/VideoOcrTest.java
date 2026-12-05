package cn.local.lightswipe;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class VideoOcrTest {
    private AdRuleEngine.Observation recognize(String name) throws Exception {
        try(InputStream in=InstrumentationRegistry.getInstrumentation().getContext().getAssets().open(name)) {
            Bitmap bitmap=BitmapFactory.decodeStream(in);
            int longest=Math.max(bitmap.getWidth(),bitmap.getHeight());
            if(longest>2200){Bitmap scaled=Bitmap.createScaledBitmap(bitmap,Math.round(bitmap.getWidth()*2200f/longest),Math.round(bitmap.getHeight()*2200f/longest),true);bitmap.recycle();bitmap=scaled;}
            TextRecognizer recognizer=TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
            try {
                Text text=Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap,0)),30,TimeUnit.SECONDS);
                android.util.Log.i("VideoOcrTest",name+" => "+text.getText());
                return AdRuleEngine.inspect(SwipeService.toLines(text,bitmap.getWidth(),bitmap.getHeight()));
            } finally {recognizer.close();bitmap.recycle();}
        }
    }
    @Test public void noCountdownAdRecognized() throws Exception {
        AdRuleEngine.Observation o=recognize("no-countdown.png");
        assertTrue("ad badge",o.ad);assertTrue("up-swipe hint",o.prompt);assertFalse("no countdown",o.waiting);
    }
    @Test public void countdownIsVeto() throws Exception {
        AdRuleEngine.Observation o=recognize("countdown.png");
        // Preserve the countdown deadline when the next frame already looks ready.
        assertTrue("wait veto",o.waiting);assertEquals(4,o.seconds);
        AdRuleEngine engine=new AdRuleEngine();
        assertEquals(AdRuleEngine.Kind.WAIT,engine.accept(o,0).kind);
        AdRuleEngine.Observation ready=recognize("completed.png");
        assertEquals(AdRuleEngine.Kind.WAIT,engine.accept(ready,900).kind);
        assertEquals(AdRuleEngine.Kind.CONFIRM,engine.accept(ready,4500).kind);
        assertEquals(AdRuleEngine.Kind.SWIPE,engine.accept(ready,5400).kind);
    }
    @Test public void completedCountdownRecognized() throws Exception {
        AdRuleEngine.Observation o=recognize("completed.png");
        assertTrue("ad badge",o.ad);assertTrue("up-swipe hint",o.prompt);assertFalse("no wait",o.waiting);
    }
    @Test public void normalDramaDoesNotTrigger() throws Exception {
        AdRuleEngine.Observation o=recognize("drama.png");assertFalse(o.ad && o.prompt);
    }
    @Test public void ambiguousPortraitOcrDoesNotInventUpSwipe() throws Exception {
        AdRuleEngine.Observation o=recognize("portrait-qa.png");
        assertTrue("portrait ad",o.ad);
        // A partial hint cannot authorize a swipe. Native text is checked in the smoke test.
        assertFalse("ambiguous OCR alone is not permission to swipe",o.prompt);
    }
}
