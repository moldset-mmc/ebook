package online.evectum.ebook;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.os.PersistableBundle;
import java.util.ArrayDeque;

/** Complete speech after a background alarm whose foreground playback service was restricted. */
public final class ReadingJob extends JobService {
  private final ArrayDeque<JobParameters> pending = new ArrayDeque<>();
  private JobParameters current;
  private ReminderAudio audio;

  public boolean onStartJob(JobParameters job) {
    pending.add(job);
    if (current == null) next();
    return true;
  }

  private void next() {
    current = pending.poll();
    if (current == null) return;
    JobParameters reading = current;
    PersistableBundle data = reading.getExtras();
    audio = new ReminderAudio(this, data.getString("title"), data.getString("voice"), true, () -> {
      if (current == reading) jobFinished(reading, false);
      audio = null;
      next();
    });
    audio.read();
  }

  public boolean onStopJob(JobParameters job) {
    if (current != null && current.getJobId() == job.getJobId()) {
      current = null;
      audio.finish();
    } else {
      pending.removeIf(item -> item.getJobId() == job.getJobId());
    }
    return true;
  }
}
