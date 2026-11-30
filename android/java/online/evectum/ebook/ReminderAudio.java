package online.evectum.ebook;

import android.content.Context;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.speech.tts.*;
import android.util.Log;
import java.util.Locale;

/** A single alarm, with exclusive, ordered tone and speech stages on the main looper. */
final class ReminderAudio {
  static final AudioAttributes ALARM = new AudioAttributes.Builder()
      .setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
  final Context c;
  final Handler main = new Handler(Looper.getMainLooper());
  final Runnable done;
  final String text, language;
  final boolean spoken;
  MediaPlayer player;
  ToneGenerator backup;
  TextToSpeech tts;
  boolean closed, pastTone;
  ReminderAudio(Context c, String text, String language, boolean spoken, Runnable done) {
    this.c=c.getApplicationContext(); this.text=text; this.language=language;
    this.spoken=spoken; this.done=done;
  }

  void start(String melody) {
    Uri standard=RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
    Uri requested=melody.startsWith("content://")?Uri.parse(melody):standard;
    prepare(requested,standard);
  }
  private void prepare(Uri uri, Uri fallback) {
    if (closed) return;
    MediaPlayer p=new MediaPlayer();
    player=p;
    Runnable failed=() -> {
      if (closed || player!=p) return;
      main.removeCallbacksAndMessages(null);
      releaseTone();
      if (!fallback.equals(uri)) prepare(fallback,fallback);
      else beep();
    };
    try {
      p.setAudioAttributes(ALARM);
      p.setOnErrorListener((mp,what,extra)->{main.post(failed); return true;});
      p.setOnPreparedListener(mp -> {
        if (closed || player!=mp) return;
        main.removeCallbacksAndMessages(null);
        try {
          mp.start();
          Log.i("EBookAudio","tone-start");
          main.postDelayed(this::afterTone,4000);
        } catch (RuntimeException e) {failed.run();}
      });
      p.setOnCompletionListener(mp -> {if(player==mp)afterTone();});
      p.setDataSource(c,uri);
      p.setLooping(false);
      p.prepareAsync();
      main.postDelayed(failed,2200);
    } catch(Exception e) {failed.run();}
  }
  private void beep() {
    try {
      backup=new ToneGenerator(AudioManager.STREAM_ALARM,85);
      backup.startTone(ToneGenerator.TONE_PROP_BEEP2,650);
      Log.i("EBookAudio","tone-start (fallback)");
      main.postDelayed(this::afterTone,700);
    } catch(RuntimeException e) {afterTone();}
  }
  private void releaseTone() {
    if(player!=null) { player.setOnCompletionListener(null);player.setOnErrorListener(null);player.release();player=null; }
    if(backup!=null) {backup.release();backup=null;}
  }
  private void afterTone() {
    if(closed||pastTone)return;
    pastTone=true;
    main.removeCallbacksAndMessages(null);
    releaseTone();
    Log.i("EBookAudio","tone-end");
    if(!spoken){finish(); return;}
    read();
  }
  void read() {
    if (closed) return;
    tts=new TextToSpeech(c, status -> main.post(() -> {
      if (closed||tts==null) return;
      if(status!=TextToSpeech.SUCCESS){Log.w("EBookAudio","TTS unavailable");finish();return;}
      tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
          .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
      tts.setLanguage(Locale.forLanguageTag(language));
      tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
        public void onStart(String id){Log.i("EBookAudio","speech-start");}
        public void onDone(String id){Log.i("EBookAudio","speech-end");main.post(()->finish());}
        public void onError(String id){Log.w("EBookAudio","speech-error");main.post(()->finish());}
      });
      if(tts.speak(text,TextToSpeech.QUEUE_FLUSH,null,"reminder")==TextToSpeech.ERROR)finish();
    }));
    main.postDelayed(this::finish,60000);
  }
  void finish() {
    if(closed)return;
    closed=true;
    main.removeCallbacksAndMessages(null);
    releaseTone();
    if(tts!=null){tts.stop();tts.shutdown();tts=null;}
    done.run();
  }
}
