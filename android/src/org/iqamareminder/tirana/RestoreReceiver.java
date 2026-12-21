package org.iqamareminder.tirana;
import android.content.*;
public final class RestoreReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i) {
        if(Intent.ACTION_LOCALE_CHANGED.equals(i.getAction())){
            ReminderEngine.createChannel(c);ReminderEngine.refreshPin(c);return;
        }
        if(Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction()))
            PinnedCountdownService.applySetting(c);
        ReminderEngine.rearm(c);
        ReminderEngine.queue(c,true);
    }
}
