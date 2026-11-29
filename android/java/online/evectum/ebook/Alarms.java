package online.evectum.ebook;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.speech.tts.*;
import java.time.*;
import java.util.*;
import org.json.*;

public final class Alarms extends BroadcastReceiver {
  private static PendingIntent alarm(Context c, int id, String due) {
    Intent intent =
        new Intent(c, Alarms.class)
            .setAction("ebook.REMIND")
            .setData(Uri.parse("ebook://reminder/" + id))
            .putExtra("due", due)
            .putExtra("id", id);
    return PendingIntent.getBroadcast(
        c, id, intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
  }

  static synchronized void sync(Context c, JSONArray list) throws JSONException {
    AlarmManager alarms = c.getSystemService(AlarmManager.class);
    SharedPreferences prefs = c.getSharedPreferences("scheduled", 0);
    Set<String> old = new HashSet<>(prefs.getStringSet("ids", Collections.emptySet()));
    Set<String> fresh = new HashSet<>();
    for (int i = 0; i < list.length(); i++) {
      JSONObject item = list.getJSONObject(i);
      int id = item.getInt("id");
      String due = item.getString("due");
      long at = LocalDateTime.parse(due).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
      PendingIntent p = alarm(c, id, due);
      try {
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms())
          alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
      } catch (SecurityException denied) {
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
      }
      fresh.add(String.valueOf(id));
    }
    old.removeAll(fresh);
    for (String id : old) {
      alarms.cancel(alarm(c, Integer.parseInt(id), ""));
    }
    prefs.edit().putStringSet("ids", fresh).apply();
  }

  @Override
  public void onReceive(Context c, Intent i) {
    try {
      boolean fire = "ebook.REMIND".equals(i.getAction());
      JSONObject fields = new JSONObject();
      if (fire)
        fields
            .put("id", String.valueOf(i.getIntExtra("id", 0)))
            .put("due", i.getStringExtra("due"));
      JSONObject result =
          Main.transact(c, Main.req(c, fire ? "fire" : "show", fields, new JSONObject()));
      if (!fire) {
        sync(c, result.getJSONArray("alarms"));
        return;
      }
      if (result.isNull("signal")) return;
      JSONObject s = result.getJSONObject("signal");
      String title = s.getString("title");
      int id = s.getInt("id");
      boolean sound = s.getBoolean("sound"), vibrate = s.getBoolean("vibrate");
      NotificationManager nm = c.getSystemService(NotificationManager.class);
      String channel = "reminders-" + (sound ? "s" : "q") + (vibrate ? "v" : "n");
      NotificationChannel ch =
          new NotificationChannel(channel, "E-Book", NotificationManager.IMPORTANCE_HIGH);
      if (!sound) ch.setSound(null, null);
      ch.enableVibration(vibrate);
      nm.createNotificationChannel(ch);
      PendingIntent open =
          PendingIntent.getActivity(
              c,
              id,
              new Intent(c, Main.class),
              PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
      if (Build.VERSION.SDK_INT < 33
          || c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
              == PackageManager.PERMISSION_GRANTED)
        nm.notify(
            id,
            new Notification.Builder(c, channel)
                .setSmallIcon(R.drawable.notify)
                .setContentTitle(title)
                .setContentText("E-Book")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build());
      if (s.optBoolean("spoken")) speak(c, title, result.getString("lang"));
    } catch (Exception e) {
      android.util.Log.e("E-Book", "Reminder delivery failed", e);
    }
  }

  private void speak(Context c, String text, String language) {
    PendingResult pending = goAsync();
    android.os.Handler handler = new android.os.Handler(c.getMainLooper());
    final TextToSpeech[] tts = new TextToSpeech[1];
    java.util.concurrent.atomic.AtomicBoolean done =
        new java.util.concurrent.atomic.AtomicBoolean();
    Runnable stop =
        () -> {
          if (done.compareAndSet(false, true)) {
            if (tts[0] != null) tts[0].shutdown();
            pending.finish();
          }
        };
    tts[0] =
        new TextToSpeech(
            c,
            status ->
                handler.post(
                    () -> {
                      if (done.get() || tts[0] == null) return;
                      if (status != TextToSpeech.SUCCESS) {
                        stop.run();
                        return;
                      }
                      tts[0].setLanguage(Locale.forLanguageTag(language));
                      tts[0].setOnUtteranceProgressListener(
                          new UtteranceProgressListener() {
                            public void onStart(String s) {}

                            public void onDone(String s) {
                              handler.post(stop);
                            }

                            public void onError(String s) {
                              handler.post(stop);
                            }
                          });
                      tts[0].speak(text, TextToSpeech.QUEUE_FLUSH, null, "ebook");
                    }));
    handler.postDelayed(stop, 8500);
  }
}
