package online.evectum.ebook;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.view.inspector.WindowInspector;
import android.speech.RecognizerIntent;
import java.io.File;
import java.time.LocalDateTime;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Collections;
import android.widget.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.*;

public final class NativeUiTest extends Instrumentation {
  boolean seed;
  boolean upgrade;

  @Override
  public void onCreate(Bundle a) {
    super.onCreate(a);
    upgrade = a != null && "yes".equals(a.getString("upgraded"));
    seed = a != null && "yes".equals(a.getString("prepare"));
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

  ListView listIn(View node) {
    if (node instanceof ListView) return (ListView) node;
    if (node instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) node;
      for (int i = 0; i < group.getChildCount(); i++) {
        ListView list = listIn(group.getChildAt(i));
        if (list != null) return list;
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
      File model = new File(c.getNoBackupFilesDir(), "voice-small-ae85e4a935d7.bin");
      File partial = new File(c.getCacheDir(), "voice-download-test.part");
      if (seed) {
        // The previous APK writes the legacy settings and a real reminder.
        Main.transact(c, Main.req(c, "prefs", new JSONObject(
            "{\"lang\":\"ro\",\"theme\":\"light\",\"voice\":\"auto\",\"t0\":\"07:30\",\"t1\":\"13:00\",\"t2\":\"19:00\",\"t3\":\"00:30\",\"auto_add\":\"on\",\"sound\":\"on\"}"), new JSONObject()));
        Main.transact(c, Main.req(c, "parse", new JSONObject().put("phrase",
            "Проверка обновления завтра в 10:00"), new JSONObject()));
        model.createNewFile();
        partial.createNewFile();
        reply.putString("result", "SEEDED");
        finish(Activity.RESULT_OK, reply);
        return;
      }
      Main m =
          (Main)
              startActivitySync(new Intent(c, Main.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      JSONObject state = new JSONObject(c.getSharedPreferences(Main.PREF, 0).getString(Main.STATE, ""));
      if (upgrade) {
        if (model.exists() || partial.exists()) throw new AssertionError("legacy files remain");
        if (!state.getString("entries").contains("Проверка обновления"))
          throw new AssertionError("existing reminder lost");
        if ("auto".equals(state.getJSONObject("prefs").getString("voice")))
          throw new AssertionError("legacy Auto preference");
        log("Upgrade retained the reminder, migrated Auto and removed both legacy model files");
      } else {
        JSONObject prefs = new JSONObject("{\"lang\":\"ro\",\"theme\":\"light\",\"t0\":\"07:30\",\"t1\":\"13:00\",\"t2\":\"19:00\",\"t3\":\"00:30\",\"auto_add\":\"on\",\"sound\":\"on\"}");
        prefs.put("voice", state.getJSONObject("prefs").getString("voice"));
        on(() -> m.action("prefs", prefs));
      }
      on(() -> get(m, "Astăzi"));
      on(() -> {
        get(m, "Setări").performClick();
        View label = get(m, "Limba dictării");
        ViewGroup box = (ViewGroup) label.getParent();
        if (!box.getChildAt(1).performClick()) throw new AssertionError("open voice picker");
      });
      waitForIdleSync();
      on(() -> {
        ListView options = null;
        for (View root : WindowInspector.getGlobalWindowViews()) {
          ListView list = listIn(root);
          if (list != null && list.isShown()) options = list;
        }
        if (options == null) throw new AssertionError("language picker not visible");
        String[] langs = {"Русский","Română","English","Français","Español","Deutsch"};
        if (options.getCount() != langs.length) throw new AssertionError("dictation option count");
        for (int i = 0; i < langs.length; i++) {
          if (!langs[i].equals(options.getItemAtPosition(i)))
            throw new AssertionError("wrong dictation language at " + i);
        }
        options.performItemClick(options.getChildAt(0), 0, options.getItemIdAtPosition(0));
      });
      waitForIdleSync();
      on(() -> get(m, "Salvează").performClick());
      on(() -> m.action("home", new JSONObject()));
      log("Romanian settings offered six languages and saved Russian dictation");
      say(m, "la lucru ora 11:00 luni");
      on(
          () -> {
            get(m, "la lucru");
            get(m, "11:00");
          });
      log("RO phrase via editor -> la lucru 11:00");
      String phrase = "Парикмахерская в понедельник в 13:30";
      AtomicReference<Intent> observed = new AtomicReference<>();
      ActivityMonitor monitor = new ActivityMonitor() {
        @Override
        public ActivityResult onStartActivity(Intent intent) {
          if (!RecognizerIntent.ACTION_RECOGNIZE_SPEECH.equals(intent.getAction())) return null;
          observed.set(new Intent(intent));
          Intent result = new Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS,
              new ArrayList<>(Collections.singletonList(phrase)));
          return new ActivityResult(Activity.RESULT_OK, result);
        }
      };
      addMonitor(monitor);
      on(() -> get(m, "Dictează").performClick());
      waitForIdleSync();
      removeMonitor(monitor);
      if (observed.get() == null ||
          !"ru".equals(observed.get().getStringExtra(RecognizerIntent.EXTRA_LANGUAGE)))
        throw new AssertionError("wrong recognizer request: " + observed.get());
      on(() -> { get(m,"Astăzi"); get(m,"Парикмахерская"); get(m,"13:30"); });
      JSONArray saved = new JSONObject(c.getSharedPreferences(Main.PREF, 0)
          .getString(Main.STATE, "")).getJSONArray("entries");
      JSONObject entry = saved.getJSONObject(saved.length()-1);
      LocalDateTime due = LocalDateTime.parse(entry.getString("due"));
      if (due.getDayOfWeek() != DayOfWeek.MONDAY || due.getHour() != 13 || due.getMinute() != 30)
        throw new AssertionError("wrong schedule " + due);
      log("Microphone requested Russian Android recognition with Romanian menu; fixture result saved Monday 13:30");
      on(
          () -> {
            get(m, "Setări").performClick();
            get(m, "Despre aplicație").performClick();
            get(m, "Editor");
            get(m, "EVECTUM");
            get(m, "evectum.online");
          });
      log("Publisher and website are present");
      on(() -> m.action("home", new JSONObject()));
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
