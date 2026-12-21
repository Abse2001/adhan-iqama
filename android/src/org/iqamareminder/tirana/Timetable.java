package org.iqamareminder.tirana;

import org.json.*;
import java.time.*;
import java.util.*;

final class Timetable {
    static final String ID = "4d3fbf36-305d-4e61-ab88-8574c004732c";
    static final String API = "https://time.my-masjid.com/api/TimingsInfoScreen/GetMasjidMultipleTimings?GuidId=" + ID;
    static final String SCREEN = "https://time.my-masjid.com/timingscreen/" + ID;
    static final ZoneId ZONE = ZoneId.of("Europe/Tirane");
    static final String[] PRAYERS = {"Fajr", "Dhuhr", "Asr", "Maghrib", "Isha"};
    static final String[] FIELDS = {"fajr", "zuhr", "asr", "maghrib", "isha"};
    final String name, mosqueId, city, country, street;
    final double latitude, longitude;
    final ZoneId zone;
    private final Map<MonthDay,JSONObject> days = new HashMap<>();
    private final List<LocalTime> friday;
    private final boolean usePublishedIqamah;
    private final JSONObject iqamahOffsets;
    final String sourceUpdated;

    Timetable(String json) throws JSONException {this(json,ID,ZONE);}
    Timetable(String json,String expectedId,ZoneId zone) throws JSONException {
        this.zone=Objects.requireNonNull(zone);
        this.mosqueId=expectedId;
        JSONObject response = new JSONObject(json);
        if (response.optBoolean("hasError",false)) throw new JSONException("Timetable source error");
        JSONObject model = response.getJSONObject("model");
        JSONObject details = model.getJSONObject("masjidDetails");
        if (!expectedId.equalsIgnoreCase(details.optString("guidId"))||!details.optBoolean("isPublish",true)) throw new JSONException("Unexpected timetable");
        name=details.optString("name",ID.equals(expectedId)?"Myftinia e Tiranes":"").trim();
        city=details.optString("city",ID.equals(expectedId)?"Tirana":"").trim();
        country=details.optString("country",ID.equals(expectedId)?"Albania":"").trim();
        String streetField=details.optString("street").trim();
        street=streetField.isEmpty()||"undefined".equalsIgnoreCase(streetField)||"null".equalsIgnoreCase(streetField)
            ?details.optString("house").trim():streetField;
        latitude=details.optDouble("latitude");
        longitude=details.optDouble("longitude");
        sourceUpdated = model.optString("lastUpdatedAt","");
        JSONArray rows = model.getJSONArray("salahTimings");
        if (rows.length() == 0 || rows.length() > 366) throw new JSONException("Invalid timetable");
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            MonthDay key = MonthDay.of(row.getInt("month"),row.getInt("day"));
            if (days.put(key,row) != null) throw new JSONException("Duplicate timetable date");
        }
        JSONObject settings = model.optJSONObject("masjidSettings");
        // The timing screen uses the per-prayer offset instead of the daily
        // iqamahTime when the mosque disables standard iqama calculation.
        usePublishedIqamah = settings == null || settings.optBoolean("standardIqamahCalculation", true);
        iqamahOffsets = model.optJSONObject("iqamahTimings");
        TreeSet<LocalTime> sessions = new TreeSet<>();
        if (settings != null && settings.optBoolean("showJumahTime", false)) {
            JSONArray published = model.optJSONArray("jumahSalahIqamahTimings");
            if (settings.optBoolean("enableMultipleSalahTimings",false) && published != null) {
                for (int i=0; i<published.length(); i++) {
                    JSONObject session = published.optJSONObject(i);
                    if (session != null) {
                        LocalTime time = readTime(session.optString("iqamahTime"));
                        if (time != null) sessions.add(time);
                    }
                }
            }
            if (sessions.isEmpty()) {
                LocalTime time = readTime(settings.optString("jumahTime"));
                if (time != null) sessions.add(time);
            }
        }
        friday = new ArrayList<>(sessions);
    }
    static LocalTime readTime(String s) {
        if (s == null || !s.matches("(?:[01]?[0-9]|2[0-3]):[0-5][0-9](?::[0-5][0-9])?")) return null;
        String normalized = s.indexOf(':') == 1 ? "0"+s : s;
        return LocalTime.parse(normalized).withSecond(0);
    }
    static final class Event {
        final String key, name;
        final LocalDate date;
        final LocalTime time;
        final long at;
        final ZoneId zone;
        final String mosqueId;
        Event(LocalDate date, String slot, String name, LocalTime time) {
            this(date,date.atTime(time),slot,name,ZONE,ID);
        }
        Event(LocalDate sourceDate, LocalDateTime when, String slot, String name) {
            this(sourceDate,when,slot,name,ZONE,ID);
        }
        Event(LocalDate sourceDate,LocalDateTime when,String slot,String name,ZoneId zone,String mosqueId){
            this.zone=zone;this.mosqueId=mosqueId;
            this.key = sourceDate + "/" + slot;
            this.date = when.toLocalDate();
            this.name = name;
            this.time = when.toLocalTime();
            this.at = when.atZone(zone).toInstant().toEpochMilli();
        }
        long trigger(int minutes) { return at - minutes*60_000L; }
    }
    private Event event(LocalDate date,String slot,String name,LocalTime time){
        return event(date,date.atTime(time),slot,name);
    }
    private Event event(LocalDate date,LocalDateTime time,String slot,String name){
        return new Event(date,time,slot,name,zone,mosqueId);
    }
    List<Event> on(LocalDate date) {
        List<Event> events = new ArrayList<>();
        JSONObject row = days.get(MonthDay.from(date));
        if (row == null) return events;
        int n = friday.size();
        for (int i=0; i<PRAYERS.length; i++) {
            if (i==1 && date.getDayOfWeek()==DayOfWeek.FRIDAY && n>0) {
                for (int j=0; j<n; j++) events.add(event(date,"Jumuah"+j,
                    n==1 ? "Jumu’ah" : "Jumu’ah "+(j+1),friday.get(j)));
                continue;
            }
            JSONArray entries = row.optJSONArray(FIELDS[i]);
            TreeSet<LocalDateTime> times = new TreeSet<>();
            if (entries != null) for (int k=0; k<entries.length(); k++) {
                JSONObject session = entries.optJSONObject(k);
                if (session == null) continue;
                if (usePublishedIqamah) {
                    LocalTime time = readTime(session.optString("iqamahTime"));
                    if (time != null && !time.equals(LocalTime.MIDNIGHT)) times.add(date.atTime(time));
                } else {
                    LocalTime azan = readTime(session.optString("salahTime"));
                    int offset = iqamahOffsets == null ? -1 : iqamahOffsets.optInt(FIELDS[i],-1);
                    if (azan != null && !azan.equals(LocalTime.MIDNIGHT) && offset >= 0 && offset < 1440)
                        times.add(date.atTime(azan).plusMinutes(offset));
                }
            }
            int index=0;
            for (LocalDateTime time:times) {
                String prayer = times.size()==1 ? PRAYERS[i] : PRAYERS[i]+" "+(index+1);
                events.add(event(date,time,FIELDS[i]+index,prayer));
                index++;
            }
        }
        events.sort(Comparator.comparingLong(e->e.at));
        return events;
    }
    List<Event> adhanOn(LocalDate date) {
        List<Event> events = new ArrayList<>();
        JSONObject row = days.get(MonthDay.from(date));
        if (row == null) return events;
        for (int i=0; i<PRAYERS.length; i++) {
            // Friday uses the published Dhuhr adhan; Jumu’ah substitutes only for iqama.
            JSONArray entries = row.optJSONArray(FIELDS[i]);
            if (entries == null) continue;
            TreeSet<LocalTime> times = new TreeSet<>();
            for (int k=0; k<entries.length(); k++) {
                JSONObject entry = entries.optJSONObject(k);
                LocalTime time = entry==null ? null : readTime(entry.optString("salahTime"));
                if (time!=null && !time.equals(LocalTime.MIDNIGHT)) times.add(time);
            }
            int index=0;
            for (LocalTime time:times) events.add(event(date,"adhan-"+FIELDS[i]+index++,PRAYERS[i],time));
        }
        events.sort(Comparator.comparingLong(e->e.at));
        return events;
    }
    Event publishedStart(LocalDate day,String field) {
        JSONObject row=days.get(MonthDay.from(day));
        JSONArray entries=row==null?null:row.optJSONArray(field);
        TreeSet<LocalTime> times=new TreeSet<>();
        if(entries!=null)for(int k=0;k<entries.length();k++){
            JSONObject entry=entries.optJSONObject(k);
            LocalTime time=entry==null?null:readTime(entry.optString("salahTime"));
            if(time!=null&&!time.equals(LocalTime.MIDNIGHT))times.add(time);
        }
        // Multiple distinct published starts are ambiguous as a solar boundary.
        return times.size()==1?event(day,"solar-"+field,field,times.first()):null;
    }
    Event solarOn(LocalDate day,boolean sunrise) {
        Event event=publishedStart(day,sunrise?"shouruq":"maghrib");
        return event==null?null:event(day,sunrise?"sunrise":"sunset",sunrise?"Sunrise":"Sunset",event.time);
    }
    Event next(long now) {
        return next(now, false);
    }
    Event next(long now, boolean adhan) {
        LocalDate today = localDate(now);
        Event next = null;
        for (int d=adhan?0:-1; d<2; d++) {
            LocalDate day=today.plusDays(d);
            for (Event e:adhan?adhanOn(day):on(day))
                if (e.at>now && (next==null || e.at<next.at)) next=e;
        }
        return next;
    }
    static String remaining(long at,long now) {
        long s = Math.max(0,(at-now+999L)/1000L);
        return String.format(Locale.ROOT,"%02d:%02d:%02d",s/3600,s/60%60,s%60);
    }
    LocalDate localDate(long now){return dateAt(now,zone);}
    static LocalDate dateAt(long now,ZoneId zone){return Instant.ofEpochMilli(now).atZone(zone).toLocalDate();}
    static LocalDate mosqueDate(long now){return dateAt(now,ZONE);}
}
