package com.example.mytasks;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONObject;
import java.util.Calendar;
import java.util.Map;

public class MainActivity extends Activity {
    WebView wv;

    static class Sched {
        static final String CH = "task_reminders2";
        static final String PREF = "reminders_v2";

        static void channel(Context c) {
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
                NotificationChannel ch = new NotificationChannel(CH, "تذكيرات المهام", NotificationManager.IMPORTANCE_HIGH);
                ch.enableVibration(true);
                nm.createNotificationChannel(ch);
            }
        }

        static int flags() {
            int f = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) f |= PendingIntent.FLAG_IMMUTABLE;
            return f;
        }

        static PendingIntent pi(Context c, String id) {
            Intent i = new Intent(c, ReminderReceiver.class);
            i.setData(Uri.parse("mytasks://alarm/" + Uri.encode(id)));
            return PendingIntent.getBroadcast(c, id.hashCode(), i, flags());
        }

        static void arm(Context c, String id, long at) {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            PendingIntent p = pi(c, id);
            try {
                PendingIntent sp = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), flags());
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, sp), p);
            } catch (Exception e) {
                try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p); } catch (Exception e2) { }
            }
        }

        static void disarm(Context c, String id) {
            try {
                AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
                am.cancel(pi(c, id));
            } catch (Exception e) { }
        }

        static long next(long a, int r, long limit) {
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(a);
            int g = 0;
            do {
                if (r == -1) cal.add(Calendar.YEAR, 1); else cal.add(Calendar.DAY_OF_YEAR, r);
                g++;
            } while (cal.getTimeInMillis() <= limit && g < 4000);
            return cal.getTimeInMillis();
        }

        static void set(Context c, String id, String title, long at, int r) {
            long now = System.currentTimeMillis();
            if (r == 0 && at < now) return;
            if (r != 0 && at <= now) at = next(at, r, now);
            try {
                JSONObject o = new JSONObject();
                o.put("t", title);
                o.put("a", at);
                o.put("r", r);
                c.getSharedPreferences(PREF, 0).edit().putString(id, o.toString()).apply();
            } catch (Exception e) { }
            arm(c, id, at);
        }

        static void cancel(Context c, String id) {
            c.getSharedPreferences(PREF, 0).edit().remove(id).apply();
            disarm(c, id);
        }

        static void show(Context c, String key, String title, long at) {
            channel(c);
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            Intent open = new Intent(c, MainActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent op = PendingIntent.getActivity(c, key.hashCode(), open, flags());
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(c, CH); else b = new Notification.Builder(c);
            b.setSmallIcon(android.R.drawable.ic_popup_reminder);
            b.setContentTitle(title);
            b.setContentText("حان موعد المهمة");
            b.setWhen(at);
            b.setAutoCancel(true);
            b.setContentIntent(op);
            b.setCategory(Notification.CATEGORY_REMINDER);
            if (Build.VERSION.SDK_INT < 26) { b.setPriority(Notification.PRIORITY_HIGH); b.setDefaults(Notification.DEFAULT_ALL); }
            nm.notify((key + "@" + at).hashCode(), b.build());
        }

        static void fireDue(Context c, long tol, long maxAge) {
            SharedPreferences sp = c.getSharedPreferences(PREF, 0);
            long now = System.currentTimeMillis();
            for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
                String key = e.getKey();
                try {
                    JSONObject o = new JSONObject(String.valueOf(e.getValue()));
                    long a = o.getLong("a");
                    int r = o.getInt("r");
                    if (a <= now + tol) {
                        if (now - a <= maxAge) show(c, key, o.getString("t"), a);
                        if (r == 0) {
                            sp.edit().remove(key).apply();
                            disarm(c, key);
                        } else {
                            a = next(a, r, now + tol);
                            o.put("a", a);
                            sp.edit().putString(key, o.toString()).apply();
                            arm(c, key, a);
                        }
                    } else {
                        arm(c, key, a);
                    }
                } catch (Exception x) { }
            }
        }
    }

    public static class ReminderReceiver extends BroadcastReceiver {
        public void onReceive(Context c, Intent in) {
            Sched.fireDue(c, 30000L, Long.MAX_VALUE / 4);
        }
    }

    public static class RestoreReceiver extends BroadcastReceiver {
        public void onReceive(Context c, Intent in) {
            Sched.fireDue(c, 0L, 86400000L);
        }
    }

    class Bridge {
        @JavascriptInterface
        public void schedule(String id, String title, long at, int repeat) {
            Sched.set(MainActivity.this, id, title, at, repeat);
        }

        @JavascriptInterface
        public void cancel(String id) {
            Sched.cancel(MainActivity.this, id);
        }
    }

    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Sched.channel(this);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != 0) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
        wv = new WebView(this);
        wv.setVerticalScrollBarEnabled(false);
        wv.setHorizontalScrollBarEnabled(false);
        wv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        setContentView(wv);
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        wv.setWebViewClient(new WebViewClient() {
            public void onPageFinished(WebView v, String u) {
                try {
                    String vn = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
                    v.evaluateJavascript("var ve=document.getElementById('ver');if(ve)ve.textContent='" + vn + "';", null);
                } catch (Exception x) { }
            }
        });
        wv.addJavascriptInterface(new Bridge(), "Android");
        wv.loadUrl("file:///android_asset/index.html");
        battery();
    }

    void battery() {
        if (Build.VERSION.SDK_INT < 23) return;
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != 0) return;
        SharedPreferences p = getSharedPreferences("app", 0);
        if (p.getBoolean("batAsked", false)) return;
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm.isIgnoringBatteryOptimizations(getPackageName())) return;
        p.edit().putBoolean("batAsked", true).apply();
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception x) { }
    }
}
