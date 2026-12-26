package com.autoclicker.android;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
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
    private FrameLayout panel;
    private LinearLayout content;
    private LinearLayout miniBubble;

    private View coordinatePicker;
    private WindowManager.LayoutParams coordinatePickerParams;
    private final Handler coordinatePickerHandler = new Handler(Looper.getMainLooper());
    private static final String COORDINATE_PREFS = "fixed_click_coordinate";
    private static final String SALTO_PREFS = "salto_coordinates";
    private static final String SETTINGS_PREFS = "panel_settings";
    private static final int PANEL_NOTIFICATION_ID = 903;
    private static final String PANEL_CHANNEL_ID = "panel";
    private int selectedX = 324;
    private int selectedY = 524;
    private int saltoX = 250;
    private int saltoY = 600;
    private int saltoIntervalMs = 100;
    private TextView saltoCoordinateLabel;
    private TextView totalClicksLabel;
    private TextView actualSpeedLabel;
    private TextView configuredSpeedLabel;
    private TextView clickCountLabel;
    private TextView statusTitle;
    private Button[] clickCountButtons;

    private WindowManager.LayoutParams panelParams;
    private WindowManager.LayoutParams miniParams;
    private int clicksPerSecond = 45;
    private int clicksPerPoint = 1;
    private boolean useNode = true;
    private int multiInterval = 1;
    private TextView coordinateLabel;
    private int panelWidth = 360;
    private int panelHeight = 320;
    private int screenWidth;
    private int screenHeight;

    private boolean minimized = false;
    private int overlayType;

    private static final int MIN_PANEL_WIDTH = 200;
    private static final int MIN_PANEL_HEIGHT = 180;
    private static final int MAX_CLICKS_PER_SECOND = 60;
    private static final int MAX_MULTI_INTERVAL = 10;
    private static final int MIN_INTERVAL_MS = 12;
    private static final int DRAG_THRESHOLD_DP = 3;
    private static final int EDGE_LEFT = 1, EDGE_TOP = 2, EDGE_RIGHT = 4, EDGE_BOTTOM = 8;

    private final AutoClickService.StatsListener statsListener =
            (total, rate) -> {
                if (totalClicksLabel != null) {
                    totalClicksLabel.setText("CLICS  " + total);
                }
                if (actualSpeedLabel != null) {
                    actualSpeedLabel.setText(
                            "ACTUAL  " + rate + "/s"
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

        createPanelChannel();
        startForeground(PANEL_NOTIFICATION_ID, buildPanelNotification());

        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        refreshScreenSize();

        // Tamaño inicial adaptable: aprovecha la pantalla sin salirse de ella.
        panelWidth = Math.min(dp(380), Math.max(dp(280), screenWidth - dp(24)));
        panelHeight = Math.min(dp(560), Math.max(dp(300), screenHeight - dp(80)));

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
        panelParams.x = dp(12);
        panelParams.y = dp(30);

        SharedPreferences cp = getSharedPreferences(COORDINATE_PREFS, MODE_PRIVATE);
        selectedX = cp.getInt("x", selectedX);
        selectedY = cp.getInt("y", selectedY);
        SharedPreferences sp = getSharedPreferences(SALTO_PREFS, MODE_PRIVATE);
        saltoX = sp.getInt("x", saltoX);
        saltoY = sp.getInt("y", saltoY);
        SharedPreferences st = getSharedPreferences(SETTINGS_PREFS, MODE_PRIVATE);
        clicksPerSecond = clamp(st.getInt("cps", clicksPerSecond), 1, MAX_CLICKS_PER_SECOND);
        clicksPerPoint = st.getInt("cpp", clicksPerPoint);
        multiInterval = st.getInt("multi", multiInterval);
        saltoIntervalMs = st.getInt("saltoMs", saltoIntervalMs);
        panelWidth = clamp(st.getInt("w", panelWidth), dp(MIN_PANEL_WIDTH), screenWidth);
        panelHeight = clamp(st.getInt("h", panelHeight), dp(MIN_PANEL_HEIGHT), screenHeight);
        panelParams.width = panelWidth;
        panelParams.height = panelHeight;
        panelParams.x = clamp(st.getInt("x", panelParams.x), 0, Math.max(0, screenWidth - panelWidth));
        panelParams.y = clamp(st.getInt("y", panelParams.y), 0, Math.max(0, screenHeight - panelHeight));
        useNode = st.getBoolean("useNode", true);
        createPanel(type);
        updateClickPosition();
        updateSaltoPosition();
    }

    private void refreshScreenSize() {
        if (wm == null) return;

        DisplayMetrics metrics = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(metrics);

        screenWidth = metrics.widthPixels;
        screenHeight = metrics.heightPixels;
    }

    private void createPanel(int type) {
        overlayType = type;
        panel = new FrameLayout(this);
        panel.setBackground(createPanelBackground());
        LinearLayout panelContent = new LinearLayout(this);
        panelContent.setOrientation(LinearLayout.VERTICAL);
        panelContent.setPadding(dp(9), dp(8), dp(9), dp(6));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), dp(2), dp(2), dp(4));

        statusTitle = new TextView(this);
        statusTitle.setText("SCG-92  •  DETENIDO");
        statusTitle.setTextColor(Color.RED);
        statusTitle.setTextSize(15);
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

        panelContent.addView(header);

        makeDraggable(header, panelParams, panel);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(7), dp(6), dp(7), dp(12));
        scroll.addView(content);

        totalClicksLabel = new TextView(this);
        totalClicksLabel.setTextColor(Color.WHITE);
        totalClicksLabel.setTextSize(15);
        totalClicksLabel.setTypeface(null, android.graphics.Typeface.BOLD);
        totalClicksLabel.setText("CLICS  0");
        Button resetCounter = new Button(this);
        resetCounter.setText("Reset");
        resetCounter.setTextColor(Color.GREEN);
        resetCounter.setBackgroundColor(Color.BLACK);
        resetCounter.setOnClickListener(v -> {
            AutoClickService service = AutoClickService.getInstance();
            if (service != null) service.resetStats();
            totalClicksLabel.setText("CLICS  0");
        });
        content.addView(resetCounter, new LinearLayout.LayoutParams(dp(92), dp(38)));

        actualSpeedLabel = new TextView(this);
        actualSpeedLabel.setTextColor(Color.CYAN);
        actualSpeedLabel.setTextSize(13);
        actualSpeedLabel.setText("ACTUAL  0/s");

        LinearLayout statsRow = new LinearLayout(this);
        statsRow.setOrientation(LinearLayout.HORIZONTAL);
        statsRow.setGravity(Gravity.CENTER_VERTICAL);
        statsRow.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable statsBackground = new GradientDrawable();
        statsBackground.setColor(Color.rgb(18, 29, 39));
        statsBackground.setCornerRadius(dp(11));
        statsBackground.setStroke(dp(1), Color.rgb(0, 190, 170));
        statsRow.setBackground(statsBackground);
        statsRow.addView(totalClicksLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        statsRow.addView(actualSpeedLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        panelContent.addView(statsRow, new LinearLayout.LayoutParams(-1, -2));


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

        start.setBackground(createActionBackground(Color.rgb(0, 220, 150), Color.BLACK));
        stop.setBackground(createActionBackground(Color.rgb(0, 220, 150), Color.BLACK));
        start.setTextColor(Color.WHITE);
        stop.setTextColor(Color.WHITE);
        start.setOnClickListener(v -> startClicks());
        stop.setOnClickListener(v -> stopClicks());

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
        content.addView(coordinateLabel);
        Button chooseCoordinate = new Button(this);
        chooseCoordinate.setText("FIJAR COORDENADA");
        chooseCoordinate.setOnClickListener(v -> beginCoordinateSelection(false));
        content.addView(chooseCoordinate, new LinearLayout.LayoutParams(-1, dp(40)));

        TextView saltoTitle = new TextView(this);
        saltoTitle.setText("SALTO INDEPENDIENTE");
        saltoTitle.setTextColor(Color.CYAN);
        saltoTitle.setTextSize(15);
        saltoTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        content.addView(saltoTitle);
        saltoCoordinateLabel = new TextView(this);
        saltoCoordinateLabel.setTextColor(Color.CYAN);
        content.addView(saltoCoordinateLabel);
        Button chooseSaltoCoordinate = new Button(this);
        chooseSaltoCoordinate.setText("FIJAR COORDENADA SALTO");
        chooseSaltoCoordinate.setOnClickListener(v -> beginCoordinateSelection(true));
        content.addView(chooseSaltoCoordinate, new LinearLayout.LayoutParams(-1, dp(40)));
        TextView saltoSpeedLabel = new TextView(this);
        saltoSpeedLabel.setTextColor(Color.YELLOW);
        saltoSpeedLabel.setText("Intervalo SALTO: " + saltoIntervalMs + " ms");
        content.addView(saltoSpeedLabel);
        SeekBar saltoSpeedSeek = new SeekBar(this);
        saltoSpeedSeek.setMax(130);
        saltoIntervalMs = clamp(saltoIntervalMs, 20, 150);
        saltoSpeedSeek.setProgress(saltoIntervalMs - 20);
        content.addView(saltoSpeedSeek, new LinearLayout.LayoutParams(-1, dp(38)));
        saltoSpeedSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                saltoIntervalMs = progress + 20;
                saltoSpeedLabel.setText("Intervalo SALTO: " + saltoIntervalMs + " ms");
                AutoClickService service = AutoClickService.getInstance();
                if (service != null) service.setSaltoInterval(saltoIntervalMs);
                saveSettings();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        });
        LinearLayout saltoButtons = new LinearLayout(this);
        saltoButtons.setOrientation(LinearLayout.HORIZONTAL);
        Button startSalto = new Button(this);
        startSalto.setText("▶ INICIAR");
        startSalto.setTextSize(13);
        startSalto.setTextColor(Color.WHITE);
        startSalto.setContentDescription("Iniciar SALTO");
        saltoButtons.addView(startSalto, new LinearLayout.LayoutParams(0, dp(44), 1f));
        Button stopSalto = new Button(this);
        stopSalto.setText("■ DETENER");
        stopSalto.setTextSize(13);
        stopSalto.setTextColor(Color.WHITE);
        stopSalto.setContentDescription("Detener SALTO");
        saltoButtons.addView(stopSalto, new LinearLayout.LayoutParams(0, dp(44), 1f));
        startSalto.setBackground(createActionBackground(Color.RED, Color.rgb(190, 25, 40)));
        stopSalto.setBackground(createActionBackground(Color.RED, Color.rgb(190, 25, 40)));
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

        LinearLayout speedTune = new LinearLayout(this);
        speedTune.setOrientation(LinearLayout.HORIZONTAL);
        Button slower = new Button(this);
        slower.setText("−5");
        slower.setOnClickListener(v -> changeSpeed(-5));
        Button faster = new Button(this);
        faster.setText("+5");
        faster.setOnClickListener(v -> changeSpeed(5));
        speedTune.addView(slower, new LinearLayout.LayoutParams(0, dp(38), 1f));
        speedTune.addView(faster, new LinearLayout.LayoutParams(0, dp(38), 1f));
        content.addView(speedTune);

        Button nodeToggle = new Button(this);
        nodeToggle.setOnClickListener(v -> {
            useNode = !useNode;
            ((Button) v).setText(useNode ? "MODO: BOTÓN (nodo)" : "MODO: COORDENADA");
            AutoClickService s = AutoClickService.getInstance();
            if (s != null) s.setUseNode(useNode);
            saveSettings();
        });
        nodeToggle.setText(useNode ? "MODO: BOTÓN (nodo)" : "MODO: COORDENADA");
        content.addView(nodeToggle, new LinearLayout.LayoutParams(-1, dp(40)));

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
        fastButton.setText("FAST → 60 CPS");
        fastButton.setTextColor(Color.YELLOW);
        fastButton.setBackgroundColor(Color.BLACK);
        fastButton.setOnClickListener(v -> setSpeed(60));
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
                    saveSettings();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        });
        content.addView(multiSeek);

        Button close = new Button(this);
        close.setText("✕ Cerrar panel");
        close.setOnClickListener(v -> stopSelf());
        content.addView(close);

        panelContent.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ));

        // Controles principales fijos: nunca quedan ocultos al desplazar ajustes.
        LinearLayout actionBar = new LinearLayout(this);
        actionBar.setOrientation(LinearLayout.HORIZONTAL);
        actionBar.setPadding(dp(2), dp(5), dp(2), dp(5));
        actionBar.addView(clickButtons, new LinearLayout.LayoutParams(-1, dp(48)));
        panelContent.addView(actionBar, new LinearLayout.LayoutParams(-1, -2));

        panelContent.addView(new View(this), new LinearLayout.LayoutParams(-1, dp(12)));
        panel.addView(panelContent, new FrameLayout.LayoutParams(-1, -1));

        FrameLayout resizeOverlay = new FrameLayout(this);
        resizeOverlay.setClipChildren(false);
        addResizeHandle(resizeOverlay, Gravity.TOP, EDGE_TOP);
        addResizeHandle(resizeOverlay, Gravity.BOTTOM, EDGE_BOTTOM);
        addResizeHandle(resizeOverlay, Gravity.LEFT, EDGE_LEFT);
        addResizeHandle(resizeOverlay, Gravity.RIGHT, EDGE_RIGHT);
        addResizeCorner(resizeOverlay, Gravity.TOP | Gravity.LEFT, EDGE_TOP | EDGE_LEFT, "↖");
        addResizeCorner(resizeOverlay, Gravity.TOP | Gravity.RIGHT, EDGE_TOP | EDGE_RIGHT, "↗");
        addResizeCorner(resizeOverlay, Gravity.BOTTOM | Gravity.LEFT, EDGE_BOTTOM | EDGE_LEFT, "↙");
        addResizeCorner(resizeOverlay, Gravity.BOTTOM | Gravity.RIGHT, EDGE_BOTTOM | EDGE_RIGHT, "↘");
        panel.addView(resizeOverlay, new FrameLayout.LayoutParams(-1, -1));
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
        updateSaltoPosition();
        service.setStatsListener(statsListener);
        service.setClicksPerPoint(clicksPerPoint);
        service.setUseNode(useNode);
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
            statusTitle.setText(running ? "SCG-92  •  ACTIVO" : "SCG-92  •  DETENIDO");
            statusTitle.setTextColor(running ? Color.rgb(0, 230, 130) : Color.rgb(255, 90, 95));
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
        int type = overlayType;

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
        play.setTextColor(Color.WHITE);
        play.setBackground(createActionBackground(Color.rgb(0, 220, 150), Color.BLACK));
        play.setContentDescription("Iniciar clics");
        miniBubble.addView(play, new LinearLayout.LayoutParams(
                dp(48), dp(48)
        ));
        play.setOnClickListener(v -> startClicks());

        Button stop = new Button(this);
        stop.setText("■");
        stop.setTextSize(16);
        stop.setTextColor(Color.WHITE);
        stop.setBackground(createActionBackground(Color.rgb(0, 220, 150), Color.BLACK));
        stop.setContentDescription("Detener clics");
        miniBubble.addView(stop, new LinearLayout.LayoutParams(
                dp(48), dp(48)
        ));
        stop.setOnClickListener(v -> stopClicks());

        Button saltoPlay = new Button(this);
        saltoPlay.setText("▶ S");
        saltoPlay.setTextSize(11);
        saltoPlay.setTextColor(Color.WHITE);
        saltoPlay.setBackground(createActionBackground(Color.RED, Color.rgb(190, 25, 40)));
        saltoPlay.setContentDescription("Iniciar SALTO");
        miniBubble.addView(saltoPlay, new LinearLayout.LayoutParams(
                dp(58), dp(48)
        ));
        saltoPlay.setOnClickListener(v -> startSalto());

        Button saltoStop = new Button(this);
        saltoStop.setText("■ S");
        saltoStop.setTextSize(11);
        saltoStop.setTextColor(Color.WHITE);
        saltoStop.setBackground(createActionBackground(Color.RED, Color.rgb(190, 25, 40)));
        saltoStop.setContentDescription("Detener SALTO");
        miniBubble.addView(saltoStop, new LinearLayout.LayoutParams(
                dp(58), dp(48)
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
        saveSettings();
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
        saveSettings();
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
        saveSettings();
    }

    private long cycleIntervalMs() {
        long interval = (1000L * clicksPerPoint) / Math.max(1, clicksPerSecond);
        return Math.max(MIN_INTERVAL_MS * clicksPerPoint, interval) * multiInterval;
    }

    private void updateConfiguredSpeedLabel() {
        if (configuredSpeedLabel != null) {
            configuredSpeedLabel.setText(
                    "Configurado " + clicksPerSecond + "/s   ·   real máx ~45/s"
                            + "\nIntervalo ciclo " + cycleIntervalMs() + " ms");
        }
    }

    private GradientDrawable createPanelBackground() {
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.rgb(10, 17, 26));
        background.setCornerRadius(dp(16));
        background.setStroke(dp(2), Color.rgb(0, 220, 150));
        return background;
    }

    private GradientDrawable createActionBackground(int accent, int fillColor) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(fillColor);
        background.setCornerRadius(dp(10));
        background.setStroke(dp(2), accent);
        return background;
    }

    private void addResizeHandle(FrameLayout overlay, int gravity, int edge) {
        View handle = new View(this);
        handle.setBackgroundColor(Color.argb(22, 0, 220, 150));
        FrameLayout.LayoutParams params = (edge == EDGE_LEFT || edge == EDGE_RIGHT)
                ? new FrameLayout.LayoutParams(dp(14), -1, gravity)
                : new FrameLayout.LayoutParams(-1, dp(14), gravity);
        overlay.addView(handle, params);
        makeResizable(handle, edge);
    }

    private void addResizeCorner(FrameLayout overlay, int gravity, int edges, String symbol) {
        TextView handle = new TextView(this);
        handle.setText(symbol);
        handle.setTextColor(Color.rgb(0, 220, 150));
        handle.setTextSize(16);
        handle.setGravity(Gravity.CENTER);
        handle.setBackgroundColor(Color.argb(55, 0, 220, 150));
        overlay.addView(handle, new FrameLayout.LayoutParams(dp(30), dp(30), gravity));
        makeResizable(handle, edges);
    }

    private void makeResizable(View handle, int edges) {
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float startX, startY;
            private int originalX, originalY, originalWidth, originalHeight;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        refreshScreenSize();
                        startX = event.getRawX();
                        startY = event.getRawY();
                        originalX = panelParams.x;
                        originalY = panelParams.y;
                        originalWidth = panelWidth;
                        originalHeight = panelHeight;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        refreshScreenSize();
                        int dx = Math.round(event.getRawX() - startX);
                        int dy = Math.round(event.getRawY() - startY);
                        int newX = originalX, newY = originalY;
                        int newWidth = originalWidth, newHeight = originalHeight;

                        if ((edges & EDGE_LEFT) != 0) {
                            newWidth = clamp(originalWidth - dx, dp(MIN_PANEL_WIDTH), originalX + originalWidth);
                            newX = originalX + originalWidth - newWidth;
                        }
                        if ((edges & EDGE_RIGHT) != 0) {
                            newWidth = clamp(originalWidth + dx, dp(MIN_PANEL_WIDTH), Math.max(dp(MIN_PANEL_WIDTH), screenWidth - originalX));
                        }
                        if ((edges & EDGE_TOP) != 0) {
                            newHeight = clamp(originalHeight - dy, dp(MIN_PANEL_HEIGHT), originalY + originalHeight);
                            newY = originalY + originalHeight - newHeight;
                        }
                        if ((edges & EDGE_BOTTOM) != 0) {
                            newHeight = clamp(originalHeight + dy, dp(MIN_PANEL_HEIGHT), Math.max(dp(MIN_PANEL_HEIGHT), screenHeight - originalY));
                        }
                        panelWidth = newWidth;
                        panelHeight = newHeight;
                        panelParams.width = newWidth;
                        panelParams.height = newHeight;
                        panelParams.x = clamp(newX, 0, Math.max(0, screenWidth - newWidth));
                        panelParams.y = clamp(newY, 0, Math.max(0, screenHeight - newHeight));
                        try { wm.updateViewLayout(panel, panelParams); }
                        catch (IllegalArgumentException ignored) { }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        saveSettings();
                        return true;
                    default:
                        return true;
                }
            }
        });
    }

    private void updateClickPosition() {
        if (selectedX <= 0 || selectedY <= 0) return;
        if (coordinateLabel != null) coordinateLabel.setText("Coordenadas X: " + selectedX + "  Y: " + selectedY);
        AutoClickService service = AutoClickService.getInstance();
        if (service != null) service.setPosition(selectedX, selectedY);
    }

    private void updateSaltoPosition() {
        if (saltoCoordinateLabel != null) saltoCoordinateLabel.setText("SALTO X: " + saltoX + "  Y: " + saltoY);
        AutoClickService service = AutoClickService.getInstance();
        if (service != null) service.setSaltoPoint(0, saltoX, saltoY);
    }

    private void startSalto() {
        AutoClickService service = AutoClickService.getInstance();
        if (service == null) {
            Toast.makeText(this, "Activa primero Accesibilidad", Toast.LENGTH_SHORT).show();
            return;
        }
        service.setSaltoPoint(0, saltoX, saltoY);
        service.setSaltoInterval(saltoIntervalMs);
        service.startSalto();
        Toast.makeText(this, "SALTO iniciado", Toast.LENGTH_SHORT).show();
    }

    private void stopSalto() {
        AutoClickService service = AutoClickService.getInstance();
        if (service != null) service.stopSalto();
        Toast.makeText(this, "SALTO detenido", Toast.LENGTH_SHORT).show();
    }

    private boolean selectingSaltoCoordinate = false;

    private void beginCoordinateSelection(boolean forSalto) {
        if (coordinatePicker != null || wm == null) return;
        selectingSaltoCoordinate = forSalto;
        FrameLayout picker = new FrameLayout(this);
        picker.setBackgroundColor(Color.TRANSPARENT);
        picker.setClickable(true);
        picker.setOnTouchListener((view, event) -> {
            if (event.getAction() == MotionEvent.ACTION_UP) {
                int x = Math.max(1, Math.round(event.getRawX()));
                int y = Math.max(1, Math.round(event.getRawY()));
                if (selectingSaltoCoordinate) {
                    saltoX = x; saltoY = y;
                    getSharedPreferences(SALTO_PREFS, MODE_PRIVATE).edit()
                            .putInt("x", saltoX).putInt("y", saltoY).apply();
                    updateSaltoPosition();
                } else {
                    selectedX = x; selectedY = y;
                    getSharedPreferences(COORDINATE_PREFS, MODE_PRIVATE).edit()
                            .putInt("x", selectedX).putInt("y", selectedY).apply();
                    updateClickPosition();
                }
                finishCoordinateSelection();
                Toast.makeText(this, "Coordenada guardada", Toast.LENGTH_SHORT).show();
            }
            return true;
        });
        int type = overlayType;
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
            coordinatePickerHandler.postDelayed(coordinatePickerTimeout, 15000L);
            Toast.makeText(this, forSalto
                    ? "Toca la posición de SALTO"
                    : "Toca la posición principal", Toast.LENGTH_LONG).show();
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

                        params.x = clamp(params.x, 0, Math.max(0, screenWidth - panelWidth));
                        params.y = clamp(params.y, 0, Math.max(0, screenHeight - panelHeight));

                        try {
                            wm.updateViewLayout(view, params);
                        } catch (IllegalArgumentException ignored) {
                            return true;
                        }

                        return true;

                    case MotionEvent.ACTION_UP:
                        saveSettings();
                        return true;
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

    private void saveSettings() {
        getSharedPreferences(SETTINGS_PREFS, MODE_PRIVATE).edit()
                .putInt("cps", clicksPerSecond)
                .putInt("cpp", clicksPerPoint)
                .putInt("multi", multiInterval)
                .putInt("saltoMs", saltoIntervalMs)
                .putInt("w", panelWidth)
                .putInt("h", panelHeight)
                .putInt("x", panelParams.x)
                .putInt("y", panelParams.y)
                .putBoolean("useNode", useNode)
                .apply();
    }

    private void createPanelChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    PANEL_CHANNEL_ID, "Panel flotante",
                    NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private Notification buildPanelNotification() {
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, PANEL_CHANNEL_ID)
                : new Notification.Builder(this);
        return builder
                .setContentTitle("SCG-92 activo")
                .setContentText("Panel flotante en marcha")
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setOngoing(true)
                .build();
    }

    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        AutoClickService service = AutoClickService.getInstance();
        if (service != null) {
            service.setStatsListener(null);
        }

        if (wm != null) {
            removeViewSafely(panel);
            removeViewSafely(coordinatePicker);
            removeViewSafely(miniBubble);
        }

        panel = null;
        coordinatePickerHandler.removeCallbacks(coordinatePickerTimeout);
        coordinatePicker = null;
        miniBubble = null;

        AutoClickService saltoService = AutoClickService.getInstance();
        if (saltoService != null) saltoService.stopSalto();
        stopForeground(true);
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
