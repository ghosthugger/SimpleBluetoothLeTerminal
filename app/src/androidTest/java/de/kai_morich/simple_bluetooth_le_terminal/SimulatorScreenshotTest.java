package de.kai_morich.simple_bluetooth_le_terminal;

import android.app.Instrumentation;
import android.os.Bundle;
import android.widget.RadioGroup;

import androidx.fragment.app.Fragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/** End to end: connect the app to the built-in simulator, screenshot the Monitor and the Simulator tab */
@RunWith(AndroidJUnit4.class)
public class SimulatorScreenshotTest {

    private static void shell(String cmd) throws Exception {
        InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(cmd).close();
    }

    @Test
    public void screenshots() throws Exception {
        SimulatedSocket.SIM.chargeSource = 90;
        SimulatedSocket.SIM.load = 10;
        SimulatedSocket.SIM.engine1Temp = 82;
        SimulatedSocket.SIM.engine2Temp = 78;
        SimulatedSocket.SIM.setSoc(64);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                Bundle args = new Bundle();
                args.putString("device", SimulatedSocket.ADDRESS);
                Fragment f = new TerminalFragment();
                f.setArguments(args);
                a.getSupportFragmentManager().beginTransaction().replace(R.id.fragment, f, "terminal").addToBackStack(null).commit();
            });
            Thread.sleep(9000); // connect + a couple of m1 polls
            shell("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS");
            Thread.sleep(1000);
            shell("screencap -p /sdcard/sim-monitor.png");
            Thread.sleep(1000);
            scenario.onActivity(a -> ((RadioGroup) a.findViewById(R.id.view_switch)).check(R.id.tab_simulator));
            Thread.sleep(2000);
            shell("screencap -p /sdcard/sim-controls.png");
            Thread.sleep(1000);
            scenario.onActivity(a -> ((RadioGroup) a.findViewById(R.id.view_switch)).check(R.id.tab_terminal));
            Thread.sleep(500);
            scenario.onActivity(a -> {
                Fragment f = a.getSupportFragmentManager().findFragmentByTag("terminal");
                ((android.widget.EditText) f.getView().findViewById(R.id.send_text)).setText("po");
                f.getView().findViewById(R.id.send_btn).performClick();
            });
            Thread.sleep(2000);
            shell("screencap -p /sdcard/sim-terminal.png");
            Thread.sleep(1000);
        }
    }
}
