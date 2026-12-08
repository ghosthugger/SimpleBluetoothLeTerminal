package de.kai_morich.simple_bluetooth_le_terminal;

import android.view.View;
import android.view.ViewGroup;

import androidx.fragment.app.Fragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Renders the real monitor layout with sample m1 data and saves a screenshot to /sdcard/monitor.png */
@RunWith(AndroidJUnit4.class)
public class MonitorScreenshotTest {

    @Test
    public void screenshot() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                Fragment devices = a.getSupportFragmentManager().findFragmentByTag("devices");
                if (devices != null)
                    a.getSupportFragmentManager().beginTransaction().remove(devices).commitNow();
                a.getSupportActionBar().setTitle("BMS4S");
                a.getSupportActionBar().setDisplayHomeAsUpEnabled(true);
                ViewGroup container = a.findViewById(R.id.fragment);
                View view = a.getLayoutInflater().inflate(R.layout.fragment_terminal, container, false);
                container.addView(view);

                BmsMonitor monitor = new BmsMonitor();
                monitor.bind(view.findViewById(R.id.monitor_view));
                long now = System.currentTimeMillis();
                // 40 minutes of readings every 10 s: some discharge, then alternator charging
                for (int i = 240; i >= 0; i--) {
                    String current = i > 150 ? "-6.2" : "18.4";
                    BmsStatus st = BmsStatus.parse("3.318,3.322,3.315,3.327," + current
                            + ",67,1,1,12.71,68,0.000,0,0,b1 19,a1 74,a2 68", now - i * 10_000L);
                    monitor.update(st);
                }
                monitor.refreshAge(true, 20_000);
            });
            Thread.sleep(1500);
            // close any system dialog the fresh emulator shows (e.g. launcher not responding)
            InstrumentationRegistry.getInstrumentation().getUiAutomation()
                    .executeShellCommand("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS").close();
            Thread.sleep(1500);
            InstrumentationRegistry.getInstrumentation().getUiAutomation()
                    .executeShellCommand("screencap -p /sdcard/monitor.png").close();
            Thread.sleep(1500);
        }
    }
}
