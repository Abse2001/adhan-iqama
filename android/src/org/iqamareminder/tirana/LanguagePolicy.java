package org.iqamareminder.tirana;

import java.util.Locale;

final class LanguagePolicy {
    private LanguagePolicy(){}
    static boolean supported(Locale l){
        if(l==null)return false;
        String code=l.getLanguage();
        return "en".equals(code)||"ar".equals(code)||"sq".equals(code);
    }
    static Locale choose(String override,Locale... system){
        if(override!=null&&!override.isEmpty()){
            Locale l=Locale.forLanguageTag(override);if(supported(l))return l;
        }
        for(Locale l:system)if(supported(l))return l;
        return Locale.ENGLISH;
    }
}
