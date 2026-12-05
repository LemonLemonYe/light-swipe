package cn.local.lightswipe;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.net.URL;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class CloudUsage {
    static final ExecutorService io=Executors.newSingleThreadExecutor();
    private static long retryAt;
    private static boolean pending;
    private static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("cloud_usage",Context.MODE_PRIVATE);}
    static boolean enabled(Context c){return prefs(c).contains("installation");}
    static synchronized void initialize(Context c) {
        SharedPreferences prefs=prefs(c);
        if(prefs.contains("initialized")) return;
        if(!enabled(c)) {
            try {
                android.content.pm.PackageInfo info=c.getPackageManager().getPackageInfo(c.getPackageName(),0);
                // Older versions did not retain an explicit off flag after revocation.
                if(info.firstInstallTime==info.lastUpdateTime) {
                    setEnabled(c,true);
                    return;
                }
            } catch(android.content.pm.PackageManager.NameNotFoundException ignored) { }
        }
        prefs.edit().putBoolean("initialized",true).apply();
    }
    static synchronized void setEnabled(Context c,boolean value){
        SharedPreferences p=prefs(c);
        if(value==enabled(c))return;
        retryAt=0;
        SharedPreferences.Editor edit=p.edit().putBoolean("initialized",true).remove("sentDay");
        if(value){
            byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);
            edit.putString("policy","metrics-daily-default-v2").putString("installation",UUID.randomUUID().toString()).putString("capability",Base64.encodeToString(bytes,Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING))
                .putString("consentedAt",new java.time.format.DateTimeFormatterBuilder().appendInstant(3).toFormatter().format(Instant.now()));
        }else{
            edit.putString("revoke."+p.getString("installation",""),p.getString("capability","")).remove("installation").remove("policy").remove("capability").remove("consentedAt");
        }
        edit.apply();
        retryRevocations(c);
    }
    static void retryRevocations(Context context){
        Context c=context.getApplicationContext();
        io.execute(()->{
            SharedPreferences p=prefs(c);
            for(String key:p.getAll().keySet())if(key.startsWith("revoke.")){
                try{
                    JSONObject response=post(c,"/metrics/v1/revoke",new JSONObject().put("installationId",key.substring(7)),p.getString(key,""));
                    if(response.optBoolean("ok"))p.edit().remove(key).apply();
                }catch(Exception ignored){return;}
            }
        });
    }
    static synchronized void recordActive(Context context){
        Context c=context.getApplicationContext();SharedPreferences p=prefs(c);
        if(!enabled(c)||pending||SystemClock.elapsedRealtime()<retryAt)return;
        String day=LocalDate.now(ZONE).toString();
        if(day.equals(p.getString("sentDay","")))return;
        String installation=p.getString("installation",""),token=p.getString("capability",""),at=p.getString("consentedAt","");
        String policy=p.getString("policy","metrics-opt-in-v1");
        pending=true;
        io.execute(()->{
            try{
                if(!installation.equals(p.getString("installation","")))return;
                JSONObject grant=new JSONObject().put("installationId",installation).put("consentVersion",policy).put("consentedAt",at);
                if(!post(c,"/metrics/v1/consent",grant,token).optBoolean("ok"))return;
                if(!installation.equals(p.getString("installation","")))return;
                JSONObject event=new JSONObject().put("type","app_open").put("date",day).put("timezone","Asia/Shanghai");
                JSONObject data=new JSONObject().put("installationId",installation).put("events",new JSONArray().put(event));
                if(post(c,"/metrics/v1/events",data,token).optBoolean("ok")){
                    synchronized(CloudUsage.class){
                        if(installation.equals(p.getString("installation","")))p.edit().putString("sentDay",day).apply();
                    }
                }
            }catch(Exception ignored){/* Retry while recognition is in use. */}finally{
                synchronized(CloudUsage.class){pending=false;retryAt=SystemClock.elapsedRealtime()+60_000;}
            }
        });
    }
    static JSONObject post(Context c,String path,JSONObject data,String capability)throws IOException,JSONException{
        HttpURLConnection http=(HttpURLConnection)new URL(c.getString(R.string.cloud_endpoint)+path).openConnection();
        try{
            http.setInstanceFollowRedirects(false);http.setRequestMethod("POST");http.setConnectTimeout(6000);http.setReadTimeout(8000);
            http.setDoOutput(true);http.setRequestProperty("Content-Type","application/json");
            http.setRequestProperty("X-App-Version",c.getString(R.string.release_version));
            if(capability!=null)http.setRequestProperty("Authorization","Bearer "+capability);
            byte[] bytes=data.toString().getBytes(StandardCharsets.UTF_8);http.setFixedLengthStreamingMode(bytes.length);
            try(OutputStream out=http.getOutputStream()){out.write(bytes);}
            int status=http.getResponseCode();if(status!=200&&status!=201)throw new IOException("HTTP "+status);
            try(InputStream in=http.getInputStream();ByteArrayOutputStream buf=new ByteArrayOutputStream()){
                byte[] chunk=new byte[1024];int n;
                while((n=in.read(chunk))!=-1){if(buf.size()+n>8192)throw new IOException("Response too large");buf.write(chunk,0,n);}
                return new JSONObject(buf.toString("UTF-8"));
            }
        }finally{http.disconnect();}
    }
}
