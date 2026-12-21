package org.iqamareminder.tirana;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.*;
import android.widget.*;

public final class CountdownOverlay extends Service {
    static final String CHANNEL="iqama-floating-countdown";
    static boolean running;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private LinearLayout bubble;
    private TextView label;
    private Timetable table;
    private CountdownTargets targets;
    private long targetsUntil;
    private long fetched=-1;
    private SolarTimes solar;
    private java.time.LocalDate solarDate;
    private TextView close;
    private java.util.Locale displayLocale;
    private String t(int id){return I18n.text(this,id);}
    private final Runnable tick=new Runnable() { public void run() {
        if(!Settings.canDrawOverlays(CountdownOverlay.this)){stopSelf();return;}
        long now=System.currentTimeMillis();
        java.util.Locale currentLocale=I18n.locale(CountdownOverlay.this);
        if(!currentLocale.equals(displayLocale)){
            displayLocale=currentLocale;
            bubble.setLayoutDirection(I18n.rtl(CountdownOverlay.this)?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
            close.setContentDescription(t(R.string.float_hide));
            getSystemService(NotificationManager.class).notify(232,notification());
        }
        long current=ReminderEngine.fetched(CountdownOverlay.this);
        if(current!=fetched){fetched=current;table=ReminderEngine.cached(CountdownOverlay.this);targets=null;solar=null;}
        boolean usable=table!=null&&ReminderEngine.usable(CountdownOverlay.this,now);
        SpannableStringBuilder text=new SpannableStringBuilder();
        if(targets==null||!usable||now>=targetsUntil) {
            targets=CountdownTargets.at(usable?table:null,now);
            long midnight=ReminderEngine.mosqueDate(CountdownOverlay.this,now).plusDays(1).atStartOfDay(ReminderEngine.mosqueZone(CountdownOverlay.this)).toInstant().toEpochMilli();
            targetsUntil=targets.nextBoundary(now,midnight);
        }
        if(targets.sunrise!=null) appendTarget(text,t(R.string.sunrise),targets.sunrise,now,false);
        else {
            appendTarget(text,t(R.string.adhan),targets.adhan,now,true);
            text.append("\n");
            appendTarget(text,t(R.string.iqama),targets.iqama,now,true);
        }
        java.time.LocalDate today=ReminderEngine.mosqueDate(CountdownOverlay.this,now);
        if(solar==null||!usable||!today.equals(solarDate)){
            solar=SolarTimes.at(usable?table:null,now);
            solarDate=today;
        }
        if(targets.sunrise==null)text.append("\n").append(t(R.string.sunrise)).append("  ").append(I18n.clock(CountdownOverlay.this,solar.sunrise));
        text.append("\n").append(t(R.string.sunset)).append("  ").append(I18n.clock(CountdownOverlay.this,solar.sunset));
        label.setText(text);
        handler.postDelayed(this,1000);
    }};
    private void appendTarget(SpannableStringBuilder text,String title,Timetable.Event event,long now,boolean name) {
        text.append(title).append("  ");
        if(event==null){text.append("—");return;}
        text.append(Timetable.remaining(event.at,now));
        if(name)text.append("  ").append(I18n.prayer(this,event));
        text.append("\n");
        int start=text.length();
        text.append(I18n.prayerClock(this,event,now));
        text.setSpan(new RelativeSizeSpan(0.78f),start,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(0xffc0d6ce),start,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i==null||"stop".equals(i.getAction())||!Settings.canDrawOverlays(this)){stopSelf();return START_NOT_STICKY;}
        if(bubble!=null)return START_NOT_STICKY;
        Notification n=notification();
        try{
            if(Build.VERSION.SDK_INT>=34)startForeground(232,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(232,n);
            show();
            running=true;
            tick.run();
        }catch(RuntimeException e){
            android.util.Log.w("IqamaReminder","Android blocked the floating countdown",e);
            Toast.makeText(this,t(R.string.float_show_error),Toast.LENGTH_SHORT).show();
            stopSelf();
        }
        return START_NOT_STICKY;
    }
    private Notification notification(){
        NotificationChannel ch=new NotificationChannel(CHANNEL,t(R.string.float_title),NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
        PendingIntent stop=PendingIntent.getService(this,7,new Intent(this,CountdownOverlay.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(t(R.string.float_on)).setContentText(t(R.string.float_notify_hint))
            .setContentIntent(ReminderEngine.openApp(this)).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(new Notification.Action.Builder(null,t(R.string.hide),stop).build()).build();
    }
    private void show(){
        wm=getSystemService(WindowManager.class);
        LinearLayout view=new LinearLayout(this);
        view.setGravity(Gravity.CENTER_VERTICAL); view.setPadding(dp(12),dp(6),dp(4),dp(6));
        GradientDrawable bg=new GradientDrawable();bg.setCornerRadius(dp(24));bg.setColor(0xff143f35);
        view.setBackground(bg);view.setElevation(dp(6));
        label=new TextView(this);label.setTextColor(Color.WHITE); label.setTextSize(15);
        label.setMaxWidth(dp(240));
        label.setTypeface(Typeface.create("sans-serif-medium",0));
        view.addView(label,new LinearLayout.LayoutParams(-2,-2));
        close=new TextView(this);close.setText("×");close.setTextColor(Color.WHITE);close.setTextSize(23);
        close.setGravity(Gravity.CENTER);close.setContentDescription(t(R.string.float_hide));
        close.setOnClickListener(v->stopSelf()); view.addView(close,new LinearLayout.LayoutParams(dp(48),dp(48)));
        final WindowManager.LayoutParams p=new WindowManager.LayoutParams(-2,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT);
        p.gravity=Gravity.TOP|Gravity.LEFT;p.x=dp(12);p.y=dp(76);
        label.setOnTouchListener(new View.OnTouchListener(){
            float x,y;int ox,oy;
            @Override public boolean onTouch(View v,android.view.MotionEvent e){
                if(e.getActionMasked()==MotionEvent.ACTION_DOWN){x=e.getRawX();y=e.getRawY();ox=p.x;oy=p.y;return true;}
                if(e.getActionMasked()==MotionEvent.ACTION_MOVE){
                    android.util.DisplayMetrics d=new android.util.DisplayMetrics();wm.getDefaultDisplay().getMetrics(d);
                    p.x=Math.max(0,Math.min(d.widthPixels-view.getWidth(),ox+Math.round(e.getRawX()-x)));
                    p.y=Math.max(0,Math.min(d.heightPixels-view.getHeight(),oy+Math.round(e.getRawY()-y)));
                    if(view.isAttachedToWindow()) wm.updateViewLayout(view,p);
                    return true;
                }
                return true;
            }
        });
        wm.addView(view,p);bubble=view;
    }
    @Override public void onDestroy(){
        handler.removeCallbacks(tick);
        if(bubble!=null&&bubble.isAttachedToWindow())wm.removeView(bubble);
        running=false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
