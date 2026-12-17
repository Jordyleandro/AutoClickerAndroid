package com.autoclicker.android;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

/** Solicita al usuario el permiso explícito de captura de pantalla. */
public class CapturePermissionActivity extends Activity {

    private static final int REQUEST_CAPTURE = 9021;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        MediaProjectionManager manager =
                (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);

        if (manager == null) {
            Toast.makeText(this, "Captura de pantalla no disponible", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        try {
            startActivityForResult(
                    manager.createScreenCaptureIntent(),
                    REQUEST_CAPTURE
            );
        } catch (RuntimeException error) {
            Toast.makeText(this, "No se pudo solicitar el permiso de captura", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode != REQUEST_CAPTURE) return;

        if (resultCode != RESULT_OK || data == null) {
            Toast.makeText(this, "Permiso de captura cancelado", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        Intent serviceIntent = new Intent(this, ScreenCaptureService.class);
        serviceIntent.setAction(ScreenCaptureService.ACTION_START);
        serviceIntent.putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode);
        serviceIntent.putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data);

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }
            Toast.makeText(this, "Seguimiento visual iniciado", Toast.LENGTH_SHORT).show();
        } catch (RuntimeException error) {
            Toast.makeText(this, "No se pudo iniciar el seguimiento visual", Toast.LENGTH_LONG).show();
        }

        finish();
    }
}
