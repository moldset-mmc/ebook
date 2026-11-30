package online.evectum.ebook;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import java.util.ArrayDeque;

public final class PlaybackService extends Service {
  private final ArrayDeque<Intent> queue=new ArrayDeque<>();
  private ReminderAudio active;
  private int lastStart;
  private boolean dying;
  private PowerManager.WakeLock lock;

  public IBinder onBind(Intent i){return null;}
  public int onStartCommand(Intent i,int flags,int startId) {
    if(i==null){stopSelf(startId);return START_NOT_STICKY;}
    lastStart=startId;
    NotificationManager nm=getSystemService(NotificationManager.class);
    NotificationChannel channel=new NotificationChannel("playback","E-Book · Audio",NotificationManager.IMPORTANCE_LOW);
    channel.setSound(null,null);channel.enableVibration(false);
    nm.createNotificationChannel(channel);
    Notification notification=new Notification.Builder(this,"playback")
        .setSmallIcon(R.drawable.notify).setContentTitle(i.getStringExtra("title"))
        .setContentIntent(Alarms.open(this,0)).setOnlyAlertOnce(true).build();
    startForeground(Integer.MAX_VALUE,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
    if(lock==null)lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"EBook:playback");
    queue.add(i);
    if(active==null)next();
    return START_NOT_STICKY;
  }
  private void next() {
    if(dying)return;
    Intent i=queue.poll();
    if(i==null){stopForeground(STOP_FOREGROUND_REMOVE);stopSelfResult(lastStart);return;}
    if(lock.isHeld())lock.release();
    lock.acquire(75000);
    active=new ReminderAudio(this,i.getStringExtra("title"),i.getStringExtra("voice"),
        i.getBooleanExtra("spoken",false),()->{active=null;next();});
    active.start(i.getStringExtra("melody"));
  }
  public void onDestroy() {
    dying=true;queue.clear();
    if(active!=null)active.finish();
    if(lock!=null && lock.isHeld())lock.release();
    super.onDestroy();
  }
}
