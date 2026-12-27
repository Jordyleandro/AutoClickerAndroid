package com.autoclicker.android;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayDeque;
import java.util.List;

public class AutoClickService extends AccessibilityService {

    private static final String TAG = "AutoClicker";
    private static final long TAP_DURATION_MS = 10L;
    private static final long SALTO_TAP_DURATION_MS = 50L;
    private static final long MIN_GAP_MS = 1L;
    private static final int MAX_QUEUE = 24;
    private static final String[] PUNX_LABELS = {"punx", "puñetazo", "punetazo", "punch"};

    private static AutoClickService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<TapTask> queue = new ArrayDeque<>();
    private boolean dispatching;

    private volatile int clickX = 500;
    private volatile int clickY = 500;
    private volatile long interval = 12L;
    private volatile int tapsPerCycle = 1;
    private volatile boolean useNode = true;

    // Evita consultar el árbol de accesibilidad en cada clic.
    private static final long NODE_SEARCH_INTERVAL_MS = 250L;
    private long lastNodeSearchAt;
    private int cachedNodeX;
    private int cachedNodeY;
    private boolean cachedNodeFound;

    // Limita las actualizaciones de las etiquetas del panel.
    private static final long STATS_NOTIFY_INTERVAL_MS = 250L;
    private long lastStatsNotifyAt;

    private volatile int saltoX = 250;
    private volatile int saltoY = 600;
    private volatile long saltoIntervalMs = 100L;

    private boolean clicking;
    private boolean saltoRunning;
    private int tapsRemaining;
    private long runGeneration;
    private long saltoGeneration;

    private PowerManager.WakeLock wakeLock;

    private long completedClicks;
    private long rateWindowStart;
    private int clicksInWindow;
    private int clicksPerSecond;

    public interface StatsListener {
        void onClickStatsUpdated(long total, int clicksPerSecond);
    }

    private StatsListener statsListener;

    private static final class TapTask {
        final int x;
        final int y;
        final long duration;

        TapTask(int x, int y, long duration) {
            this.x = x;
            this.y = y;
            this.duration = duration;
        }
    }

    public static AutoClickService getInstance() { return instance; }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;

        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK, "AutoClicker:taps");
            wakeLock.setReferenceCounted(false);
        }
        Log.i(TAG, "Servicio conectado");
    }

    public void setStatsListener(StatsListener listener) {
        statsListener = listener;
        notifyStats();
    }

    public long getCompletedClicks() { return completedClicks; }
    public int getClicksPerSecond() { return clicksPerSecond; }

    public void resetStats() {
        completedClicks = 0L;
        clicksPerSecond = 0;
        clicksInWindow = 0;
        rateWindowStart = SystemClock.elapsedRealtime();
        lastStatsNotifyAt = rateWindowStart;
        notifyStats();
    }

    private void notifyStats() {
        if (statsListener != null) {
            statsListener.onClickStatsUpdated(completedClicks, clicksPerSecond);
        }
    }

    public void setPosition(int x, int y) {
        clickX = Math.max(1, x);
        clickY = Math.max(1, y);
    }

    public void setInterval(long milliseconds) {
        interval = Math.max(1L, milliseconds);
    }

    public void setClicksPerPoint(int count) {
        tapsPerCycle = Math.max(1, Math.min(6, count));
    }

    public void setUseNode(boolean enabled) { useNode = enabled; }

    public void setSaltoPoint(int index, int x, int y) {
        if (index != 0) return;
        saltoX = Math.max(1, x);
        saltoY = Math.max(1, y);
    }

    public void setSaltoInterval(long milliseconds) {
        saltoIntervalMs = Math.max(20L, Math.min(150L, milliseconds));
    }

    public void startClicks() {
        if (instance != this || clicking) return;
        resetStats();
        runGeneration++;
        clicking = true;
        tapsRemaining = tapsPerCycle;
        acquireWakeLock();
        handler.removeCallbacks(clickRunnable);
        handler.post(clickRunnable);
    }

    public void stopClicks() {
        clicking = false;
        runGeneration++;
        tapsRemaining = 0;
        handler.removeCallbacks(clickRunnable);
        releaseWakeLockIfIdle();
    }

    public void startSalto() {
        if (instance != this || saltoRunning) return;
        saltoRunning = true;
        saltoGeneration++;
        acquireWakeLock();
        handler.removeCallbacks(saltoRunnable);
        handler.post(saltoRunnable);
    }

    public void stopSalto() {
        saltoRunning = false;
        saltoGeneration++;
        handler.removeCallbacks(saltoRunnable);
        releaseWakeLockIfIdle();
    }

    private void acquireWakeLock() {
        if (wakeLock != null && !wakeLock.isHeld()) {
            wakeLock.acquire(30 * 60 * 1000L);
        }
    }

    private void releaseWakeLockIfIdle() {
        if (wakeLock != null && wakeLock.isHeld() && !clicking && !saltoRunning) {
            wakeLock.release();
        }
    }

    private final Runnable clickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!clicking) return;

            if (tapsRemaining <= 0) tapsRemaining = tapsPerCycle;

            if (!(useNode && tapPunxNode())) {
                enqueue(new TapTask(clickX, clickY, TAP_DURATION_MS));
            }
            tapsRemaining--;

            long slot = Math.max(MIN_GAP_MS, interval / Math.max(1, tapsPerCycle));
            handler.postDelayed(this, slot);
        }
    };

    private final Runnable saltoRunnable = new Runnable() {
        @Override
        public void run() {
            if (!saltoRunning) return;
            enqueue(new TapTask(saltoX, saltoY, SALTO_TAP_DURATION_MS));
            handler.postDelayed(this, saltoIntervalMs);
        }
    };

    private boolean tapPunxNode() {
        long now = SystemClock.elapsedRealtime();

        // Reutiliza la última posición encontrada durante un intervalo corto.
        // Así no se recorre el árbol de BoomBang decenas de veces por segundo.
        if (now - lastNodeSearchAt < NODE_SEARCH_INTERVAL_MS) {
            return cachedNodeFound
                    && enqueueNodeTap(cachedNodeX, cachedNodeY);
        }
        lastNodeSearchAt = now;
        cachedNodeFound = false;

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;

        Rect bestBounds = null;
        long bestArea = Long.MAX_VALUE;

        try {
            for (String label : PUNX_LABELS) {
                List<AccessibilityNodeInfo> nodes =
                        root.findAccessibilityNodeInfosByText(label);
                if (nodes == null) continue;

                for (AccessibilityNodeInfo node : nodes) {
                    if (node == null) continue;
                    try {
                        if (!node.isVisibleToUser()) continue;

                        Rect bounds = new Rect();
                        node.getBoundsInScreen(bounds);
                        if (bounds.width() <= 0 || bounds.height() <= 0) continue;

                        long area = (long) bounds.width() * bounds.height();
                        if (area < bestArea) {
                            bestArea = area;
                            bestBounds = bounds;
                        }
                    } finally {
                        node.recycle();
                    }
                }
            }
        } finally {
            root.recycle();
        }

        if (bestBounds == null) return false;

        cachedNodeX = bestBounds.centerX();
        cachedNodeY = bestBounds.centerY();
        cachedNodeFound = true;
        return enqueueNodeTap(cachedNodeX, cachedNodeY);
    }

    private boolean enqueueNodeTap(int x, int y) {
        if (!clicking) return false;
        enqueue(new TapTask(x, y, TAP_DURATION_MS));
        return true;
    }

    private void enqueue(TapTask task) {
        if (queue.size() >= MAX_QUEUE) return;
        queue.addLast(task);
        pump();
    }

    private void pump() {
        if (dispatching) return;
        final TapTask task = queue.pollFirst();
        if (task == null) return;

        dispatching = true;
        Path path = new Path();
        path.moveTo(task.x, task.y);

        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(
                        path, 0L, task.duration))
                .build();

        boolean accepted = dispatchGesture(gesture,
                new GestureResultCallback() {
                    @Override
                    public void onCompleted(GestureDescription description) {
                        onTapFinished();
                    }

                    @Override
                    public void onCancelled(GestureDescription description) {
                        onTapFinished();
                    }
                }, handler);

        if (!accepted) {
            dispatching = false;
            handler.postDelayed(this::pump, 40L);
        }
    }

    private void onTapFinished() {
        dispatching = false;
        completedClicks++;
        updateClickRate();

        long now = SystemClock.elapsedRealtime();
        if (now - lastStatsNotifyAt >= STATS_NOTIFY_INTERVAL_MS) {
            lastStatsNotifyAt = now;
            notifyStats();
        }
        pump();
    }

    private void updateClickRate() {
        long now = SystemClock.elapsedRealtime();
        if (rateWindowStart == 0L) rateWindowStart = now;
        clicksInWindow++;
        long elapsed = now - rateWindowStart;
        if (elapsed >= 1000L) {
            clicksPerSecond = (int) Math.round(clicksInWindow * 1000.0 / elapsed);
            clicksInWindow = 0;
            rateWindowStart = now;
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override
    public void onInterrupt() {
        stopClicks();
        stopSalto();
    }

    @Override
    public void onDestroy() {
        stopClicks();
        stopSalto();
        queue.clear();
        statsListener = null;
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (instance == this) instance = null;
        super.onDestroy();
    }
}