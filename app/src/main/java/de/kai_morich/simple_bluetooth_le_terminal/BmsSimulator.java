package de.kai_morich.simple_bluetooth_le_terminal;

import java.util.Locale;
import java.util.Random;

/**
 * A pretend BMS4S with a 4-cell LFP battery, for testing the app away from the boat.
 *
 * Inputs you can change (from the Simulator tab): charging source current, load current,
 * state of charge, cell imbalance, battery and alternator temperatures, and how fast time runs.
 * It behaves roughly like the manual describes: charging stops at VoltHigh (lowered by bp=),
 * loads are disconnected at VoltLow, alternators are turned down above t4 and paused above t5,
 * and alarms beep. It answers m1, p, po, ps, pv, pb, pe, pa, h, du=, dl, bp= and simple settings.
 * Not thread safe: call everything from one thread.
 */
public class BmsSimulator {

    // inputs
    public float chargeSource = 25f;   // A the alternators/charger can deliver
    public float load = 6f;            // A drawn by the boat
    public float imbalanceMv = 8f;     // spread between cells around mid SoC
    public int batteryTemp = 18;
    public int engine1Temp = 72;
    public int engine2Temp = 68;
    public float speed = 1f;           // simulated seconds per real second

    // settings (names as in ps)
    public int batterySize = 280;
    public float voltHigh = 3.600f, voltResume = 3.250f, voltLow = 3.050f, voltOn = 3.150f, voltWarn = 3.100f;
    public int tempTarget = 95, tempHigh = 100, tempResume = 90;
    private static final String PIN = "1234";

    // state
    private double soc = 65;           // true state of charge, %
    private double socSmooth = 65;     // the BMS's slower estimate
    private final float[] cells = new float[4];
    private float current;
    public float voltHighAdjust;       // set by bp=
    private boolean highStop, lowStop, altPaused, unlocked, muted;
    private int beep;
    private final Random random = new Random();

    // per-cell offset pattern, multiplied by imbalance
    private static final float[] PATTERN = {0f, 0.35f, -0.4f, 0.6f};
    // LFP open-circuit voltage per cell vs SoC
    private static final float[][] OCV = {
            {0, 2.80f}, {5, 3.00f}, {10, 3.15f}, {20, 3.22f}, {30, 3.25f}, {40, 3.27f}, {50, 3.29f},
            {60, 3.30f}, {70, 3.32f}, {80, 3.33f}, {90, 3.35f}, {95, 3.40f}, {99, 3.50f}, {100, 3.62f}};

    public BmsSimulator() {
        tick(0);
    }

    public double getSoc() { return soc; }

    public void setSoc(double soc) {
        this.soc = clamp(soc, 0, 100);
        this.socSmooth = this.soc;
        tick(0);
    }

    public float getCurrent() { return current; }
    public boolean isChargeAllowed() { return !(highStop || voltHighAdjust >= 1f); }
    public boolean isLoadOn() { return !lowStop; }
    public boolean isAltPaused() { return altPaused; }
    public int getBeep() { return muted ? 0 : beep; }

    /** advance the simulation by realSeconds (multiplied by speed) */
    public void tick(double realSeconds) {
        double dt = realSeconds * speed;

        int altMax = Math.max(engine1Temp, engine2Temp);
        if (altMax >= tempHigh) altPaused = true;
        else if (altMax <= tempResume) altPaused = false;
        current = computeCurrent();

        soc = clamp(soc + current * dt / 3600.0 / batterySize * 100.0, 0, 100);
        double k = Math.min(1, dt / 300.0);
        socSmooth += (soc - socSmooth) * k;
        if (dt == 0) socSmooth = soc;

        // cell voltages: OCV + internal resistance, imbalance grows at the ends of the curve
        float ocv = ocv((float) soc);
        float r = 0.0004f * 280f / batterySize;  // ohm per cell
        double edge = soc > 90 ? 1 + (soc - 90) * 0.8 : soc < 15 ? 1 + (15 - soc) * 0.4 : 1;
        for (int i = 0; i < 4; i++) {
            float noise = (random.nextFloat() - 0.5f) * 0.002f;
            cells[i] = ocv + current * r + (float) (PATTERN[i] * imbalanceMv / 1000f * edge) + noise;
        }
        float max = max(cells), min = min(cells);

        // protections
        float stop = voltHigh - voltHighAdjust;
        if (max >= stop) highStop = true;
        if (highStop && max <= voltResume) highStop = false;
        if (min <= voltLow) lowStop = true;
        if (lowStop && min >= voltOn) lowStop = false;

        current = computeCurrent(); // protections may have just switched charging or loads

        int newBeep = 0;
        if (max >= voltHigh + 0.05f) newBeep = 5;
        else if (min <= voltWarn) newBeep = 4;
        else if (batteryTemp >= 50) newBeep = 3;
        else if (batteryTemp <= 5 && chargeSource > 0) newBeep = 2;
        if (newBeep != beep) muted = false;
        beep = newBeep;
    }

    private float computeCurrent() {
        int altMax = Math.max(engine1Temp, engine2Temp);
        double altFactor = altPaused ? 0 : altMax > tempTarget ? 0.4 : 1;
        boolean tempBlocksCharge = batteryTemp >= 60 || batteryTemp <= 5;
        double in = (isChargeAllowed() && !tempBlocksCharge) ? chargeSource * altFactor : 0;
        double out = isLoadOn() ? load : 0;
        // the charger tapers when the battery is nearly full
        if (soc > 97) in *= Math.max(0.05, (100 - soc) / 3);
        return (float) (in - out);
    }

    /** handle one command line, return the reply (lines separated by \r\n), echo not included */
    public String command(String line) {
        String cmd = line.trim();
        if (cmd.isEmpty()) return "";
        String name = cmd, arg = null;
        int eq = cmd.indexOf('=');
        if (eq >= 0) { name = cmd.substring(0, eq).trim(); arg = cmd.substring(eq + 1).trim(); }

        switch (name) {
            case "m1": return m1();
            case "p":  return p();
            case "po": return po();
            case "ps":
            case "l":  return ps();
            case "pv": return "BMS4S 5.0.103 simulator";
            case "pb": return pb();
            case "pe": return "HVE , 3.599 , 3.600 , 3.598 , 3.599 , 14.396 , 77.130 ,\r\nLVE , 2.997 , 2.996 , 2.996 , 2.997 , 11.986 , -1.663 ,";
            case "pa": return pv() + "\r\n" + ps() + "\r\n" + po() + "\r\n" + p();
            case "h":  return help();
            case "du":
                if (PIN.equals(arg)) { unlocked = true; return "unlocked"; }
                return "wrong pin";
            case "dl": unlocked = false; return "locked";
            case "bp": return buttonPress(arg);
        }
        if (arg == null)
            return "unknown command: " + cmd;
        if (!unlocked)
            return "device locked, unlock with du=";
        try {
            float v = Float.parseFloat(arg.replace(',', '.'));
            switch (name) {
                case "bs": batterySize = Math.max(10, Math.round(v)); return String.format(Locale.US, "BatterySize= %d Ah", batterySize);
                case "vh": voltHigh = v; return String.format(Locale.US, "VoltHigh= %.3f V", v);
                case "vr": voltResume = v; return String.format(Locale.US, "VoltResumecharge= %.3f V", v);
                case "vl": voltLow = v; return String.format(Locale.US, "VoltLow= %.3f V", v);
                case "vo": voltOn = v; return String.format(Locale.US, "VoltswitchOnagain= %.3f V", v);
                case "vw": voltWarn = v; return String.format(Locale.US, "VoltWarn= %.3f V", v);
                case "t4": tempTarget = Math.round(v); return "Temptarget4= " + tempTarget + " C";
                case "t5": tempHigh = Math.round(v); return "Temphi5= " + tempHigh + " C";
                case "t6": tempResume = Math.round(v); return "Tempres6= " + tempResume + " C";
                default:   return name + "= " + arg + " (accepted, not simulated)";
            }
        } catch (NumberFormatException e) {
            return "bad value: " + arg;
        }
    }

    private String buttonPress(String arg) {
        int n;
        try { n = Integer.parseInt(arg == null ? "1" : arg.trim()); }
        catch (NumberFormatException e) { return "bad value: " + arg; }
        switch (n) {
            case 1: voltHighAdjust = 0; muted = true; highStop = false; break;
            case 2: voltHighAdjust = 0.05f; break;
            case 3: voltHighAdjust = 0.10f; break;
            case 4: voltHighAdjust = 0.15f; break;
            case 5: voltHighAdjust = 0.20f; break;
            case 6: voltHighAdjust = 2.0f; break;
            default: return "bad value: " + arg;
        }
        tick(0);
        return String.format(Locale.US, "button %d, volt high adjust=%.3f", n, voltHighAdjust);
    }

    public String m1() {
        return String.format(Locale.US, "%.3f,%.3f,%.3f,%.3f,%.3f,%d,%d,%d,%.3f,%d,%.3f,%d,%d,b1 %d,a1 %d,a2 %d",
                cells[0], cells[1], cells[2], cells[3], current, Math.round(socSmooth),
                isChargeAllowed() ? 1 : 0, isLoadOn() ? 1 : 0, 12.71f, Math.round(soc),
                voltHighAdjust, getBeep(), led(), batteryTemp, engine1Temp, engine2Temp);
    }

    private String p() {
        return String.format(Locale.US, "U=%.3f %.3f %.3f %.3f %.3f I=%.3f SoC=%d (%d)",
                cells[0], cells[1], cells[2], cells[3], cells[0] + cells[1] + cells[2] + cells[3],
                current, Math.round(socSmooth), Math.round(soc));
    }

    private String po() {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "volt high adjust=%.3f\r\n", voltHighAdjust));
        sb.append(isChargeAllowed() ? "charging is allowed\r\n" : "charging is stopped\r\n");
        sb.append(isLoadOn() ? "load is on\r\n" : "load is off\r\n");
        sb.append("temp:\r\n");
        sb.append("  b1=").append(batteryTemp).append("\r\n");
        sb.append("  a1=").append(engine1Temp).append("\r\n");
        sb.append("  a2=").append(engine2Temp).append("\r\n");
        sb.append("balancing: off\r\n");
        sb.append("buzzer: ").append(getBeep()).append("\r\n");
        sb.append("led-blink: ").append(led()).append("\r\n");
        sb.append("extra bat=12.710");
        return sb.toString();
    }

    private String pv() { return "BMS4S 5.0.103 simulator"; }

    private String ps() {
        return String.format(Locale.US,
                "WorkmodExt= 1\r\nBatterySize= %d Ah\r\nBatteryUse= 30 Ah\r\nBatteryCharging= 50 A\r\nLimitCharging= 0 A\r\n" +
                "TimeEstimate= 900 s\r\nTimeBeep= 200 ms\r\nTimeRelay= 300 ms\r\n\r\n" +
                "VoltBalance= 3.500 V\r\nVoltDifference= 0.000 V\r\nBalanceInit= 0.000 Ah\r\nBalanceAmount= 0 %%\r\n\r\n" +
                "StartLedblinking= 20 %%\r\nVoltWarn= %.3f V\r\nVoltLow= %.3f V\r\nVoltVerylow= 3.000 V\r\nTimeLow= 15 s\r\n" +
                "VoltswitchOnagain= %.3f V\r\n\r\n" +
                "VoltAbsorb= 3.500 V\r\nTimeAbsorb= 1200 s\r\nVoltHigh= %.3f V\r\nTimeHigh= 5 s\r\nTimeChargeoff= 14400 s\r\n" +
                "VoltNocharg= 13.400 V\r\nVoltResumecharge= %.3f V\r\nTimeWarning= 120 s\r\n\r\n" +
                "Templow1= 5 C\r\nTempwarn2= 50 C\r\nTemphi3= 60 C\r\n\r\nTemptarget4= %d C\r\nTemphi5= %d C\r\nTempres6= %d C\r\n\r\n" +
                "TimePrintout= 0 s\r\nTimeMemlog= 600 s\r\nTimeioOpen= 600 s",
                batterySize, voltWarn, voltLow, voltOn, voltHigh, voltResume, tempTarget, tempHigh, tempResume);
    }

    private String pb() {
        StringBuilder sb = new StringBuilder("BatteryResist= 2.000\r\nBatteryVector= 2.000\r\n");
        int[] y = {100, 90, 70, 55, 30, 20, 17, 9, 3, 0};
        for (int i = 0; i < 10; i++)
            sb.append(String.format(Locale.US, "X%d= %.3f Y%d= %d\r\n", 9 - i, 4 * ocv(y[i]), 9 - i, y[i]));
        sb.append("LimitchargingHigh= 0\r\nLimitchargingLow= 0");
        return sb.toString();
    }

    private String help() {
        return "simulated BMS4S, supported commands:\r\n" +
                "h help                 p print voltage\r\n" +
                "m1 status line (csv)   pa print all\r\n" +
                "pb print battery info  pe print extreme-point log\r\n" +
                "po print other info    ps print settings\r\n" +
                "pv print version       bp= button press (1-6)\r\n" +
                "du= device unlock      dl device lock\r\n" +
                "bs= vh= vr= vl= vo= vw= t4= t5= t6= (after du=1234)";
    }

    private int led() {
        long s = Math.round(socSmooth);
        return s < 10 ? 1 : s < 20 ? 2 : 0;
    }

    private static float ocv(float soc) {
        for (int i = 1; i < OCV.length; i++) {
            if (soc <= OCV[i][0]) {
                float f = (soc - OCV[i - 1][0]) / (OCV[i][0] - OCV[i - 1][0]);
                return OCV[i - 1][1] + f * (OCV[i][1] - OCV[i - 1][1]);
            }
        }
        return OCV[OCV.length - 1][1];
    }

    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
    private static float max(float[] a) { float m = a[0]; for (float v : a) m = Math.max(m, v); return m; }
    private static float min(float[] a) { float m = a[0]; for (float v : a) m = Math.min(m, v); return m; }
}
