package org.iqamareminder.tirana;

import android.content.*;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.Settings;
import java.io.*;

final class PersonalSounds {
    static final String[] LABELS={"Before iqama","At iqama","At adhan","Before adhan"};
    static final class SoundError extends IOException {final int label; SoundError(int label){this.label=label;}}
    static final int MAX_BYTES=4*1024*1024;
    static Uri selected(Context c,int role) {
        String value=ReminderEngine.prefs(c).getString("personal_sound_"+role,null);
        return value==null?null:Uri.parse(value);
    }
    static final String[] CLIPS={"fajr","dhuhr","asr","maghrib","isha","jumuah"};
    static String bundledKey(int role) {
        return role==Alerts.BEFORE_IQAMA?"bundled_iqama":"bundled_adhan";
    }
    static boolean bundled(Context c,int role) {
        return Alerts.isAdvance(role)&&ReminderEngine.prefs(c).getBoolean(bundledKey(role),true)&&selected(c,role)==null;
    }
    static String clipName(String clip) {return Character.toUpperCase(clip.charAt(0))+clip.substring(1);}
    static String clipChannel(int role,String clip) {
        return (role==Alerts.BEFORE_ADHAN?"prayer-spoken-adhan-v1-":"prayer-spoken-iqama-v2-")+clip;
    }
    static Uri clipUri(Context c,String clip) {
        return Uri.parse("android.resource://"+c.getPackageName()+"/raw/reminder_"+clip);
    }
    static String channel(Context c,int role) {return channel(c,role,null);}
    static String channel(Context c,int role,Timetable.Event e) {
        Uri sound=selected(c,role);
        if(bundled(c,role)) return clipChannel(role,Alerts.clip(e));
        return "prayer-personal-"+role+(sound==null?"-standard":"-"+sound.getLastPathSegment());
    }
    static Uri sound(Context c,int role) {
        Uri uri=selected(c,role);
        return uri!=null?uri:Settings.System.DEFAULT_NOTIFICATION_URI;
    }
    static Uri copy(Context c,Uri from,int role) throws IOException {
        if(Build.VERSION.SDK_INT<29||role<0||role>=LABELS.length)throw new SoundError(R.string.sound_android_version);
        ContentResolver r=c.getContentResolver();
        ContentValues values=new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,I18n.text(c,R.string.app_name)+" - "+I18n.role(c,role)+".mp3");
        values.put(MediaStore.MediaColumns.MIME_TYPE,"audio/mpeg");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_NOTIFICATIONS+"/Iqama Reminder");
        values.put(MediaStore.MediaColumns.IS_PENDING,1);
        values.put(MediaStore.Audio.AudioColumns.IS_NOTIFICATION,1);
        Uri dest=r.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),values);
        if(dest==null)throw new SoundError(R.string.sound_save_error);
        boolean complete=false;
        try {
            int count=0;
            try(InputStream in=r.openInputStream(from); OutputStream out=r.openOutputStream(dest,"w")) {
                if(in==null||out==null)throw new SoundError(R.string.sound_open_error);
                byte[] bytes=new byte[8192];
                int n;
                while((n=in.read(bytes))!=-1) {
                    count+=n;
                    if(count>MAX_BYTES)throw new SoundError(R.string.sound_size_error);
                    out.write(bytes,0,n);
                }
            }
            MediaMetadataRetriever reader=new MediaMetadataRetriever();
            try {
                reader.setDataSource(c,dest);
                long ms=Long.parseLong(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                if(!"yes".equals(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))||ms<=0||ms>30_000)
                    throw new SoundError(R.string.sound_duration_error);
            } catch(RuntimeException e){throw new SoundError(R.string.sound_format_error);}
            finally{reader.release();}
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING,0);
            if(r.update(dest,values,null,null)<1)throw new SoundError(R.string.sound_save_error);
            complete=true;
            return dest;
        } finally {
            if(!complete)try{r.delete(dest,null,null);}catch(RuntimeException ignored){}
        }
    }
}
