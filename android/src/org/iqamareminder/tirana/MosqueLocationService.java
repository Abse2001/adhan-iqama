package org.iqamareminder.tirana;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.*;
import android.os.*;
import java.util.concurrent.*;
import static org.iqamareminder.tirana.ReminderEngine.AutoState.*;

public final class MosqueLocationService extends Service implements LocationListener {
    private static final int ID=243;
    private static final String STOP="stop-mosque-location",CHANNEL="mosque-location";
    private static final ExecutorService LOOKUP=Executors.newSingleThreadExecutor();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private LocationManager locations;
    private Location previous;
    private long checkedAt=-1,observed=-1;
    private Future<?> work;
    private boolean running;
    private final Runnable periodic=new Runnable(){public void run(){
        if(!ReminderEngine.automatic(MosqueLocationService.this)||!hasLocation(MosqueLocationService.this)){stopSelf();return;}
        poll();handler.postDelayed(this,10*60_000L);
    }};
    private final BroadcastReceiver locationState=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){providers();poll();}
    };
    static boolean hasLocation(Context c){
        return c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED
            ||c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;
    }
    static void startIfAllowed(Context c){
        if(ReminderEngine.automatic(c)&&hasLocation(c))
            try{c.startForegroundService(new Intent(c,MosqueLocationService.class));}
            catch(RuntimeException e){ReminderEngine.autoStatus(c,ReminderEngine.generation(c),PAUSED);}
    }
    @Override public IBinder onBind(Intent i){return null;}
    private Notification notification(){
        NotificationManager n=getSystemService(NotificationManager.class);
        n.createNotificationChannel(new NotificationChannel(CHANNEL,I18n.text(this,R.string.auto_mode_title),NotificationManager.IMPORTANCE_LOW));
        Intent stop=new Intent(this,MosqueLocationService.class).setAction(STOP);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(I18n.text(this,R.string.auto_mode_title)).setContentText(I18n.text(this,R.string.auto_mode_body)).setOnlyAlertOnce(true)
            .setOngoing(true).setContentIntent(ReminderEngine.openApp(this)).addAction(new Notification.Action.Builder(null,
            I18n.text(this,R.string.stop_auto),PendingIntent.getService(this,42,stop,PendingIntent.FLAG_IMMUTABLE)).build()).build();
    }
    @Override public void onConfigurationChanged(Configuration config){super.onConfigurationChanged(config);
        if(running)getSystemService(NotificationManager.class).notify(ID,notification());}
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i!=null&&STOP.equals(i.getAction())){ReminderEngine.mode(this,false);stopSelf();return START_NOT_STICKY;}
        if(!ReminderEngine.automatic(this)||!hasLocation(this)){stopSelf();return START_NOT_STICKY;}
        if(!running){
            try{
                if(Build.VERSION.SDK_INT>=29)startForeground(ID,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
                else startForeground(ID,notification());
                locations=getSystemService(LocationManager.class);
                if(Build.VERSION.SDK_INT>=33)registerReceiver(locationState,new IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION),Context.RECEIVER_NOT_EXPORTED);
                else registerReceiver(locationState,new IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION));
                running=true;providers();periodic.run();
            }catch(RuntimeException e){ReminderEngine.autoStatus(this,ReminderEngine.generation(this),PAUSED);stopSelf();}
        }else{
            getSystemService(NotificationManager.class).notify(ID,notification());
            if(observed!=ReminderEngine.generation(this)){checkedAt=-1;poll();}
        }
        return START_NOT_STICKY;
    }
    private void providers(){
        if(locations==null||!hasLocation(this))return;
        locations.removeUpdates(this);
        for(String p:locations.getProviders(true))if(!LocationManager.GPS_PROVIDER.equals(p))
            try{locations.requestLocationUpdates(p,60_000,150,this,Looper.getMainLooper());}catch(RuntimeException ignored){}
    }
    private static boolean fresh(Location l){
        if(l==null)return false;
        long age=SystemClock.elapsedRealtime()-TimeUnit.NANOSECONDS.toMillis(l.getElapsedRealtimeNanos());
        return age>=0&&age<=900_000&&(!l.hasAccuracy()||l.getAccuracy()<=9000);
    }
    @SuppressWarnings("deprecation")
    private void poll(){
        if(locations==null||!hasLocation(this))return;
        try{
            if(Build.VERSION.SDK_INT>=28&&!locations.isLocationEnabled()){
                ReminderEngine.autoStatus(this,ReminderEngine.generation(this),LOCATION_OFF);return;
            }
            Location best=null;
            for(String p:locations.getProviders(true)){
                Location l=locations.getLastKnownLocation(p);
                if(fresh(l)&&(best==null||l.getElapsedRealtimeNanos()>best.getElapsedRealtimeNanos()))best=l;
            }
            if(best!=null){onLocationChanged(best);return;}
            ReminderEngine.autoStatus(this,ReminderEngine.generation(this),WAITING);
            String p=locations.isProviderEnabled(LocationManager.NETWORK_PROVIDER)?LocationManager.NETWORK_PROVIDER:
                (locations.isProviderEnabled(LocationManager.GPS_PROVIDER)&&checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
                    ?LocationManager.GPS_PROVIDER:null);
            if(p!=null&&Build.VERSION.SDK_INT>=30)locations.getCurrentLocation(p,null,getMainExecutor(),this::onLocationChanged);
            else if(p!=null)locations.requestSingleUpdate(p,this,Looper.getMainLooper());
        }catch(RuntimeException ignored){}
    }
    @Override public void onLocationChanged(Location l){
        if(!fresh(l)||!ReminderEngine.automatic(this)||!hasLocation(this))return;
        long now=SystemClock.elapsedRealtime(),gen=ReminderEngine.generation(this);
        if(observed==gen&&checkedAt>=0&&previous!=null){
            double moved=previous.distanceTo(l);
            if((now-checkedAt<180_000&&moved<750)||(now-checkedAt<1_200_000&&moved<150))return;
        }
        if(work!=null&&!work.isDone())return;
        Location here=new Location(l);previous=here;observed=gen;checkedAt=now;
        Context c=getApplicationContext();
        work=LOOKUP.submit(()->{
            try{
                int tries=0;
                for(MosqueDirectory.Nearby n:MosqueDirectory.nearby(c,here)){
                    if(Thread.currentThread().isInterrupted()||!ReminderEngine.automatic(c)||ReminderEngine.generation(c)!=gen||!hasLocation(c))return;
                    Timetable cached=ReminderEngine.cached(c);
                    if(n.mosque.id.equals(ReminderEngine.mosqueId(c))&&ReminderEngine.usable(c,System.currentTimeMillis())
                        &&cached!=null&&!cached.on(cached.localDate(System.currentTimeMillis())).isEmpty()){
                        synchronized(ReminderEngine.class){
                            if(ReminderEngine.automatic(c)&&ReminderEngine.generation(c)==gen){
                                ReminderEngine.prefs(c).edit().putString("mosque_public_pin",n.pin.coordinates()).apply();
                                ReminderEngine.autoStatus(c,gen,NEAREST);
                            }
                        }
                        return;
                    }
                    if(++tries>4)break;
                    try{if(ReminderEngine.select(c,n.mosque.id,n.zone,gen,true,n.pin))return;}catch(Exception ignored){}
                }
                ReminderEngine.autoStatus(c,gen,MISSING);
            }catch(InterruptedException e){Thread.currentThread().interrupt();}
            catch(Exception e){ReminderEngine.autoStatus(c,gen,ERROR);}
        });
    }
    @Override public void onProviderEnabled(String p){poll();}
    @Override public void onProviderDisabled(String p){poll();}
    @Override public void onStatusChanged(String p,int status,Bundle extras){}
    @Override public void onDestroy(){
        handler.removeCallbacks(periodic);
        if(running)unregisterReceiver(locationState);
        if(locations!=null)locations.removeUpdates(this);
        if(work!=null)work.cancel(true);
        stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
    }
}
