package com.autoclicker.android;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private TextView accessibilityState;
    private TextView overlayState;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 96, 48, 48);

        TextView title = new TextView(this);
        title.setText("SCG-92");
        title.setTextSize(26);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        accessibilityState = new TextView(this);
        accessibilityState.setTextSize(15);
        accessibilityState.setPadding(0, 32, 0, 8);
        root.addView(accessibilityState);

        Button accessibilityButton = new Button(this);
        accessibilityButton.setText("1. Activar Accesibilidad");
        accessibilityButton.setOnClickListener(v -> startActivity(
                new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        root.addView(accessibilityButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 140));

        overlayState = new TextView(this);
        overlayState.setTextSize(15);
        overlayState.setPadding(0, 32, 0, 8);
        root.addView(overlayState);

        Button overlayButton = new Button(this);
        overlayButton.setText("2. Permitir superposición");
        overlayButton.setOnClickListener(v -> startActivity(
                new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()))));
        root.addView(overlayButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 140));

        Button go = new Button(this);
        go.setText("3. Abrir panel");
        go.setOnClickListener(v -> openFloatingPanel());
        root.addView(go, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 160));

        setContentView(root);
        refreshStates();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStates();
    }

    private void refreshStates() {
        boolean accessibilityOn = isAccessibilityEnabled();
        accessibilityState.setText(accessibilityOn
                ? "Accesibilidad: ACTIVADA" : "Accesibilidad: desactivada");
        accessibilityState.setTextColor(accessibilityOn ? Color.GREEN : Color.RED);

        boolean overlayOn = Settings.canDrawOverlays(this);
        overlayState.setText(overlayOn
                ? "Superposición: PERMITIDA" : "Superposición: denegada");
        overlayState.setTextColor(overlayOn ? Color.GREEN : Color.RED);
    }

    private boolean isAccessibilityEnabled() {
        String expected = getPackageName() + "/" + AutoClickService.class.getName();
        String enabled = Settings.Secure.getString(
                getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return enabled != null && enabled.contains(expected);
    }

    private void openFloatingPanel() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Falta el permiso de superposición",
                    Toast.LENGTH_LONG).show();
            return;
        }

        Intent intent = new Intent(this, FloatingPanelService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
        finish();
    }
}
