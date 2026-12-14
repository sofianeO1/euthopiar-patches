package app.euthopiar.extension.pixelcamera;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Schermata "SF patches": interruttori e regolazioni delle patch Euthopiar della Pixel Camera.
 *
 * Si apre dall'icona "SF patches" nel cassetto delle app, oppure da shell:
 *   am start -n com.google.android.GoogleCameraEng/app.euthopiar.extension.pixelcamera.SfSettingsActivity
 * Per i test automatici accetta anche extra che cambiano un valore e chiudono la schermata, per esempio:
 *   ... --ez ai_enabled false --ei ai_strength 75 --ei ai_accelerator 1 --ez quit true
 * (chiavi: ai_enabled, ai_strength, ai_accelerator, zoom_ai, zoom_ai_threshold_x10, wb_force, wb_neutral,
 * viewer, tele_crop; --ez reset true riporta tutto ai valori scelti in Morphe).
 */
public class SfSettingsActivity extends Activity {
    private static final String TAG = "EuthopiarSF";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (applyExtras(getIntent())) {
            finish();
            return;
        }
        build();
    }

    /** Applica gli extra dell'intent; true se bisogna chiudere subito (extra "quit"). */
    private boolean applyExtras(Intent intent) {
        Bundle ex = intent == null ? null : intent.getExtras();
        if (ex == null) return false;
        if (ex.getBoolean("reset", false)) {
            SfSettings.resetAll();
            Log.i(TAG, "impostazioni riportate ai valori predefiniti");
        }
        for (String key : ex.keySet()) {
            Object v = ex.get(key);
            if (key.equals("quit") || key.equals("reset")) continue;
            if (v instanceof Boolean || v instanceof Integer) {
                SfSettings.put(key, v);
                Log.i(TAG, key + " = " + v);
            }
        }
        return ex.getBoolean("quit", false);
    }

    private void build() {
        int pad = dp(20);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF121212);
        scroll.setFitsSystemWindows(true);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(pad, pad, pad, pad);
        scroll.addView(list);

        TextView title = text("SF patches", 26, true);
        list.addView(title);
        list.addView(text("Le modifiche valgono subito per i nuovi scatti. Riapri la fotocamera se una non si applica.", 13, false));

        section(list, "Miglioramento AI");
        toggle(list, "AI attiva", "Rete neurale dopo HDR+ (rumore e bordi).", SfSettings.AI_ENABLED, true);
        slider(list, "Forza AI", SfSettings.AI_STRENGTH, AiEnhance.defaultStrength(), 0, 100, "%");
        accelerator(list);
        toggle(list, "Zoom AI", "Ricostruzione più forte con lo zoom digitale.", SfSettings.ZOOM_AI, true);
        slider(list, "Zoom AI da (x10)", SfSettings.ZOOM_AI_THRESHOLD, 30, 15, 100, "");

        section(list, "Colori");
        toggle(list, "Bianco del telefono", "Usa il bilanciamento del bianco del driver OnePlus.", SfSettings.WB_FORCE, true);
        slider(list, "Correzione verso il neutro", SfSettings.WB_NEUTRAL, WhiteBalance.defaultStrength(), 0, 100, "%");

        section(list, "Zoom");
        toggle(list, "Ritaglio corretto per il tele", "Evita lo zoom applicato due volte sul teleobiettivo.", SfSettings.TELE_CROP, true);

        section(list, "Visualizzatore");
        toggle(list, "Animazione di elaborazione", "Foto sfocata con puntini mentre HDR+ e l'AI lavorano.", SfSettings.VIEWER, true);

        Button reset = new Button(this);
        reset.setText("Ripristina valori predefiniti");
        reset.setOnClickListener(v -> {
            SfSettings.resetAll();
            recreate();
        });
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = dp(24);
        list.addView(reset, rp);

        setContentView(scroll);
    }

    private void section(LinearLayout list, String name) {
        TextView t = text(name, 15, true);
        t.setTextColor(0xFFA8C7FA);
        t.setPadding(0, dp(24), 0, dp(6));
        list.addView(t);
    }

    private void toggle(LinearLayout list, String name, String hint, String key, boolean def) {
        Switch s = new Switch(this);
        s.setText(name);
        s.setTextColor(Color.WHITE);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        s.setChecked(SfSettings.bool(key, def));
        s.setOnCheckedChangeListener((b, checked) -> SfSettings.put(key, checked));
        s.setPadding(0, dp(8), 0, 0);
        list.addView(s, new LinearLayout.LayoutParams(-1, -2));
        TextView h = text(hint, 12, false);
        h.setTextColor(0xFF9E9E9E);
        list.addView(h);
    }

    private void slider(LinearLayout list, String name, String key, int def, int min, int max, String unit) {
        int value = SfSettings.integer(key, def);
        TextView label = text(name + ": " + value + unit, 15, false);
        label.setPadding(0, dp(12), 0, 0);
        list.addView(label);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max - min);
        bar.setProgress(Math.max(0, Math.min(max - min, value - min)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = progress + min;
                label.setText(name + ": " + v + unit);
                if (fromUser) SfSettings.put(key, v);
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        list.addView(bar, new LinearLayout.LayoutParams(-1, -2));
    }

    private void accelerator(LinearLayout list) {
        TextView label = text("Acceleratore AI", 15, false);
        label.setPadding(0, dp(12), 0, 0);
        list.addView(label);
        RadioGroup g = new RadioGroup(this);
        g.setOrientation(RadioGroup.HORIZONTAL);
        String[] names = {"NPU", "GPU", "CPU"};
        int current = SfSettings.integer(SfSettings.AI_ACCELERATOR, AiRunner.defaultPreferred());
        for (int i = 0; i < names.length; i++) {
            RadioButton r = new RadioButton(this);
            r.setText(names[i]);
            r.setTextColor(Color.WHITE);
            r.setId(View.generateViewId());
            final int value = i;
            r.setOnCheckedChangeListener((b, checked) -> { if (checked) SfSettings.put(SfSettings.AI_ACCELERATOR, value); });
            g.addView(r);
            if (i == current) r.setChecked(true);
        }
        list.addView(g);
        TextView h = text("Se non funziona si passa da solo al successivo. Riapri la fotocamera dopo il cambio.", 12, false);
        h.setTextColor(0xFF9E9E9E);
        list.addView(h);
    }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.START);
        return t;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
