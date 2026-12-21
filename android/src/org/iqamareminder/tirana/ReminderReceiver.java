package org.iqamareminder.tirana;
import android.content.*;
public final class ReminderReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if(i.getData()==null || i.getData().getPath()==null || i.getData().getPath().length()<2) return;
        ReminderEngine.fire(c,i.getData().getPath().substring(1));
    }
}
