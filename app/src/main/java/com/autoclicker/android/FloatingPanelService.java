package com.autoclicker.android;

import android.app.Service;
import android.content.Intent;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Handler;
import android.os.Looper;
import java.net.HttpURLConnection;
import java.net.URL;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.content.SharedPreferences;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

public class FloatingPanelService extends Service {

    private WindowManager wm;
    private LinearLayout panel;
    private LinearLayout content;
    private LinearLayout miniBubble;

    private View coordinatePicker;
    private WindowManager.LayoutParams coordinatePickerParams;
    private final Handler coordinatePickerHandler = new Handler(Looper.getMainLooper());
    private static final String COORDINATE_PREFS = "fixed_click_coordinate";
    private int selectedX;
    private int selectedY;
    private final TextView[] saltoMarkers = new TextView[1];
    private final WindowManager.LayoutParams[] saltoMarkerParams =
            new WindowManager.LayoutParams[1];
    private int saltoIntervalMs = 250;
    private boolean saltoMarkersVisible = false;
    private static final String SALTO_PREFS = "salto_coordinates";
    private TextView totalClicksLabel;
    private TextView actualSpeedLabel;
    private TextView configuredSpeedLabel;
    private TextView clickCountLabel;
    private TextView statusTitle;
    private TextView visualTrackingStatus;
    private TextView visualTrackingResults;
    private boolean trackingReceiverRegistered = false;
    private final BroadcastReceiver trackingReceiver = new BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, Intent intent) {
            if (intent == null || !ScreenCaptureService.ACTION_TRACKING_UPDATE.equals(intent.getAction())) return;
            String status = intent.getStringExtra(ScreenCaptureService.EXTRA_TRACKING_STATUS);
            String details = intent.getStringExtra(ScreenCaptureService.EXTRA_TRACKING_DETAILS);
            if (visualTrackingStatus != null && status != null) visualTrackingStatus.setText(status);
            if (visualTrackingResults != null && details != null) visualTrackingResults.setText(details);
        }
    };
    private Button[] clickCountButtons;

    private WindowManager.LayoutParams panelParams;
    private WindowManager.LayoutParams miniParams;

    private int clicksPerSecond = 90;
    private int clicksPerPoint = 1;
    private int multiInterval = 1;
    private TextView coordinateLabel;
    private int panelWidth = 360;
    private int panelHeight = 320;
    private int screenWidth;
    private int screenHeight;

    private boolean minimized = false;

    private static final int MIN_PANEL_WIDTH = 200;
    private static final int MIN_PANEL_HEIGHT = 180;
    private static final int MAX_CLICKS_PER_SECOND = 100;
    private static final int MAX_MULTI_INTERVAL = 10;
    private static final int MIN_INTERVAL_MS = 12;
    private static final int DRAG_THRESHOLD_DP = 3;

    private final AutoClickService.StatsListener statsListener =
            (total, rate) -> {
                if (totalClicksLabel != null) {
                    totalClicksLabel.setText("Clics: " + total);
                }
                if (actualSpeedLabel != null) {
                    actualSpeedLabel.setText(
                            "Velocidad actual: " + rate + "/seg"
                    );
                }
            };

    @Override
    public void onCreate() {
        super.onCreate();

        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(
                    this,
                    "Permite mostrar sobre otras aplicaciones",
                    Toast.LENGTH_LONG
            ).show();
            stopSelf();
            return;
        }

        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        refreshScreenSize();

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        panelParams = new WindowManager.LayoutParams(
                panelWidth,
                panelHeight,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );

        panelParams.gravity = Gravity.TOP | Gravity.START;
        panelParams.x = dp(20);
        panelParams.y = dp(120);

        createPanel(type);
        IntentFilter trackingFilter = new IntentFilter(ScreenCaptureService.ACTION_TRACKING_UPDATE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(trackingReceiver, trackingFilter, android.content.Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(trackingReceiver, trackingFilter);
        }
        trackingReceiverRegistered = true;
        SharedPreferences coordinatePrefs = getSharedPreferences(COORDINATE_PREFS, MODE_PRIVATE);
        selectedX = coordinatePrefs.getInt("x", dp(324));
        selectedY = coordinatePrefs.getInt("y", dp(524));
        updateClickPosition();
        createSaltoMarkers(type);
    }

    private void refreshScreenSize() {
        if (wm == null) return;

        DisplayMetrics metrics = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(metrics);

        screenWidth = metrics.widthPixels;
        screenHeight = metrics.heightPixels;
    }

    private void createPanel(int type) {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(6), dp(6), dp(6), dp(4));
        panel.setBackgroundColor(Color.BLACK);
        panel.setBackground(createPanelBackground());

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Color.BLACK);

        statusTitle = new TextView(this);
        statusTitle.setText("AUTOCLICK Desactivado");
        statusTitle.setTextColor(Color.RED);
        statusTitle.setTextSize(16);
        statusTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        statusTitle.setPadding(dp(8), dp(8), dp(4), dp(8));
        statusTitle.setContentDescription("Estado y arrastre del panel");

        header.addView(statusTitle, new LinearLayout.LayoutParams(
                0, -2, 1f
        ));

        Button minimize = new Button(this);
        minimize.setText("−");
        minimize.setTextSize(18);
        minimize.setContentDescription("Minimizar panel");

        header.addView(minimize, new LinearLayout.LayoutParams(
                dp(48), dp(44)
        ));
        minimize.setOnClickListener(v -> minimizePanel());

        panel.addView(header);

        makeDraggable(header, panelParams, panel);

        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);

        totalClicksLabel = new TextView(this);
        totalClicksLabel.setTextColor(Color.rgb(0, 120, 0));
        totalClicksLabel.setTextSize(16);
        totalClicksLabel.setText("Clics: 0");
        content.addView(totalClicksLabel);
        Button resetCounter = new Button(this);
        resetCounter.setText("Reset");
        resetCounter.setTextColor(Color.GREEN);
        resetCounter.setBackgroundColor(Color.BLACK);
        resetCounter.setOnClickListener(v -> {
            AutoClickService service = AutoClickService.getInstance();
            if (service != null) service.resetStats();
            totalClicksLabel.setText("Clics: 0");
        });
        content.addView(resetCounter, new LinearLayout.LayoutParams(dp(92), dp(38)));

        actualSpeedLabel = new TextView(this);
        actualSpeedLabel.setTextColor(Color.YELLOW);
        actualSpeedLabel.setTextSize(14);
        actualSpeedLabel.setText("Velocidad actual: 0/seg");
        content.addView(actualSpeedLabel);

        AutoClickService existing = AutoClickService.getInstance();
        if (existing != null) {
            existing.setStatsListener(statsListener);
        }

        LinearLayout clickButtons = new LinearLayout(this);
        clickButtons.setOrientation(LinearLayout.HORIZONTAL);

        Button start = new Button(this);
        start.setText("▶ INICIAR");
        start.setTextSize(13);
        start.setTextColor(Color.GREEN);
        start.setContentDescription("Iniciar clics");
        clickButtons.addView(start, new LinearLayout.LayoutParams(
                0, dp(44), 1f
        ));

        Button stop = new Button(this);
        stop.setText("■ DETENER");
        stop.setTextSize(13);
        stop.setTextColor(Color.RED);
        stop.setContentDescription("Detener clics");
        clickButtons.addView(stop, new LinearLayout.LayoutParams(
                0, dp(44), 1f
        ));

        content.addView(clickButtons);
        start.setOnClickListener(v -> startClicks());
        stop.setOnClickListener(v -> stopClicks());

        visualTrackingStatus = new TextView(this);
        visualTrackingStatus.setTextColor(Color.CYAN);
        visualTrackingStatus.setTextSize(13);
        visualTrackingStatus.setText("Seguimiento visual: detenido");
        content.addView(visualTrackingStatus);

        visualTrackingResults = new TextView(this);
        visualTrackingResults.setTextColor(Color.WHITE);
        visualTrackingResults.setTextSize(12);
        visualTrackingResults.setText("Esperando datos de captura...");
        content.addView(visualTrackingResults);

        Button startVisualTracking = new Button(this);
        startVisualTracking.setText("SEGUIMIENTO VISUAL");
        startVisualTracking.setTextColor(Color.CYAN);
        startVisualTracking.setOnClickListener(v -> {
            Intent permissionIntent = new Intent(this, CapturePermissionActivity.class);
            permissionIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(permissionIntent);
            visualTrackingStatus.setText("Seguimiento visual: esperando permiso");
        });
        content.addView(startVisualTracking, new LinearLayout.LayoutParams(-1, dp(42)));

        Button stopVisualTracking = new Button(this);
        stopVisualTracking.setText("DETENER SEGUIMIENTO");
        stopVisualTracking.setTextColor(Color.RED);
        stopVisualTracking.setOnClickListener(v -> {
            stopService(new Intent(this, ScreenCaptureService.class));
            visualTrackingStatus.setText("Seguimiento visual: detenido");
            if (visualTrackingResults != null) visualTrackingResults.setText("Seguimiento detenido.");
        });
        content.addView(stopVisualTracking, new LinearLayout.LayoutParams(-1, dp(40)));

        clickCountLabel = new TextView(this);
        clickCountLabel.setTextColor(Color.RED);
        clickCountLabel.setTextSize(15);
        clickCountLabel.setGravity(Gravity.CENTER);
        content.addView(clickCountLabel);

        LinearLayout clickButtonsGrid = new LinearLayout(this);
        clickButtonsGrid.setOrientation(LinearLayout.VERTICAL);
        clickCountButtons = new Button[6];

        for (int rowIndex = 0; rowIndex < 2; rowIndex++) {
            LinearLayout clickCountRow = new LinearLayout(this);
            clickCountRow.setOrientation(LinearLayout.HORIZONTAL);
            for (int columnIndex = 0; columnIndex < 3; columnIndex++) {
                final int count = rowIndex * 3 + columnIndex + 1;
                Button option = new Button(this);
                option.setTextSize(13);
                option.setPadding(dp(2), 0, dp(2), 0);
                clickCountButtons[count - 1] = option;
                clickCountRow.addView(option, new LinearLayout.LayoutParams(
                        0, dp(42), 1f
                ));
                option.setOnClickListener(v -> setClicksPerPoint(count));
            }
            clickButtonsGrid.addView(clickCountRow);
        }

        content.addView(clickButtonsGrid);
        updateClickCountButtons();

        coordinateLabel = new TextView(this);
        coordinateLabel.setTextColor(Color.CYAN);
        coordinateLabel.setTextSize(13);
        coordinateLabel.setText("Coordenada fija   X: " + selectedX + "    Y: " + selectedY);
        content.addView(coordinateLabel);

        Button chooseCoordinate = new Button(this);
        chooseCoordinate.setText("FIJAR COORDENADA");
        chooseCoordinate.setTextColor(Color.CYAN);
        chooseCoordinate.setOnClickListener(v -> beginCoordinateSelection());
        content.addView(chooseCoordinate, new LinearLayout.LayoutParams(-1, dp(42)));

        Button toggleSaltoMarkers = new Button(this);
        toggleSaltoMarkers.setText("MOSTRAR PUNTO SALTO");
        toggleSaltoMarkers.setTextColor(Color.CYAN);
        content.addView(toggleSaltoMarkers, new LinearLayout.LayoutParams(-1, dp(40)));
        toggleSaltoMarkers.setOnClickListener(v -> {
            setSaltoMarkersVisible(!saltoMarkersVisible);
            toggleSaltoMarkers.setText(saltoMarkersVisible ? "OCULTAR PUNTO SALTO" : "MOSTRAR PUNTO SALTO");
        });

        TextView saltoTitle = new TextView(this);
        saltoTitle.setText("SALTO – 1 PUNTO INDEPENDIENTE");
        saltoTitle.setTextColor(Color.CYAN);
        saltoTitle.setTextSize(15);
        saltoTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        content.addView(saltoTitle);

        TextView saltoHelp = new TextView(this);
        saltoHelp.setText("Arrastra el único círculo SALTO a la posición deseada. Realiza clics continuos en ese punto.");
        saltoHelp.setTextColor(Color.WHITE);
        saltoHelp.setTextSize(12);
        content.addView(saltoHelp);

        TextView saltoSpeedLabel = new TextView(this);
        saltoSpeedLabel.setTextColor(Color.YELLOW);
        saltoSpeedLabel.setText("Intervalo SALTO: " + saltoIntervalMs + " ms");
        content.addView(saltoSpeedLabel);

        SeekBar saltoSpeedSeek = new SeekBar(this);
        saltoSpeedSeek.setMax(900);
        saltoSpeedSeek.setProgress(saltoIntervalMs - 100);
        content.addView(saltoSpeedSeek, new LinearLayout.LayoutParams(-1, dp(40)));
        saltoSpeedSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                saltoIntervalMs = progress + 100;
                saltoSpeedLabel.setText("Intervalo SALTO: " + saltoIntervalMs + " ms");
                AutoClickService service = AutoClickService.getInstance();
                if (service != null) service.setSaltoInterval(saltoIntervalMs);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        });

        LinearLayout saltoButtons = new LinearLayout(this);
        saltoButtons.setOrientation(LinearLayout.HORIZONTAL);
        Button startSalto = new Button(this);
        startSalto.setText("▶ INICIAR SALTO");
        startSalto.setTextColor(Color.GREEN);
        saltoButtons.addView(startSalto, new LinearLayout.LayoutParams(0, dp(44), 1f));
        Button stopSalto = new Button(this);
        stopSalto.setText("■ DETENER SALTO");
        stopSalto.setTextColor(Color.RED);
        saltoButtons.addView(stopSalto, new LinearLayout.LayoutParams(0, dp(44), 1f));
        content.addView(saltoButtons);
        startSalto.setOnClickListener(v -> startSalto());
        stopSalto.setOnClickListener(v -> stopSalto());

        configuredSpeedLabel = new TextView(this);
        configuredSpeedLabel.setTextColor(Color.YELLOW);
        configuredSpeedLabel.setTextSize(15);
        configuredSpeedLabel.setGravity(Gravity.CENTER);
        updateConfiguredSpeedLabel();
        content.addView(configuredSpeedLabel);

        SeekBar speedSeek = new SeekBar(this);
        speedSeek.setMax(MAX_CLICKS_PER_SECOND - 1);
        speedSeek.setProgress(clicksPerSecond - 1);
        content.addView(speedSeek, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42)
        ));

        speedSeek.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
                    @Override
                    public void onProgressChanged(
                            SeekBar seekBar, int progress, boolean fromUser
                    ) {
                        if (fromUser) {
                            setSpeed(progress + 1);
                        }
                    }

                    @Override
                    public void onStartTrackingTouch(SeekBar seekBar) {
                    }

                    @Override
                    public void onStopTrackingTouch(SeekBar seekBar) {
                    }
                }
        );

        Button fastButton = new Button(this);
        fastButton.setText("FAST → 100 CPS");
        fastButton.setTextColor(Color.YELLOW);
        fastButton.setBackgroundColor(Color.BLACK);
        fastButton.setOnClickListener(v -> setSpeed(100));
        content.addView(fastButton, new LinearLayout.LayoutParams(-1, dp(38)));

        TextView multiLabel = new TextView(this);
        multiLabel.setTextColor(Color.YELLOW);
        multiLabel.setText("FURIOS   Multi Interval: " + multiInterval);
        content.addView(multiLabel);
        SeekBar multiSeek = new SeekBar(this);
        multiSeek.setMax(MAX_MULTI_INTERVAL - 1);
        multiSeek.setProgress(multiInterval - 1);
        multiSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    multiInterval = progress + 1;
                    multiLabel.setText("FURIOS   Multi Interval: " + multiInterval);
                    AutoClickService service = AutoClickService.getInstance();
                    if (service != null) service.setInterval(cycleIntervalMs());
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        });
        content.addView(multiSeek);

        Button close = new Button(this);
        close.setText("✕ Cerrar panel");
        close.setOnClickListener(v -> {
            stopAllClickEngines();
            stopSelf();
        });
        content.addView(close);

        panel.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ));

        FrameLayout resizeArea = new FrameLayout(this);
        TextView resizeHandle = new TextView(this);
        resizeHandle.setText("◢");
        resizeHandle.setTextColor(Color.DKGRAY);
        resizeHandle.setTextSize(25);
        resizeHandle.setGravity(Gravity.CENTER);

        FrameLayout.LayoutParams handleParams =
                new FrameLayout.LayoutParams(
                        dp(44), dp(32), Gravity.RIGHT | Gravity.BOTTOM
                );
        resizeArea.addView(resizeHandle, handleParams);
        panel.addView(resizeArea, new LinearLayout.LayoutParams(
                -1, dp(32)
        ));

        makeResizable(resizeHandle);
        wm.addView(panel, panelParams);
    }

    private void startClicks() {
        AutoClickService service = AutoClickService.getInstance();

        if (service == null) {
            Toast.makeText(
                    this,
                    "Activa AutoClicker en Accesibilidad",
                    Toast.LENGTH_LONG
            ).show();

            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            return;
        }

        updateClickPosition();
        service.setStatsListener(statsListener);
        service.setClicksPerPoint(clicksPerPoint);
        service.setInterval(cycleIntervalMs());
        service.startClicks();
        updatePanelStatus(true);


        Toast.makeText(
                this, "Clics iniciados", Toast.LENGTH_SHORT
        ).show();
    }

    private void stopClicks() {
        AutoClickService service = AutoClickService.getInstance();
        if (service != null) {
            service.stopClicks();
        }
        updatePanelStatus(false);


        Toast.makeText(
                this, "Clics detenidos", Toast.LENGTH_SHORT
        ).show();
    }

    private void updatePanelStatus(boolean running) {
        if (statusTitle != null) {
            statusTitle.setText(running ? "AUTOCLICK Activado" : "AUTOCLICK Desactivado");
            statusTitle.setTextColor(running ? Color.GREEN : Color.RED);
        }
    }

    private void minimizePanel() {
        if (minimized || panel == null) return;

        try {
            wm.removeView(panel);
        } catch (IllegalArgumentException ignored) {
        }

        createMiniBubble();
        minimized = true;
    }

    private void createMiniBubble() {
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        miniBubble = new LinearLayout(this);
        miniBubble.setOrientation(LinearLayout.HORIZONTAL);
        miniBubble.setGravity(Gravity.CENTER);
        miniBubble.setPadding(dp(4), dp(2), dp(4), dp(2));

        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.BLACK);
        background.setCornerRadius(dp(8));
        background.setStroke(dp(2), Color.GREEN);
        miniBubble.setBackground(background);

        TextView dragHandle = new TextView(this);
        dragHandle.setText("☰");
        dragHandle.setTextSize(20);
        dragHandle.setTextColor(Color.WHITE);
        dragHandle.setGravity(Gravity.CENTER);
        dragHandle.setContentDescription("Arrastrar panel minimizado");
        miniBubble.addView(dragHandle, new LinearLayout.LayoutParams(
                dp(38), dp(48)
        ));

        Button play = new Button(this);
        play.setText("▶");
        play.setTextSize(16);
        play.setContentDescription("Iniciar clics");
        miniBubble.addView(play, new LinearLayout.LayoutParams(
                dp(48), dp(48)
        ));
        play.setOnClickListener(v -> startClicks());

        Button stop = new Button(this);
        stop.setText("■");
        stop.setTextSize(16);
        stop.setContentDescription("Detener clics");
        miniBubble.addView(stop, new LinearLayout.LayoutParams(
                dp(48), dp(48)
        ));
        stop.setOnClickListener(v -> stopClicks());

        Button saltoPlay = new Button(this);
        saltoPlay.setText("S▶");
        saltoPlay.setTextSize(13);
        saltoPlay.setContentDescription("Reanudar SALTO");
        miniBubble.addView(saltoPlay, new LinearLayout.LayoutParams(
                dp(42), dp(48)
        ));
        saltoPlay.setOnClickListener(v -> startSalto());

        Button saltoStop = new Button(this);
        saltoStop.setText("S■");
        saltoStop.setTextSize(13);
        saltoStop.setContentDescription("Pausar SALTO");
        miniBubble.addView(saltoStop, new LinearLayout.LayoutParams(
                dp(42), dp(48)
        ));
        saltoStop.setOnClickListener(v -> stopSalto());

        Button expand = new Button(this);
        expand.setText("↗");
        expand.setTextSize(18);
        expand.setContentDescription("Expandir panel");
        miniBubble.addView(expand, new LinearLayout.LayoutParams(
                dp(44), dp(48)
        ));
        expand.setOnClickListener(v -> expandPanel());

        miniParams = new WindowManager.LayoutParams(
                -2, -2, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        miniParams.gravity = Gravity.TOP | Gravity.START;
        miniParams.x = Math.max(0, screenWidth - dp(230));
        miniParams.y = dp(120);

        wm.addView(miniBubble, miniParams);
        makeMiniDraggable(dragHandle);
    }

    private void startSalto() {
        AutoClickService service = AutoClickService.getInstance();
        if (service == null) {
            Toast.makeText(this, "Activa primero el servicio de accesibilidad", Toast.LENGTH_SHORT).show();
            return;
        }
        service.setSaltoInterval(saltoIntervalMs);
        updateSaltoPositions(service);
        setSaltoMarkersVisible(false);
        service.startSalto();
    }

    private void stopSalto() {
        AutoClickService service = AutoClickService.getInstance();
        if (service != null) service.stopSalto();
    }

    private void expandPanel() {
        if (!minimized || panel == null) return;

        try {
            if (miniBubble != null) {
                wm.removeView(miniBubble);
            }
        } catch (IllegalArgumentException ignored) {
        }

        miniBubble = null;
        refreshScreenSize();
        keepPanelInsideScreen();
        wm.addView(panel, panelParams);
        minimized = false;
    }

    private void makeMiniDraggable(View dragHandle) {
        dragHandle.setOnTouchListener(new View.OnTouchListener() {
            private float startX;
            private float startY;
            private int originalX;
            private int originalY;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        refreshScreenSize();
                        startX = event.getRawX();
                        startY = event.getRawY();
                        originalX = miniParams.x;
                        originalY = miniParams.y;
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        refreshScreenSize();
                        int dx = Math.round(event.getRawX() - startX);
                        int dy = Math.round(event.getRawY() - startY);

                        miniParams.x = clamp(
                                originalX + dx,
                                0,
                                Math.max(0, screenWidth - miniBubble.getWidth())
                        );
                        miniParams.y = clamp(
                                originalY + dy,
                                0,
                                Math.max(0, screenHeight - miniBubble.getHeight())
                        );

                        try {
                            wm.updateViewLayout(miniBubble, miniParams);
                        } catch (IllegalArgumentException ignored) {
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        return true;

                    default:
                        return true;
                }
            }
        });
    }

    private void setClicksPerPoint(int count) {
        clicksPerPoint = clamp(count, 1, 6);
        updateClickCountButtons();

        AutoClickService service = AutoClickService.getInstance();
        if (service != null) {
            service.setClicksPerPoint(clicksPerPoint);
            service.setInterval(cycleIntervalMs());
        }
    }

    private String presetDots(int count, boolean selected) {
        StringBuilder dots = new StringBuilder();
        for (int i = 0; i < count; i++) dots.append(selected ? '●' : '•');
        return dots.toString();
    }

    private void updateClickCountButtons() {
        if (clickCountLabel != null) {
            clickCountLabel.setText("Clics por punto: " + clicksPerPoint);
        }

        if (clickCountButtons == null) return;

        for (int i = 0; i < clickCountButtons.length; i++) {
            Button option = clickCountButtons[i];
            boolean selected = (i + 1) == clicksPerPoint;
            option.setText(presetDots(i + 1, selected));
            option.setBackgroundColor(Color.BLACK);
            option.setTextColor(selected ? Color.GREEN : Color.RED);
        }
    }

    private void setSpeed(int speed) {
        clicksPerSecond = clamp(speed, 1, MAX_CLICKS_PER_SECOND);
        updateConfiguredSpeedLabel();

        AutoClickService service = AutoClickService.getInstance();
        if (service != null) {
            service.setInterval(cycleIntervalMs());
        }
    }

    private void changeSpeed(int change) {
        clicksPerSecond = clamp(
                clicksPerSecond + change,
                1,
                MAX_CLICKS_PER_SECOND
        );
        updateConfiguredSpeedLabel();

        AutoClickService service = AutoClickService.getInstance();
        if (service != null) {
            service.setInterval(cycleIntervalMs());
        }
    }

    private long cycleIntervalMs() {
        long interval = (1000L * clicksPerPoint) / Math.max(1, clicksPerSecond);
        return Math.max(MIN_INTERVAL_MS * clicksPerPoint, interval) * multiInterval;
    }

    private void updateConfiguredSpeedLabel() {
        if (configuredSpeedLabel != null) {
            configuredSpeedLabel.setText(
                    "Clicks por Segundo -> " + clicksPerSecond
                            + "     Intervalo MS -> " + cycleIntervalMs()
            );
        }
    }

    private GradientDrawable createPanelBackground() {
        GradientDrawable fallback = new GradientDrawable();
        fallback.setColor(Color.BLACK);
        fallback.setCornerRadius(dp(5));
        fallback.setStroke(dp(2), Color.rgb(0, 190, 0));
        return fallback;
    }

    private void loadRingBackgroundImage() {
        new Thread(() -> {
            Bitmap downloaded;
            HttpURLConnection connection = null;
            try {
                URL imageUrl = new URL(
                        "https://static.boombang.tv/resources/uploads/"
                                + "ring-playero-ropero-vip-20260923-v2.png"
                );
                connection = (HttpURLConnection) imageUrl.openConnection();
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(15000);
                connection.setRequestMethod("GET");
                connection.setDoInput(true);
                connection.connect();

                try (java.io.InputStream stream = connection.getInputStream()) {
                    downloaded = BitmapFactory.decodeStream(stream);
                }
            } catch (Exception ignored) {
                return;
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }

            if (downloaded == null) return;

            Bitmap image = downloaded;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (panel == null) return;

                int targetWidth = Math.max(1, panelWidth);
                int targetHeight = Math.max(1, panelHeight);
                float targetRatio = targetWidth / (float) targetHeight;
                float imageRatio = image.getWidth() / (float) image.getHeight();

                Bitmap cropped = image;
                if (imageRatio > targetRatio) {
                    int cropWidth = Math.max(
                            1, Math.min(image.getWidth(),
                                    Math.round(image.getHeight() * targetRatio))
                    );
                    int left = (image.getWidth() - cropWidth) / 2;
                    cropped = Bitmap.createBitmap(
                            image, left, 0, cropWidth, image.getHeight()
                    );
                } else if (imageRatio < targetRatio) {
                    int cropHeight = Math.max(
                            1, Math.min(image.getHeight(),
                                    Math.round(image.getWidth() / targetRatio))
                    );
                    int top = (image.getHeight() - cropHeight) / 2;
                    cropped = Bitmap.createBitmap(
                            image, 0, top, image.getWidth(), cropHeight
                    );
                }

                BitmapDrawable photo = new BitmapDrawable(getResources(), cropped);
                photo.setGravity(Gravity.FILL);
                ColorDrawable softOverlay = new ColorDrawable(
                        Color.argb(78, 255, 255, 255)
                );
                LayerDrawable layers = new LayerDrawable(
                        new Drawable[]{photo, softOverlay}
                );
                panel.setBackground(layers);
            });
        }).start();
    }

    private void makeResizable(View handle) {
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float startX;
            private float startY;
            private int originalWidth;
            private int originalHeight;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        refreshScreenSize();
                        startX = event.getRawX();
                        startY = event.getRawY();
                        originalWidth = panelWidth;
                        originalHeight = panelHeight;
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        refreshScreenSize();
                        int dx = Math.round(event.getRawX() - startX);
                        int dy = Math.round(event.getRawY() - startY);

                        panelWidth = clamp(
                                originalWidth + dx,
                                dp(MIN_PANEL_WIDTH),
                                Math.max(dp(MIN_PANEL_WIDTH), screenWidth)
                        );
                        panelHeight = clamp(
                                originalHeight + dy,
                                dp(MIN_PANEL_HEIGHT),
                                Math.max(dp(MIN_PANEL_HEIGHT), screenHeight)
                        );

                        panelParams.width = panelWidth;
                        panelParams.height = panelHeight;
                        keepPanelInsideScreen();

                        try {
                            wm.updateViewLayout(panel, panelParams);
                        } catch (IllegalArgumentException ignored) {
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        return true;

                    default:
                        return true;
                }
            }
        });
    }

    private void createSaltoMarkers(int type) {
        SharedPreferences prefs = getSharedPreferences(SALTO_PREFS, MODE_PRIVATE);
        int[] colors = {Color.rgb(40, 150, 255)};
        int[] startX = {dp(180)};
        for (int i = 0; i < 1; i++) {
            final int index = i;
            TextView point = new TextView(this);
            point.setText("S");
            point.setTextColor(Color.WHITE);
            point.setTextSize(11);
            point.setGravity(Gravity.CENTER);
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(Color.argb(70, 0, 0, 0));
            shape.setShape(GradientDrawable.OVAL);
            shape.setStroke(dp(3), colors[i]);
            point.setBackground(shape);
            saltoMarkers[i] = point;

            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    dp(42), dp(42), type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
            );
            params.gravity = Gravity.TOP | Gravity.START;
            params.x = prefs.getInt("x" + i, startX[i]);
            params.y = prefs.getInt("y" + i, dp(650));
            saltoMarkerParams[i] = params;
            refreshScreenSize();
            params.x = clamp(params.x, 0, Math.max(0, screenWidth - params.width));
            params.y = clamp(params.y, 0, Math.max(0, screenHeight - params.height));
            params.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            point.setVisibility(View.GONE);
            wm.addView(point, params);
            makeSaltoMarkerDraggable(point, params, index);
        }
        AutoClickService service = AutoClickService.getInstance();
        if (service != null) updateSaltoPositions(service);
    }

    private void setSaltoMarkersVisible(boolean visible) {
        saltoMarkersVisible = visible;
        for (int i = 0; i < saltoMarkers.length; i++) {
            TextView point = saltoMarkers[i];
            WindowManager.LayoutParams params = saltoMarkerParams[i];
            if (point == null || params == null) continue;
            if (visible) {
                params.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
                point.setVisibility(View.VISIBLE);
            } else {
                params.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
                point.setVisibility(View.GONE);
            }
            try { wm.updateViewLayout(point, params); }
            catch (IllegalArgumentException ignored) { }
        }
    }

    private void updateSaltoPositions(AutoClickService service) {
        for (int i = 0; i < 1; i++) {
            WindowManager.LayoutParams params = saltoMarkerParams[i];
            if (params == null) continue;
            service.setSaltoPoint(i,
                    params.x + params.width / 2,
                    params.y + params.height / 2);
        }
    }

    private void makeSaltoMarkerDraggable(
            View view, WindowManager.LayoutParams params, int index) {
        view.setOnTouchListener(new View.OnTouchListener() {
            private float startX, startY;
            private int originalX, originalY;
            @Override public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        refreshScreenSize();
                        startX = event.getRawX();
                        startY = event.getRawY();
                        originalX = params.x;
                        originalY = params.y;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        refreshScreenSize();
                        params.x = clamp(originalX + Math.round(event.getRawX() - startX),
                                0, Math.max(0, screenWidth - params.width));
                        params.y = clamp(originalY + Math.round(event.getRawY() - startY),
                                0, Math.max(0, screenHeight - params.height));
                        try { wm.updateViewLayout(view, params); }
                        catch (IllegalArgumentException ignored) { return true; }
                        AutoClickService service = AutoClickService.getInstance();
                        if (service != null) {
                            service.setSaltoPoint(index,
                                    params.x + params.width / 2,
                                    params.y + params.height / 2);
                        }
                        getSharedPreferences(SALTO_PREFS, MODE_PRIVATE).edit()
                                .putInt("x" + index, params.x)
                                .putInt("y" + index, params.y)
                                .apply();
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        return true;
                    default:
                        return true;
                }
            }
        });
    }

    private void keepPanelInsideScreen() {
        refreshScreenSize();
        if (panelParams == null) return;

        panelParams.x = clamp(
                panelParams.x,
                0,
                Math.max(0, screenWidth - panelParams.width)
        );
        panelParams.y = clamp(
                panelParams.y,
                0,
                Math.max(0, screenHeight - panelParams.height)
        );
    }

    private void updateClickPosition() {
        if (selectedX <= 0 || selectedY <= 0) return;
        if (coordinateLabel != null) {
            coordinateLabel.setText("Coordenada fija   X: " + selectedX + "    Y: " + selectedY);
        }
        AutoClickService service = AutoClickService.getInstance();
        if (service != null) service.setPosition(selectedX, selectedY);
    }

    private void beginCoordinateSelection() {
        if (coordinatePicker != null || wm == null) return;

        FrameLayout picker = new FrameLayout(this);
        picker.setBackgroundColor(Color.TRANSPARENT);
        picker.setClickable(true);
        picker.setOnTouchListener((view, event) -> {
            if (event.getAction() == MotionEvent.ACTION_UP) {
                selectedX = Math.max(1, Math.round(event.getRawX()));
                selectedY = Math.max(1, Math.round(event.getRawY()));
                getSharedPreferences(COORDINATE_PREFS, MODE_PRIVATE).edit()
                        .putInt("x", selectedX)
                        .putInt("y", selectedY)
                        .apply();
                updateClickPosition();
                finishCoordinateSelection();
                Toast.makeText(this, "Coordenada fija guardada", Toast.LENGTH_SHORT).show();
            }
            return true;
        });

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        coordinatePickerParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        coordinatePickerParams.gravity = Gravity.TOP | Gravity.START;
        coordinatePicker = picker;
        if (panel != null) panel.setVisibility(View.GONE);
        try {
            wm.addView(coordinatePicker, coordinatePickerParams);
            coordinatePickerHandler.removeCallbacks(coordinatePickerTimeout);
        if (trackingReceiverRegistered) {
            try { unregisterReceiver(trackingReceiver); } catch (IllegalArgumentException ignored) { }
            trackingReceiverRegistered = false;
        }
            coordinatePickerHandler.postDelayed(coordinatePickerTimeout, 15000L);
            Toast.makeText(this, "Toca una vez el lugar para fijar la coordenada", Toast.LENGTH_LONG).show();
        } catch (RuntimeException error) {
            finishCoordinateSelection();
            Toast.makeText(this, "No se pudo activar la selección", Toast.LENGTH_SHORT).show();
        }
    }

    private final Runnable coordinatePickerTimeout = () -> {
        finishCoordinateSelection();
        Toast.makeText(this, "Selección cancelada", Toast.LENGTH_SHORT).show();
    };

    private void finishCoordinateSelection() {
        coordinatePickerHandler.removeCallbacks(coordinatePickerTimeout);
        removeViewSafely(coordinatePicker);
        coordinatePicker = null;
        coordinatePickerParams = null;
        if (panel != null && !minimized) panel.setVisibility(View.VISIBLE);
    }

    private void makeDraggable(
            View touchView,
            WindowManager.LayoutParams params,
            View view
    ) {
        touchView.setOnTouchListener(new View.OnTouchListener() {
            private float startX;
            private float startY;
            private int originalX;
            private int originalY;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        refreshScreenSize();
                        startX = event.getRawX();
                        startY = event.getRawY();
                        originalX = params.x;
                        originalY = params.y;
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        refreshScreenSize();
                        int dx = Math.round(event.getRawX() - startX);
                        int dy = Math.round(event.getRawY() - startY);

                        params.x = originalX + dx;
                        params.y = originalY + dy;

                        int maxX = Math.max(0, screenWidth - panelWidth);
                        int maxY = Math.max(0, screenHeight - panelHeight);

                        params.x = clamp(params.x, 0, maxX);
                        params.y = clamp(params.y, 0, maxY);

                        try {
                            wm.updateViewLayout(view, params);
                        } catch (IllegalArgumentException ignored) {
                            return true;
                        }

                        return true;

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        return true;

                    default:
                        return true;
                }
            }
        });
    }

    private int dp(int value) {
        return (int) (
                value * getResources().getDisplayMetrics().density + 0.5f
        );
    }

    private int clamp(int value, int min, int max) {
        if (max < min) max = min;
        return Math.max(min, Math.min(value, max));
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void stopAllClickEngines() {
        AutoClickService service = AutoClickService.getInstance();
        if (service != null) {
            service.stopClicks();
            service.stopSalto();
            service.setStatsListener(null);
        }
    }

    @Override
    public void onDestroy() {
        // Cerrar o destruir el panel siempre debe detener TODOS los motores.
        stopAllClickEngines();

        if (wm != null) {
            removeViewSafely(panel);
            removeViewSafely(coordinatePicker);
            for (TextView saltoMarker : saltoMarkers) removeViewSafely(saltoMarker);
            removeViewSafely(miniBubble);
        }

        coordinatePickerHandler.removeCallbacks(coordinatePickerTimeout);
        panel = null;
        coordinatePicker = null;
        for (int i = 0; i < saltoMarkers.length; i++) saltoMarkers[i] = null;
        miniBubble = null;

        super.onDestroy();
    }

    private void removeViewSafely(View view) {
        if (view == null || wm == null) return;

        try {
            wm.removeView(view);
        } catch (IllegalArgumentException ignored) {
        }
    }
}
