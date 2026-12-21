package org.iqamareminder.tirana;

import android.app.LocaleManager;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.os.LocaleList;
import android.text.BidiFormatter;
import android.text.TextUtils;
import android.view.View;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

final class I18n {
    static final String[] MODES={"","en","ar","sq"};
    private static final String PREF="ui_language";
    private static final String FALLBACK="ui_language_native_fallback";
    private static Context resourceContext;
    private static Locale resourceLocale;

    private static LocaleManager manager(Context c){
        if(Build.VERSION.SDK_INT<33)return null;
        try{return c.getSystemService(LocaleManager.class);}
        catch(RuntimeException e){return null;}
    }
    static String mode(Context c){
        android.content.SharedPreferences prefs=c.getSharedPreferences("iqama",Context.MODE_PRIVATE);
        if(prefs.getBoolean(FALLBACK,false))return prefs.getString(PREF,"");
        LocaleManager lm=manager(c);
        if(lm!=null)try{
            LocaleList list=lm.getApplicationLocales();
            return list!=null&&!list.isEmpty()&&LanguagePolicy.supported(list.get(0))?list.get(0).getLanguage():"";
        }catch(RuntimeException ignored){}
        return prefs.getString(PREF,"");
    }
    static Locale locale(Context c){
        LocaleList system=null;
        LocaleManager lm=manager(c);
        if(lm!=null)try{system=lm.getSystemLocales();}catch(RuntimeException ignored){}
        if(system==null)system=android.content.res.Resources.getSystem().getConfiguration().getLocales();
        Locale[] list=new Locale[system.size()];
        for(int i=0;i<list.length;i++)list[i]=system.get(i);
        return LanguagePolicy.choose(mode(c),list);
    }
    static Context activityContext(Context base){
        // Android 13+ already attaches the app-locale configuration to the Activity.
        // Don't replace that context while the framework is recreating its window.
        if(Build.VERSION.SDK_INT>=33&&!base.getSharedPreferences("iqama",Context.MODE_PRIVATE).getBoolean(FALLBACK,false))return base;
        return localized(base,locale(base));
    }
    private static Context localized(Context c,Locale l){
        Configuration current=c.getResources().getConfiguration();
        LocaleList currentLocales=current.getLocales();
        if(!currentLocales.isEmpty()&&l.equals(currentLocales.get(0)))return c;
        Configuration config=new Configuration(current);
        config.setLocales(new LocaleList(l));
        config.setLayoutDirection(l);
        return c.createConfigurationContext(config);
    }
    private static synchronized Context resources(Context c){
        Locale l=locale(c);
        if(resourceContext==null||!l.equals(resourceLocale)){
            Context app=c.getApplicationContext();
            resourceContext=localized(app==null?c:app,l);
            resourceLocale=l;
        }
        return resourceContext;
    }
    static String text(Context c,int id,Object... args){
        Context r=resources(c);
        return args.length==0?r.getString(id):r.getString(id,args);
    }
    /** Returns true only if the caller must recreate; the platform owns modern recreation. */
    static boolean set(Context c,String mode){
        if(!java.util.Arrays.asList(MODES).contains(mode))return false;
        android.content.SharedPreferences prefs=c.getSharedPreferences("iqama",Context.MODE_PRIVATE);
        LocaleManager lm=manager(c);
        if(lm!=null)try{
            LocaleList wanted=mode.isEmpty()?LocaleList.getEmptyLocaleList():LocaleList.forLanguageTags(mode);
            boolean same=wanted.equals(lm.getApplicationLocales());
            boolean wasFallback=prefs.getBoolean(FALLBACK,false);
            if(!same)lm.setApplicationLocales(wanted);
            prefs.edit().remove(FALLBACK).remove(PREF).apply();
            invalidate();
            return same&&wasFallback;
        }catch(RuntimeException e){
            android.util.Log.w("IqamaReminder","Native locale setting unavailable; using the in-app preference",e);
        }
        prefs.edit().putString(PREF,mode).putBoolean(FALLBACK,Build.VERSION.SDK_INT>=33).apply();
        invalidate();
        return true;
    }
    private static synchronized void invalidate(){resourceContext=null;resourceLocale=null;}
    static boolean rtl(Context c){return TextUtils.getLayoutDirectionFromLocale(locale(c))==View.LAYOUT_DIRECTION_RTL;}
    static String wrapLtr(Context c,String input){return BidiFormatter.getInstance(rtl(c)).unicodeWrap(input);}
    static String date(Context c,LocalDate date){return date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM",locale(c)));}
    static String dateLabel(Context c,LocalDate date,LocalDate today){
        return date.equals(today)?text(c,R.string.today):date.equals(today.plusDays(1))?text(c,R.string.tomorrow):
            date.format(DateTimeFormatter.ofPattern("d MMM",locale(c)));
    }
    static String time(Context c,LocalTime t){return t.format(DateTimeFormatter.ofPattern("h:mm a",locale(c)));}
    static String clock(Context c,Timetable.Event e){return e==null?"—":time(c,e.time);}
    static String prayerClock(Context c,Timetable.Event e,long now){
        if(e==null)return "";
        LocalDate today=Timetable.dateAt(now,e.zone);
        return clock(c,e)+(e.date.equals(today)?"":" · "+dateLabel(c,e.date,today));
    }
    static String prayer(Context c,Timetable.Event e){
        if(e==null)return "";
        if(e.name.equals("Sunrise"))return text(c,R.string.sunrise);
        if(e.name.equals("Sunset"))return text(c,R.string.sunset);
        String label=clip(c,Alerts.clip(e));
        String s=e.name;
        int last=s.lastIndexOf(' ');
        return last>=0&&s.substring(last+1).matches("[0-9]+")?text(c,R.string.numbered_prayer,label,s.substring(last+1)):label;
    }
    static String clip(Context c,String clip){
        int id;
        switch(clip){
            case "dhuhr":id=R.string.dhuhr;break;
            case "asr":id=R.string.asr;break;
            case "maghrib":id=R.string.maghrib;break;
            case "isha":id=R.string.isha;break;
            case "jumuah":id=R.string.jumuah;break;
            default:id=R.string.fajr;
        }
        return text(c,id);
    }
    static String role(Context c,int role){
        switch(role){
            case Alerts.BEFORE_ADHAN:return text(c,R.string.before_adhan);
            case Alerts.AT_ADHAN:return text(c,R.string.at_adhan);
            case Alerts.AT_IQAMA:return text(c,R.string.at_iqama);
            default:return text(c,R.string.before_iqama);
        }
    }
    static String[] adhkar(Context c){
        return new String[]{text(c,R.string.morning),text(c,R.string.evening),text(c,R.string.before_sleep),
            text(c,R.string.after_waking),text(c,R.string.after_prayer),text(c,R.string.day_night)};
    }
}
