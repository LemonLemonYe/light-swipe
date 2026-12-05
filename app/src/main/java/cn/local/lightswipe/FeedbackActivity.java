package cn.local.lightswipe;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.InputFilter;
import android.widget.*;
import org.json.JSONObject;
import java.util.UUID;

public final class FeedbackActivity extends SheetActivity {
    private EditText message;
    private Button send;
    private TextView status;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);createPage();
        heading("设置","使用反馈");
        LinearLayout card=card(page,16);
        append(card,label("遇到了什么问题？",17,INK,true),6);
        message=new EditText(this);message.setHint("写下问题或建议");message.setTextSize(16);message.setMinLines(4);
        message.setBackground(surface(android.graphics.Color.WHITE,10,true));pad(message,12,10,12,10);
        message.setGravity(android.view.Gravity.TOP);message.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4000)});
        SharedPreferences p=CloudUsage.prefs(this);
        message.setText(p.getString("feedbackDraft",""));append(card,message,8);
        message.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){p.edit().putString("feedbackDraft",s.toString()).apply();}
            public void afterTextChanged(Editable e){}
        });
        append(card,label("发送时会附上 Android 平台和应用版本。反馈不包含屏幕截图、看剧内容或运行诊断。",13,MUTED,false),8);
        send=button("发送反馈",true,this::submit);append(page,send,12);
        status=label("",14,MUTED,false);status.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);append(page,status,4);
    }
    private void submit(){
        String draft=message.getText().toString(),text=draft.trim();if(text.isEmpty()){message.setError("请先填写反馈");return;}
        SharedPreferences p=CloudUsage.prefs(this);
        String id=text.equals(p.getString("lastText",""))?p.getString("requestId",null):null;
        final String request=id!=null?id:UUID.randomUUID().toString();
        final String version=id!=null?p.getString("requestVersion",getString(R.string.release_version)):getString(R.string.release_version);
        p.edit().putString("requestId",request).putString("requestVersion",version).putString("lastText",text).apply();
        send.setEnabled(false);status.setText("正在发送…");
        CloudUsage.io.execute(()->{
            boolean accepted=false;
            try{
                JSONObject data=new JSONObject().put("requestId",request).put("category","other").put("message",text)
                    .put("appVersion",version).put("submissionConsent",true);
                JSONObject receipt=CloudUsage.post(getApplicationContext(),"/api/feedback",data,null);
                UUID.fromString(receipt.getString("receiptId"));accepted=receipt.getLong("receivedAt")>0;
            }catch(Exception ignored){}
            final boolean ok=accepted;
            runOnUiThread(()->{
                if(ok && request.equals(p.getString("requestId",""))){
                    SharedPreferences.Editor e=p.edit().remove("lastText").remove("requestId").remove("requestVersion");
                    if(draft.equals(p.getString("feedbackDraft","")))e.remove("feedbackDraft");
                    e.apply();
                }
                if(isDestroyed()||isFinishing())return;
                if(ok && draft.equals(message.getText().toString()))message.setText("");
                status.setText(ok?"反馈已送达":"未确认送达，草稿已保留，可再点发送。");send.setEnabled(true);
            });
        });
    }
}
