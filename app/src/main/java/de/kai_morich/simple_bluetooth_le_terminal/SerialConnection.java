package de.kai_morich.simple_bluetooth_le_terminal;

import java.io.IOException;

/** What SerialService needs from a connection: the BLE SerialSocket or the built-in BMS4S simulator */
interface SerialConnection {
    void connect(SerialListener listener) throws IOException;
    void disconnect();
    void write(byte[] data) throws IOException;
    String getName();
}
