package online.evectum.ebook;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.os.*;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.json.*;

public final class Main extends Activity {
  static {
    System.loadLibrary("ebook");
  }

  static native String dispatch(String state, String request);

  static final String PREF = "journal", STATE = "book";
  static final int DICTATE = 11, EXPORT = 12, IMPORT = 13;
  static final DateTimeFormatter CLOCK =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT);
  NativePage page;
  private JSONObject view = new JSONObject();
  private String lang = "en", voice = "en";
  private boolean dark;
  private JSONObject prefs = new JSONObject();
  private ReminderAudio sample;
  private static final int PICK_TONE=15;

  static JSONObject req(Context c, String op, JSONObject fields, JSONObject view)
      throws JSONException {
    boolean night =
        (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
            == Configuration.UI_MODE_NIGHT_YES;
    String locale = c.getResources().getConfiguration().getLocales().get(0).toLanguageTag();
    return new JSONObject()
        .put("op", op)
        .put("now", LocalDateTime.now().format(CLOCK))
        .put("locale", locale)
        .put("dark", night)
        .put("view", view)
        .put("fields", fields);
  }

  static synchronized JSONObject transact(Context c, JSONObject request) throws Exception {
    SharedPreferences prefs = c.getSharedPreferences(PREF, 0);
    JSONObject response = new JSONObject(dispatch(prefs.getString(STATE, ""), request.toString()));
    if (response.has("error")) throw new IllegalArgumentException(response.getString("error"));
    if (!response.isNull("state")) {
      if (!prefs.edit().putString(STATE, response.getString("state")).commit())
        throw new IOException("storage");
      Alarms.sync(c, response.getJSONArray("alarms"));
    }
    return response;
  }

  @Override
  public void onCreate(Bundle saved) {
    super.onCreate(saved);
    if (saved != null)
      try {
        view = new JSONObject(saved.getString("view", "{}"));
      } catch (JSONException ignored) {
      }
    page = new NativePage(this);
    setContentView(page.root);
    getWindow().getDecorView().setForceDarkAllowed(false);
    removeLegacyVoiceFiles();
    show("show", new JSONObject());
    if (Build.VERSION.SDK_INT >= 33 && !getPreferences(0).getBoolean("askedNotify", false)) {
      getPreferences(0).edit().putBoolean("askedNotify", true).apply();
      requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 14);
    }
  }

  void action(String op, JSONObject fields) {
    try {
      route(op, fields);
    } catch (Exception e) {
      error();
    }
  }

  private void route(String op, JSONObject f) throws Exception {
    switch (op) {
      case "mic":
        Intent speech =
            new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, voice)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        try {
          startActivityForResult(speech, DICTATE);
        } catch (ActivityNotFoundException e) {
          show("capture", new JSONObject());
        }
        return;
      case "picktone":
        String saved = prefs.optString("melody");
        Uri standard=RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        Intent pick=new Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE,RingtoneManager.TYPE_ALARM)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT,true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI,standard)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT,false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,saved.isEmpty()?standard:Uri.parse(saved));
        startActivityForResult(pick,PICK_TONE);
        return;
      case "listen":
        if(sample!=null) sample.finish();
        sample=new ReminderAudio(this,f.getString("sample"),lang,prefs.optBoolean("speak"),()->sample=null);
        sample.start(prefs.optString("melody"));
        return;
      case "exact":
        if (Build.VERSION.SDK_INT >= 31)
          external(
              new Intent(
                  Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                  Uri.parse("package:" + getPackageName())));
        return;
      case "alerts":
        external(
            new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        return;
      case "backup":
        startActivityForResult(
            new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "E-Book.json"),
            EXPORT);
        return;
      case "restore":
        startActivityForResult(
            new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*"),
            IMPORT);
        return;
      default:
        show(op, f);
    }
  }

  void external(Intent i) {
    try {
      startActivity(i);
    } catch (ActivityNotFoundException e) {
      error();
    }
  }

  void setPreference(String key,String value) {
    try {
      JSONObject all=new JSONObject();
      for(String k: new String[]{"lang","voice","theme"})all.put(k,prefs.getString(k));
      for(String k: new String[]{"vibrate","speak","auto_add"})all.put(k,prefs.getBoolean(k)?"on":"");
      JSONArray times=prefs.getJSONArray("times");
      for(int i=0;i<4;i++)all.put("t"+i,times.getString(i).substring(0,5));
      all.put(key,value);
      show("prefs",all);
    } catch(JSONException bad){error();}
  }
  String toneTitle(String fallback) {
    String uri=prefs.optString("melody");
    if(uri.isEmpty())return fallback;
    try {
      Ringtone r=RingtoneManager.getRingtone(this,Uri.parse(uri));
      return r==null?fallback:r.getTitle(this);
    } catch(RuntimeException e){return fallback;}
  }
  @Override public void onStop(){if(sample!=null)sample.finish();super.onStop();}

  Context dialogContext() {
    Configuration conf = new Configuration(getResources().getConfiguration());
    conf.uiMode=(conf.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | (dark?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO);
    conf.setLocale(Locale.forLanguageTag(lang));
    ContextThemeWrapper themed =
        new ContextThemeWrapper(
            this,
            dark
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert);
    themed.applyOverrideConfiguration(conf);
    return themed;
  }

  void receive(String phrase) {
    try {
      show("parse", new JSONObject().put("phrase", phrase));
    } catch (JSONException e) {
      error();
    }
  }

  void show(String op, JSONObject f) {
    try {
      JSONObject result = transact(this, req(this, op, f, view));
      view = result.getJSONObject("view");
      lang = result.getString("lang");
      voice = result.getString("voice");
      dark = result.getBoolean("dark");
      prefs = result.getJSONObject("prefs");
      int bg = Color.parseColor(dark ? "#191C19" : "#F6F5EF");
      page.root.setBackgroundColor(bg);
      getWindow().setStatusBarColor(bg);
      getWindow().setNavigationBarColor(bg);
      WindowInsetsController controller = getWindow().getInsetsController();
      if (controller != null) {
        int flags =
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        controller.setSystemBarsAppearance(dark ? 0 : flags, flags);
      }
      page.render(result.getString("html"), dark);
      if ("show".equals(op)) Alarms.sync(this, result.getJSONArray("alarms"));
    } catch (Exception e) {
      error();
    }
  }

  private void error() {
    String[] msg = {
      "Проверьте данные записи",
      "Verificați datele însemnării",
      "Check the entry details",
      "Vérifiez la saisie",
      "Revise los datos",
      "Eingaben prüfen"
    };
    int i = Arrays.asList("ru", "ro", "en", "fr", "es", "de").indexOf(lang);
    Toast.makeText(this, msg[i < 0 ? 2 : i], Toast.LENGTH_LONG).show();
  }

  @Override
  protected void onActivityResult(int code, int status, Intent intent) {
    super.onActivityResult(code, status, intent);
    if (status != RESULT_OK || intent == null) return;
    try {
      if (code == DICTATE) {
        ArrayList<String> words = intent.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (words != null && !words.isEmpty()) receive(words.get(0));
        return;
      }
      if(code==PICK_TONE){
        Uri choice=intent.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
        if(choice!=null)show("melody",new JSONObject().put("uri",RingtoneManager.isDefault(choice)?"":choice.toString()));
        return;
      }
      Uri uri = intent.getData();
      if (uri == null) return;
      if (code == EXPORT) {
        try (OutputStream o = getContentResolver().openOutputStream(uri, "wt")) {
          if (o == null) throw new IOException();
          o.write(
              getSharedPreferences(PREF, 0)
                  .getString(STATE, "{\"next_id\":0,\"entries\":[],\"prefs\":{}}")
                  .getBytes(StandardCharsets.UTF_8));
        }
      } else if (code == IMPORT) {
        String raw;
        try (InputStream in = getContentResolver().openInputStream(uri);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
          byte[] buffer = new byte[8192];
          int n;
          while ((n = in.read(buffer)) != -1) {
            if (bytes.size() + n > 8_000_000) throw new IOException("size");
            bytes.write(buffer, 0, n);
          }
          raw = bytes.toString("UTF-8");
        }
        final JSONObject fields = new JSONObject().put("backup", raw);
        new AlertDialog.Builder(dialogContext())
            .setTitle(dialogContext().getString(R.string.restore))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, (d, w) -> show("restore", fields))
            .show();
      }
    } catch (Exception e) {
      error();
    }
  }

  @Override
  public void onBackPressed() {
    if ("home".equals(view.optString("page"))) super.onBackPressed();
    else show("home", new JSONObject());
  }

  @Override
  protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    out.putString("view", view.toString());
  }

  // Remove files written by build 1, including interrupted model downloads.
  private void removeLegacyVoiceFiles() {
    new File(getNoBackupFilesDir(), "voice-small-ae85e4a935d7.bin").delete();
    File[] partials = getCacheDir().listFiles(
        (dir, name) -> name.startsWith("voice-download-") && name.endsWith(".part"));
    if (partials != null) {
      for (File partial : partials) partial.delete();
    }
  }
}
