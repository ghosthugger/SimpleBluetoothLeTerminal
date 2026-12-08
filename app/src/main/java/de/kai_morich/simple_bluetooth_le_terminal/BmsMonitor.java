package de.kai_morich.simple_bluetooth_le_terminal;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import java.util.ArrayDeque;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Keeps the latest BMS4S reading and the energy counters, and renders them into view_monitor.xml.
 * The object outlives views (the fragment is retained), call bind() after the views are (re)created.
 */
class BmsMonitor {

    // LFP cell voltage range shown by the cell bars
    private static final float CELL_MIN = 2.8f;
    private static final float CELL_MAX = 3.65f;
    private static final float CELL_LOW = 3.1f;   // default VoltWarn
    private static final float CELL_HIGH = 3.55f;
    private static final long MAX_INTEGRATION_GAP_MS = 60_000;
    private static final int MAX_RESPONSE_LINES = 6;

    private BmsStatus last;
    private double ahIn, ahOut, whIn, whOut;
    private long energySince;
    private final ArrayDeque<String> responses = new ArrayDeque<>();

    private View root;
    private TextView status, alarm, soc, socNow, packVoltage, current, power, cellSpread;
    private TextView energyIn, energyOut, energySinceText, chargeState, loadState, extraBat, response;
    private ProgressBar socBar;
    private LinearLayout cells, temps;
    private final TextView[] cellValues = new TextView[4];
    private final ProgressBar[] cellBars = new ProgressBar[4];

    void bind(View root) {
        this.root = root;
        status = root.findViewById(R.id.monitor_status);
        alarm = root.findViewById(R.id.monitor_alarm);
        soc = root.findViewById(R.id.monitor_soc);
        socNow = root.findViewById(R.id.monitor_soc_now);
        socBar = root.findViewById(R.id.monitor_soc_bar);
        packVoltage = root.findViewById(R.id.monitor_pack_voltage);
        current = root.findViewById(R.id.monitor_current);
        power = root.findViewById(R.id.monitor_power);
        cells = root.findViewById(R.id.monitor_cells);
        cellSpread = root.findViewById(R.id.monitor_cell_spread);
        temps = root.findViewById(R.id.monitor_temps);
        energyIn = root.findViewById(R.id.monitor_energy_in);
        energyOut = root.findViewById(R.id.monitor_energy_out);
        energySinceText = root.findViewById(R.id.monitor_energy_since);
        chargeState = root.findViewById(R.id.monitor_charge_state);
        loadState = root.findViewById(R.id.monitor_load_state);
        extraBat = root.findViewById(R.id.monitor_extra_bat);
        response = root.findViewById(R.id.monitor_response);
        buildCellRows();
        render();
        renderResponses();
    }

    BmsStatus getLast() {
        return last;
    }

    void update(BmsStatus st) {
        if (last != null) {
            long dt = st.timestamp - last.timestamp;
            if (dt > 0 && dt <= MAX_INTEGRATION_GAP_MS) {
                // trapezoidal integration of current and power
                double hours = dt / 3_600_000.0;
                double i = (st.current + last.current) / 2.0;
                double p = (st.power() + last.power()) / 2.0;
                if (i >= 0) { ahIn += i * hours; whIn += p * hours; }
                else        { ahOut += -i * hours; whOut += -p * hours; }
            }
        } else if (energySince == 0) {
            energySince = st.timestamp;
        }
        last = st;
        render();
    }

    void addResponse(String line) {
        responses.addLast(line);
        while (responses.size() > MAX_RESPONSE_LINES)
            responses.removeFirst();
        renderResponses();
    }

    void setStatusText(String text, boolean warn) {
        if (status == null) return;
        status.setText(text);
        status.setTextColor(color(warn ? R.color.monitorWarn : R.color.monitorLabel));
    }

    /** update the "last update" line, marking data as stale when older than staleMs */
    void refreshAge(boolean connected, long staleMs) {
        if (root == null) return;
        if (!connected) {
            setStatusText(last == null ? "Not connected" : "Not connected, showing last reading from " + time(last.timestamp), true);
        } else if (last == null) {
            setStatusText(ctx().getString(R.string.monitor_waiting), false);
        } else {
            long age = System.currentTimeMillis() - last.timestamp;
            if (age > staleMs)
                setStatusText(String.format(Locale.US, "No new data for %d s (last %s)", age / 1000, time(last.timestamp)), true);
            else
                setStatusText("Updated " + time(last.timestamp), false);
        }
    }

    private void buildCellRows() {
        cells.removeAllViews();
        Context c = ctx();
        for (int i = 0; i < 4; i++) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(3), 0, dp(3));

            TextView label = new TextView(c);
            label.setText("Cell " + (i + 1));
            label.setTextColor(color(R.color.monitorLabel));
            label.setLayoutParams(new LinearLayout.LayoutParams(dp(56), LinearLayout.LayoutParams.WRAP_CONTENT));

            ProgressBar bar = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(10), 1f);
            lp.setMargins(0, 0, dp(10), 0);
            bar.setLayoutParams(lp);

            TextView value = new TextView(c);
            value.setTextColor(color(android.R.color.white));
            value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            value.setTypeface(android.graphics.Typeface.MONOSPACE);
            value.setGravity(Gravity.END);
            value.setLayoutParams(new LinearLayout.LayoutParams(dp(72), LinearLayout.LayoutParams.WRAP_CONTENT));
            value.setText(R.string.dash);

            row.addView(label);
            row.addView(bar);
            row.addView(value);
            cells.addView(row);
            cellBars[i] = bar;
            cellValues[i] = value;
        }
    }

    private void render() {
        if (root == null)
            return;
        BmsStatus st = last;
        if (st == null) {
            renderTemps(null);
            return;
        }

        String alarmText = BmsStatus.alarmText(st.beep);
        alarm.setVisibility(alarmText == null ? View.GONE : View.VISIBLE);
        alarm.setText(alarmText == null ? "" : "⚠ " + alarmText);

        soc.setText(st.soc + "%");
        socNow.setText(String.format(Locale.US, "State of charge, right now %d%%", st.socNow));
        socBar.setProgress(Math.max(0, Math.min(100, st.soc)));
        socBar.setProgressTintList(ColorStateList.valueOf(color(st.soc < 20 ? R.color.monitorBad : st.soc < 40 ? R.color.monitorWarn : R.color.monitorGood)));

        packVoltage.setText(String.format(Locale.US, "%.2f V", st.packVoltage()));
        if (Math.abs(st.current) < 0.05f) {
            current.setText("0.0 A");
            current.setTextColor(color(android.R.color.white));
            power.setText("Idle");
        } else if (st.current > 0) {
            current.setText(String.format(Locale.US, "▲ %.1f A", st.current));
            current.setTextColor(color(R.color.monitorCharge));
            power.setText(String.format(Locale.US, "Charging %.0f W", st.power()));
        } else {
            current.setText(String.format(Locale.US, "▼ %.1f A", -st.current));
            current.setTextColor(color(R.color.monitorWarn));
            power.setText(String.format(Locale.US, "Using %.0f W", -st.power()));
        }

        float min = st.minCell(), max = st.maxCell();
        for (int i = 0; i < 4; i++) {
            float v = st.cells[i];
            cellValues[i].setText(String.format(Locale.US, "%.3f V", v));
            int progress = Math.round((v - CELL_MIN) / (CELL_MAX - CELL_MIN) * 1000f);
            cellBars[i].setProgress(Math.max(0, Math.min(1000, progress)));
            int c = v < CELL_LOW ? R.color.monitorBad : v > CELL_HIGH ? R.color.monitorWarn : R.color.monitorGood;
            cellBars[i].setProgressTintList(ColorStateList.valueOf(color(c)));
            cellValues[i].setTypeface(android.graphics.Typeface.MONOSPACE,
                    (v == max || v == min) && max - min >= 0.010f ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
        cellSpread.setText(String.format(Locale.US, "Difference highest − lowest: %.0f mV", (max - min) * 1000f));

        renderTemps(st);

        energyIn.setText(String.format(Locale.US, "%.1f Ah\n%.0f Wh", ahIn, whIn));
        energyOut.setText(String.format(Locale.US, "%.1f Ah\n%.0f Wh", ahOut, whOut));
        energySinceText.setText("Counted by the app from the current reading since " + time(energySince) + ", only while connected");

        if (!st.chargeAllowed) {
            chargeState.setText("● Charging stopped by BMS");
            chargeState.setTextColor(color(R.color.monitorWarn));
        } else if (st.chargingHalted()) {
            chargeState.setText("● Charging halted (stop voltage lowered)");
            chargeState.setTextColor(color(R.color.monitorWarn));
        } else if (st.voltHighAdjust > 0.001f) {
            chargeState.setText(String.format(Locale.US, "● Charging allowed, stop voltage lowered %.2f V per cell", st.voltHighAdjust));
            chargeState.setTextColor(color(R.color.monitorCharge));
        } else {
            chargeState.setText("● Charging allowed");
            chargeState.setTextColor(color(R.color.monitorGood));
        }
        loadState.setText(st.loadOn ? "● Loads on" : "● Loads disconnected");
        loadState.setTextColor(color(st.loadOn ? R.color.monitorGood : R.color.monitorBad));

        StringBuilder extra = new StringBuilder();
        if (st.extraBattery > 0.5f)
            extra.append(String.format(Locale.US, "Extra battery %.2f V", st.extraBattery));
        if (st.led > 0) {
            if (extra.length() > 0) extra.append("\n");
            extra.append("LED blinking ").append(st.led).append(st.led == 1 ? " time (SoC 0-9%)" : " times (SoC low)");
        }
        extraBat.setText(extra);
        extraBat.setVisibility(extra.length() > 0 ? View.VISIBLE : View.GONE);
    }

    private void renderTemps(BmsStatus st) {
        temps.removeAllViews();
        Context c = ctx();
        List<BmsStatus.Temperature> list = st == null ? null : st.sortedTemperatures();
        if (list == null || list.isEmpty()) {
            TextView t = new TextView(c);
            t.setText(st == null ? ctx().getString(R.string.dash) : ctx().getString(R.string.monitor_no_temps));
            t.setTextColor(color(R.color.monitorLabel));
            temps.addView(t);
            return;
        }
        for (BmsStatus.Temperature temp : list) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(2), 0, dp(2));
            TextView label = new TextView(c);
            String kind = temp.isBattery() ? "Battery" : temp.isAlternator() ? "Alternator" : "Sensor";
            label.setText(kind + " " + temp.name);
            label.setTextColor(color(R.color.monitorLabel));
            label.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView value = new TextView(c);
            value.setText(temp.celsius + " °C");
            value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            int col = R.color.monitorGood;
            if (temp.isBattery() && (temp.celsius >= 50 || temp.celsius <= 5)) col = R.color.monitorWarn;
            if (temp.isAlternator() && temp.celsius >= 95) col = R.color.monitorWarn;
            value.setTextColor(color(col));
            row.addView(label);
            row.addView(value);
            temps.addView(row);
        }
    }

    private void renderResponses() {
        if (response == null) return;
        StringBuilder sb = new StringBuilder();
        for (String s : responses) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(s);
        }
        response.setText(sb);
        response.setVisibility(sb.length() > 0 ? View.VISIBLE : View.GONE);
    }

    private Context ctx() {
        return root.getContext();
    }

    private int color(int res) {
        return ContextCompat.getColor(ctx(), res);
    }

    private int dp(int v) {
        return Math.round(v * ctx().getResources().getDisplayMetrics().density);
    }

    private String time(long ts) {
        return DateFormat.getTimeFormat(ctx()).format(new Date(ts));
    }
}
