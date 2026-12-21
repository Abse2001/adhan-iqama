package org.iqamareminder.tirana;
import java.time.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

public final class LocaleAndMosqueTest {
    static int count;
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);count++;}
    static String read(String path)throws Exception{return new String(Files.readAllBytes(Paths.get(path)),StandardCharsets.UTF_8);}
    public static void main(String[] args)throws Exception {
        Locale ar=Locale.forLanguageTag("ar-LY"),sq=Locale.forLanguageTag("sq-AL"),en=Locale.forLanguageTag("en-US");
        check(LanguagePolicy.choose("",ar,en).equals(ar),"Arabic system locale");
        check(LanguagePolicy.choose("",sq,en).equals(sq),"Albanian system locale");
        check(LanguagePolicy.choose("",Locale.FRANCE).equals(Locale.ENGLISH),"English fallback");
        check(LanguagePolicy.choose("",Locale.FRANCE,sq).equals(sq),"first supported system locale");
        check(LanguagePolicy.choose("en",ar).getLanguage().equals("en"),"manual English override");
        check(LanguagePolicy.choose("ar",sq).getLanguage().equals("ar"),"manual Arabic override");
        check(LanguagePolicy.choose("sq",ar).getLanguage().equals("sq"),"manual Albanian override");
        check(LanguagePolicy.choose("invalid!",ar).equals(ar),"invalid stored value falls back");
        String aId="3b537010-3117-486e-aac4-3fc866aff08c",bId="04c2bc4a-1fc8-47a8-8f86-0b25989dd43d";
        String arRaw=read(args[0]),br=read(args[1]);
        Timetable a=new Timetable(arRaw,aId,Timetable.ZONE),b=new Timetable(br,bId,Timetable.ZONE);
        LocalDate date=LocalDate.of(2026,12,9);
        check(a.on(date).size()>=5&&b.on(date).size()>=5,"both live sources publish Iqama");
        long midnight=date.atStartOfDay(Timetable.ZONE).toInstant().toEpochMilli();
        check(CountdownTargets.at(a,midnight).adhan.mosqueId.equals(aId),"pinned uses first mosque");
        check(CountdownTargets.at(b,midnight).iqama.mosqueId.equals(bId),"pinned uses second mosque");
        check(SolarTimes.at(b,midnight).sunrise.mosqueId.equals(bId),"sunrise stays tied to selected source");
        check(!Alerts.key(a.on(date).get(0),0).equals(Alerts.key(b.on(date).get(0),0)),"different alarm identities");
        for(int role=0;role<4;role++){
            Timetable.Event e=(Alerts.isAdhan(role)?b.adhanOn(date):b.on(date)).get(0);
            check(Alerts.role(Alerts.key(e,role))==role&&Alerts.clip(e).equals("fajr"),"existing sound and alarm roles");
        }
        Timetable remote=new Timetable(arRaw,aId,ZoneId.of("America/New_York"));
        check(remote.on(date).get(0).at-a.on(date).get(0).at==6*3_600_000L,"mosque time zone shifts alarm instant");
        boolean rejects=false;try{new Timetable(arRaw,bId,Timetable.ZONE);}catch(JSONException e){rejects=true;}
        check(rejects,"reject another mosque's source data");
        check(MosqueDirectory.parseLink(MosqueDirectory.screen(aId)).equals(aId),"recognizes a verified timing-screen URL");
        check(MosqueDirectory.parseLink("https://time.my-masjid.com@unknown.example/timingscreen/"+aId)==null,"rejects deceptive hostname");
        check(MosqueDirectory.parseLink("http://time.my-masjid.com/timingscreen/"+aId)==null,"rejects cleartext timing links");
        check(!MosqueDirectory.validPin(41,20)&&!MosqueDirectory.validPin(0,0),"rejects provider placeholder pins");
        MosqueDirectory.Pin pa=MosqueDirectory.knownPin(aId),pb=MosqueDirectory.knownPin(bId);
        check(MosqueDirectory.mapQuery(pa,a.name,a.street,a.city,a.country).equals(pa.coordinates()),"verified map pin is exact");
        check(MosqueDirectory.mapQuery(new MosqueDirectory.Pin(41,20),"Xhamia","undefined","Tirana","Albania").equals("Xhamia, Tirana, Albania"),"invalid pin falls back to public name and address");
        check(MosqueDirectory.mapQuery(null,"Xhamia","Rruga e Dibrës","Tirana","Albania").equals("Xhamia, Rruga e Dibrës, Tirana, Albania"),"map search preserves Albanian characters");
        MosqueDirectory.Mosque ma=new MosqueDirectory.Mosque(MosqueDirectory.model(arRaw).getJSONObject("masjidDetails"));
        MosqueDirectory.Mosque mb=new MosqueDirectory.Mosque(MosqueDirectory.model(br).getJSONObject("masjidDetails"));
        Map<String,MosqueDirectory.Pin> pins=new HashMap<>();pins.put(aId,pa);pins.put(bId,pb);
        List<MosqueDirectory.Mosque> candidates=Arrays.asList(ma,mb);
        check(MosqueDirectory.ranked(pa.lat,pa.lon,Timetable.ZONE,candidates,pins).get(0).mosque.id.equals(aId),"location ranks Artë closest here");
        check(MosqueDirectory.ranked(pb.lat,pb.lon,Timetable.ZONE,candidates,pins).get(0).mosque.id.equals(bId),"movement ranks Medrese closest");
        check(MosqueDirectory.ranked(48.85,2.35,Timetable.ZONE,candidates,pins).isEmpty(),"no misleading long-distance match");
        check(MosqueDirectory.locality("Tiranë").equals(MosqueDirectory.locality("Tirana")),"city variants stay recognized");
        System.out.println(count+" localization, mosque, schedule and map checks passed.");
    }
}
