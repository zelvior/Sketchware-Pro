package pro.sketchware.ai;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import pro.sketchware.R;

/** Keeps the opt-in local MCP bridge alive while Sketchware Pro is backgrounded. */
public final class AgentBridgeService extends Service {
    private static final String CHANNEL_ID = "agent_bridge";
    private static final int NOTIFICATION_ID = 8765;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification());
        AgentBridgeServer.get().start(getApplicationContext());
        if (!AgentBridgeServer.get().isRunning()) stopSelf();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) {
            AgentBridgeServer.get().stop();
            AgentTaskManager.get().cancel();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && "resume".equals(intent.getAction())) {
            AgentTaskManager.get().resumeIfPending(getApplicationContext());
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        AgentBridgeServer.get().stop();
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private Notification buildNotification() {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(getString(R.string.app_name))
                .setContentText("Stanley agent bridge is running")
                .setOngoing(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    "AI agent bridge", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Shows while the opt-in Sketchware Pro agent bridge is active.");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }
}
