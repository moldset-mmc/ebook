package online.evectum.ebook;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.*;

public final class NativeUiTest extends Instrumentation {
  @Override
  public void onCreate(Bundle a) {
    super.onCreate(a);
    start();
  }

  View find(View n, String name) {
    if ((!name.equals("Titlu") || n instanceof EditText)
        && (name.equals(n.getContentDescription())
            || (n instanceof TextView && name.contentEquals(((TextView) n).getText())))) return n;
    if (n instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) n;
      for (int i = 0; i < g.getChildCount(); i++) {
        View x = find(g.getChildAt(i), name);
        if (x != null) return x;
      }
    }
    return null;
  }

  View get(Main m, String name) {
    View v = find(m.page.root, name);
    if (v == null) throw new AssertionError("missing " + name);
    return v;
  }

  void on(Runnable r) {
    AtomicReference<Throwable> e = new AtomicReference<>();
    runOnMainSync(
        () -> {
          try {
            r.run();
          } catch (Throwable t) {
            e.set(t);
          }
        });
    if (e.get() != null) throw new AssertionError(e.get());
  }

  void log(String s) {
    Bundle x = new Bundle();
    x.putString("step", s);
    sendStatus(1, x);
  }

  void say(Main m, String phrase) {
    on(
        () -> {
          get(m, "Textul mementoului").performClick();
          EditText t = (EditText) get(m, "Titlu");
          t.setText(phrase);
          get(m, "Salvează").performClick();
        });
  }

  @Override
  public void onStart() {
    Bundle reply = new Bundle();
    try {
      Context c = getTargetContext();
      Main m =
          (Main)
              startActivitySync(new Intent(c, Main.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      JSONObject p =
          new JSONObject(
              "{\"lang\":\"ro\",\"theme\":\"light\",\"voice\":\"auto\",\"t0\":\"07:30\",\"t1\":\"13:00\",\"t2\":\"19:00\",\"t3\":\"00:30\",\"auto_add\":\"on\",\"vibrate\":\"on\",\"sound\":\"on\"}");
      on(() -> m.action("prefs", p));
      on(() -> get(m, "Astăzi"));
      log("Native Romanian calendar rendered");
      say(m, "la lucru ora 11:00 luni");
      on(
          () -> {
            get(m, "la lucru");
            get(m, "11:00");
          });
      log("RO phrase via editor -> la lucru 11:00");
      say(m, "Парикмахерская в понедельник в 13:30");
      on(
          () -> {
            get(m, "Парикмахерская");
            get(m, "13:30");
          });
      log("RU phrase via editor -> 13:30 with Romanian menu");
      on(
          () -> {
            get(m, "Setări").performClick();
            get(m, "Despre aplicație").performClick();
            get(m, "Editor");
            get(m, "EVECTUM");
            get(m, "evectum.online");
          });
      log("Publisher and website are present");
      on(
          () -> {
            m.action("home", new JSONObject());
            get(m, "Dictează").performClick();
          });
      Thread.sleep(400);
      on(
          () -> {
            try {
              java.lang.reflect.Field f = Voice.class.getDeclaredField("dialog");
              f.setAccessible(true);
              java.lang.reflect.Field g = Main.class.getDeclaredField("recorder");
              g.setAccessible(true);
              AlertDialog dlg = (AlertDialog) f.get(g.get(m));
              if (dlg == null || !dlg.isShowing()) throw new AssertionError("voice prompt");
              dlg.cancel();
            } catch (ReflectiveOperationException e) {
              throw new RuntimeException(e);
            }
          });
      log("Microphone Auto opened local-model installation dialog");
      say(m, "Test Alarm через 1 минуту");
      String raw = c.getSharedPreferences(Main.PREF, 0).getString(Main.STATE, "");
      JSONArray arr = new JSONObject(raw).getJSONArray("entries");
      if (arr.length() < 3) throw new AssertionError("persistence");
      int id = arr.getJSONObject(arr.length() - 1).getInt("id");
      long end = SystemClock.elapsedRealtime() + 140000;
      boolean delivered = false;
      while (SystemClock.elapsedRealtime() < end && !delivered) {
        for (android.service.notification.StatusBarNotification n :
            c.getSystemService(NotificationManager.class).getActiveNotifications())
          if (n.getId() == id) delivered = true;
        if (!delivered) Thread.sleep(800);
      }
      if (!delivered) throw new AssertionError("scheduled notification not found");
      log("System AlarmManager delivered the saved reminder");
      reply.putString("result", "PASS");
      finish(Activity.RESULT_OK, reply);
    } catch (Throwable t) {
      reply.putString("result", android.util.Log.getStackTraceString(t));
      finish(Activity.RESULT_CANCELED, reply);
    }
  }
}
