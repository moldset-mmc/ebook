package online.evectum.ebook;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.os.PersistableBundle;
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
      boolean vibrate = s.getBoolean("vibrate");
      NotificationManager nm = c.getSystemService(NotificationManager.class);
      String channel = vibrate ? "alarm-visible-v3" : "alarm-visible-quiet-v3";
      NotificationChannel ch = new NotificationChannel(channel,"E-Book",NotificationManager.IMPORTANCE_HIGH);
      // The playback sequence owns the tone. A channel tone here would play twice.
      ch.setSound(null,null);
      ch.enableVibration(vibrate);
      nm.createNotificationChannel(ch);
      PendingIntent open = open(c,id);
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
      String voice=result.getString("voice");
      Intent play=new Intent(c,PlaybackService.class).putExtra("title",title)
          .putExtra("voice",voice).putExtra("spoken",s.getBoolean("spoken"))
          .putExtra("melody",s.getString("melody"));
      try {
        c.startForegroundService(play);
      } catch(IllegalStateException | SecurityException restricted) {
        // Inexact alarms on some Android versions do not get a foreground-service exemption.
        PendingResult pending=goAsync();
        boolean spoken = s.getBoolean("spoken");
        ReminderAudio shortAlarm = new ReminderAudio(c, title, voice, false, () -> {
          try {
            if (spoken) scheduleReading(c, id, title, voice);
          } finally {
            pending.finish();
          }
        });
        shortAlarm.start(s.getString("melody"));
        new Handler(c.getMainLooper()).postDelayed(shortAlarm::finish,8500);
      }
    } catch (Exception e) {
      android.util.Log.e("E-Book", "Reminder delivery failed", e);
    }
  }
  private static void scheduleReading(Context c, int id, String title, String voice) {
    PersistableBundle data = new PersistableBundle();
    data.putString("title", title);
    data.putString("voice", voice);
    JobInfo.Builder job = new JobInfo.Builder(id, new ComponentName(c, ReadingJob.class)).setExtras(data);
    JobScheduler scheduler = c.getSystemService(JobScheduler.class);
    if (Build.VERSION.SDK_INT >= 31
        && scheduler.schedule(job.setExpedited(true).build()) == JobScheduler.RESULT_SUCCESS) return;
    if (Build.VERSION.SDK_INT >= 31) job.setExpedited(false);
    if (scheduler.schedule(job.setOverrideDeadline(0).build()) != JobScheduler.RESULT_SUCCESS)
      android.util.Log.w("E-Book", "Android declined deferred speech");
  }
  static PendingIntent open(Context c,int id) {
    return PendingIntent.getActivity(c,id,new Intent(c,Main.class),
        PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  }
}
