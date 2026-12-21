package org.iqamareminder.tirana;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

/** Replaces the notification only when the target changes, not for every tick. */
public final class PinnedCountdownService extends Service {
    private static volatile PinnedCountdownService current;

    static void applySetting(Context c) {
        if (!ReminderEngine.pinEnabled(c)) { stop(c); return; }
        if (current != null) return;
        try { c.startForegroundService(new Intent(c,PinnedCountdownService.class)); }
        catch (IllegalStateException | SecurityException denied) {
            Log.w("IqamaReminder","Pin service could not start",denied);
        }
    }
    static void stop(Context c) { c.stopService(new Intent(c,PinnedCountdownService.class)); }
    static void updateBoundary(long boundary) {
        PinnedCountdownService service=current;
        if(service == null) return;
        // Render calls are serialized by ReminderEngine; preserve that order even
        // if a timetable sync publishes a new target from a worker thread.
        service.main.post(()->{if(current==service)service.scheduleBoundary(boundary);});
    }

    private final Handler main=new Handler(Looper.getMainLooper());
    private boolean listening;
    private final Runnable rollover=()->ReminderEngine.refreshPin(this);
    private final BroadcastReceiver screen=new BroadcastReceiver() {
        @Override public void onReceive(Context context,Intent intent) {
            if(Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) main.removeCallbacks(rollover);
            else ReminderEngine.refreshPin(PinnedCountdownService.this);
        }
    };

    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        if(!ReminderEngine.pinEnabled(this)) { stopSelf(); return START_NOT_STICKY; }
        current=this;
        try {
            ReminderEngine.startForegroundPin(this);
        } catch (IllegalStateException | SecurityException denied) {
            current=null;
            Log.w("IqamaReminder","Pin service could not enter foreground",denied);
            ReminderEngine.refreshPin(this);
            stopSelf();
            return START_NOT_STICKY;
        }
        if(!listening) {
            IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            if(Build.VERSION.SDK_INT>=33) registerReceiver(screen,filter,Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(screen,filter);
            listening=true;
        }
        return START_STICKY;
    }
    private void scheduleBoundary(long boundary) {
        main.removeCallbacks(rollover);
        if(boundary==Long.MAX_VALUE || !getSystemService(PowerManager.class).isInteractive()) return;
        main.postDelayed(rollover,Math.max(1L,boundary-System.currentTimeMillis()));
    }
    @Override public void onDestroy() {
        if(current==this) current=null;
        main.removeCallbacksAndMessages(null);
        if(listening) unregisterReceiver(screen);
        stopForeground(STOP_FOREGROUND_DETACH);
        if(ReminderEngine.pinEnabled(this)) ReminderEngine.refreshPin(this);
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
