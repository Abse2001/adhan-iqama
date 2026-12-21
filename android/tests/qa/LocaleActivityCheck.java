package org.iqamareminder.tirana;
import android.app.Activity;
import android.app.AlertDialog;
import android.os.Looper;
import org.robolectric.shadows.ShadowAlertDialog;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import org.robolectric.Shadows;
import android.view.ViewGroup;
import android.widget.TextView;
import android.os.Build;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={26,33,35},qualifiers="en-rUS")
@LooperMode(LooperMode.Mode.PAUSED)
public class LocaleActivityCheck{
    private boolean contains(View v,String text){
        if(v instanceof TextView && text.contentEquals(((TextView)v).getText()))return true;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++)if(contains(g.getChildAt(i),text))return true;
        }
        return false;
    }
    @Test public void arabicPinnedNotificationInflatesAndReverts(){
        Context app=RuntimeEnvironment.getApplication();
        if(Build.VERSION.SDK_INT>=33)Shadows.shadowOf((android.app.Application)app).grantPermissions("android.permission.POST_NOTIFICATIONS");
        ReminderEngine.prefs(app).edit().putBoolean("pin",true).apply();
        I18n.set(app,"ar");
        ReminderEngine.createChannel(app);
        ReminderEngine.refreshPin(app);
        NotificationManager nm=app.getSystemService(NotificationManager.class);
        Notification n=Shadows.shadowOf(nm).getNotification(ReminderEngine.PIN_ID);
        assertNotNull(n);
        assertEquals("الأذان والإقامة",n.extras.getCharSequence(Notification.EXTRA_TITLE).toString());
        View compact=n.contentView.apply(app,new FrameLayout(app));
        View expanded=n.bigContentView.apply(app,new FrameLayout(app));
        assertTrue(contains(compact,"الأذان"));
        assertTrue(contains(expanded,"الشروق"));
        assertTrue(contains(expanded,"الغروب"));
        I18n.set(app,"sq");
        ReminderEngine.createChannel(app);
        ReminderEngine.refreshPin(app);
        n=Shadows.shadowOf(nm).getNotification(ReminderEngine.PIN_ID);
        assertEquals("Ezani dhe ikameti",n.extras.getCharSequence(Notification.EXTRA_TITLE).toString());
        assertTrue(contains(n.contentView.apply(app,new FrameLayout(app)),"Ezani"));
        System.out.println("Arabic compact/expanded and Albanian pinned layouts tested: SDK "+Build.VERSION.SDK_INT);
    }
    private View find(View v,String label){
        if(v instanceof TextView && label.contentEquals(((TextView)v).getText()))return v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){View q=find(g.getChildAt(i),label);if(q!=null)return q;}
        }
        return null;
    }
    @Test @Config(qualifiers="+w320dp-h600dp") public void languagePickerWorksOnCompactLayout(){
        Context app=RuntimeEnvironment.getApplication();
        ReminderEngine.prefs(app).edit().putBoolean("pin",false).apply();
        I18n.set(app,"");
        try(ActivityController<MainActivity> ctl=Robolectric.buildActivity(MainActivity.class).setup()){
            Activity a=ctl.get();
            View button=find(a.getWindow().getDecorView(),"Language");
            assertNotNull(button);
            button.performClick();
            AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(dialog.isShowing());
            dialog.getListView().performItemClick(null,2,2);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertFalse(dialog.isShowing());
            assertEquals("ar",I18n.mode(app));
        }
        try(ActivityController<MainActivity> ctl=Robolectric.buildActivity(MainActivity.class).setup()){
            assertTrue(contains(ctl.get().getWindow().getDecorView(),"الأذان والإقامة"));
        }
        System.out.println("In-app language picker, compact width: SDK "+Build.VERSION.SDK_INT);
    }
    @Test public void launchArabicAndSwitchBack(){
        Context app=RuntimeEnvironment.getApplication();
        ReminderEngine.prefs(app).edit().putBoolean("pin",false).apply();
        I18n.set(app,"ar");
        try(ActivityController<MainActivity> ctl=Robolectric.buildActivity(MainActivity.class).setup()){
            Activity a=ctl.get();
            assertEquals("ar",I18n.locale(a).getLanguage());
            assertTrue(contains(a.getWindow().getDecorView(),"الأذان والإقامة"));
            assertTrue(contains(a.getWindow().getDecorView(),"اللغة"));
            assertTrue(I18n.rtl(a));
        }
        I18n.set(app,"sq");
        try(ActivityController<MainActivity> ctl=Robolectric.buildActivity(MainActivity.class).setup()){
            Activity a=ctl.get();
            assertTrue(contains(a.getWindow().getDecorView(),"Ezani dhe ikameti"));
            assertFalse(I18n.rtl(a));
        }
        I18n.set(app,"");
        try(ActivityController<MainActivity> ctl=Robolectric.buildActivity(MainActivity.class).setup()){
            assertTrue(contains(ctl.get().getWindow().getDecorView(),"Adhan & Iqama"));
        }
        System.out.println("Activity launch tested: SDK "+Build.VERSION.SDK_INT);
    }
}
