package org.iqamareminder.qa;
import android.app.*;
import android.content.*;
import android.os.*;
import android.service.notification.StatusBarNotification;
import android.view.*;
import android.widget.TextView;
import java.lang.reflect.Method;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;

public final class LocaleProbe extends Instrumentation {
    private Bundle options;
    @Override public void onCreate(Bundle args){super.onCreate(args);options=args;start();}
    private boolean contains(View v,String label){
        if(v instanceof TextView&&label.contentEquals(((TextView)v).getText()))return true;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)if(contains(g.getChildAt(i),label))return true;}
        return false;
    }
    private SharedPreferences prefs(){return getTargetContext().getSharedPreferences("iqama",Context.MODE_PRIVATE);}
    private String fixture()throws Exception{
        try(InputStream in=getContext().getAssets().open("timetable.json");ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return out.toString("UTF-8");
        }
    }
    private void seed()throws Exception{
        prefs().edit().putInt("lead",19).putBoolean("pin",true)
            .putString("mosque_id","4d3fbf36-305d-4e61-ab88-8574c004732c")
            .putString("mosque_zone","Europe/Tirane").putLong("fetched",System.currentTimeMillis())
            .putString("table",fixture()).commit();
        if(Build.VERSION.SDK_INT>=33)getTargetContext().getSystemService(LocaleManager.class).setApplicationLocales(LocaleList.forLanguageTags("ar"));
        else prefs().edit().putString("ui_language","ar").commit();
    }
    private void checkLaunch(String title,boolean rtl)throws Exception{
        Context c=getTargetContext();
        Intent intent=new Intent().setClassName(c,"org.iqamareminder.tirana.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Activity a=startActivitySync(intent);
        waitForIdleSync();
        final boolean[] good={false,false};
        runOnMainSync(()->{
            View root=a.findViewById(android.R.id.content);
            good[0]=contains(root,title);
            View actual=((ViewGroup)root).getChildAt(0);
            good[1]=(actual.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL)==rtl;
        });
        if(!good[0]||!good[1]){runOnMainSync(a::finish);throw new AssertionError("Unexpected Activity title/direction for "+title+" "+good[0]+"/"+good[1]);}
        NotificationManager manager=c.getSystemService(NotificationManager.class);
        boolean rendered=false;
        for(StatusBarNotification n:manager.getActiveNotifications()){
            if(n.getId()==230&&title.contentEquals(n.getNotification().extras.getCharSequence(Notification.EXTRA_TITLE,""))){
                View content=n.getNotification().contentView.apply(c,new android.widget.FrameLayout(c));
                if(rtl&&!contains(content,"الأذان"))throw new AssertionError("Arabic compact notification not localized");
                rendered=true;
            }
        }
        sendStatus(0,bundle("Opened "+title+"; RTL="+rtl+"; matching pinned notice="+rendered));
        runOnMainSync(a::finish); waitForIdleSync();
    }
    private Bundle bundle(String s){Bundle b=new Bundle();b.putString("stream",s+"\n");return b;}
    @Override public void onStart(){
        try{
            String m=options.getString("mode","");
            if("seed".equals(m))seed();
            if(prefs().getInt("lead",0)!=19||!prefs().getString("mosque_id","").equals("4d3fbf36-305d-4e61-ab88-8574c004732c"))
                throw new AssertionError("Previously saved lead time or mosque was not retained");
            checkLaunch("الأذان والإقامة",true);
            if("verify".equals(m)){
                Context c=getTargetContext();
                Class<?> l=c.getClassLoader().loadClass("org.iqamareminder.tirana.I18n");
                Method set=l.getDeclaredMethod("set",Context.class,String.class);set.setAccessible(true);
                set.invoke(null,c,"sq");checkLaunch("Ezani dhe ikameti",false);
                set.invoke(null,c,"en");checkLaunch("Adhan & Iqama",false);
                set.invoke(null,c,"ar");checkLaunch("الأذان والإقامة",true);
                set.invoke(null,c,"");checkLaunch("Adhan & Iqama",false);
            }
            finish(Activity.RESULT_OK,bundle("PASS API "+Build.VERSION.SDK_INT+" "+m));
        }catch(Throwable e){finish(Activity.RESULT_CANCELED,bundle("FAIL API "+Build.VERSION.SDK_INT+" "+android.util.Log.getStackTraceString(e))); }
    }
}
