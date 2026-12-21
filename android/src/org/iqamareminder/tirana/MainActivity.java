package org.iqamareminder.tirana;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class MainActivity extends Activity {
    private static final int INK=0xff12352c, GREEN=0xff0e4136, MUTED=0xff526c63, PAPER=0xfff2f5ee,
        WHITE=0xffffffff, LIGHT=0xffe2efd8, LIME=0xffc7e8ac;
    private LinearLayout content;
    private ScrollView scroll;
    private boolean loading;
    private long shownMode=-1;
    private String shownAutoStatus="";
    private static final int LOCATION_REQUEST=17;
    private static final java.util.concurrent.ExecutorService DIRECTORY=java.util.concurrent.Executors.newFixedThreadPool(2);
    @Override protected void attachBaseContext(Context base){super.attachBaseContext(I18n.activityContext(base));}
    private String t(int id,Object... args){return I18n.text(this,id,args);}
    private final TextView[] liveCountdown=new TextView[2];
    private final Timetable.Event[] liveNext=new Timetable.Event[2];
    private long longRenderAt, shownFetch;
    private boolean requestOverlay;
    private boolean backgroundRefresh;
    private String failure="";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable tick=new Runnable(){public void run(){
        long now=System.currentTimeMillis();
        if(now>=longRenderAt||shownFetch!=ReminderEngine.fetched(MainActivity.this)
           ||shownMode!=ReminderEngine.generation(MainActivity.this)
           ||!shownAutoStatus.equals(ReminderEngine.autoStatus(MainActivity.this))||expired(now)) render();
        for(int i=0;i<liveCountdown.length;i++) if(liveCountdown[i]!=null&&liveNext[i]!=null)
            liveCountdown[i].setText(Timetable.remaining(liveNext[i].at,now));
        main.postDelayed(this,1000);
    }};
    private boolean expired(long now) {
        for(Timetable.Event e:liveNext) if(e!=null&&e.at<=now)return true;
        return false;
    }
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        Window win=getWindow();
        win.setStatusBarColor(PAPER);
        win.setNavigationBarColor(PAPER);
        win.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setLayoutDirection(I18n.rtl(this)?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
        scroll.setBackgroundColor(PAPER);
        content=column(20);
        scroll.addView(content);
        if(Build.VERSION.SDK_INT>=35) scroll.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom); return insets;
        });
        setContentView(scroll);
        scroll.requestApplyInsets();
        ReminderEngine.createChannel(this);
        backgroundRefresh=ReminderEngine.queue(this,false);
        if(!ReminderEngine.usable(this,System.currentTimeMillis()) || System.currentTimeMillis()-ReminderEngine.fetched(this)>30*60_000L)
            refresh();
    }
    @Override public void onResume(){
        super.onResume();
        MosqueLocationService.startIfAllowed(this);
        ReminderEngine.createChannel(this);
        PinnedCountdownService.applySetting(this);
        ReminderEngine.rearm(this);
        if(requestOverlay){
            requestOverlay=false;
            if(Settings.canDrawOverlays(this))startFloating();
        }
        longRenderAt=0;main.removeCallbacks(tick);tick.run();
    }
    @Override public void onPause(){main.removeCallbacks(tick);super.onPause();}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable bg(int color,int radius){
        GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d;
    }
    private LinearLayout column(int p){
        LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(p),dp(p),dp(p),dp(p));return l;
    }
    private LinearLayout row(){
        LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);return l;
    }
    private void add(LinearLayout l,View v,int gap){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2); p.topMargin=dp(gap);l.addView(v,p);
    }
    private void half(LinearLayout l,View v,int left){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.setMarginStart(dp(left));l.addView(v,p);
    }
    private TextView txt(String s,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }
    private Button btn(String title,int color,int foreground,Runnable action){
        Button b=new Button(this); b.setAllCaps(false); b.setText(title);b.setTextColor(foreground);b.setTextSize(14);
        b.setMinHeight(dp(48)); b.setPadding(dp(12),dp(10),dp(12),dp(10));b.setBackground(
            new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x330f4235),bg(color,14),null));
        b.setOnClickListener(v->action.run());return b;
    }
    private void rule(LinearLayout l){
        View v=new View(this);v.setBackgroundColor(PAPER);
        l.addView(v,new LinearLayout.LayoutParams(-1,dp(1)));
    }
    private void render(){
        if(content==null || isDestroyed()) return;
        content.removeAllViews();
        long now=System.currentTimeMillis();
        longRenderAt=now+60_000;shownFetch=ReminderEngine.fetched(this);
        shownMode=ReminderEngine.generation(this);shownAutoStatus=ReminderEngine.autoStatus(this);
        boolean fresh=ReminderEngine.usable(this,now);
        Timetable table=ReminderEngine.cached(this);
        LocalDate today=ReminderEngine.mosqueDate(this,now);
        boolean auto=ReminderEngine.automatic(this);
        String mosque=table==null||table.name.isEmpty()?(ReminderEngine.mosqueId(this).equals(Timetable.ID)?"Myftinia e Tiranës":t(R.string.selected_mosque)):table.name;
        add(content,txt(t(R.string.prayer_times)+" · "+t(auto?R.string.automatic:R.string.manual),12,MUTED,true),0);
        add(content,txt(t(R.string.app_name),36,INK,true),4);
        add(content,btn(t(R.string.language),LIGHT,GREEN,this::language),10);
        LinearLayout mosqueCard=column(14);mosqueCard.setBackground(bg(WHITE,18));
        add(mosqueCard,txt(mosque,19,INK,true),0);
        if(auto)add(mosqueCard,txt(MosqueLocationService.hasLocation(this)?shownAutoStatus:t(R.string.permission_off),13,MUTED,false),4);
        add(mosqueCard,btn(t(R.string.change_mosque),LIGHT,GREEN,this::mosqueSettings),7);
        if(table!=null&&!table.mosqueId.equals(Timetable.ID))add(mosqueCard,btn(t(R.string.open_maps),PAPER,INK,()->openMosqueMap(table)),5);
        add(mosqueCard,btn(t(R.string.nearby_maps),PAPER,INK,()->openMap(MosqueMaps.searchUrl(t(R.string.nearby_query)))),5);
        add(content,mosqueCard,12);
        CountdownTargets targets=CountdownTargets.at(fresh?table:null,now);
        liveNext[0]=targets.sunrise!=null?targets.sunrise:targets.adhan;
        liveNext[1]=targets.iqama;
        liveCountdown[1]=null;
        add(content,countdownCard(0,liveNext[0],today,now,targets.sunrise!=null),18);
        if(targets.sunrise==null)add(content,countdownCard(1,liveNext[1],today,now,false),8);
        SolarTimes sun=SolarTimes.at(fresh?table:null,now);
        LinearLayout daylight=column(16);daylight.setBackground(bg(WHITE,18));
        add(daylight,txt(t(R.string.sunrise_sunset),20,INK,true),0);
        solarRow(daylight,sun.sunrise,t(R.string.sunrise));
        rule(daylight);
        solarRow(daylight,sun.sunset,t(R.string.sunset));
        add(content,daylight,8);
        LinearLayout shortcuts=row();
        half(shortcuts,btn(t(R.string.adhkar),LIGHT,GREEN,this::showAdhkar),0);
        half(shortcuts,btn(CountdownOverlay.running?t(R.string.float_hide):t(R.string.float_enable),LIGHT,GREEN,this::toggleFloating),8);
        add(content,shortcuts,10);
        LinearLayout settings=column(16); settings.setBackground(bg(WHITE,18));
        add(settings,txt(t(R.string.reminders),23,INK,true),0);
        add(settings,txt(t(R.string.lead_intro),14,MUTED,false),4);
        leadControl(settings,Alerts.BEFORE_ADHAN,t(R.string.before_adhan),"adhan_before","lead_adhan");
        rule(settings);
        leadControl(settings,Alerts.BEFORE_IQAMA,t(R.string.before_iqama),"enabled","lead");
        if(!ReminderEngine.notifications(this)){
            add(settings,txt(t(R.string.notifications_explain),14,MUTED,false),10);
            add(settings,btn(t(R.string.enable_notifications),LIGHT,GREEN,this::enableNotifications),6);
        } else if(!ReminderEngine.exact(this)){
            add(settings,txt(t(R.string.exact_explain),14,MUTED,false),10);
            add(settings,btn(t(R.string.allow_exact),LIGHT,GREEN,this::enableExact),6);
        }
        toggle(settings,"iqama_at",t(R.string.also_at_iqama),false);
        toggle(settings,"adhan_at",t(R.string.also_at_adhan),false);
        toggle(settings,"pin",t(R.string.pin_both),true);
        add(settings,txt(t(R.string.spoken_explain),13,MUTED,false),8);
        add(settings,btn(t(R.string.sounds),PAPER,INK,this::soundSettings),8);
        LinearLayout tests=row();
        half(tests,btn(t(R.string.test_adhan),PAPER,INK,()->test(Alerts.BEFORE_ADHAN)),0);
        half(tests,btn(t(R.string.test_iqama),PAPER,INK,()->test(Alerts.BEFORE_IQAMA)),8);
        add(settings,tests,6);
        add(settings,btn(t(R.string.test_locked),PAPER,INK,()->{
            if(!ReminderEngine.notifications(this)){enableNotifications();return;}
            if(!ReminderEngine.exact(this)){enableExact();return;}
            ReminderEngine.testAlert(this,Alerts.BEFORE_ADHAN,10_000);
            ReminderEngine.testAlert(this,Alerts.BEFORE_IQAMA,25_000);
            Toast.makeText(this,t(R.string.test_lock_now),Toast.LENGTH_LONG).show();
        }),6);
        add(settings,btn(t(R.string.android_sound),PAPER,INK,()->startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()))),6);
        add(content,settings,14);
        LinearLayout schedule=column(16);schedule.setBackground(bg(WHITE,18));
        add(schedule,txt(I18n.date(this,today),18,INK,true),0);
        if(fresh&&table!=null) {
            for(boolean adhan:new boolean[]{true,false}) {
                add(schedule,txt(adhan?t(R.string.adhan):t(R.string.iqama),12,MUTED,true),12);
                List<Timetable.Event> events=adhan?table.adhanOn(today):table.on(today);
                for(Timetable.Event e:events){
                    rule(schedule);
                    LinearLayout entry=row();entry.setMinimumHeight(dp(34));
                    int fg=e.at>now?INK:MUTED;
                    half(entry,txt(I18n.prayer(this,e),15,fg,false),0);
                    entry.addView(txt(I18n.clock(this,e),16,fg,true));
                    add(schedule,entry,0);
                }
                if(events.isEmpty())add(schedule,txt(t(R.string.no_times_today),14,MUTED,false),4);
            }
        } else add(schedule,txt(t(R.string.no_recent_table),14,MUTED,false),9);
        add(content,schedule,14);
        String syncTime=ReminderEngine.fetched(this)>0?Instant.ofEpochMilli(ReminderEngine.fetched(this))
             .atZone(ReminderEngine.mosqueZone(this)).format(DateTimeFormatter.ofPattern("d MMM, h:mm a",I18n.locale(this))):t(R.string.sync_not_yet);
        add(content,txt((loading?t(R.string.syncing):t(R.string.last_synced,syncTime))+(failure.isEmpty()?"":"\n"+failure),13,MUTED,false),14);
        LinearLayout actions=row();
        Button refresh=btn(t(R.string.refresh),LIGHT,GREEN,this::refresh);refresh.setEnabled(!loading);half(actions,refresh,0);
        half(actions,btn(t(R.string.timing_screen),PAPER,INK,()->startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(MosqueDirectory.screen(ReminderEngine.mosqueId(this)))))),8);
        add(content,actions,8);
        if(!backgroundRefresh) add(content,txt(t(R.string.background_block),13,MUTED,false),8);
        add(content,txt(t(R.string.source_timetable,I18n.wrapLtr(this,ReminderEngine.mosqueZone(this).getId())),12,MUTED,false),8);
        TextView maps=txt(t(R.string.map_credit),12,MUTED,false);
        maps.setOnClickListener(v->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://www.openstreetmap.org/copyright")));}
            catch(ActivityNotFoundException ignored){}});
        add(content,maps,4);
    }
    private void solarRow(LinearLayout card,Timetable.Event event,String title) {
        LinearLayout line=row();
        line.setMinimumHeight(dp(40));
        half(line,txt(title,15,INK,true),0);
        line.addView(txt(event==null?t(R.string.not_published):I18n.clock(this,event),16,MUTED,false));
        add(card,line,2);
    }
    private LinearLayout countdownCard(int slot,Timetable.Event event,LocalDate today,long now,boolean sunrise){
        boolean adhan=slot==0;
        LinearLayout card=column(16);card.setBackground(bg(adhan?GREEN:WHITE,22));
        int ink=adhan?WHITE:INK, label=adhan?LIME:MUTED;
        add(card,txt(sunrise?t(R.string.until_sunrise):adhan?t(R.string.next_adhan):t(R.string.next_iqama),13,label,true),0);
        if(event==null){
            liveCountdown[slot]=null;
            add(card,txt(loading?t(R.string.loading_prayers):t(R.string.no_upcoming),20,ink,true),7);
        } else {
            liveCountdown[slot]=txt(Timetable.remaining(event.at,now),40,ink,true);
            liveCountdown[slot].setTypeface(Typeface.MONOSPACE,Typeface.BOLD);
            liveCountdown[slot].setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            add(card,liveCountdown[slot],4);
            add(card,txt(I18n.prayer(this,event)+"  ·  "+I18n.clock(this,event)+"  ·  "+I18n.dateLabel(this,event.date,today),16,ink,true),4);
        }
        return card;
    }
    private void leadControl(LinearLayout parent,int role,String name,String enableKey,String leadKey){
        toggle(parent,enableKey,name,true);
        int lead=ReminderEngine.lead(this,role);
        boolean enabled=ReminderEngine.enabled(this,role);
        Button minutes=btn(t(R.string.lead_change,lead),LIGHT,GREEN,()->editLead(name,lead,leadKey));
        minutes.setEnabled(enabled);
        minutes.setContentDescription(t(R.string.lead_access,name,lead));
        add(parent,minutes,2);
    }
    private void editLead(String name,int lead,String key){
        LinearLayout panel=column(18);
        EditText input=new EditText(this);input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setSingleLine();input.setText(Integer.toString(lead));input.selectAll();
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(3)});
        input.setContentDescription(t(R.string.lead_minutes));
        add(panel,txt(t(R.string.lead_range),14,MUTED,false),0);
        add(panel,input,6);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(name).setView(panel)
            .setNegativeButton(t(R.string.cancel),null).setPositiveButton(t(R.string.save),null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            int n;
            try{n=Integer.parseInt(input.getText().toString());}catch(NumberFormatException ex){n=0;}
            if(n<1||n>Alerts.MAX_LEAD){input.setError(t(R.string.lead_error));return;}
            ReminderEngine.prefs(this).edit().putInt(key,n).apply();
            ReminderEngine.rearm(this);render();dialog.dismiss();
        });
    }
    private void test(int role){
        if(!ReminderEngine.notifications(this)){enableNotifications();return;}
        ReminderEngine.testAlert(this,role);
        Toast.makeText(this,t(R.string.test_scheduled),Toast.LENGTH_LONG).show();
    }
    private void toggle(LinearLayout parent,String key,String title,boolean defaultValue){
        Switch sw=new Switch(this);
        sw.setText(title);sw.setTextColor(INK);sw.setTextSize(15);sw.setMinHeight(dp(48));
        sw.setChecked(ReminderEngine.prefs(this).getBoolean(key,defaultValue));
        sw.setOnCheckedChangeListener((v,on)->{
            ReminderEngine.prefs(this).edit().putBoolean(key,on).apply();
            if("pin".equals(key)) PinnedCountdownService.applySetting(this);
            ReminderEngine.rearm(this);
            if("enabled".equals(key)||"adhan_before".equals(key))render();
        });
        add(parent,sw,4);
    }
    private android.media.MediaPlayer preview;
    private void soundSettings(){
        LinearLayout list=column(14);
        final AlertDialog[] dialog={null};
        for(int idx=0;idx<PersonalSounds.LABELS.length;idx++){
            final int role=idx;
            Uri selected=PersonalSounds.selected(this,role);
            boolean bundled=PersonalSounds.bundled(this,role);
            add(list,txt(I18n.role(this,role)+" · "+t(selected!=null?R.string.custom_mp3:bundled?R.string.spoken_clips:R.string.default_tone),15,INK,true),10);
            Timetable table=ReminderEngine.cached(this);
            Timetable.Event next=table==null?null:table.next(System.currentTimeMillis(),Alerts.isAdhan(role));
            Uri sound=selected!=null?selected:bundled?PersonalSounds.clipUri(this,Alerts.clip(next)):null;
            LinearLayout actions=row();
            half(actions,btn(t(R.string.choose_mp3),LIGHT,GREEN,()->{dialog[0].dismiss();chooseSound(role);}),0);
            if(sound!=null)half(actions,btn(t(R.string.play),PAPER,INK,()->playSound(sound)),8);
            add(list,actions,4);
            if(selected!=null||Alerts.isAdvance(role)) add(list,btn(
                selected!=null?t(R.string.reset_sound):bundled?t(R.string.use_tone):t(R.string.use_clips),PAPER,INK,()->{
                    android.content.SharedPreferences.Editor edit=ReminderEngine.prefs(this).edit().remove("personal_sound_"+role);
                    if(Alerts.isAdvance(role)) edit.putBoolean(PersonalSounds.bundledKey(role),selected!=null||!bundled);
                    edit.apply();
                    ReminderEngine.createChannel(this);ReminderEngine.rearm(this);
                    dialog[0].dismiss();soundSettings();
                }),4);
        }
        ScrollView page=new ScrollView(this);page.addView(list);
        dialog[0]=new AlertDialog.Builder(this).setTitle(t(R.string.sounds)).setView(page).setPositiveButton(t(R.string.done),null).show();
    }
    private void chooseSound(int role){
        if(Build.VERSION.SDK_INT<29){
            startActivity(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName())
                .putExtra(Settings.EXTRA_CHANNEL_ID,PersonalSounds.channel(this,role)));
            return;
        }
        Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*");
        try{startActivityForResult(pick,600+role);}
        catch(ActivityNotFoundException e){Toast.makeText(this,t(R.string.no_picker),Toast.LENGTH_SHORT).show();}
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code<600||code>=600+PersonalSounds.LABELS.length||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri from=data.getData();int role=code-600;
        Context app=getApplicationContext();
        ReminderEngine.IO.execute(()->{
            String status;
            try{
                Uri copy=PersonalSounds.copy(app,from,role);
                synchronized(ReminderEngine.class){
                    String previousId=PersonalSounds.channel(app,role);
                    ReminderEngine.prefs(app).edit().putString("personal_sound_"+role,copy.toString()).apply();
                    ReminderEngine.createChannel(app);
                    ReminderEngine.rearm(app);
                    app.getSystemService(NotificationManager.class).deleteNotificationChannel(previousId);
                }
                status=t(R.string.sound_saved,I18n.role(this,role));
            }catch(java.io.IOException e){status=e instanceof PersonalSounds.SoundError?t(((PersonalSounds.SoundError)e).label):t(R.string.sound_import_error);}
            catch(RuntimeException e){status=t(R.string.sound_import_error);}
            String message=status;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;
                Toast.makeText(this,message,Toast.LENGTH_LONG).show();
                render();
                if(hasWindowFocus())soundSettings();
            });
        });
    }
    private void playSound(Uri selected){
        stopPreview();
        try{
            preview=android.media.MediaPlayer.create(this,selected);
            if(preview!=null){preview.setOnCompletionListener(mp->{if(mp==preview)stopPreview();});preview.start();}
        }catch(RuntimeException e){stopPreview();}
    }
    private void stopPreview(){if(preview!=null){preview.release();preview=null;}}
    @Override protected void onStop(){stopPreview();super.onStop();}
    private void toggleFloating(){
        if(CountdownOverlay.running){stopService(new Intent(this,CountdownOverlay.class));main.postDelayed(this::render,250);return;}
        if(Settings.canDrawOverlays(this)){startFloating();return;}
        new AlertDialog.Builder(this).setTitle(t(R.string.float_title))
            .setMessage(t(R.string.float_explain))
            .setNegativeButton(t(R.string.not_now),null).setPositiveButton(t(R.string.android_settings),(d,w)->{
                try{
                    requestOverlay=true;
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())));
                }catch(ActivityNotFoundException e){
                    requestOverlay=false;
                    Toast.makeText(this,t(R.string.float_settings_tip),Toast.LENGTH_LONG).show();
                }
            }).show();
    }
    private void startFloating(){
        try{startForegroundService(new Intent(this,CountdownOverlay.class));main.postDelayed(this::render,350);}
        catch(RuntimeException e){Toast.makeText(this,t(R.string.float_blocked),Toast.LENGTH_SHORT).show();}
    }
    private void showAdhkar(){
        String[] groups=I18n.adhkar(this);
        new AlertDialog.Builder(this).setTitle(t(R.string.adhkar)).setItems(groups,(d,i)->{
            ScrollView page=new ScrollView(this);
            LinearLayout col=column(18);page.addView(col);
            long now=System.currentTimeMillis();
            LocalDate date=ReminderEngine.mosqueDate(this,now);
            SharedPreferences counts=getSharedPreferences("adhkar-counts",MODE_PRIVATE);
            String cutoff="adhkar/"+date.minusDays(2);
            SharedPreferences.Editor prune=counts.edit();
            for(String key:counts.getAll().keySet())if(key.compareTo(cutoff)<0)prune.remove(key);
            prune.apply();
            Timetable table=ReminderEngine.usable(this,now)?ReminderEngine.cached(this):null;
            String session="";
            if(i==4&&table!=null){
                Timetable.Event previous=null;
                for(LocalDate day:new LocalDate[]{date.minusDays(1),date})
                    for(Timetable.Event event:table.on(day)) if(event.at<=now) previous=event;
                if(previous!=null)session=previous.key.replace('/','_')+"/";
            }
            String routine="adhkar/"+date+"/"+i+"/"+session;
            ArrayList<Runnable> resets=new ArrayList<>();
            add(col,txt(t(R.string.adhkar_count_hint),13,MUTED,false),0);
            add(col,btn(t(R.string.reset_routine),LIGHT,GREEN,()->new AlertDialog.Builder(this)
                .setMessage(t(R.string.reset_counts))
                .setNegativeButton(t(R.string.cancel),null).setPositiveButton(t(R.string.reset),(di,w)->{for(Runnable reset:resets)reset.run();}).show()),6);
            for(int index=0;index<Adhkar.GROUPS[i].length;index++){
                Adhkar.Entry e=Adhkar.GROUPS[i][index];
                String countKey=routine+index;
                LinearLayout card=column(14);card.setBackground(bg(PAPER,14));
                TextView ar=txt(e.ar,23,INK,false);ar.setGravity(Gravity.RIGHT);ar.setTextDirection(View.TEXT_DIRECTION_RTL);
                add(card,ar,0);
                TextView link=txt(e.source,13,MUTED,false);
                link.setOnClickListener(v->{
                    try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(e.url)));}
                    catch(ActivityNotFoundException ex){Toast.makeText(this,t(R.string.no_browser),Toast.LENGTH_SHORT).show();}
                });
                add(card,link,6);
                int[] count={Math.min(e.times,counts.getInt(countKey,0))};
                Button tap=btn(countLabel(count[0],e.times),LIGHT,GREEN,()->{});
                tap.setEnabled(count[0]<e.times);
                tap.setOnClickListener(v->{
                    count[0]=Math.min(e.times,count[0]+1);
                    counts.edit().putInt(countKey,count[0]).apply();
                    tap.setText(countLabel(count[0],e.times));
                    if(count[0]==e.times)tap.setEnabled(false);
                });
                add(card,tap,8);
                Runnable reset=()->{count[0]=0;counts.edit().remove(countKey).apply();tap.setText(countLabel(0,e.times));tap.setEnabled(true);};
                resets.add(reset);
                add(card,btn(t(R.string.reset),PAPER,MUTED,reset),2);
                add(col,card,10);
            }
            new AlertDialog.Builder(this).setTitle(groups[i]).setView(page)
                .setNeutralButton(t(R.string.other_adhkar),(di,w)->showAdhkar()).setPositiveButton(t(R.string.close),null).show();
        }).setNegativeButton(t(R.string.close),null).show();
    }
    private String countLabel(int count,int total) {
        return t(count==total?R.string.count_done:R.string.count_progress,count,total);
    }
    private void enableNotifications(){
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=android.content.pm.PackageManager.PERMISSION_GRANTED
                && !ReminderEngine.prefs(this).getBoolean("notificationsAttempted",false)){
            ReminderEngine.prefs(this).edit().putBoolean("notificationsAttempted",true).apply();
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},1);return;
        }
        Intent i=new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName());
        startActivity(i);
    }
    private void enableExact(){
        if(Build.VERSION.SDK_INT>=31) try {
            startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+getPackageName())));
        } catch(ActivityNotFoundException e){Toast.makeText(this,t(R.string.alarm_settings_tip),Toast.LENGTH_LONG).show();}
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==LOCATION_REQUEST){
            if(MosqueLocationService.hasLocation(this))activateAutomatic();
            else Toast.makeText(this,t(R.string.loc_denied),Toast.LENGTH_LONG).show();
            return;
        }
        PinnedCountdownService.applySetting(this);
        ReminderEngine.rearm(this);render();
    }
    private void language(){
        String[] labels={t(R.string.device_language),"English","العربية","Shqip"};
        int checked=Arrays.asList(I18n.MODES).indexOf(I18n.mode(this));
        new AlertDialog.Builder(this).setTitle(t(R.string.language)).setSingleChoiceItems(labels,Math.max(0,checked),(d,i)->{
            d.dismiss();
            String next=I18n.MODES[i];
            if(I18n.mode(this).equals(next))return;
            // Finish dismissing the dialog before recreating its host. Rebuild the
            // notifications from the next Activity/LOCALE_CHANGED, never mid-switch.
            main.post(()->{
                if(!isFinishing()&&!isDestroyed()&&I18n.set(this,next))recreate();
            });
        }).setNegativeButton(t(R.string.cancel),null).show();
    }
    private String mapPinKey(Timetable table){return "map_pin_"+table.mosqueId;}
    private void openMosqueMap(Timetable shown){
        // Open the mosque on the button the user saw even if automatic selection just refreshed.
        String manual = MosqueMaps.savedDestination(ReminderEngine.prefs(this).getString(mapPinKey(shown),""));
        String direct = manual!=null ? manual : MosqueMaps.verifiedDirections(shown.mosqueId);
        if(direct!=null){openMap(direct);return;}
        String search=MosqueMaps.searchUrl(shown.name,shown.street,shown.city,shown.country);
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle(shown.name.isEmpty()?t(R.string.selected_mosque):shown.name)
            .setMessage(t(R.string.map_pin_unverified))
            .setPositiveButton(t(R.string.set_map_pin),(d,w)->setMapPin(shown))
            .setNegativeButton(t(R.string.cancel),null);
        if(search!=null)dialog.setNeutralButton(t(R.string.search_maps),(d,w)->openMap(search));
        dialog.show();
    }
    private void setMapPin(Timetable table){
        android.content.SharedPreferences prefs=ReminderEngine.prefs(this);
        String key=mapPinKey(table), old=prefs.getString(key,"");
        LinearLayout panel=column(18);
        add(panel,txt(t(R.string.map_pin_help),15,INK,false),0);
        EditText field=new EditText(this);field.setHint(t(R.string.map_pin_hint));field.setSingleLine(true);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
        field.setTextDirection(View.TEXT_DIRECTION_LTR);field.setText(old);add(panel,field,8);
        AlertDialog.Builder builder=new AlertDialog.Builder(this)
            .setTitle(t(R.string.set_map_pin)+" · "+table.name).setView(panel)
            .setPositiveButton(t(R.string.save),null).setNegativeButton(t(R.string.cancel),null);
        if(!old.isEmpty())builder.setNeutralButton(t(R.string.remove_map_pin),(d,w)->prefs.edit().remove(key).apply());
        AlertDialog dialog=builder.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String raw=field.getText().toString().trim(), link=MosqueMaps.savedDestination(raw);
            if(link==null){field.setError(t(R.string.invalid_map_pin));return;}
            prefs.edit().putString(key,raw).apply();
            dialog.dismiss();openMap(link);
        });
    }
    private void openMap(String url){
        if(url==null)return;
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
        catch(ActivityNotFoundException e){Toast.makeText(this,t(R.string.no_map),Toast.LENGTH_LONG).show();}
    }
    private void mosqueSettings(){
        LinearLayout panel=column(18);
        boolean auto=ReminderEngine.automatic(this);
        AlertDialog d=new AlertDialog.Builder(this).setTitle(t(R.string.mosque_timetable)).setView(panel).setNegativeButton(t(R.string.close),null).create();
        add(panel,txt(t(R.string.automatic),19,INK,true),0);
        add(panel,txt(t(R.string.auto_explain),14,MUTED,false),4);
        add(panel,btn(t(auto?R.string.refresh_auto:R.string.use_location),LIGHT,GREEN,()->{d.dismiss();chooseAuto();}),8);
        if(auto)add(panel,btn(t(R.string.keep_mosque),PAPER,INK,()->{
            d.dismiss();ReminderEngine.mode(this,false);stopService(new Intent(this,MosqueLocationService.class));render();
        }),6);
        rule(panel);
        add(panel,txt(t(R.string.manual),19,INK,true),10);
        add(panel,txt(t(R.string.manual_explain),14,MUTED,false),4);
        add(panel,btn(t(R.string.choose_directory),LIGHT,GREEN,()->{d.dismiss();chooseCountry();}),8);
        add(panel,btn(t(R.string.paste_link),PAPER,INK,()->{d.dismiss();pasteMosque();}),6);
        Timetable active=ReminderEngine.cached(this);
        if(active!=null&&!Timetable.ID.equals(active.mosqueId))
            add(panel,btn(t(R.string.set_map_pin),PAPER,INK,()->{d.dismiss();setMapPin(active);}),6);
        ScrollView scroll=new ScrollView(this);scroll.addView(panel);d.setView(scroll);d.show();
    }
    private void chooseAuto(){
        if(MosqueLocationService.hasLocation(this)){activateAutomatic();return;}
        new AlertDialog.Builder(this).setTitle(t(R.string.loc_title)).setMessage(t(R.string.loc_disclosure))
            .setNegativeButton(t(R.string.not_now),null).setPositiveButton(t(R.string.continue_label),(d,w)->requestPermissions(
                new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION},LOCATION_REQUEST)).show();
    }
    private void activateAutomatic(){
        ReminderEngine.mode(this,true);MosqueLocationService.startIfAllowed(this);render();
    }
    private interface Load<T>{T run()throws Exception;}
    private interface Chosen<T>{void accept(T value);}
    private <T> void loadDirectory(String label,Load<T> work,Chosen<T> onSuccess){
        AlertDialog wait=new AlertDialog.Builder(this).setMessage(label).setNegativeButton(t(R.string.cancel),null).create();
        wait.show();
        DIRECTORY.execute(()->{
            try{
                final T result=work.run();
                runOnUiThread(()->{if(!isDestroyed()&&wait.isShowing()){wait.dismiss();onSuccess.accept(result);}});
            }catch(Exception e){
                runOnUiThread(()->{if(!isDestroyed()&&wait.isShowing()){
                    wait.dismiss();new AlertDialog.Builder(this).setTitle(t(R.string.load_dir_error))
                        .setMessage(t(R.string.unchanged_online)).setPositiveButton(t(R.string.ok),null).show();
                }});
            }
        });
    }
    private <T> void picker(String title,List<T> values,java.util.function.Function<T,String> label,Chosen<T> selected){
        if(values.isEmpty()){
            new AlertDialog.Builder(this).setTitle(title).setMessage(t(R.string.no_listed)).setPositiveButton(t(R.string.ok),null).show();return;
        }
        LinearLayout panel=column(14);
        EditText filter=new EditText(this);filter.setHint(t(R.string.search));filter.setSingleLine(true);
        ListView list=new ListView(this);
        add(panel,filter,0);panel.addView(list,new LinearLayout.LayoutParams(-1,dp(285)));
        ArrayList<T> visible=new ArrayList<>(values);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1);
        list.setAdapter(adapter);
        Runnable apply=()->{
            String query=MosqueDirectory.fold(filter.getText().toString());
            visible.clear();adapter.setNotifyOnChange(false);adapter.clear();
            for(T v:values)if(MosqueDirectory.fold(label.apply(v)).contains(query)){visible.add(v);adapter.add(label.apply(v));}
            adapter.notifyDataSetChanged();
        };
        filter.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence a,int b,int c,int d){}
            public void onTextChanged(CharSequence a,int b,int c,int d){apply.run();}
            public void afterTextChanged(android.text.Editable a){}
        });
        apply.run();
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(title).setView(panel).setNegativeButton(t(R.string.cancel),null).create();
        list.setOnItemClickListener((parent,v,position,id)->{T picked=visible.get(position);dialog.dismiss();selected.accept(picked);});
        dialog.show();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }
    private void chooseCountry(){
        loadDirectory(t(R.string.load_countries),MosqueDirectory::countries,countries->{
            countries.sort(Comparator.comparing((MosqueDirectory.Place p)->!p.name.equals("Albania"))
                .thenComparing(p->countryLabel(p.name),String.CASE_INSENSITIVE_ORDER));
            picker(t(R.string.choose_country),countries,p->countryLabel(p.name),this::chooseCity);
        });
    }
    private String countryLabel(String name){
        String code=MosqueDirectory.countryCode(name);
        return code.isEmpty()?name:new Locale("",code).getDisplayCountry(I18n.locale(this));
    }
    private void chooseCity(MosqueDirectory.Place country){
        loadDirectory(t(R.string.load_cities),()->MosqueDirectory.cities(country.id),cities->{
            Map<String,List<MosqueDirectory.Place>> variants=new LinkedHashMap<>();
            for(MosqueDirectory.Place city:cities)variants.computeIfAbsent(MosqueDirectory.locality(city.name),k->new ArrayList<>()).add(city);
            ArrayList<List<MosqueDirectory.Place>> items=new ArrayList<>(variants.values());
            items.sort(Comparator.comparing((List<MosqueDirectory.Place> list)->!MosqueDirectory.locality(list.get(0).name).equals("tirana"))
                .thenComparing(list->list.get(0).name,String.CASE_INSENSITIVE_ORDER));
            picker(t(R.string.choose_city),items,list->list.get(0).name,group->chooseMosque(country,group));
        });
    }
    private void chooseMosque(MosqueDirectory.Place country,List<MosqueDirectory.Place> cities){
        loadDirectory(t(R.string.load_mosques),()->{
            Map<String,MosqueDirectory.Mosque> r=new LinkedHashMap<>();
            for(MosqueDirectory.Place city:cities)for(MosqueDirectory.Mosque m:MosqueDirectory.mosques(country.id,city.id))r.putIfAbsent(m.id,m);
            ArrayList<MosqueDirectory.Mosque> list=new ArrayList<>(r.values());
            list.sort(Comparator.comparing(m->m.name,String.CASE_INSENSITIVE_ORDER));return list;
        },mosques->picker(t(R.string.choose_mosque),mosques,m->m.name+(m.address.isEmpty()?"":"\n"+m.address),
            m->chooseZone(m.id,m.country.isEmpty()?country.name:m.country,m.pin)));
    }
    private void pasteMosque(){
        LinearLayout panel=column(16);
        EditText input=new EditText(this);input.setSingleLine(true);input.setTextDirection(View.TEXT_DIRECTION_LTR);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("https://time.my-masjid.com/timingscreen/…");add(panel,input,0);
        AlertDialog d=new AlertDialog.Builder(this).setTitle(t(R.string.timing_link)).setView(panel).setNegativeButton(t(R.string.cancel),null)
            .setPositiveButton(t(R.string.look_up),null).show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String id=MosqueDirectory.parseLink(input.getText().toString());
            if(id==null){input.setError(t(R.string.invalid_link));return;}
            d.dismiss();
            loadDirectory(t(R.string.checking_table),()->{
                org.json.JSONObject details=MosqueDirectory.model(MosqueDirectory.fetchTable(id)).getJSONObject("masjidDetails");
                if(!id.equalsIgnoreCase(details.optString("guidId"))||!details.optBoolean("isPublish",true))
                    throw new IllegalArgumentException("Unexpected mosque");
                return new MosqueDirectory.Mosque(details);
            },m->chooseZone(id,m.country,m.pin));
        });
    }
    private void chooseZone(String id,String country,MosqueDirectory.Pin pin){
        String iso=MosqueDirectory.countryCode(country);
        List<ZoneId> zones=MosqueDirectory.zonesFor(iso);
        if(zones.size()==1){selectManual(id,zones.get(0),pin);return;}
        if(id.equals(Timetable.ID)){selectManual(id,Timetable.ZONE,pin);return;}
        if(zones.isEmpty())for(String z:new TreeSet<>(ZoneId.getAvailableZoneIds()))if(z.contains("/"))zones.add(ZoneId.of(z));
        picker(t(R.string.choose_zone),zones,ZoneId::getId,z->selectManual(id,z,pin));
    }
    private void selectManual(String id,ZoneId zone,MosqueDirectory.Pin pin){
        long gen=ReminderEngine.mode(this,false);
        stopService(new Intent(this,MosqueLocationService.class));render();
        AlertDialog progress=new AlertDialog.Builder(this).setMessage(t(R.string.switching))
            .setNegativeButton(t(R.string.cancel),(d,w)->{if(ReminderEngine.generation(this)==gen)ReminderEngine.mode(this,false);}).create();
        progress.setCancelable(false);progress.show();
        DIRECTORY.execute(()->{
            try{
                boolean ok=ReminderEngine.select(getApplicationContext(),id,zone,gen,false,pin);
                runOnUiThread(()->{if(isDestroyed())return;progress.dismiss();render();
                    if(ok)Toast.makeText(this,t(R.string.switched),Toast.LENGTH_SHORT).show();});
            }catch(Exception e){
                runOnUiThread(()->{if(isDestroyed()||!progress.isShowing())return;progress.dismiss();
                    new AlertDialog.Builder(this).setTitle(t(R.string.switch_error)).setMessage(t(R.string.switch_error_body))
                        .setPositiveButton(t(R.string.ok),null).show();});
            }
        });
    }
    private void refresh(){
        if(loading)return;
        loading=true;failure="";render();
        Context app=getApplicationContext();
        ReminderEngine.IO.execute(()->{
            String problem="";
            try{ReminderEngine.sync(app);}
            catch(Exception e){
                ReminderEngine.rearm(app);
                problem=ReminderEngine.usable(app,System.currentTimeMillis())
                    ?t(R.string.refresh_cached):t(R.string.refresh_no_times);
            }
            String result=problem;
            runOnUiThread(()->{loading=false;failure=result;render();});
        });
    }
}
