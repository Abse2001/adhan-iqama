package org.iqamareminder.tirana;

import java.time.LocalDate;

/** Shared presentation state; never changes the prayer alarm schedule. */
final class CountdownTargets {
    final Timetable.Event adhan, iqama, sunrise;
    private CountdownTargets(Timetable.Event adhan,Timetable.Event iqama,Timetable.Event sunrise) {
        this.adhan=adhan;this.iqama=iqama;this.sunrise=sunrise;
    }
    static CountdownTargets at(Timetable table,long now) {
        if(table==null)return new CountdownTargets(null,null,null);
        LocalDate today=table.localDate(now);
        Timetable.Event sunrise=table.solarOn(today,true);
        Timetable.Event fajr=table.publishedStart(today,"fajr");
        // While a published Fajr congregation is still ahead, keep both prayer clocks.
        // When no congregation is published, start at the published Fajr adhan.
        if(sunrise!=null && fajr!=null && fajr.at<sunrise.at && now>=fajr.at && now<sunrise.at) {
            long afterFajr=fajr.at;
            for(Timetable.Event e:table.on(today))
                if(e.key.startsWith(today+"/fajr") && e.at>=fajr.at && e.at<sunrise.at)
                    afterFajr=Math.max(afterFajr,e.at);
            if(now>=afterFajr)return new CountdownTargets(null,null,sunrise);
        }
        return new CountdownTargets(table.next(now,true),table.next(now,false),null);
    }
    long nextBoundary(long now,long fallback) {
        long next=fallback;
        for(Timetable.Event target:new Timetable.Event[]{adhan,iqama,sunrise})
            if(target!=null && target.at>now) next=Math.min(next,target.at);
        return next;
    }
    static long elapsedDeadline(long targetWallTime,long wallNow,long elapsedNow) {
        return elapsedNow+Math.max(0L,targetWallTime-wallNow);
    }
    boolean hasTarget() {return adhan!=null || iqama!=null || sunrise!=null;}
}
