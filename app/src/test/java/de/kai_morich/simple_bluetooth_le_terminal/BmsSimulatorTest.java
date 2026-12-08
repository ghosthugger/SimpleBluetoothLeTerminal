package de.kai_morich.simple_bluetooth_le_terminal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BmsSimulatorTest {

    private static BmsStatus status(BmsSimulator sim) {
        BmsStatus st = BmsStatus.parse(sim.command("m1"), 1);
        assertNotNull(st);
        return st;
    }

    @Test
    public void m1IsParsedByTheMonitor() {
        BmsSimulator sim = new BmsSimulator();
        sim.chargeSource = 30; sim.load = 5; sim.setSoc(60);
        sim.tick(1);
        BmsStatus st = status(sim);
        assertEquals(25f, st.current, 0.01);
        assertEquals(60, st.soc);
        assertTrue(st.chargeAllowed);
        assertTrue(st.loadOn);
        assertEquals(3, st.temperatures.size());
        assertTrue(st.packVoltage() > 13f && st.packVoltage() < 13.6f);
    }

    @Test
    public void stopChargingButtonAndBack() {
        BmsSimulator sim = new BmsSimulator();
        sim.chargeSource = 40; sim.load = 5; sim.setSoc(60);
        sim.command("bp=6");
        sim.tick(1);
        BmsStatus st = status(sim);
        assertFalse(st.chargeAllowed);
        assertTrue(st.chargingHalted());
        assertEquals(-5f, st.current, 0.01);
        sim.command("bp=1");
        sim.tick(1);
        st = status(sim);
        assertTrue(st.chargeAllowed);
        assertEquals(35f, st.current, 0.01);
    }

    @Test
    public void chargesAndStopsWhenFull() {
        BmsSimulator sim = new BmsSimulator();
        sim.chargeSource = 100; sim.load = 0; sim.setSoc(95);
        sim.speed = 60;
        for (int i = 0; i < 600 && sim.isChargeAllowed(); i++) sim.tick(1);
        assertFalse(sim.isChargeAllowed());
        assertTrue(sim.getSoc() > 97);
    }

    @Test
    public void disconnectsLoadsWhenEmpty() {
        BmsSimulator sim = new BmsSimulator();
        sim.chargeSource = 0; sim.load = 20; sim.setSoc(6);
        sim.speed = 60;
        for (int i = 0; i < 600 && sim.isLoadOn(); i++) sim.tick(1);
        assertFalse(sim.isLoadOn());
        BmsStatus st = status(sim);
        assertFalse(st.loadOn);
        assertEquals(0f, st.current, 0.01);
    }

    @Test
    public void hotAlternatorPausesCharging() {
        BmsSimulator sim = new BmsSimulator();
        sim.chargeSource = 80; sim.load = 0; sim.setSoc(50);
        sim.engine1Temp = 101;
        sim.tick(1);
        assertTrue(sim.isAltPaused());
        assertEquals(0f, sim.getCurrent(), 0.01);
    }

    @Test
    public void settingsNeedUnlock() {
        BmsSimulator sim = new BmsSimulator();
        assertTrue(sim.command("vh=3.5").contains("locked"));
        assertEquals("unlocked", sim.command("du=1234"));
        assertTrue(sim.command("vh=3.5").contains("3.500"));
        assertTrue(sim.command("ps").contains("VoltHigh= 3.500 V"));
    }
}
