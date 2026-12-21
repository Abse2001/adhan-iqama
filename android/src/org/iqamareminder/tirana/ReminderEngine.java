package org.iqamareminder.tirana;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.widget.RemoteViews;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

final class ReminderEngine {
    static final ExecutorService IO = Executors.newSingleThreadExecutor();
    static final String PIN = "iqama-countdown";
    static final int PIN_ID = 230;
    
    static final long MAX_AGE = 7*24*60*60_000L;
    static final long HOUR = 60*60_000L;
    private static final int PERIODIC = 7201, ONCE = 7202;
    private static final String PIN_BOUNDARY="pin-boundary", PIN_MINUTE="pin-minute";
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("iqama",Context.MODE_PRIVATE); }
    static int lead(Context c,int role) {
        return Alerts.lead(prefs(c).getInt(Alerts.isAdhan(role)?"lead_adhan":"lead",Alerts.DEFAULT_LEAD));
    }
    static boolean enabled(Context c) { return enabled(c,Alerts.BEFORE_IQAMA); }
    static boolean enabled(Context c,int role) {
        SharedPreferences p=prefs(c);
        switch(role) {
            case Alerts.BEFORE_ADHAN: return p.getBoolean("adhan_before",true);
            case Alerts.AT_ADHAN: return p.getBoolean("adhan_at",false);
            case Alerts.AT_IQAMA: return p.getBoolean("iqama_at",false);
            default: return p.getBoolean("enabled",true);
        }
    }
    static boolean notifications(Context c) {
        NotificationManager n=c.getSystemService(NotificationManager.class);
        return (Build.VERSION.SDK_INT<33 || c.checkSelfPermission("android.permission.POST_NOTIFICATIONS")==PackageManager.PERMISSION_GRANTED)
            && n.areNotificationsEnabled();
    }
    static boolean allowed(Context c,String id) {
        NotificationManager n=c.getSystemService(NotificationManager.class);
        NotificationChannel channel=n.getNotificationChannel(id);
        return notifications(c) && (channel==null || channel.getImportance()!=NotificationManager.IMPORTANCE_NONE);
    }
    static boolean exact(Context c) {
        return Build.VERSION.SDK_INT<31 || c.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }
    static long fetched(Context c) { return prefs(c).getLong("fetched",0); }
    static boolean usable(Context c,long now) {
        long t=fetched(c); return t>0 && t<=now+HOUR && now-t<=MAX_AGE;
    }
    static String mosqueId(Context c){return prefs(c).getString("mosque_id",Timetable.ID);}
    static ZoneId mosqueZone(Context c){
        try{return ZoneId.of(prefs(c).getString("mosque_zone",Timetable.ZONE.getId()));}
        catch(RuntimeException e){return Timetable.ZONE;}
    }
    static LocalDate mosqueDate(Context c,long now){return Timetable.dateAt(now,mosqueZone(c));}
    static boolean automatic(Context c){return prefs(c).getBoolean("mosque_auto",false);}
    static long generation(Context c){return prefs(c).getLong("mosque_generation",0);}
    static synchronized long mode(Context c,boolean auto){
        long gen=generation(c)+1;
        prefs(c).edit().putLong("mosque_generation",gen).putBoolean("mosque_auto",auto).remove("mosque_auto_status_code").apply();
        return gen;
    }
    enum AutoState {
        CHECKING(R.string.auto_checking),NEAREST(R.string.auto_nearest),MISSING(R.string.auto_missing),
        WAITING(R.string.auto_waiting),LOCATION_OFF(R.string.auto_location_off),ERROR(R.string.auto_error),PAUSED(R.string.auto_paused);
        final int label; AutoState(int label){this.label=label;}
    }
    static synchronized void autoStatus(Context c,long gen,AutoState status){
        if(automatic(c)&&generation(c)==gen)prefs(c).edit().putString("mosque_auto_status_code",status.name()).apply();
    }
    static String autoStatus(Context c){
        AutoState a;
        try{a=AutoState.valueOf(prefs(c).getString("mosque_auto_status_code","CHECKING"));}
        catch(RuntimeException e){a=AutoState.CHECKING;}
        return I18n.text(c,a.label);
    }
    static Timetable cached(Context c){
        Map<String,?> p=prefs(c).getAll();
        try{
            String id=(String)p.get("mosque_id"),z=(String)p.get("mosque_zone");
            return new Timetable((String)p.get("table"),id==null?Timetable.ID:id,z==null?Timetable.ZONE:ZoneId.of(z));
        }catch(Exception e){return null;}
    }
    static void sync(Context c)throws Exception{
        String id=mosqueId(c);ZoneId z=mosqueZone(c);
        String raw=MosqueDirectory.fetchTable(id);long now=System.currentTimeMillis();
        Timetable table=validated(raw,id,z,now,false);
        synchronized(ReminderEngine.class){
            if(!id.equals(mosqueId(c))||!z.equals(mosqueZone(c)))return;
            save(c,table,raw,now,null);rearm(c);
        }
    }
    static Timetable validated(String raw,String id,ZoneId zone,long now,boolean requireIqama)throws Exception{
        Timetable table=new Timetable(raw,id,zone);
        LocalDate date=table.localDate(now);
        if(table.adhanOn(date).isEmpty()||(requireIqama&&table.on(date).isEmpty()))throw new IOException("No published schedule");
        return table;
    }
    static boolean select(Context c,String id,ZoneId zone,long gen,boolean auto,MosqueDirectory.Pin pin)throws Exception{
        if(generation(c)!=gen||automatic(c)!=auto)return false;
        String raw=MosqueDirectory.fetchTable(id);long now=System.currentTimeMillis();
        Timetable table=validated(raw,id,zone,now,auto);
        synchronized(ReminderEngine.class){
            if(generation(c)!=gen||automatic(c)!=auto||(auto&&!MosqueLocationService.hasLocation(c)))return false;
            save(c,table,raw,now,pin);if(auto)autoStatus(c,gen,AutoState.NEAREST);
            rearm(c);return true;
        }
    }
    private static void save(Context c,Timetable table,String raw,long now,MosqueDirectory.Pin pin)throws IOException{
        SharedPreferences p=prefs(c);
        SharedPreferences.Editor edit=p.edit().putString("table",raw).putLong("fetched",now)
            .putString("mosque_id",table.mosqueId).putString("mosque_zone",table.zone.getId());
        if(pin!=null)edit.putString("mosque_public_pin",pin.lat+","+pin.lon);
        else if(!table.mosqueId.equals(mosqueId(c)))edit.remove("mosque_public_pin");
        if(!edit.commit())throw new IOException("Could not save timetable");
    }
    static boolean queue(Context c,boolean immediate) {
        try { return scheduleRefresh(c,immediate); }
        catch (IllegalStateException | IllegalArgumentException | SecurityException ex) {
            android.util.Log.w("IqamaReminder","Android refused to schedule background refresh",ex);
            return false;
        }
    }
    private static boolean scheduleRefresh(Context c, boolean immediate) {
        JobScheduler js=c.getSystemService(JobScheduler.class);
        boolean periodic=true;
        ComponentName service=new ComponentName(c,SyncJob.class);
        if(js.getPendingJob(PERIODIC)==null)
            periodic=js.schedule(new JobInfo.Builder(PERIODIC,service).setPeriodic(2*HOUR,20*60_000L)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build()) == JobScheduler.RESULT_SUCCESS;
        if(immediate && js.getPendingJob(ONCE)==null)
            js.schedule(new JobInfo.Builder(ONCE,service).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(30_000L,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build());
        return periodic;
    }
    private static PendingIntent pending(Context c,String key,int flags) {
        Intent i=new Intent(c,ReminderReceiver.class).setAction("org.iqamareminder.ALERT")
            .setData(Uri.parse("iqama://alert/"+key));
        return PendingIntent.getBroadcast(c,0,i,flags|PendingIntent.FLAG_IMMUTABLE);
    }
    static synchronized void rearm(Context c) {
        SharedPreferences p=prefs(c);
        AlarmManager am=c.getSystemService(AlarmManager.class);
        Set<String> prior=new HashSet<>(p.getStringSet("alarms",Collections.emptySet()));
        Set<String> desired=new HashSet<>();
        long now=System.currentTimeMillis();
        Timetable t=usable(c,now)?cached(c):null;
        refreshPin(c,t,now);
        if(t!=null) {
            LocalDate today=t.localDate(now);
            long validUntil=fetched(c)+MAX_AGE;
            for(int role=0;role<PersonalSounds.LABELS.length;role++) {
                if(!enabled(c,role)) continue;
                int minutes=lead(c,role);
                for(int d=Alerts.isAdhan(role)?0:-1;d<7;d++) {
                    LocalDate date=today.plusDays(d);
                    for(Timetable.Event e:Alerts.isAdhan(role)?t.adhanOn(date):t.on(date)) {
                        if(allowed(c,PersonalSounds.channel(c,role,e)))
                            schedule(c,am,desired,Alerts.key(e,role),Alerts.trigger(e,role,minutes),now,validUntil);
                    }
                }
            }
        }
        prior.removeAll(desired);
        for(String key:prior) {
            PendingIntent pi=pending(c,key,PendingIntent.FLAG_NO_CREATE);
            if(pi!=null) { am.cancel(pi); pi.cancel(); }
        }
        SharedPreferences.Editor edit=p.edit().putStringSet("alarms",desired);
        String cutoff=mosqueDate(c,now).minusDays(2).toString();
        for(String key:p.getAll().keySet()) if(key.startsWith("fired/") && key.substring(6).compareTo(cutoff)<0) edit.remove(key);
        edit.apply();
    }
    private static void schedule(Context c, AlarmManager am, Set<String> desired,String key,long at,long now,long until) {
        if(at<=now||at>until||prefs(c).getBoolean("fired/"+key,false))return;
        desired.add(key);
        PendingIntent pi=pending(c,key,PendingIntent.FLAG_UPDATE_CURRENT);
        try {
            if(exact(c)) {
                // An explicit user-facing prayer alarm; bypass per-app idle throttling for
                // Adhan and Iqama that can occur only minutes apart or simultaneously.
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(at,openApp(c)),pi);
            } else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi);
        } catch(SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi);
        }
    }
    private static void channel(Context c,String id,String title,String description,Uri sound) {
        NotificationChannel ch=new NotificationChannel(id,title,sound==null?NotificationManager.IMPORTANCE_LOW:NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription(description);
        ch.setSound(sound,new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
        ch.enableVibration(sound!=null);
        c.getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }
    static synchronized void createChannel(Context c) {
        for(int role=0;role<PersonalSounds.LABELS.length;role++) {
            if(PersonalSounds.bundled(c,role)) {
                for(String clip:PersonalSounds.CLIPS)
                    channel(c,PersonalSounds.clipChannel(role,clip),I18n.role(c,role)+" · "+I18n.clip(c,clip),
                        I18n.text(c,R.string.recorded_speech),PersonalSounds.clipUri(c,clip));
            } else {
                channel(c,PersonalSounds.channel(c,role,null),I18n.role(c,role),
                    I18n.text(c,R.string.channel_sound),PersonalSounds.sound(c,role));
            }
        }
        channel(c,PIN,I18n.text(c,R.string.pin_channel),I18n.text(c,R.string.pin_channel_desc),null);
        if(!prefs(c).getBoolean("retired_synth_channels",false)){
            NotificationManager n=c.getSystemService(NotificationManager.class);
            for(String old:new String[]{"iqama-spoken-v1","iqama-arabic-soon","iqama-arabic-now","adhan-arabic-now"})
                n.deleteNotificationChannel(old);
            prefs(c).edit().putBoolean("retired_synth_channels",true).apply();
        }
    }
    static PendingIntent openApp(Context c) {
        return PendingIntent.getActivity(c,0,new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    private static void notifyUser(Context c,String ch,int id,String title,String body) {
        createChannel(c);
        if(!allowed(c,ch)) return;
        c.getSystemService(NotificationManager.class).notify("prayer",id,
            new Notification.Builder(c,ch).setSmallIcon(R.drawable.ic_notification).setContentTitle(title)
              .setContentText(body).setStyle(new Notification.BigTextStyle().bigText(body))
              .setVisibility(Notification.VISIBILITY_PUBLIC)
              .setCategory(Notification.CATEGORY_REMINDER).setAutoCancel(true).setContentIntent(openApp(c)).build());
    }
    private static void setPinAlarm(Context c,String key,long at,boolean wake) {
        AlarmManager alarms=c.getSystemService(AlarmManager.class);
        if(at==Long.MAX_VALUE) {
            PendingIntent existing=pending(c,key,PendingIntent.FLAG_NO_CREATE);
            if(existing!=null){alarms.cancel(existing);existing.cancel();}
            return;
        }
        PendingIntent pi=pending(c,key,PendingIntent.FLAG_UPDATE_CURRENT);
        int kind=wake?AlarmManager.RTC_WAKEUP:AlarmManager.RTC;
        try {
            if(wake && exact(c)) alarms.setExactAndAllowWhileIdle(kind,at,pi);
            else if(wake) alarms.setAndAllowWhileIdle(kind,at,pi);
            else if(exact(c)) alarms.setExact(kind,at,pi);
            else alarms.set(kind,at,pi);
        } catch(SecurityException e) {
            if(wake) alarms.setAndAllowWhileIdle(kind,at,pi);
            else alarms.set(kind,at,pi);
        }
    }
    static boolean pinEnabled(Context c) {
        return prefs(c).getBoolean("pin",true) && allowed(c,PIN);
    }
    static synchronized void refreshPin(Context c) {
        long now=System.currentTimeMillis();
        refreshPin(c,usable(c,now)?cached(c):null,now);
    }
    static synchronized void startForegroundPin(PinnedCountdownService service) {
        long now=System.currentTimeMillis();
        Timetable table=usable(service,now)?cached(service):null;
        renderPin(service,table,now,service);
    }
    private static void refreshPin(Context c,Timetable table,long now) {
        renderPin(c,table,now,null);
    }
    private static void renderPin(Context c,Timetable table,long now,PinnedCountdownService service) {
        NotificationManager notifications=c.getSystemService(NotificationManager.class);
        if(!pinEnabled(c)){
            notifications.cancel(PIN_ID);
            notifications.cancel("countdown",PIN_ID);
            setPinAlarm(c,PIN_BOUNDARY,Long.MAX_VALUE,true);
            setPinAlarm(c,PIN_MINUTE,Long.MAX_VALUE,false);
            PinnedCountdownService.stop(c);
            return;
        }
        if(notifications.getNotificationChannel(PIN)==null)
            channel(c,PIN,I18n.text(c,R.string.pin_channel),I18n.text(c,R.string.pin_channel_desc),null);
        CountdownTargets targets=CountdownTargets.at(table,now);
        long elapsed=SystemClock.elapsedRealtime();
        SolarTimes sun=SolarTimes.at(table,now);
        Notification notification=new Notification.Builder(c,PIN).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(I18n.text(c,R.string.app_name)).setContentText(table==null?I18n.text(c,R.string.pin_empty):table.name)
            .setShowWhen(false).setStyle(new Notification.DecoratedCustomViewStyle())
            .setCustomContentView(countdownView(c,targets,sun,false,now,elapsed))
            .setCustomBigContentView(countdownView(c,targets,sun,true,now,elapsed))
            .setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openApp(c)).build();
        if(service!=null)service.startForeground(PIN_ID,notification);
        else notifications.notify(PIN_ID,notification);
        // Migrate the tagged notification from versions 1.4.5/1.4.6.
        notifications.cancel("countdown",PIN_ID);
        long boundary=Long.MAX_VALUE;
        if(table!=null){
            long midnight=table.localDate(now).plusDays(1).atStartOfDay(table.zone).toInstant().toEpochMilli();
            long expires=fetched(c)+MAX_AGE+1;
            boundary=targets.nextBoundary(now,Math.min(midnight,expires));
        }
        setPinAlarm(c,PIN_BOUNDARY,boundary,true);
        // Cancel the polling alarm from 1.4.7; Android now renders the individual ticks.
        setPinAlarm(c,PIN_MINUTE,Long.MAX_VALUE,false);
        PinnedCountdownService.updateBoundary(boundary);
    }
    private static RemoteViews countdownView(Context c,CountdownTargets targets,SolarTimes sun,boolean big,long now,long elapsed) {
        boolean rtl=I18n.rtl(c);
        RemoteViews view=new RemoteViews(c.getPackageName(),big
            ?(rtl?R.layout.notification_dual_expanded_rtl:R.layout.notification_dual_expanded)
            :(rtl?R.layout.notification_dual_rtl:R.layout.notification_dual));
        boolean sunrise=targets.sunrise!=null;
        view.setViewVisibility(R.id.pin_iqama_group,sunrise?android.view.View.GONE:android.view.View.VISIBLE);
        countdownLine(c,view,R.id.pin_adhan_title,R.id.pin_adhan,R.id.pin_adhan_time,
            sunrise?targets.sunrise:targets.adhan,sunrise?R.string.sunrise:R.string.adhan,now,elapsed);
        if(!sunrise)countdownLine(c,view,R.id.pin_iqama_title,R.id.pin_iqama,R.id.pin_iqama_time,targets.iqama,R.string.iqama,now,elapsed);
        if(big) {
            view.setTextViewText(R.id.pin_sunrise_title,I18n.text(c,R.string.sunrise));
            view.setTextViewText(R.id.pin_sunset_title,I18n.text(c,R.string.sunset));
            view.setTextViewText(R.id.pin_sunrise,I18n.clock(c,sun.sunrise));
            view.setTextViewText(R.id.pin_sunset,I18n.clock(c,sun.sunset));
        }
        return view;
    }
    private static void countdownLine(Context c,RemoteViews v,int title,int clock,int time,Timetable.Event e,int type,long now,long elapsed) {
        boolean available=e!=null&&e.at>now;
        String label=I18n.text(c,type);
        v.setTextViewText(title,available&&type!=R.string.sunrise?label+" · "+I18n.prayer(c,e):label);
        v.setTextViewText(time,available?I18n.prayerClock(c,e,now):"");
        v.setViewVisibility(time,available?android.view.View.VISIBLE:android.view.View.GONE);
        // Use the monotonic time base Android's notification shade owns. This
        // keeps the digits moving even when this app's process isn't scheduled.
        v.setChronometerCountDown(clock,true);
        v.setChronometer(clock,available?CountdownTargets.elapsedDeadline(e.at,now,elapsed):elapsed,null,available);
        if(!available)v.setTextViewText(clock,"—");
    }
    static void testAlert(Context c,int role) { testAlert(c,role,10_000); }
    static void testAlert(Context c,int role,long delay) {
        long now=System.currentTimeMillis();
        schedule(c,c.getSystemService(AlarmManager.class),new HashSet<>(),"test-"+role,now+delay,now,now+delay+10_000);
    }
    static synchronized void fire(Context c,String key) {
        if(key.startsWith("test-")||"test".equals(key)){
            int role="test-3".equals(key)?Alerts.BEFORE_ADHAN:Alerts.BEFORE_IQAMA;
            long now=System.currentTimeMillis();
            Timetable t=usable(c,now)?cached(c):null;
            Timetable.Event next=t==null?null:t.next(now,Alerts.isAdhan(role));
            notifyUser(c,PersonalSounds.channel(c,role,next),42+role,
                I18n.text(c,R.string.test_title,I18n.role(c,role)),I18n.text(c,R.string.test_body));
            return;
        }
        if(PIN_BOUNDARY.equals(key)||PIN_MINUTE.equals(key)||key.endsWith("/pin")) {
            long now=System.currentTimeMillis();
            refreshPin(c,usable(c,now)?cached(c):null,now);
            return;
        }
        long now=System.currentTimeMillis();
        SharedPreferences p=prefs(c);
        int role=Alerts.role(key);
        if(!enabled(c,role)||!usable(c,now)||p.getBoolean("fired/"+key,false)) return;
        Timetable t=cached(c);
        if(t==null) return;
        LocalDate day;
        try { day=LocalDate.parse(key.substring(0,key.indexOf('/'))); } catch(Exception e) { return; }
        for(Timetable.Event e:Alerts.isAdhan(role)?t.adhanOn(day):t.on(day)) {
            if(!Alerts.key(e,role).equals(key)||!Alerts.canDeliver(e,role,lead(c,role),now)) continue;
            String ch=PersonalSounds.channel(c,role,e);
            if(!allowed(c,ch)) continue;
            boolean adhan=Alerts.isAdhan(role);
            String details=I18n.prayer(c,e)+" · "+I18n.clock(c,e)+" · "+t.name;
            if(Alerts.isAdvance(role)){
                long left=(e.at-now+59_999)/60_000;
                notifyUser(c,ch,key.hashCode(),I18n.text(c,adhan?R.string.adhan_in:R.string.iqama_in,left),details);
            } else {
                notifyUser(c,ch,key.hashCode(),I18n.text(c,adhan?R.string.adhan_now:R.string.iqama_now),details);
            }
            p.edit().putBoolean("fired/"+key,true).apply();
            // Also refresh both clocks when a real alert wakes a sleeping phone.
            refreshPin(c,t,now);
            break;
        }
    }
}
