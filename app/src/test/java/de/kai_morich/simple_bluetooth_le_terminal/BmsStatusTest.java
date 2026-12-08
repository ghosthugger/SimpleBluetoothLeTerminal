package de.kai_morich.simple_bluetooth_le_terminal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BmsStatusTest {

    @Test
    public void parsesM1Line() {
        BmsStatus s = BmsStatus.parse("3.283,3.284,3.282,3.281,-1.335,41,1,1,12.678,42,0.000,0,0,b1 22,a1 71,b2 -3", 1);
        assertNotNull(s);
        assertEquals(3.283f, s.cells[0], 1e-4);
        assertEquals(3.281f, s.cells[3], 1e-4);
        assertEquals(13.130f, s.packVoltage(), 1e-3);
        assertEquals(-1.335f, s.current, 1e-4);
        assertEquals(41, s.soc);
        assertEquals(42, s.socNow);
        assertTrue(s.chargeAllowed);
        assertTrue(s.loadOn);
        assertEquals(12.678f, s.extraBattery, 1e-4);
        assertFalse(s.chargingHalted());
        assertEquals(3, s.temperatures.size());
        assertEquals("b1", s.temperatures.get(0).name);
        assertEquals(22, s.temperatures.get(0).celsius);
        assertTrue(s.temperatures.get(1).isAlternator());
        assertEquals(-3, s.temperatures.get(2).celsius);
    }

    @Test
    public void parsesLineWithEcho() {
        BmsStatus s = BmsStatus.parse("m1 3.283,3.284,3.282,3.281,5.2,80,0,1,0.000,81,2.000,5,0", 1);
        assertNotNull(s);
        assertFalse(s.chargeAllowed);
        assertTrue(s.chargingHalted());
        assertEquals(5, s.beep);
        assertEquals("High voltage", BmsStatus.alarmText(s.beep));
        assertTrue(s.temperatures.isEmpty());
    }

    @Test
    public void parsesSwedishCsv() {
        BmsStatus s = BmsStatus.parse("3,283;3,284;3,282;3,281;-1,335;41;1;1;12,678;42;0,000;0;0;b1 22", 1);
        assertNotNull(s);
        assertEquals(3.283f, s.cells[0], 1e-4);
        assertEquals(-1.335f, s.current, 1e-4);
    }

    @Test
    public void ignoresOtherOutput() {
        assertNull(BmsStatus.parse("m1", 1));
        assertNull(BmsStatus.parse("", 1));
        assertNull(BmsStatus.parse("U=3.283 3.283 3.283 3.284 13.133 I=0.000 SoC=41 (42)", 1));
        assertNull(BmsStatus.parse("BatterySize= 100 Ah", 1));
        assertNull(BmsStatus.parse("UBC , 3.563 , 3.564 , 3.563 , 3.555 , 14.264 , 75.622 , 0.720 , 0.720 , 0.810 , 0.010 ,", 1));
        assertNull(BmsStatus.parse("3.249 , 3.247 , 3.253 , 3.248 , 12.997 , 0.000 ,", 1));
    }
}
