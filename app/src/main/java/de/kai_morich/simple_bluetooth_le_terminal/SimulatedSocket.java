package de.kai_morich.simple_bluetooth_le_terminal;

import android.os.Handler;
import android.os.Looper;

import java.io.IOException;

/**
 * Connection to the built-in BMS4S simulator instead of a Bluetooth device.
 * Behaves like the BLE serial link: the app writes command text, replies come back as bytes
 * (echo of the command, then the answer, CR+LF terminated), after a short delay.
 */
class SimulatedSocket implements SerialConnection {

    static final String ADDRESS = "SIMULATOR";
    static final String NAME = "BMS4S simulator";

    /** one simulator for the whole app, so its state survives reconnects and the Simulator tab can reach it */
    static final BmsSimulator SIM = new BmsSimulator();

    private static final long TICK_MS = 1000;
    private static final long REPLY_DELAY_MS = 120;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final StringBuilder lineBuffer = new StringBuilder();
    private SerialListener listener;
    private boolean connected;
    private long lastTick;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            long now = System.currentTimeMillis();
            SIM.tick((now - lastTick) / 1000.0);
            lastTick = now;
            if (connected)
                handler.postDelayed(this, TICK_MS);
        }
    };

    static boolean isSimulator(String address) {
        return ADDRESS.equals(address);
    }

    @Override
    public void connect(SerialListener listener) throws IOException {
        if (connected)
            throw new IOException("already connected");
        this.listener = listener;
        connected = true;
        lastTick = System.currentTimeMillis();
        handler.postDelayed(ticker, TICK_MS);
        handler.postDelayed(() -> { if (connected) listener.onSerialConnect(); }, 300);
    }

    @Override
    public void disconnect() {
        connected = false;
        handler.removeCallbacksAndMessages(null);
        listener = null;
    }

    @Override
    public void write(byte[] data) throws IOException {
        if (!connected)
            throw new IOException("not connected");
        String s = new String(data);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\r' || c == '\n') {
                if (lineBuffer.length() > 0) {
                    String line = lineBuffer.toString();
                    lineBuffer.setLength(0);
                    handler.postDelayed(() -> answer(line), REPLY_DELAY_MS);
                }
            } else {
                lineBuffer.append(c);
            }
        }
    }

    private void answer(String line) {
        if (!connected || listener == null)
            return;
        String reply = SIM.command(line);
        String out = line.trim() + "\r\n" + (reply.isEmpty() ? "" : reply + "\r\n");
        listener.onSerialRead(out.getBytes());
    }

    @Override
    public String getName() {
        return NAME;
    }
}
