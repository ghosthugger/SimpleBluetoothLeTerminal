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

    // default alternator limits from the manual: t4 target 95 C, t5 pause charging 100 C
    private static final int ALT_TARGET = 95;
    private static final int ALT_MAX = 100;
    private static final long MAX_INTEGRATION_GAP_MS = 60_000;
    private static final int MAX_RESPONSE_LINES = 6;

    private BmsStatus last;
    private double ahIn, ahOut, whIn, whOut;
    private long energySince;
    private final ArrayDeque<String> responses = new ArrayDeque<>();

    private View root;
    private TextView status, alarm, soc, socNow, packVoltage, current, power, flowLabel, cellSpread, batteryTemp;
    private TextView energyIn, energyOut, energySinceText, chargeState, loadState, extraBat, response;
    private BatteryView battery;
    private FlowArrowView flowArrow;
    private LinearLayout temps;

    void bind(View root) {
        this.root = root;
        status = root.findViewById(R.id.monitor_status);
        alarm = root.findViewById(R.id.monitor_alarm);
        soc = root.findViewById(R.id.monitor_soc);
        socNow = root.findViewById(R.id.monitor_soc_now);
        battery = root.findViewById(R.id.monitor_battery);
        flowArrow = root.findViewById(R.id.monitor_flow_arrow);
        flowLabel = root.findViewById(R.id.monitor_flow_label);
        batteryTemp = root.findViewById(R.id.monitor_battery_temp);
        packVoltage = root.findViewById(R.id.monitor_pack_voltage);
        current = root.findViewById(R.id.monitor_current);
        power = root.findViewById(R.id.monitor_power);
        cellSpread = root.findViewById(R.id.monitor_cell_spread);
        temps = root.findViewById(R.id.monitor_temps);
        energyIn = root.findViewById(R.id.monitor_energy_in);
        energyOut = root.findViewById(R.id.monitor_energy_out);
        energySinceText = root.findViewById(R.id.monitor_energy_since);
        chargeState = root.findViewById(R.id.monitor_charge_state);
        loadState = root.findViewById(R.id.monitor_load_state);
        extraBat = root.findViewById(R.id.monitor_extra_bat);
        response = root.findViewById(R.id.monitor_response);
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
        socNow.setText(String.format(Locale.US, "right now %d%%", st.socNow));
        packVoltage.setText(String.format(Locale.US, "%.2f V", st.packVoltage()));
        battery.set(st.cells, st.soc);

        if (Math.abs(st.current) < 0.05f) {
            current.setText("0.0 A");
            current.setTextColor(color(android.R.color.white));
            power.setText("");
            flowLabel.setText("Idle, nothing in or out");
            flowArrow.set(FlowArrowView.Direction.NONE, color(R.color.monitorLabel));
        } else if (st.current > 0) {
            current.setText(String.format(Locale.US, "%.1f A", st.current));
            current.setTextColor(color(R.color.monitorCharge));
            power.setText(String.format(Locale.US, "%.0f W", st.power()));
            power.setTextColor(color(R.color.monitorCharge));
            flowLabel.setText("Charging, into the battery");
            flowArrow.set(FlowArrowView.Direction.UP, color(R.color.monitorCharge));
        } else {
            current.setText(String.format(Locale.US, "%.1f A", -st.current));
            current.setTextColor(color(R.color.monitorWarn));
            power.setText(String.format(Locale.US, "%.0f W", -st.power()));
            power.setTextColor(color(R.color.monitorWarn));
            flowLabel.setText("Discharging, out to the loads");
            flowArrow.set(FlowArrowView.Direction.DOWN, color(R.color.monitorWarn));
        }

        float min = st.minCell(), max = st.maxCell();
        cellSpread.setText(String.format(Locale.US, "Cell difference %.0f mV", (max - min) * 1000f));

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

        // battery sensors go under the battery graphic
        StringBuilder bat = new StringBuilder();
        boolean batWarn = false;
        if (list != null) {
            for (BmsStatus.Temperature t : list) {
                if (!t.isBattery()) continue;
                if (bat.length() > 0) bat.append("   ");
                bat.append("Battery ").append(t.name).append("  ").append(t.celsius).append(" °C");
                batWarn |= t.celsius >= 50 || t.celsius <= 5;
            }
        }
        batteryTemp.setText(bat);
        batteryTemp.setTextColor(color(batWarn ? R.color.monitorWarn : R.color.monitorLabel));
        batteryTemp.setVisibility(bat.length() > 0 ? View.VISIBLE : View.GONE);

        // everything else (alternator a*, unnamed) in the alternator card
        int shown = 0, engine = 0;
        if (list != null) {
            for (BmsStatus.Temperature temp : list) {
                if (temp.isBattery()) continue;
                shown++;
                if (temp.isAlternator()) engine++;
                LinearLayout row = new LinearLayout(c);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(4), 0, dp(4));

                TextView label = new TextView(c);
                // two engines: alternator sensors a1, a2 shown as engine 1, 2 in name order
                label.setText(temp.isAlternator() ? "Engine " + engine + "\n" + temp.name : temp.name);
                label.setTextColor(color(R.color.monitorLabel));
                label.setLayoutParams(new LinearLayout.LayoutParams(dp(80), LinearLayout.LayoutParams.WRAP_CONTENT));

                int col = temp.celsius >= ALT_TARGET ? R.color.monitorBad : temp.celsius >= ALT_TARGET - 15 ? R.color.monitorWarn : R.color.monitorGood;
                ProgressBar bar = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
                bar.setMax(ALT_MAX);
                bar.setProgress(Math.max(0, Math.min(ALT_MAX, temp.celsius)));
                bar.setProgressTintList(ColorStateList.valueOf(color(col)));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(12), 1f);
                lp.setMargins(0, 0, dp(12), 0);
                bar.setLayoutParams(lp);

                TextView value = new TextView(c);
                value.setText(temp.celsius + " °C");
                value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
                value.setTextColor(color(col));
                value.setGravity(Gravity.END);
                value.setLayoutParams(new LinearLayout.LayoutParams(dp(84), LinearLayout.LayoutParams.WRAP_CONTENT));

                row.addView(label);
                row.addView(bar);
                row.addView(value);
                temps.addView(row);
            }
        }
        if (shown == 0) {
            TextView t = new TextView(c);
            t.setText(st == null ? ctx().getString(R.string.dash) : ctx().getString(R.string.monitor_no_temps));
            t.setTextColor(color(R.color.monitorLabel));
            temps.addView(t);
        } else {
            TextView note = new TextView(c);
            note.setText(String.format(Locale.US, "Charging is turned down from %d °C and paused at %d °C (default t4/t5)", ALT_TARGET, ALT_MAX));
            note.setTextColor(color(R.color.monitorLabel));
            note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            note.setPadding(0, dp(4), 0, 0);
            temps.addView(note);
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
