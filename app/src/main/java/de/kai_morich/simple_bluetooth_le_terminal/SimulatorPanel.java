package de.kai_morich.simple_bluetooth_le_terminal;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import java.util.Locale;

/** Controls for the built-in BMS4S simulator, shown in the Simulator tab */
class SimulatorPanel {

    private interface Setter { void set(int value); }
    private interface Getter { int get(); }

    private static class Slider {
        SeekBar bar; TextView value; int min; String unit; Getter getter; boolean touching;
    }

    private final BmsSimulator sim = SimulatedSocket.SIM;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final java.util.List<Slider> sliders = new java.util.ArrayList<>();
    private Slider socSlider;
    private TextView readout;
    private RadioGroup speedGroup;
    private Context c;
    private boolean visible;

    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            refresh();
            if (visible)
                handler.postDelayed(this, 1000);
        }
    };

    void build(LinearLayout root) {
        c = root.getContext();
        root.removeAllViews();
        sliders.clear();

        root.addView(header("Simulated BMS4S"));
        readout = text("", 15, R.color.monitorCharge);
        readout.setTypeface(Typeface.MONOSPACE);
        root.addView(readout);
        root.addView(text("Change the values below and watch the Monitor tab. Commands typed in the Terminal tab are answered by the simulator too.", 13, R.color.monitorLabel));

        root.addView(header("Time speed"));
        speedGroup = new RadioGroup(c);
        speedGroup.setOrientation(RadioGroup.HORIZONTAL);
        float[] speeds = {1, 10, 60, 600};
        for (int i = 0; i < speeds.length; i++) {
            RadioButton rb = new RadioButton(c);
            rb.setId(View.generateViewId());
            rb.setText(speeds[i] == 1 ? "real time" : String.format(Locale.US, "%.0f×", speeds[i]));
            rb.setTextColor(color(android.R.color.white));
            rb.setTag(speeds[i]);
            speedGroup.addView(rb, new RadioGroup.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (sim.speed == speeds[i]) rb.setChecked(true);
        }
        speedGroup.setOnCheckedChangeListener((g, id) -> {
            View v = g.findViewById(id);
            if (v != null) sim.speed = (Float) v.getTag();
        });
        root.addView(speedGroup);

        root.addView(header("Scenarios"));
        LinearLayout row1 = buttonRow(), row2 = buttonRow(), row3 = buttonRow();
        row1.addView(preset("At anchor", () -> { sim.chargeSource = 0; sim.load = 8; sim.engine1Temp = 20; sim.engine2Temp = 20; }));
        row1.addView(preset("Motoring", () -> { sim.chargeSource = 90; sim.load = 10; sim.engine1Temp = 82; sim.engine2Temp = 78; }));
        row2.addView(preset("Shore power", () -> { sim.chargeSource = 20; sim.load = 3; sim.engine1Temp = 18; sim.engine2Temp = 18; }));
        row2.addView(preset("Hot alternator", () -> { sim.chargeSource = 90; sim.load = 5; sim.engine1Temp = 101; sim.engine2Temp = 84; }));
        row3.addView(preset("Low battery", () -> { sim.chargeSource = 0; sim.load = 15; sim.setSoc(9); }));
        row3.addView(preset("Nearly full", () -> { sim.chargeSource = 60; sim.load = 2; sim.setSoc(96); }));
        root.addView(row1);
        root.addView(row2);
        root.addView(row3);

        root.addView(header("Battery"));
        socSlider = slider(root, "State of charge", 0, 100, "%", () -> (int) Math.round(sim.getSoc()), v -> sim.setSoc(v));
        slider(root, "Cell imbalance", 0, 60, "mV", () -> Math.round(sim.imbalanceMv), v -> sim.imbalanceMv = v);
        slider(root, "Battery temperature", -10, 70, "°C", () -> sim.batteryTemp, v -> sim.batteryTemp = v);
        slider(root, "Battery size", 50, 600, "Ah", () -> sim.batterySize, v -> sim.batterySize = v);

        root.addView(header("Energy"));
        slider(root, "Charging available", 0, 150, "A", () -> Math.round(sim.chargeSource), v -> sim.chargeSource = v);
        slider(root, "Load", 0, 100, "A", () -> Math.round(sim.load), v -> sim.load = v);

        root.addView(header("Engines"));
        slider(root, "Engine 1 alternator (a1)", 0, 120, "°C", () -> sim.engine1Temp, v -> sim.engine1Temp = v);
        slider(root, "Engine 2 alternator (a2)", 0, 120, "°C", () -> sim.engine2Temp, v -> sim.engine2Temp = v);

        refresh();
    }

    void setVisible(boolean visible) {
        this.visible = visible;
        handler.removeCallbacks(refresher);
        if (visible) refresher.run();
    }

    private void refresh() {
        if (readout == null) return;
        sim.tick(0);
        String alarm = BmsStatus.alarmText(sim.getBeep());
        readout.setText(String.format(Locale.US,
                "SoC      %5.1f %%\ncurrent  %+6.1f A\ncharging %s\nloads    %s\nalarm    %s",
                sim.getSoc(), sim.getCurrent(),
                sim.isChargeAllowed() ? (sim.isAltPaused() ? "paused, alternator hot" : "allowed") : "stopped",
                sim.isLoadOn() ? "on" : "disconnected",
                alarm == null ? "none" : alarm.toLowerCase(Locale.US)));
        for (Slider s : sliders) {
            if (!s.touching) {
                int v = s.getter.get();
                s.bar.setProgress(v - s.min);
                s.value.setText(v + " " + s.unit);
            }
        }
    }

    private Slider slider(LinearLayout root, String label, int min, int max, String unit, Getter getter, Setter setter) {
        Slider s = new Slider();
        s.min = min; s.unit = unit; s.getter = getter;
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView l = text(label, 14, R.color.monitorLabel);
        l.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        s.value = text("", 14, android.R.color.white);
        row.addView(l);
        row.addView(s.value);
        root.addView(row);
        s.bar = new SeekBar(c);
        s.bar.setMax(max - min);
        s.bar.setProgressTintList(ColorStateList.valueOf(color(R.color.colorAccent)));
        s.bar.setThumbTintList(ColorStateList.valueOf(color(R.color.colorAccent)));
        s.bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean fromUser) {
                if (!fromUser) return;
                setter.set(p + min);
                s.value.setText((p + min) + " " + unit);
            }
            @Override public void onStartTrackingTouch(SeekBar b) { s.touching = true; }
            @Override public void onStopTrackingTouch(SeekBar b) { s.touching = false; refresh(); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(2), 0, dp(10));
        root.addView(s.bar, lp);
        sliders.add(s);
        return s;
    }

    private LinearLayout buttonRow() {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private Button preset(String label, Runnable apply) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(v -> { apply.run(); refresh(); });
        b.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return b;
    }

    private TextView header(String s) {
        TextView t = text(s.toUpperCase(Locale.US), 12, R.color.monitorLabel);
        t.setLetterSpacing(0.08f);
        t.setPadding(0, dp(16), 0, dp(6));
        return t;
    }

    private TextView text(String s, int sp, int colorRes) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color(colorRes));
        return t;
    }

    private int color(int res) { return ContextCompat.getColor(c, res); }
    private int dp(int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
}
