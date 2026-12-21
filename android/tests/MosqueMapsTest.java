package org.iqamareminder.tirana;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class MosqueMapsTest {
    static final String SIRI="6bf15112-0925-4657-ab9d-785988e8a0dd";
    static final String MEDRESE="04c2bc4a-1fc8-47a8-8f86-0b25989dd43d";
    private static int checks;
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);checks++;}
    private static String decode(String input)throws Exception{return URLDecoder.decode(URI.create(input).getRawQuery(),"UTF-8");}
    public static void main(String[] args)throws Exception {
        Timetable siri=new Timetable(new String(Files.readAllBytes(Paths.get(args[0])),StandardCharsets.UTF_8),
            SIRI,Timetable.ZONE);
        check(siri.name.equals("Siri Kodra"),"matches the reported mosque");
        check(siri.street.equals("Rruga Siri Kodra"),"reads the provider address from its house field");
        check(MosqueMaps.verifiedDirections(SIRI)==null,"never routes to the Siri Kodra directory or cached geocoder pin");
        check(MosqueMaps.verifiedDirections(Timetable.ID)==null,"regional timetable is not a mosque");
        String search=MosqueMaps.searchUrl(siri.name,siri.street,siri.city,siri.country);
        check(search.contains("/maps/search/")&&!search.contains("/dir/"),"unverified result is a search, not directions");
        check(decode(search).equals("api=1&query=Xhamia Siri Kodra, Rruga Siri Kodra, Tirana, Albania"),
            "search targets the named mosque, not the street alone");
        check(MosqueMaps.searchUrl("", "Rruga Siri Kodra","Tirana","Albania")==null,"never opens a street without a mosque name");
        check(decode(MosqueMaps.searchUrl("Xhamia e Medresesë","Rruga e Dibrës","Tiranë","Albania"))
            .contains("Xhamia e Medresesë, Rruga e Dibrës"),"keeps Albanian letters and does not double the category");
        check(decode(MosqueMaps.searchUrl("مسجد النور","","Tripoli","Libya")).contains("query=مسجد النور, Tripoli, Libya"),"keeps Arabic names");
        check(decode(MosqueMaps.verifiedDirections(MEDRESE)).equals("api=1&destination=41.3390246,19.8262937"),
            "known pin yields a directions destination with no device location supplied");
        check(decode(MosqueMaps.savedDestination(" 41.34, 19.82 ")).equals("api=1&destination=41.34,19.82"),
            "a user-entered pin yields exact directions");
        check(MosqueMaps.savedDestination("https://maps.app.goo.gl/mosqueLink123?g_st=ac")
            .equals("https://maps.app.goo.gl/mosqueLink123"),"normal Google Maps shares work without tracking suffix");
        check(MosqueMaps.savedDestination("https://www.google.com/maps/place/Xhamia+e+Medreses%C3%AB/@41.33,19.82,17z")
            .contains("/place/Xhamia"),"full map link remains a link, not its camera viewport");
        check(MosqueMaps.savedDestination("https://maps.google.com/maps?cid=123456")!=null,"older CID links work");
        for(String bad:new String[]{"","0,0","91,20","41,181","NaN,20","@41.34,19.82,17z",
            "https://maps.app.goo.gl.example.org/abcdef","https://maps.app.goo.gl@other.test/abcdefgh",
            "http://maps.app.goo.gl/abcdefgh","https://www.google.com/url?q=example.org","https://www.google.com/maps/place/../../url",
            "https://www.google.com/maps/dir/origin/destination","intent://maps","https://www.google.com/maps?redirect=https://example.org"})
            check(MosqueMaps.savedDestination(bad)==null,"reject a non-destination input: "+bad);
        System.out.println(checks+" mosque directions checks passed.");
    }
}
