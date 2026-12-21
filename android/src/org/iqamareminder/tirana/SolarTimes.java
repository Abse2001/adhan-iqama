package org.iqamareminder.tirana;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

final class SolarTimes {
    final Timetable.Event sunrise, sunset;
    private SolarTimes(Timetable.Event sunrise,Timetable.Event sunset) {
        this.sunrise=sunrise;this.sunset=sunset;
    }
    static SolarTimes at(Timetable table,long now) {
        if(table==null)return new SolarTimes(null,null);
        LocalDate today=table.localDate(now);
        return new SolarTimes(table.solarOn(today,true),table.solarOn(today,false));
    }
    static String clock(Timetable.Event event) {
        return event==null?"—":event.time.toString();
    }
    private static final DateTimeFormatter CLOCK_12=DateTimeFormatter.ofPattern("h:mm a",Locale.US);
    static String time12(LocalTime time) { return CLOCK_12.format(time); }
    static String clock12(Timetable.Event event) { return event==null?"—":time12(event.time); }
    static String prayerClock(Timetable.Event event,long now) { return prayerClock(event,now,false); }
    static String prayerClock12(Timetable.Event event,long now) { return prayerClock(event,now,true); }
    private static String prayerClock(Timetable.Event event,long now,boolean twelveHour) {
        if(event==null)return "";
        LocalDate today=Timetable.dateAt(now,event.zone);
        return (twelveHour?clock12(event):clock(event))+(event.date.equals(today)?"":event.date.equals(today.plusDays(1))
            ?" · Tomorrow":" · "+event.date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM",java.util.Locale.ENGLISH)));
    }
}
