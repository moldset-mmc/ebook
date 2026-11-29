package online.evectum.ebook;

import android.content.Context;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import javax.net.ssl.HttpsURLConnection;

final class VoiceModel {
  static final int SIZE = 190085487;
  static final String HASH = "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb";
  static final String URL =
      "https://huggingface.co/ggerganov/whisper.cpp/resolve/f281eb45af861ab5e5297d23694b7d46e090c02c/ggml-small-q5_1.bin";

  static File file(Context c) {
    return new File(c.getNoBackupFilesDir(), "voice-small-" + HASH.substring(0, 12) + ".bin");
  }

  static boolean ready(Context c) {
    return file(c).length() == SIZE;
  }

  static void fetch(Context c, BooleanSupplier canceled, IntConsumer progress) throws Exception {
    File dest = file(c), tmp = File.createTempFile("voice-download-", ".part", c.getCacheDir());
    HttpsURLConnection conn = (HttpsURLConnection) new URL(URL).openConnection();
    try {
      conn.setConnectTimeout(20000);
      conn.setReadTimeout(45000);
      conn.setRequestProperty("Accept-Encoding", "identity");
      if (conn.getResponseCode() != 200) throw new IOException("HTTP " + conn.getResponseCode());
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      int total = 0, previous = -1;
      try (InputStream in = new BufferedInputStream(conn.getInputStream());
          FileOutputStream out = new FileOutputStream(tmp)) {
        byte[] buf = new byte[65536];
        for (int n; (n = in.read(buf)) != -1; ) {
          if (canceled.getAsBoolean()) throw new CancellationException();
          total += n;
          if (total > SIZE) throw new IOException("size");
          digest.update(buf, 0, n);
          out.write(buf, 0, n);
          int pct = (int) (100L * total / SIZE);
          if (pct != previous) {
            previous = pct;
            progress.accept(pct);
          }
        }
        out.getFD().sync();
      }
      if (total != SIZE || !MessageDigest.isEqual(digest.digest(), hex(HASH)))
        throw new IOException("checksum");
      if (canceled.getAsBoolean()) throw new CancellationException();
      java.nio.file.Files.move(
          tmp.toPath(),
          dest.toPath(),
          java.nio.file.StandardCopyOption.ATOMIC_MOVE,
          java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    } finally {
      conn.disconnect();
      tmp.delete();
    }
  }

  private static byte[] hex(String value) {
    byte[] bytes = new byte[value.length() / 2];
    for (int i = 0; i < bytes.length; i++)
      bytes[i] = (byte) Integer.parseInt(value.substring(2 * i, 2 * i + 2), 16);
    return bytes;
  }
}
