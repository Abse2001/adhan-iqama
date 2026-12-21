package org.iqamareminder.tirana;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.json.*;
public final class TimetableTest {
    private static int checks;
    private static void expect(boolean b,String why){if(!b)throw new AssertionError(why);checks++;}
    public static void main(String[] files)throws Exception{
        String raw=new String(Files.readAllBytes(Paths.get(files[0])),StandardCharsets.UTF_8);
        Timetable table=new Timetable(raw);
        expect(table.name.equals("Myftinia e Tiranes"),"source identity");
        LocalDate date=LocalDate.of(2026,11,25);
        List<Timetable.Event> wed=table.on(date);
        expect(wed.size()==5,"five congregation prayers");
        JSONObject model=new JSONObject(raw).getJSONObject("model");
        boolean custom=!model.getJSONObject("masjidSettings").optBoolean("standardIqamahCalculation",true);
        expect(wed.get(0).time.equals(custom?LocalTime.of(5,33):LocalTime.of(5,8)),"Fajr Iqama follows display settings");
        expect(wed.get(4).time.equals(custom?LocalTime.of(17,57):LocalTime.of(17,59)),"Isha Iqama follows display settings");
        Timetable.Event isha=wed.get(4);
        expect(Instant.ofEpochMilli(isha.trigger(15)).equals(Instant.parse(custom?"2026-11-25T16:42:00Z":"2026-11-25T16:44:00Z")),"15 minute alert");
        expect(Instant.ofEpochMilli(isha.trigger(20)).equals(Instant.parse(custom?"2026-11-25T16:37:00Z":"2026-11-25T16:39:00Z")),"20 minute alert");
        List<Timetable.Event> fri=table.on(date.plusDays(2));
        expect(fri.stream().anyMatch(e->e.name.equals("Jumu’ah")&&e.time.equals(LocalTime.NOON)),"Friday Jumu’ah replaces only Dhuhr iqama");
        expect(fri.stream().noneMatch(e->e.name.equals("Dhuhr")),"no duplicate midday prayer");
        expect(table.on(LocalDate.of(2027,1,1)).size()==5,"year rollover");
        expect(table.on(LocalDate.of(2028,2,29)).size()==5,"leap day");
        Timetable.Event summer=new Timetable.Event(LocalDate.of(2026,7,3),"test","test",LocalTime.NOON);
        expect(Instant.ofEpochMilli(summer.at).equals(Instant.parse("2026-07-03T10:00:00Z")),"summer timezone");
        expect(Timetable.mosqueDate(Instant.parse("2026-11-25T23:10:00Z").toEpochMilli())
            .equals(LocalDate.of(2026,11,26)),"Tirana day boundary regardless of phone zone");
        JSONObject j=new JSONObject(raw);JSONObject m=j.getJSONObject("model");
        m.getJSONObject("masjidSettings").put("standardIqamahCalculation",true);
        JSONArray days=m.getJSONArray("salahTimings");
        for(int i=0;i<days.length();i++){
            JSONObject row=days.getJSONObject(i);
            if(row.optInt("month")==11&&row.optInt("day")==25)row.getJSONArray("fajr").getJSONObject(0).remove("iqamahTime");
        }
        expect(new Timetable(j.toString()).on(date).stream().noneMatch(e->e.name.equals("Fajr")),"no adhan substitution");
        m.getJSONObject("masjidDetails").put("guidId","wrong");
        boolean rejected=false;
        try{new Timetable(j.toString());}catch(JSONException e){rejected=true;}
        expect(rejected,"reject mismatched source");
        expect(Timetable.readTime("24:00")==null && Timetable.readTime("9:34").equals(LocalTime.of(9,34)),"validate time");
        List<Timetable.Event> adhan=table.adhanOn(date);
        expect(adhan.size()==5&&adhan.get(0).time.equals(LocalTime.of(5,3)),"published adhan is separate from iqama");
        expect(adhan.stream().allMatch(e->e.key.contains("/adhan-")),"separate alarm keys");
        LocalDate fridayDate=date.plusDays(2);
        Timetable.Event fridayStart=table.publishedStart(fridayDate,"zuhr");
        List<Timetable.Event> fridayAdhans=table.adhanOn(fridayDate);
        List<Timetable.Event> middayAdhans=new ArrayList<>();
        for (Timetable.Event event:fridayAdhans) if (event.name.equals("Dhuhr")) middayAdhans.add(event);
        expect(fridayAdhans.size()==5 && middayAdhans.size()==1,"Friday includes exactly one Dhuhr adhan");
        Timetable.Event fridayDhuhr=middayAdhans.get(0);
        expect(fridayStart!=null && fridayDhuhr.at==fridayStart.at,"Friday Dhuhr uses published adhan");
        expect(fridayAdhans.stream().noneMatch(e->e.name.startsWith("Jumu")),"no invented separate Jumu’ah adhan");
        expect(table.next(fridayDhuhr.at-1,true).key.equals(fridayDhuhr.key),"Friday Dhuhr adhan countdown");
        expect(table.next(fridayDhuhr.at,true).name.equals("Asr"),"Friday adhan advances to Asr");
        expect(Alerts.trigger(fridayDhuhr,Alerts.BEFORE_ADHAN,15)==fridayDhuhr.at-15*60_000L,
            "Friday Dhuhr advance alert uses adhan");
        expect(!Alerts.key(fridayDhuhr,Alerts.BEFORE_ADHAN).equals(
            Alerts.key(fri.stream().filter(e->e.name.equals("Jumu’ah")).findFirst().get(),Alerts.BEFORE_IQAMA)),
            "Friday Dhuhr adhan and Jumu’ah iqama have independent alerts");
        expect(table.next(wed.get(0).at-1).name.equals("Fajr"),"advance countdown");
        expect(table.next(wed.get(0).at).name.equals("Dhuhr"),"next iqama at transition");
        expect(table.next(isha.at).date.equals(date.plusDays(1)),"overnight countdown to tomorrow");
        expect(Timetable.remaining(1000,1).equals("00:00:01"),"countdown rounding");
        expect(Timetable.remaining(0,1).equals("00:00:00"),"no negative countdown");
        expect(Timetable.remaining(90061000,0).equals("25:01:01"),"countdown doesn't wrap at 24 hours");
        expect(Adhkar.GROUPS.length==6&&Adhkar.GROUPS[2][9].times==34,"bedtime count");
        for(int g=0;g<Adhkar.GROUPS.length;g++) {
            expect(Adhkar.GROUPS[g].length>0&&!Adhkar.TITLES[g].isEmpty(),"adhkar group title and items");
            for(Adhkar.Entry entry:Adhkar.GROUPS[g])
                expect(entry.times>0&&!entry.ar.isEmpty()&&entry.url.startsWith("https://sunnah.com/"),"adhkar entry");
        }
        Timetable.Event a=adhan.get(0), i=wed.get(0);
        expect(table.next(a.at-1,true).key.equals(a.key),"previous to Fajr adhan");
        expect(table.next(a.at,true).name.equals("Dhuhr"),"adhan independently advances");
        expect(table.next(a.at,false).key.equals(i.key),"iqama stays on Fajr after adhan");
        expect(table.next(i.at,false).name.equals("Dhuhr"),"iqama advances separately");
        expect(table.next(adhan.get(4).at,true).date.equals(date.plusDays(1)),"adhan overnight rollover");
        expect(Alerts.lead(0)==15&&Alerts.lead(121)==15&&Alerts.lead(120)==120,"lead bounds and defaults");
        Timetable.Event fa=new Timetable.Event(date,"adhan-zuhr0","Dhuhr",LocalTime.NOON);
        Timetable.Event fi=new Timetable.Event(date,"zuhr0","Dhuhr",LocalTime.of(12,10));
        long atA=Alerts.trigger(fa,Alerts.BEFORE_ADHAN,15);
        long atI=Alerts.trigger(fi,Alerts.BEFORE_IQAMA,15);
        expect(atI-atA==10*60_000L,"separate alarms ten minutes apart");
        expect(Alerts.trigger(fi,Alerts.BEFORE_IQAMA,25)==atA,"independent leads can produce simultaneous alerts");
        Set<String> keys=new HashSet<>();
        for(int role=0;role<4;role++) {
            Timetable.Event event=Alerts.isAdhan(role)?fa:fi;
            expect(keys.add(Alerts.key(event,role)),"unique PendingIntent data and notification key for role "+role);
            expect(Alerts.role(Alerts.key(event,role))==role,"round trip alert role "+role);
        }
        expect(!Alerts.canDeliver(fa,Alerts.BEFORE_ADHAN,15,atA-60_000),"do not notify too early");
        expect(Alerts.canDeliver(fa,Alerts.BEFORE_ADHAN,15,atA),"adhan reminder eligible");
        expect(Alerts.canDeliver(fi,Alerts.BEFORE_IQAMA,25,atA),"simultaneous iqama reminder eligible");
        expect(!Alerts.canDeliver(fa,Alerts.BEFORE_ADHAN,15,fa.at),"drop missed adhan reminder");
        expect(!Alerts.canDeliver(fi,Alerts.BEFORE_IQAMA,15,fi.at),"drop missed iqama reminder");
        expect(Alerts.clip(fi).equals("dhuhr"),"Dhuhr spoken file");
        expect(Alerts.clip(fri.stream().filter(e->e.name.equals("Jumu’ah")).findFirst().get()).equals("jumuah"),
            "the actual Friday congregation selects the Friday recording");
        expect(table.next(Instant.parse("2026-11-27T10:59:00Z").toEpochMilli(),false).name.equals("Jumu’ah"),
            "Friday iqama countdown uses explicit session");
        LocalDate sd=LocalDate.of(2026,11,26);
        Timetable.Event sunrise=table.solarOn(sd,true);
        Timetable.Event sunset=table.solarOn(sd,false);
        expect(sunrise.time.equals(LocalTime.of(6,34)),"use published Shouruq");
        expect(sunset.time.equals(LocalTime.of(16,21)),"sunset uses Maghrib start, not iqama");
        expect(SolarTimes.clock(SolarTimes.at(table,sunrise.at-1).sunrise).equals("06:34"),"sunrise is a clock time");
        expect(SolarTimes.at(table,sunrise.at).sunrise.key.equals(sunrise.key),"keep today's sunrise after it passes");
        Timetable.Event fajrStart=table.publishedStart(sd,"fajr");
        Timetable.Event fajrIqama=table.on(sd).stream().filter(e->e.name.equals("Fajr")).findFirst().get();
        expect(CountdownTargets.at(table,fajrStart.at-1).adhan.name.equals("Fajr"),"Fajr remains the next adhan before its own time");
        expect(CountdownTargets.at(table,fajrStart.at).sunrise==null,"do not hide Fajr iqama after adhan");
        CountdownTargets waiting=CountdownTargets.at(table,fajrIqama.at-1);
        expect(waiting.iqama.key.equals(fajrIqama.key),"keep the Fajr iqama timer to the exact boundary");
        expect(waiting.nextBoundary(fajrIqama.at-1,Long.MAX_VALUE)==fajrIqama.at,"schedule silent update for Fajr iqama boundary");
        CountdownTargets afterFajr=CountdownTargets.at(table,fajrIqama.at);
        expect(afterFajr.sunrise.key.equals(sunrise.key)&&afterFajr.adhan==null&&afterFajr.iqama==null,"Fajr iqama hands both display slots to sunrise");
        expect(afterFajr.nextBoundary(fajrIqama.at,Long.MAX_VALUE)==sunrise.at,"sleeping pin arms the sunrise boundary");
        expect(CountdownTargets.at(table,sunrise.at-1).sunrise!=null,"sunrise remains visible until its exact published time");
        CountdownTargets afterSunrise=CountdownTargets.at(table,sunrise.at);
        expect(afterSunrise.sunrise==null&&afterSunrise.adhan.name.equals("Dhuhr")&&afterSunrise.iqama.name.equals("Dhuhr"),"sunrise immediately hands back to Dhuhr");
        long friSunrise=table.solarOn(fridayDate,true).at;
        CountdownTargets fridayAfterSunrise=CountdownTargets.at(table,friSunrise);
        expect(fridayAfterSunrise.adhan.name.equals("Dhuhr")&&fridayAfterSunrise.iqama.name.equals("Jumu’ah"),"keep Friday adhan and iqama separate after sunrise");
        expect(CountdownTargets.at(null,fajrIqama.at).hasTarget()==false,"do not invent times with no usable timetable");
        long elapsed=999_000L;
        expect(CountdownTargets.elapsedDeadline(sunrise.at,sunrise.at-1,elapsed)==elapsed+1,"native timer uses elapsed realtime");
        expect(CountdownTargets.elapsedDeadline(sunrise.at,sunrise.at,elapsed)==elapsed,"exact boundary has no remaining time");
        expect(CountdownTargets.elapsedDeadline(sunrise.at,sunrise.at+300_000,elapsed)==elapsed,"never publish an expired base");
        long beforeFajr=fajrStart.at-2000;
        CountdownTargets pair=CountdownTargets.at(table,beforeFajr);
        long adhanBase=CountdownTargets.elapsedDeadline(pair.adhan.at,beforeFajr,elapsed);
        long iqamaBase=CountdownTargets.elapsedDeadline(pair.iqama.at,beforeFajr,elapsed);
        expect(adhanBase==elapsed+2000&&iqamaBase-adhanBase==fajrIqama.at-fajrStart.at,"independent native Fajr deadlines");
        expect(CountdownTargets.elapsedDeadline(pair.adhan.at,beforeFajr+500,elapsed+500)==adhanBase,"new render uses the same native deadline");

        expect(SolarTimes.at(table,sunset.at+60_000).sunset.key.equals(sunset.key),"keep today's sunset after it passes");
        long midnight=sd.plusDays(1).atStartOfDay(Timetable.ZONE).toInstant().toEpochMilli();
        expect(SolarTimes.at(table,midnight).sunrise.date.equals(sd.plusDays(1)),"solar day flips at Tirana midnight");
        Timetable.Event adhanIsha=table.adhanOn(sd).stream().filter(e->e.name.equals("Isha")).findFirst().get();
        Timetable.Event iqamaIsha=table.on(sd).stream().filter(e->e.name.equals("Isha")).findFirst().get();
        expect(!SolarTimes.prayerClock(adhanIsha,sunset.at).equals(SolarTimes.prayerClock(iqamaIsha,sunset.at)),
            "each countdown displays its own scheduled clock time");
        expect(SolarTimes.prayerClock(adhanIsha,sunset.at).equals(adhanIsha.time.toString()),"same-day clock has no day suffix");
        expect(SolarTimes.prayerClock(adhanIsha,midnight-86400_001L).endsWith("Tomorrow"),"label an overnight countdown");
        expect(SolarTimes.prayerClock(null,sunset.at).isEmpty(),"hide an unknown prayer clock");
        expect(SolarTimes.time12(LocalTime.MIDNIGHT).equals("12:00 AM"),"pin renders midnight in AM/PM");
        expect(SolarTimes.time12(LocalTime.NOON).equals("12:00 PM"),"pin renders noon in AM/PM");
        expect(SolarTimes.time12(LocalTime.of(17,46)).equals("5:46 PM"),"pin renders evening in AM/PM");
        expect(SolarTimes.prayerClock12(adhanIsha,sunset.at).endsWith(" PM"),"pinned evening prayer includes PM");
        expect(SolarTimes.prayerClock12(adhanIsha,midnight-86400_001L).endsWith(" PM · Tomorrow"),"keep tomorrow suffix in pin");
        expect(SolarTimes.clock12(sunrise).equals("6:34 AM"),"pin renders sunrise in AM/PM");
        expect(SolarTimes.prayerClock12(null,sunset.at).isEmpty(),"hide missing prayer time in pin");
        expect(Alerts.clip(adhanIsha).equals("isha"),"Adhan clip lookup strips the Adhan event prefix");
        expect(Alerts.clip(table.adhanOn(sd).stream().filter(e->e.name.equals("Dhuhr")).findFirst().get()).equals("dhuhr"),"Dhuhr Adhan uses Dhuhr voice");
        expect(Alerts.clip(iqamaIsha).equals("isha"),"Iqama still uses the corresponding voice");
        JSONObject missing=new JSONObject(raw);
        JSONArray rows=missing.getJSONObject("model").getJSONArray("salahTimings");
        for(int n=0;n<rows.length();n++) {
            JSONObject row=rows.getJSONObject(n);
            if(row.getInt("day")==26&&row.getInt("month")==11){row.remove("shouruq");row.remove("isha");}
        }
        Timetable partial=new Timetable(missing.toString());
        expect(SolarTimes.at(partial,sunset.at).sunrise==null,"do not substitute tomorrow's sunrise for missing data");
        expect(SolarTimes.clock(SolarTimes.at(partial,sunset.at).sunrise).equals("—"),"present missing solar times without guessing");
        expect(SolarTimes.at(partial,sunset.at).sunset.key.equals(sunset.key),"Isha is not needed to show sunset");
        expect(CountdownTargets.at(partial,fajrIqama.at).sunrise==null,"skip a missing sunrise, keep the ordinary prayer timers");
        JSONObject missingIqama=new JSONObject(raw);
        JSONObject missingIqamaModel=missingIqama.getJSONObject("model");
        missingIqamaModel.getJSONObject("masjidSettings").put("standardIqamahCalculation",true);
        JSONArray iqamaRows=missingIqamaModel.getJSONArray("salahTimings");
        for(int n=0;n<iqamaRows.length();n++) {
            JSONObject row=iqamaRows.getJSONObject(n);
            if(row.getInt("day")==26&&row.getInt("month")==11)row.getJSONArray("fajr").getJSONObject(0).remove("iqamahTime");
        }
        Timetable withoutIqama=new Timetable(missingIqama.toString());
        expect(CountdownTargets.at(withoutIqama,fajrStart.at).sunrise.key.equals(sunrise.key),"fall back to the published Fajr adhan if iqama is missing");

        JSONObject modes=new JSONObject(raw);
        JSONObject mm=modes.getJSONObject("model");
        JSONObject settings=mm.getJSONObject("masjidSettings");
        JSONObject offsets=new JSONObject().put("fajr",30).put("zuhr",15).put("asr",10).put("maghrib",5).put("isha",10);
        mm.put("iqamahTimings",offsets);
        settings.put("standardIqamahCalculation",false);
        LocalDate friday=LocalDate.of(2026,11,27);
        Timetable fridayTable=new Timetable(modes.toString());
        Timetable.Event friAdhan=fridayTable.adhanOn(friday).get(0);
        Timetable.Event friIqama=fridayTable.on(friday).get(0);
        expect(friAdhan.time.equals(LocalTime.of(5,5)),"Nov 27 source Fajr Adhan is 05:05");
        expect(friIqama.time.equals(LocalTime.of(5,35)),"Nov 27 display Fajr iqama is 05:35, not raw 05:10");
        expect(fridayTable.next(friAdhan.at,false).key.equals(friIqama.key),"Fajr iqama stays active at adhan");
        expect(fridayTable.next(friIqama.at,false).name.equals("Jumu’ah"),"Fajr iqama rolls to Jumu’ah at 05:35 sharp");
        expect(fridayTable.on(friday).get(3).time.equals(LocalTime.of(16,26)),"Maghrib screen offset is five minutes");
        expect(fridayTable.on(friday).get(4).time.equals(LocalTime.of(17,56)),"Isha screen offset is ten minutes");
        settings.put("showIqamahMinutesasTime",false);
        expect(new Timetable(modes.toString()).on(friday).get(0).time.equals(LocalTime.of(5,35)),
            "displaying the offset as minutes does not change iqama instant");
        offsets.remove("fajr");
        expect(new Timetable(modes.toString()).on(friday).stream().noneMatch(e->e.name.equals("Fajr")),
            "do not reuse conflicting raw values when configured offset is missing");
        settings.put("standardIqamahCalculation",true);
        expect(new Timetable(modes.toString()).on(friday).get(0).time.equals(LocalTime.of(5,10)),
            "standard setting uses the published daily iqama field");
        settings.put("standardIqamahCalculation",false);
        JSONArray mr=mm.getJSONArray("salahTimings");
        for(int n=0;n<mr.length();n++) {
            JSONObject row=mr.getJSONObject(n);
            if(row.optInt("day")==27&&row.optInt("month")==11)
                row.getJSONArray("isha").getJSONObject(0).put("salahTime","23:55");
        }
        Timetable overnight=new Timetable(modes.toString());
        Timetable.Event late=overnight.next(friday.plusDays(1).atStartOfDay(Timetable.ZONE).toInstant().toEpochMilli(),false);
        expect(late.key.equals("2026-11-27/isha0")&&late.date.equals(friday.plusDays(1))&&late.time.equals(LocalTime.of(0,5)),
            "post-midnight offset keeps source-day alarm ID and actual event date");
        System.out.println(checks+" schedule, alert, and adhkar checks passed.");
    }
}
