package org.iqamareminder.tirana;

import android.content.Context;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.*;

final class MosqueDirectory {
    private static final String HOST="https://time.my-masjid.com";
    private static final String GUID="[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}";
    private static final ExecutorService GEO=Executors.newFixedThreadPool(4);
    private static final Map<String,Cache> RESPONSES=new ConcurrentHashMap<>();
    private static final Map<String,Pin> GEOCODED=new ConcurrentHashMap<>();
    private static final class Cache {
        final long expires=System.currentTimeMillis()+86_400_000;
        final JSONArray rows;
        Cache(JSONArray a){rows=a;}
    }
    static final class Place {
        final int id; final String name;
        Place(int id,String name){this.id=id;this.name=name;}
    }
    static final class Pin {
        final double lat,lon;
        Pin(double lat,double lon){this.lat=lat;this.lon=lon;}
        String coordinates(){return lat+","+lon;}
    }
    static final class Mosque {
        final String id,name,address,city,country;
        final Pin pin;
        Mosque(JSONObject o){
            id=o.optString("guidId").toLowerCase(Locale.ROOT);
            name=o.optString("name").trim();address=o.optString("address");
            city=o.optString("city");country=o.optString("country");
            Pin known=knownPin(id);
            double lat=o.optDouble("latitude"),lon=o.optDouble("longitude");
            pin=known!=null?known:validPin(lat,lon)?new Pin(lat,lon):null;
        }
    }
    static final class Nearby {
        final Mosque mosque; final ZoneId zone; final Pin pin; final double meters;
        Nearby(Mosque m,ZoneId z,Pin p,double d){mosque=m;zone=z;pin=p;meters=d;}
    }
    static boolean validId(String id){return id!=null&&id.matches(GUID);}
    static String screen(String id){return HOST+"/timingscreen/"+(validId(id)?id:Timetable.ID);}
    static String parseLink(String raw){
        try{
            URI u=URI.create(raw.trim());
            if(!"https".equalsIgnoreCase(u.getScheme())||!"time.my-masjid.com".equalsIgnoreCase(u.getHost())
                ||u.getUserInfo()!=null||(u.getPort()!=-1&&u.getPort()!=443))return null;
            String p=u.getPath();
            return p!=null&&p.toLowerCase(Locale.ROOT).matches("/timingscreen/"+GUID+"/?")
                ?p.split("/")[2].toLowerCase(Locale.ROOT):null;
        }catch(IllegalArgumentException e){return null;}
    }
    static String mapQuery(Pin p,String name,String street,String city,String country){
        if(p!=null&&validPin(p.lat,p.lon))return p.coordinates();
        StringJoiner search=new StringJoiner(", ");
        for(String v:new String[]{name,street,city,country})
            if(v!=null&&!v.trim().isEmpty()&&!"undefined".equalsIgnoreCase(v.trim())&&!"null".equalsIgnoreCase(v.trim()))
                search.add(v.trim());
        return search.toString();
    }
    static String fetchTable(String id)throws Exception{
        if(!validId(id))throw new IOException("Invalid mosque ID");
        return fetch("/api/TimingsInfoScreen/GetMasjidMultipleTimings?GuidId="+id,2_000_000);
    }
    static JSONObject model(String raw)throws JSONException{
        JSONObject o=new JSONObject(raw);
        if(o.optBoolean("hasError",false))throw new JSONException("My Masjid did not return data");
        return o.getJSONObject("model");
    }
    private static String fetch(String path,int max)throws IOException {
        HttpURLConnection c=(HttpURLConnection)URI.create(HOST+path).toURL().openConnection();
        c.setConnectTimeout(7000);c.setReadTimeout(9000);c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Accept","application/json");
        try{
            if(c.getResponseCode()!=200)throw new IOException("My Masjid is unavailable");
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[8192];int n;
                while((n=in.read(b))!=-1){if(out.size()+n>max)throw new IOException("Response too large");out.write(b,0,n);}
                return new String(out.toByteArray(),StandardCharsets.UTF_8);
            }
        }finally{c.disconnect();}
    }
    private static JSONArray rows(String path)throws Exception{
        Cache cache=RESPONSES.get(path);
        if(cache!=null&&cache.expires>System.currentTimeMillis())return cache.rows;
        JSONObject o=new JSONObject(fetch(path,1_500_000));
        if(o.optBoolean("hasError",false))throw new JSONException("Directory unavailable");
        JSONArray result=o.getJSONArray("model");
        if(RESPONSES.size()>96)RESPONSES.clear();
        RESPONSES.put(path,new Cache(result));return result;
    }
    private static List<Place> places(JSONArray a){
        List<Place> out=new ArrayList<>();
        for(int i=0;i<a.length();i++){JSONObject o=a.optJSONObject(i);
            if(o!=null&&o.optInt("id",0)>0&&!o.optString("name").trim().isEmpty())out.add(new Place(o.optInt("id"),o.optString("name").trim()));}
        return out;
    }
    static List<Place> countries()throws Exception{return places(rows("/api/Country/GetAllCountries"));}
    static List<Place> cities(int country)throws Exception{return places(rows("/api/City/GetCitiesByCountryId?CountryId="+country));}
    static List<Mosque> mosques(int country,int city)throws Exception{
        JSONArray a=rows("/api/Masjid/SearchMasjidByLocation?CountryId="+country+"&CityId="+city);
        ArrayList<Mosque> out=new ArrayList<>();
        for(int i=0;i<a.length();i++){JSONObject o=a.optJSONObject(i);if(o==null)continue;Mosque m=new Mosque(o);if(validId(m.id)&&!m.name.isEmpty())out.add(m);}
        return out;
    }
    static String fold(String s){return s==null?"":Normalizer.normalize(s,Normalizer.Form.NFD).replaceAll("\\p{M}+","").toLowerCase(Locale.ROOT).trim();}
    static String locality(String s){
        String n=fold(s).replaceFirst("^(bashkia|municipality of|city of)\\s+","");
        return "tirane".equals(n)?"tirana":n;
    }
    static String countryCode(String name){
        String n=fold(name);
        switch(n){
            case "uk":case "great britain":return "GB";
            case "usa":case "united states of america":return "US";
            case "turkiye":case "turkey":return "TR";
            case "palestine":return "PS";
            case "kosovo":return "XK";
            case "macedonia":return "MK";
        }
        for(String code:Locale.getISOCountries())if(code.equalsIgnoreCase(n)
            ||fold(new Locale("",code).getDisplayCountry(Locale.ENGLISH)).equals(n))return code;
        return "";
    }
    static List<ZoneId> zonesFor(String iso){
        List<ZoneId> out=new ArrayList<>();
        if("AL".equals(iso)){out.add(Timetable.ZONE);return out;}
        if(iso.isEmpty())return out;
        try{
            for(String s:android.icu.util.TimeZone.getAvailableIDs(android.icu.util.TimeZone.SystemTimeZoneType.CANONICAL_LOCATION,iso,null))
                try{out.add(ZoneId.of(s));}catch(RuntimeException ignored){}
        }catch(RuntimeException ignored){}
        out.sort(Comparator.comparing(ZoneId::getId));return out;
    }
    private static ZoneId automaticZone(Context c,String iso){
        List<ZoneId> options=zonesFor(iso);
        if(options.size()==1)return options.get(0);
        if(android.provider.Settings.Global.getInt(c.getContentResolver(),android.provider.Settings.Global.AUTO_TIME_ZONE,0)!=1)return null;
        ZoneId local=ZoneId.systemDefault();
        for(ZoneId z:options)if(z.getRules().equals(local.getRules()))return z;
        return null;
    }
    static Pin knownPin(String id){
        if(id==null)return null;
        switch(id){
            case "3b537010-3117-486e-aac4-3fc866aff08c":return new Pin(41.34299,19.86026); // OSM 725919736
            case "9255ed19-371d-4099-b692-212e7acf2716":return new Pin(41.32085,19.85449); // OSM 473973388
            case "04c2bc4a-1fc8-47a8-8f86-0b25989dd43d":return new Pin(41.3390246,19.8262937); // Madrasa Mosque
            case "a2d5c287-78e2-4f32-b672-9cb14f1fba1f":return new Pin(41.3425217,19.8055923);
            case "a8e7fe23-d0ca-4057-b66d-ebb37956fa19":return new Pin(41.3909,19.6552);
            default:return null;
        }
    }
    static boolean validPin(double lat,double lon){
        return Double.isFinite(lat)&&Double.isFinite(lon)&&Math.abs(lat)<=90&&Math.abs(lon)<=180&&!(lat==Math.rint(lat)&&lon==Math.rint(lon));
    }
    static double distance(double a,double b,double c,double d){
        double x=Math.pow(Math.sin(Math.toRadians(c-a)/2),2)+Math.cos(Math.toRadians(a))*Math.cos(Math.toRadians(c))*Math.pow(Math.sin(Math.toRadians(d-b)/2),2);
        return 12_742_000d*Math.asin(Math.sqrt(Math.min(1,x)));
    }
    private static Pin geocode(Context c,Mosque m,String iso){
        if(m.pin!=null)return m.pin;
        Pin old=GEOCODED.get(m.id);if(old!=null)return old;
        if(Timetable.ID.equals(m.id)||!Geocoder.isPresent())return null;
        try{
            List<Address> hits=new Geocoder(c,Locale.ENGLISH).getFromLocationName(m.name+", "+m.city+", "+m.country,4);
            if(hits!=null)for(Address a:hits){
                String f=fold(a.getFeatureName()),name=fold(m.name);
                if(a.hasLatitude()&&a.hasLongitude()&&iso.equalsIgnoreCase(a.getCountryCode())&&validPin(a.getLatitude(),a.getLongitude())
                    && f.length()>5&&name.length()>5&&(f.contains(name)||name.contains(f))){
                    Pin pin=new Pin(a.getLatitude(),a.getLongitude());
                    if(GEOCODED.size()>96)GEOCODED.clear();
                    GEOCODED.put(m.id,pin);return pin;
                }
            }
        }catch(IOException|RuntimeException ignored){}
        return null;
    }
    static List<Nearby> nearby(Context c,Location loc)throws Exception{
        double lat=loc.getLatitude(),lon=loc.getLongitude();
        String iso,country;Set<String> areas=new HashSet<>();
        if(lat>=41.23&&lat<=41.43&&lon>=19.61&&lon<=19.96){
            iso="AL";country="Albania";Collections.addAll(areas,"tirana","kamez","laknas","vore");
        }else{
            if(!Geocoder.isPresent())throw new IOException("Location lookup unavailable");
            List<Address> a=new Geocoder(c,Locale.ENGLISH).getFromLocation(Math.round(lat*100)/100d,Math.round(lon*100)/100d,4);
            if(a==null||a.isEmpty()||a.get(0).getCountryCode()==null)throw new IOException("No local geocoder result");
            iso=a.get(0).getCountryCode();country=a.get(0).getCountryName();
            for(Address p:a)if(iso.equalsIgnoreCase(p.getCountryCode()))
                Collections.addAll(areas,locality(p.getLocality()),locality(p.getSubLocality()),locality(p.getSubAdminArea()));
            areas.remove("");
        }
        ZoneId z=automaticZone(c,iso);
        if(z==null)throw new IOException("Local time zone unavailable");
        Place jurisdiction=null;
        for(Place p:countries())if(iso.equals(countryCode(p.name))||fold(country).equals(fold(p.name))){jurisdiction=p;break;}
        if(jurisdiction==null)return Collections.emptyList();
        Map<String,Mosque> matches=new LinkedHashMap<>();
        for(Place p:cities(jurisdiction.id))if(areas.contains(locality(p.name)))
            for(Mosque m:mosques(jurisdiction.id,p.id))if(matches.size()<80)matches.putIfAbsent(m.id,m);
        List<Mosque> all=new ArrayList<>(matches.values());List<Callable<Pin>> calls=new ArrayList<>();
        for(Mosque m:all)calls.add(()->geocode(c,m,iso));
        List<Future<Pin>> futures=GEO.invokeAll(calls,9,TimeUnit.SECONDS);Map<String,Pin> pins=new HashMap<>();
        for(int i=0;i<all.size();i++)if(!futures.get(i).isCancelled())
            try{pins.put(all.get(i).id,futures.get(i).get());}catch(ExecutionException ignored){}
        return ranked(lat,lon,z,all,pins);
    }
    static List<Nearby> ranked(double lat,double lon,ZoneId zone,List<Mosque> candidates,Map<String,Pin> pins){
        List<Nearby> out=new ArrayList<>();
        for(Mosque m:candidates){
            Pin pin=pins.get(m.id);if(pin==null||!validPin(pin.lat,pin.lon))continue;
            double d=distance(lat,lon,pin.lat,pin.lon);
            if(d<=25_000)out.add(new Nearby(m,zone,pin,d));
        }
        out.sort(Comparator.comparingDouble((Nearby n)->n.meters).thenComparing(n->n.mosque.id));return out;
    }
}
