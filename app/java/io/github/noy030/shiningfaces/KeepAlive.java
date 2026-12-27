package io.github.noy030.shiningfaces;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.os.*;

/** Keeps the app running with the screen locked, with a notification that says so. */
public class KeepAlive extends Service {
  private PowerManager.WakeLock lock;

  @Override public IBinder onBind(Intent intent) { return null; }

  @Override public int onStartCommand(Intent intent, int flags, int id) {
    NotificationManager notes = getSystemService(NotificationManager.class);
    notes.createNotificationChannel(new NotificationChannel("on", "פעילות ברקע", NotificationManager.IMPORTANCE_LOW));
    PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
    Notification note = new Notification.Builder(this, "on").setSmallIcon(R.drawable.eyes).setContentTitle("המשקפיים פעילים")
      .setContentText("ממשיך לפעול גם כשהמסך נעול").setContentIntent(open).setOngoing(true).build();
    try {
      if (Build.VERSION.SDK_INT >= 30) {
        int type = 0;
        if (has(Manifest.permission.RECORD_AUDIO)) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
        if (Build.VERSION.SDK_INT < 31 || has(Manifest.permission.BLUETOOTH_CONNECT)) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
        startForeground(1, note, type);
      } else startForeground(1, note);
    } catch (RuntimeException e) {
      android.util.Log.w("Shining", "cannot run in the background", e);
      stopSelf();
      return START_NOT_STICKY;
    }
    if (lock == null) {
      lock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "shining:on");
      lock.setReferenceCounted(false);
    }
    lock.acquire(12 * 60 * 60 * 1000L);
    return START_NOT_STICKY;
  }

  private boolean has(String permission) { return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED; }

  @Override public void onTaskRemoved(Intent intent) { stopSelf(); }

  @Override public void onDestroy() { if (lock != null) lock.release(); }
}
