package org.iqamareminder.tirana;

final class Alerts {
    static final int BEFORE_IQAMA=0, AT_IQAMA=1, AT_ADHAN=2, BEFORE_ADHAN=3;
    static final int DEFAULT_LEAD=15, MAX_LEAD=120;
    static final long WINDOW=2*60_000L;
    static int lead(int value) {
        return value>=1&&value<=MAX_LEAD?value:DEFAULT_LEAD;
    }
    static boolean isAdhan(int role) { return role==AT_ADHAN||role==BEFORE_ADHAN; }
    static boolean isAdvance(int role) { return role==BEFORE_IQAMA||role==BEFORE_ADHAN; }
    static String key(Timetable.Event event,int role) {
        // Keep historical IDs for the three existing alerts so an update cannot re-fire them.
        return event.key+(Timetable.ID.equals(event.mosqueId)?"":"/mosque-"+event.mosqueId)+(role==AT_IQAMA?"/at":role==BEFORE_ADHAN?"/before":"");
    }
    static int role(String key) {
        return key.contains("/adhan-")?(key.endsWith("/before")?BEFORE_ADHAN:AT_ADHAN)
            :key.endsWith("/at")?AT_IQAMA:BEFORE_IQAMA;
    }
    static long trigger(Timetable.Event event,int role,int minutes) {
        return isAdvance(role)?event.trigger(lead(minutes)):event.at;
    }
    static boolean canDeliver(Timetable.Event e,int role,int minutes,long now) {
        return now>=trigger(e,role,minutes)-1000
            && now<(isAdvance(role)?e.at:e.at+WINDOW);
    }
    static String clip(Timetable.Event event) {
        if(event==null)return "fajr";
        String slot=event.key.substring(event.key.indexOf('/')+1);
        if(slot.startsWith("adhan-")) slot=slot.substring("adhan-".length());
        if(slot.startsWith("Jumuah")) return "jumuah";
        if(slot.startsWith("zuhr")) return "dhuhr";
        for(String type:new String[]{"fajr","asr","maghrib","isha"}) if(slot.startsWith(type))return type;
        return "fajr";
    }
}
