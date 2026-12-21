package org.iqamareminder.tirana;

import java.net.URI;
import java.net.URLEncoder;
import java.io.UnsupportedEncodingException;
import java.util.Locale;

final class MosqueMaps {
    private static final String MAPS = "https://www.google.com/maps/";
    private static final String NUMBER = "[+-]?[0-9]{1,3}(?:\\.[0-9]{1,16})?";
    private static final String PAIR = NUMBER + "\\s*,\\s*" + NUMBER;
    private MosqueMaps() {}

    static String searchUrl(String name,String street,String city,String country) {
        if (name == null || name.trim().isEmpty()) return null;
        String normalized = MosqueDirectory.fold(name);
        String label = normalized.matches(".*(?:xham|mosqu|masjid|musall|mesxhid|camii|مسجد|جامع).*")
            ? name : ("AL".equals(MosqueDirectory.countryCode(country)) ? "Xhamia " : "Mosque ") + name;
        return searchUrl(MosqueDirectory.mapQuery(null,label,street,city,country));
    }

    static String searchUrl(String query) {
        if (query == null || query.trim().isEmpty()) return null;
        return MAPS + "search/?api=1&query=" + encode(query);
    }

    static String verifiedDirections(String mosqueId) {
        MosqueDirectory.Pin pin = MosqueDirectory.knownPin(mosqueId);
        return pin == null ? null : directions(pin.coordinates());
    }

    // Accept an explicit pin or a Maps share link, never another site or an incoming Android intent.
    // A camera viewport (@lat,lon) is not a destination and is never parsed as one.
    static String savedDestination(String input) {
        if (input == null || input.length() > 2048) return null;
        String raw = input.trim();
        if (raw.matches(PAIR)) {
            String[] parts = raw.split(",");
            double lat = Double.parseDouble(parts[0].trim()), lon = Double.parseDouble(parts[1].trim());
            return Math.abs(lat) <= 90 && Math.abs(lon) <= 180 && (lat != 0 || lon != 0)
                ? directions(lat + "," + lon) : null;
        }
        try {
            URI url = URI.create(raw);
            if (!"https".equalsIgnoreCase(url.getScheme()) || url.getHost() == null
                || url.getUserInfo() != null || url.getPort() != -1 || url.getFragment() != null) return null;
            String host = url.getHost().toLowerCase(Locale.ROOT), path = url.getRawPath();
            if (("maps.app.goo.gl".equals(host) && path.matches("/[A-Za-z0-9_-]{5,128}/?"))
                || ("goo.gl".equals(host) && path.matches("/maps/[A-Za-z0-9_-]{5,128}/?")))
                return url.getRawQuery() == null ? url.toASCIIString() : url.toASCIIString().split("\\?", 2)[0];
            if (("www.google.com".equals(host) || "google.com".equals(host) || "maps.google.com".equals(host))
                && url.getPath().equals(url.normalize().getPath())
                && (path.matches("/maps/(?:place|search)/(?:[^/].*)?")
                    || ("/maps".equals(path) && url.getRawQuery()!=null && url.getRawQuery().matches("cid=[0-9]{1,20}"))))
                return url.toASCIIString();
        } catch (IllegalArgumentException ignored) {}
        return null;
    }

    private static String directions(String coordinates) {
        return MAPS + "dir/?api=1&destination=" + encode(coordinates);
    }
    private static String encode(String value) {
        try { return URLEncoder.encode(value,"UTF-8"); }
        catch (UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }
}
