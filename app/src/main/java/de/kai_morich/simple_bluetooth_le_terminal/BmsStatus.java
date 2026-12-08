package de.kai_morich.simple_bluetooth_le_terminal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * One reading from the BMS4S "m1" command.
 *
 * The m1 command is a compact, comma separated status line intended for machines
 * (it is what the Venus OS dbus-serialbattery driver polls). Field order:
 *
 *   v1,v2,v3,v4,current,soc,chargeOn,loadOn,vbat2,socNow,voltHighAdjust,beep,led,[name temp,...]
 *
 * e.g. "3.283,3.283,3.283,3.284,-1.335,41,1,1,12.678,42,0.000,0,0,b1 22,a1 71"
 *
 * The BMS echoes the command, so the line may start with "m1". If Swedish CSV is enabled (we=7)
 * the separator is ';' and decimals use ','.
 */
public class BmsStatus {

    public static class Temperature {
        public final String name;
        public final int celsius;
        Temperature(String name, int celsius) { this.name = name; this.celsius = celsius; }
        /** 'b' = battery, 'a' = alternator (per manual, command n1..n5) */
        public boolean isBattery()    { return name.startsWith("b"); }
        public boolean isAlternator() { return name.startsWith("a"); }
    }

    public final float[] cells = new float[4];
    public float current;          // A, positive = charging, negative = discharging
    public int soc;                // %, smoothed estimate (te= window)
    public int socNow;             // %, instantaneous estimate
    public boolean chargeAllowed;  // Charge OFF port not active
    public boolean loadOn;         // Load not disconnected
    public float extraBattery;     // V, Bat2 input
    public float voltHighAdjust;   // V, how much the stop voltage is lowered (button / bp=)
    public int beep;               // alarm code, 0 = silent
    public int led;                // LED blink count, 0 = SoC ok
    public final List<Temperature> temperatures = new ArrayList<>();
    public final long timestamp;

    private BmsStatus(long timestamp) { this.timestamp = timestamp; }

    public float packVoltage() {
        return cells[0] + cells[1] + cells[2] + cells[3];
    }

    public float minCell() {
        float m = cells[0];
        for (float c : cells) m = Math.min(m, c);
        return m;
    }

    public float maxCell() {
        float m = cells[0];
        for (float c : cells) m = Math.max(m, c);
        return m;
    }

    public float power() {
        return packVoltage() * current;
    }

    /** Charging is halted by the "stop charging" button level (stop voltage lowered by 2 V). */
    public boolean chargingHalted() {
        return voltHighAdjust >= 1.0f;
    }

    /** Alarm texts from the manual's beep list (command h). */
    public static String alarmText(int beep) {
        switch (beep) {
            case 0:  return null;
            case 2:  return "Low temperature charging";
            case 3:  return "High battery temperature";
            case 4:  return "Low voltage";
            case 5:  return "High voltage";
            case 6:  return "BMS device failure";
            case 7:  return "Temperature sensor failure";
            case 9:  return "High board temperature";
            case 10: return "Low voltage extra battery";
            default: return "Alarm " + beep;
        }
    }

    /**
     * Try to parse one line of text received from the BMS.
     * @return the status, or null if the line is not an m1 status line
     */
    public static BmsStatus parse(String line, long timestamp) {
        if (line == null)
            return null;
        String s = line.trim();
        int ix = s.indexOf("m1");
        if (ix >= 0)
            s = s.substring(ix + 2);
        // drop anything before the first number (echo remains, prompt characters, '=' ...)
        int start = 0;
        while (start < s.length() && !isNumberStart(s.charAt(start)))
            start++;
        s = s.substring(start).trim();
        if (s.isEmpty())
            return null;

        String[] parts;
        if (s.indexOf(';') >= 0) {
            parts = s.split(";");
            for (int i = 0; i < parts.length; i++)
                parts[i] = parts[i].replace(',', '.');
        } else {
            parts = s.split(",");
        }
        if (parts.length < 13)
            return null;
        for (int i = 0; i < parts.length; i++)
            parts[i] = parts[i].trim();

        try {
            BmsStatus st = new BmsStatus(timestamp);
            for (int i = 0; i < 4; i++) {
                if (parts[i].indexOf('.') < 0)
                    return null;
                st.cells[i] = Float.parseFloat(parts[i]);
                if (st.cells[i] < 0f || st.cells[i] > 6f) // sanity: LFP cell voltage
                    return null;
            }
            st.current        = Float.parseFloat(parts[4]);
            st.soc            = Integer.parseInt(parts[5]);
            st.chargeAllowed  = Integer.parseInt(parts[6]) == 1;
            st.loadOn         = Integer.parseInt(parts[7]) == 1;
            st.extraBattery   = Float.parseFloat(parts[8]);
            st.socNow         = Integer.parseInt(parts[9]);
            st.voltHighAdjust = Float.parseFloat(parts[10]);
            st.beep           = Integer.parseInt(parts[11]);
            st.led            = Integer.parseInt(parts[12]);
            for (int i = 13; i < parts.length; i++) {
                String[] t = parts[i].split("\\s+");
                if (t.length == 2 && !t[0].isEmpty()) {
                    try {
                        st.temperatures.add(new Temperature(t[0], Integer.parseInt(t[1].replaceAll("[^0-9-]", ""))));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            return st;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean isNumberStart(char c) {
        return (c >= '0' && c <= '9') || c == '-';
    }

    public List<Temperature> sortedTemperatures() {
        List<Temperature> l = new ArrayList<>(temperatures);
        Collections.sort(l, (a, b) -> a.name.compareTo(b.name));
        return l;
    }

    @Override
    public String toString() {
        return String.format(Locale.US, "U=%.3f %.3f %.3f %.3f %.3f I=%.3f SoC=%d (%d)",
                cells[0], cells[1], cells[2], cells[3], packVoltage(), current, soc, socNow);
    }
}
