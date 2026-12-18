package com.autoclicker.android;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

public class AutoClickService extends AccessibilityService {
    private static final String TAG = "AutoClicker";
    private static final long GESTURE_DURATION_MS = 10L;
    private static final long SALTO_GESTURE_DURATION_MS = 50L;
    private static final long MIN_TAP_GAP_MS = 1L;
    private static AutoClickService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private int clickX = 500;
    private int clickY = 500;
    private long interval = 12L;
    private int clicksPerPoint = 1;
    private int tapsRemaining = 0;
    private boolean clicking = false;
    private boolean gesturePending = false;
    private long runGeneration = 0L;

    // SALTO usa un toque algo más largo para mejorar el reconocimiento del juego.
    private static final long SALTO_GESTURE_DURATION_MS = 50L;
    private static final long MIN_TAP_GAP_MS = 1L;
    private static AutoClickService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private int clickX = 500;
    private int clickY = 500;
    private long interval = 12L;
    private int clicksPerPoint = 1;
    private int tapsRemaining = 0;
    private boolean clicking = false;
    private boolean gesturePending = false;
    private long runGeneration = 0L;

    // Motor SALTO independiente: repite clics en una única coordenada.
    private int saltoX = 250;
    private int saltoY = 600;
    private long saltoIntervalMs = 250L;
    private boolean saltoRunning = false;
    private boolean saltoGesturePending = false;
    private long saltoGeneration = 0L;


    private long completedClicks = 0L;
    private long rateWindowStart = 0L;
    private int clicksInWindow = 0;
    private int clicksPerSecond = 0;

    public interface StatsListener {
        void onClickStatsUpdated(long total, int clicksPerSecond);
    }

    private StatsListener statsListener;

    public static AutoClickService getInstance() { return instance; }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Log.i(TAG, "Servicio de accesibilidad conectado");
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

    // El intervalo representa el ciclo completo, no cada toque individual.
    public void setInterval(long milliseconds) {
        interval = Math.max(1L, milliseconds);
    }

    public void setClicksPerPoint(int count) {
        clicksPerPoint = Math.max(1, Math.min(6, count));
        if (clicking && !gesturePending) tapsRemaining = clicksPerPoint;
    }

    public void startClicks() {
        if (instance != this || clicking) return;
        resetStats();
        runGeneration++;
        clicking = true;
        gesturePending = false;
        tapsRemaining = clicksPerPoint;
        handler.removeCallbacks(clickRunnable);
        handler.post(clickRunnable);
    }

    public void stopClicks() {
        // Desactivar primero el bucle para que ningún callback pueda reanudarlo.
        clicking = false;
        runGeneration++;
        tapsRemaining = 0;
        handler.removeCallbacks(clickRunnable);
        gesturePending = false;
        Log.i(TAG, "PARADA: bucle de clics detenido");
    }

    public void setSaltoPoint(int index, int x, int y) {
        if (index != 0) return;
        saltoX = Math.max(1, x);
        saltoY = Math.max(1, y);
    }

    public void setSaltoInterval(long milliseconds) {
        saltoIntervalMs = Math.max(100L, Math.min(5000L, milliseconds));
    }

    public void startSalto() {
        if (instance != this || saltoRunning) return;
        saltoRunning = true;
        saltoGesturePending = false;
        saltoGeneration++;
        handler.removeCallbacks(saltoRunnable);
        handler.post(saltoRunnable);
        Log.i(TAG, "SALTO iniciado");
    }

    public void stopSalto() {
        saltoRunning = false;
        saltoGeneration++;
        saltoGesturePending = false;
        handler.removeCallbacks(saltoRunnable);
        Log.i(TAG, "SALTO detenido");
    }

    private final Runnable saltoRunnable = new Runnable() {
        @Override
        public void run() {
            if (!saltoRunning || saltoGesturePending) return;

            // Ambos motores usan el servicio de accesibilidad de Android.
            // Se turnan para evitar enviar gestos simultáneos.
            if (gesturePending || saltoGesturePending) {
                handler.postDelayed(this, 15L);
                return;
            }

            final long generation = saltoGeneration;
            Path path = new Path();
            path.moveTo(saltoX, saltoY);
            GestureDescription gesture = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(
                            path, 0L, SALTO_GESTURE_DURATION_MS))
                    .build();

            saltoGesturePending = true;
            boolean accepted = dispatchGesture(gesture, new GestureResultCallback() {
                @Override
                public void onCompleted(GestureDescription description) {
                    if (generation != saltoGeneration) return;
                    saltoGesturePending = false;
                    if (saltoRunning) handler.postDelayed(saltoRunnable, saltoIntervalMs);
                }

                @Override
                public void onCancelled(GestureDescription description) {
                    if (generation != saltoGeneration) return;
                    saltoGesturePending = false;
                    if (saltoRunning) handler.postDelayed(saltoRunnable, 60L);
                }
            }, handler);

            if (!accepted) {
                saltoGesturePending = false;
                if (saltoRunning && generation == saltoGeneration) {
                    handler.postDelayed(this, 60L);
                }
            }
        }
    };

    private final Runnable clickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!clicking || gesturePending) return;
            if (saltoGesturePending) {
                handler.postDelayed(this, 15L);
                return;
            }
            if (tapsRemaining <= 0) tapsRemaining = clicksPerPoint;

            final long generation = runGeneration;
            Path path = new Path();
            path.moveTo(clickX, clickY);
            GestureDescription gesture = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(
                            path, 0L, GESTURE_DURATION_MS))
                    .build();

            gesturePending = true;
            boolean accepted = dispatchGesture(gesture, new GestureResultCallback() {
                @Override
                public void onCompleted(GestureDescription description) {
                    if (generation != runGeneration) return;
                    gesturePending = false;
                    completedClicks++;
                    updateClickRate();
                    notifyStats();
                    tapsRemaining--;

                    if (clicking && generation == runGeneration) {
                        long slot = interval / Math.max(1, clicksPerPoint);
                        long pause = Math.max(MIN_TAP_GAP_MS,
                                slot - GESTURE_DURATION_MS);
                        // Cada toque se envía como un gesto independiente.
                        handler.postDelayed(clickRunnable, pause);
                    }
                }

                @Override
                public void onCancelled(GestureDescription description) {
                    if (generation != runGeneration) return;
                    gesturePending = false;
                    if (clicking && generation == runGeneration) {
                        handler.postDelayed(clickRunnable, 30L);
                    }
                }
            }, handler);

            if (!accepted) {
                gesturePending = false;
                Log.w(TAG, "Android rechazó el toque; reintento pausado");
                if (clicking && generation == runGeneration) {
                    handler.postDelayed(this, 50L);
                }
            }
        }
    };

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
    public void onInterrupt() { stopClicks(); stopSalto(); }

    @Override
    public void onDestroy() {
        stopClicks();
        stopSalto();
        statsListener = null;
        if (instance == this) instance = null;
        super.onDestroy();
    }
}