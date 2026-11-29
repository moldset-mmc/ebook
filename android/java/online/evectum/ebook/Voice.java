package online.evectum.ebook;

import android.Manifest;
import android.app.*;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.media.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class Voice {
  static final int MIC_PERMISSION = 107, SAMPLE_RATE = 16000;
  final Main m;
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private volatile int session;
  private volatile boolean finishRecording;
  private boolean waitingPermission;
  private int requestCode;
  private AlertDialog dialog;
  private ProgressBar progress;

  static native byte[] decode(String path, short[] audio, int threads);

  Voice(Main m) {
    this.m = m;
  }

  void start(int code) {
    cancel();
    requestCode = code;
    final int id = session;
    if (!VoiceModel.ready(m)) {
      dialog =
          new AlertDialog.Builder(m.voiceContext())
              .setTitle(R.string.offline_title)
              .setMessage(
                  m.voiceContext()
                      .getString(
                          R.string.offline_install_help,
                          String.valueOf(Math.round(VoiceModel.SIZE / 1_000_000f))))
              .setNegativeButton(R.string.cancel, (d, w) -> cancel())
              .setPositiveButton(R.string.download_voice, (d, w) -> download(id))
              .create();
      showDialog(id);
    } else permission(id);
  }

  private void showDialog(int id) {
    dialog.setOnCancelListener(
        d -> {
          if (session == id) cancel();
        });
    dialog.show();
  }

  private void closeDialog() {
    if (dialog != null) {
      dialog.dismiss();
      dialog = null;
    }
  }

  private void download(int id) {
    LinearLayout content = new LinearLayout(m.voiceContext());
    content.setOrientation(LinearLayout.VERTICAL);
    content.setPadding(32, 12, 32, 20);
    progress = new ProgressBar(m.voiceContext(), null, android.R.attr.progressBarStyleHorizontal);
    progress.setMax(100);
    content.addView(progress);
    dialog =
        new AlertDialog.Builder(m.voiceContext())
            .setTitle(R.string.download_voice)
            .setView(content)
            .setNegativeButton(R.string.cancel, (d, w) -> cancel())
            .create();
    showDialog(id);
    worker.execute(
        () -> {
          try {
            VoiceModel.fetch(
                m,
                () -> id != session,
                p ->
                    m.runOnUiThread(
                        () -> {
                          if (id == session) progress.setProgress(p);
                        }));
            m.runOnUiThread(
                () -> {
                  if (id == session) {
                    closeDialog();
                    permission(id);
                  }
                });
          } catch (Exception e) {
            fail(id, R.string.offline_download_error);
          }
        });
  }

  private void permission(int id) {
    if (m.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
        == PackageManager.PERMISSION_GRANTED) listen(id);
    else {
      waitingPermission = true;
      m.requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, MIC_PERMISSION);
    }
  }

  void permissionResult(boolean granted) {
    if (!waitingPermission) return;
    waitingPermission = false;
    if (granted) listen(session);
    else fail(session, R.string.offline_mic_error);
  }

  private void listen(int id) {
    finishRecording = false;
    dialog =
        new AlertDialog.Builder(m.voiceContext())
            .setTitle(R.string.listening)
            .setMessage(R.string.listening_hint)
            .setPositiveButton(R.string.finish_dictation, null)
            .setNegativeButton(R.string.cancel, (d, w) -> cancel())
            .create();
    showDialog(id);
    dialog
        .getButton(DialogInterface.BUTTON_POSITIVE)
        .setOnClickListener(v -> finishRecording = true);
    worker.execute(
        () -> {
          short[] samples;
          try {
            samples = record(id);
          } catch (RuntimeException | IOException e) {
            fail(id, R.string.offline_mic_error);
            return;
          }
          if (id != session) return;
          if (samples.length < 4000) {
            fail(id, R.string.no_speech);
            return;
          }
          m.runOnUiThread(
              () -> {
                if (id != session) return;
                closeDialog();
                dialog =
                    new AlertDialog.Builder(m.voiceContext())
                        .setTitle(R.string.transcribing)
                        .setNegativeButton(R.string.cancel, (d, w) -> cancel())
                        .create();
                showDialog(id);
              });
          try {
            String[] result = recognize(VoiceModel.file(m), samples);
            if (result == null) {
              fail(id, R.string.no_speech);
              return;
            }
            m.runOnUiThread(
                () -> {
                  if (id == session) {
                    closeDialog();
                    deliver(result[1].trim());
                  }
                });
          } catch (RuntimeException | LinkageError | OutOfMemoryError e) {
            fail(id, R.string.offline_engine_error);
          }
        });
  }

  static String[] recognize(File model, short[] samples) {
    System.loadLibrary("ebook_voice");
    byte[] decoded =
        decode(
            model.getAbsolutePath(),
            samples,
            Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors())));
    if (decoded == null) return null;
    String[] result = new String(decoded, StandardCharsets.UTF_8).split("\n", 2);
    return result.length == 2 && !result[1].trim().isEmpty() ? result : null;
  }

  private short[] record(int id) throws IOException {
    int min =
        AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
    if (min <= 0) throw new IOException("microphone");
    AudioRecord mic =
        new AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            Math.max(4096, min * 2));
    try {
      if (mic.getState() != AudioRecord.STATE_INITIALIZED) throw new IOException("initialization");
      mic.startRecording();
      short[] data = new short[SAMPLE_RATE * 45];
      int total = 0, lastSpeech = -1, voiced = 0;
      double floor = 90;
      while (total < data.length && id == session && !finishRecording) {
        int n = mic.read(data, total, Math.min(480, data.length - total));
        if (n <= 0) throw new IOException("audio input");
        double sum = 0;
        for (int i = total; i < total + n; i++) sum += (double) data[i] * data[i];
        double rms = Math.sqrt(sum / n);
        if (rms > Math.max(130, Math.min(1000, floor * 2.7))) {
          lastSpeech = total + n;
          voiced += n;
        } else floor = 0.96 * floor + 0.04 * rms;
        total += n;
        if (voiced >= 2400 && total - lastSpeech > SAMPLE_RATE * 1.3
            || lastSpeech < 0 && total >= SAMPLE_RATE * 8) break;
      }
      return voiced < 1200 ? new short[0] : Arrays.copyOf(data, total);
    } finally {
      if (mic.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) mic.stop();
      mic.release();
    }
  }

  private void deliver(String phrase) {
    m.receive(phrase);
  }

  private void fail(int id, int message) {
    m.runOnUiThread(
        () -> {
          if (id != session || m.isFinishing() || m.isDestroyed()) return;
          closeDialog();
          dialog =
              new AlertDialog.Builder(m.voiceContext())
                  .setTitle(R.string.offline_title)
                  .setMessage(message)
                  .setPositiveButton(R.string.retry, (d, w) -> start(requestCode))
                  .setNegativeButton(R.string.cancel, (d, w) -> cancel())
                  .create();
          showDialog(id);
        });
  }

  void cancel() {
    session++;
    waitingPermission = false;
    finishRecording = true;
    closeDialog();
  }

  void background() {
    if (!waitingPermission) cancel();
  }

  void destroy() {
    cancel();
    worker.shutdownNow();
  }
}
