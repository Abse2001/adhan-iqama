package org.iqamareminder.qa;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicReference;

// Test-only instrumentation; never included in the user APK.
public final class MosqueMapsProbe extends Instrumentation {
    private static final String SIRI="6bf15112-0925-4657-ab9d-785988e8a0dd";
    private static final String MEDRESE="04c2bc4a-1fc8-47a8-8f86-0b25989dd43d";
    private static final String COORDINATES="41.34, 19.82"; // synthetic saved pin, not Siri Kodra's location
    private Bundle args;
    private final AtomicReference<Uri> opened=new AtomicReference<>();
    @Override public void onCreate(Bundle args){super.onCreate(args);this.args=args;start();}
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private SharedPreferences prefs(){return getTargetContext().getSharedPreferences("iqama",Context.MODE_PRIVATE);}
    private String fixture(String name)throws Exception{
        try(InputStream in=getContext().getAssets().open(name);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[4096];for(int n;(n=in.read(b))!=-1;)out.write(b,0,n);
            return out.toString("UTF-8");
        }
    }
    private void select(String id,String file)throws Exception{
        prefs().edit().putBoolean("pin",false).putBoolean("mosque_auto",false).putString("ui_language","en")
            .putString("mosque_id",id).putString("mosque_zone","Europe/Tirane")
            .putString("mosque_public_pin","41.3347281,19.821772")
            .putLong("fetched",System.currentTimeMillis()).putString("table",fixture(file)).commit();
    }
    private Activity launch(){
        Context c=getTargetContext();
        return startActivitySync(new Intent().setClassName(c,"org.iqamareminder.tirana.MainActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    private AccessibilityNodeInfo find(AccessibilityNodeInfo node,String target,boolean field){
        if(node==null)return null;
        if(field&&"android.widget.EditText".contentEquals(node.getClassName()))return node;
        if(!field&&target.contentEquals(node.getText()==null?"":node.getText()))return node;
        for(int i=0;i<node.getChildCount();i++){
            AccessibilityNodeInfo hit=find(node.getChild(i),target,field);if(hit!=null)return hit;
        }
        return null;
    }
    private AccessibilityNodeInfo waitFor(String label,boolean field){
        for(int i=0;i<35;i++){
            AccessibilityNodeInfo node=find(getUiAutomation().getRootInActiveWindow(),label,field);
            if(node!=null)return node;
            SystemClock.sleep(120);
        }
        throw new AssertionError("Missing UI: "+label);
    }
    private void tap(String label){
        AccessibilityNodeInfo node=waitFor(label,false);
        while(node!=null&&!node.isClickable())node=node.getParent();
        check(node!=null&&node.performAction(AccessibilityNodeInfo.ACTION_CLICK),"Cannot tap "+label);
        waitForIdleSync();
    }
    private void assertUrl(String path,String key,String value){
        Uri actual=opened.getAndSet(null);
        check(actual!=null&&"www.google.com".equals(actual.getHost())&&path.equals(actual.getPath())
            &&value.equals(actual.getQueryParameter(key))&&actual.getQueryParameter("origin")==null,"Unexpected Maps URL: "+actual);
    }
    @Override public void onStart(){
        Bundle report=new Bundle();
        try{
            String mode=args.getString("mode","verify");
            if("seed".equals(mode)){
                select(SIRI,"siri.json");prefs().edit().putInt("lead",19).commit();
            }else{
                check(SIRI.equals(prefs().getString("mosque_id",""))&&prefs().getInt("lead",0)==19,"Existing data was not kept");
                addMonitor(new ActivityMonitor(){
                    @Override public ActivityResult onStartActivity(Intent intent){
                        Uri data=intent.getData();
                        if(Intent.ACTION_VIEW.equals(intent.getAction())&&data!=null){
                            opened.set(data);return new ActivityResult(Activity.RESULT_OK,null);
                        }
                        return null;
                    }
                });
                Activity a=launch();
                tap("Open mosque in Maps");
                waitFor("Search Maps",false);
                check(opened.get()==null,"Must not launch an unverified pin");
                tap("Search Maps");
                assertUrl("/maps/search/","query","Xhamia Siri Kodra, Rruga Siri Kodra, Tirana, Albania");
                tap("Open mosque in Maps");tap("Set map pin");
                Bundle text=new Bundle();text.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,COORDINATES);
                check(waitFor("Map pin field",true).performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,text),"Must accept pasted coordinates");
                tap("Save");
                assertUrl("/maps/dir/","destination","41.34,19.82");
                check(COORDINATES.equals(prefs().getString("map_pin_"+SIRI,"")),"Pin stored under the selected mosque only");
                check(SIRI.equals(prefs().getString("mosque_id",""))&&prefs().getInt("lead",0)==19,"Map edit changed prayer settings");
                runOnMainSync(a::finish);waitForIdleSync();
                Activity b=launch();tap("Open mosque in Maps");
                assertUrl("/maps/dir/","destination","41.34,19.82");
                runOnMainSync(b::finish);waitForIdleSync();
                select(MEDRESE,"medrese.json");
                Activity c=launch();tap("Open mosque in Maps");
                assertUrl("/maps/dir/","destination","41.3390246,19.8262937");
                runOnMainSync(c::finish);
            }
            report.putString("stream","PASS API "+android.os.Build.VERSION.SDK_INT+": "+mode+"\n");finish(Activity.RESULT_OK,report);
        }catch(Throwable e){
            report.putString("stream","FAIL "+android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,report);
        }
    }
}
