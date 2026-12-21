package org.iqamareminder.tirana;
import android.app.job.*;
import java.util.concurrent.Future;
import java.util.concurrent.ConcurrentHashMap;
public final class SyncJob extends JobService {
    private final ConcurrentHashMap<Integer,Future<?>> jobs=new ConcurrentHashMap<>();
    @Override public boolean onStartJob(JobParameters p) {
        jobs.put(p.getJobId(),ReminderEngine.IO.submit(()->{
            boolean failed=false;
            try { ReminderEngine.sync(getApplicationContext()); }
            catch(Exception e){failed=true;ReminderEngine.rearm(getApplicationContext());}
            jobs.remove(p.getJobId());
            jobFinished(p,failed);
        }));
        return true;
    }
    @Override public boolean onStopJob(JobParameters p) {
        Future<?> job=jobs.remove(p.getJobId());
        if(job!=null)job.cancel(true);
        return true;
    }
}
