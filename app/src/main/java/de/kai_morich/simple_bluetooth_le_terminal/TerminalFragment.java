package de.kai_morich.simple_bluetooth_le_terminal;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.InputType;
import android.text.Editable;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.method.ScrollingMovementMethod;
import android.text.style.ForegroundColorSpan;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import java.util.ArrayDeque;
import java.util.Arrays;

public class TerminalFragment extends Fragment implements ServiceConnection, SerialListener {

    private enum Connected { False, Pending, True }

    private String deviceAddress;
    private SerialService service;

    private TextView receiveText;
    private TextView sendText;
    private TextUtil.HexWatcher hexWatcher;

    private Connected connected = Connected.False;
    private boolean initialStart = true;
    private boolean hexEnabled = false;
    private boolean pendingNewline = false;
    private String newline = TextUtil.newline_crlf;

    /*
     * BMS4S monitor: polls the "m1" status line while the Monitor tab is visible
     */
    private static final String PREFS = "bms_monitor";
    private static final String PREF_INTERVAL = "interval";
    private static final String PREF_PIN = "pin";
    private static final int DEFAULT_INTERVAL_S = 5;
    private static final int MAX_LINE_LENGTH = 1000;

    private final BmsMonitor monitor = new BmsMonitor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable pollRunnable = this::poll;
    private final StringBuilder lineBuffer = new StringBuilder();
    private final SimulatorPanel simulatorPanel = new SimulatorPanel();
    private View monitorView, terminalView, simulatorView;
    private boolean monitorVisible = true;
    private boolean simulatorVisible = false;
    private boolean started = false;

    /*
     * Lifecycle
     */
    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
        setRetainInstance(true);
        deviceAddress = getArguments().getString("device");
    }

    @Override
    public void onDestroy() {
        if (connected != Connected.False)
            disconnect();
        getActivity().stopService(new Intent(getActivity(), SerialService.class));
        super.onDestroy();
    }

    @Override
    public void onStart() {
        super.onStart();
        if(service != null)
            service.attach(this);
        else
            getActivity().startService(new Intent(getActivity(), SerialService.class)); // prevents service destroy on unbind from recreated activity caused by orientation change
        started = true;
        if(monitorVisible)
            poll();
    }

    @Override
    public void onStop() {
        started = false;
        handler.removeCallbacks(pollRunnable);
        if(service != null && !getActivity().isChangingConfigurations())
            service.detach();
        super.onStop();
    }

    @SuppressWarnings("deprecation") // onAttach(context) was added with API 23. onAttach(activity) works for all API versions
    @Override
    public void onAttach(@NonNull Activity activity) {
        super.onAttach(activity);
        getActivity().bindService(new Intent(getActivity(), SerialService.class), this, Context.BIND_AUTO_CREATE);
    }

    @Override
    public void onDetach() {
        try { getActivity().unbindService(this); } catch(Exception ignored) {}
        super.onDetach();
    }

    @Override
    public void onResume() {
        super.onResume();
        if(initialStart && service != null) {
            initialStart = false;
            getActivity().runOnUiThread(this::connect);
        }
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder binder) {
        service = ((SerialService.SerialBinder) binder).getService();
        service.attach(this);
        if(initialStart && isResumed()) {
            initialStart = false;
            getActivity().runOnUiThread(this::connect);
        }
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        service = null;
    }

    /*
     * UI
     */
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_terminal, container, false);
        receiveText = view.findViewById(R.id.receive_text);                          // TextView performance decreases with number of spans
        receiveText.setTextColor(getResources().getColor(R.color.colorRecieveText)); // set as default color to reduce number of spans
        receiveText.setMovementMethod(ScrollingMovementMethod.getInstance());

        sendText = view.findViewById(R.id.send_text);
        hexWatcher = new TextUtil.HexWatcher(sendText);
        hexWatcher.enable(hexEnabled);
        sendText.addTextChangedListener(hexWatcher);
        sendText.setHint(hexEnabled ? "HEX mode" : "");

        View sendBtn = view.findViewById(R.id.send_btn);
        sendBtn.setOnClickListener(v -> send(sendText.getText().toString()));

        monitorView = view.findViewById(R.id.monitor_view);
        terminalView = view.findViewById(R.id.terminal_view);
        monitorView.setKeepScreenOn(true); // only applies while the monitor is visible
        monitor.bind(monitorView);
        view.findViewById(R.id.btn_stop_charging).setOnClickListener(v -> confirmAction(
                getString(R.string.action_stop_charging), getString(R.string.action_stop_charging_confirm), "bp=6"));
        view.findViewById(R.id.btn_resume_charging).setOnClickListener(v -> confirmAction(
                getString(R.string.action_resume_charging), getString(R.string.action_resume_confirm), "bp=1"));
        view.findViewById(R.id.btn_limit_charging).setOnClickListener(v -> showLimitDialog());

        simulatorView = view.findViewById(R.id.simulator_view);
        boolean simulator = SimulatedSocket.isSimulator(deviceAddress);
        view.findViewById(R.id.tab_simulator).setVisibility(simulator ? View.VISIBLE : View.GONE);
        if(simulator)
            simulatorPanel.build(view.findViewById(R.id.simulator_content));

        RadioGroup viewSwitch = view.findViewById(R.id.view_switch);
        viewSwitch.check(monitorVisible ? R.id.tab_monitor : simulatorVisible ? R.id.tab_simulator : R.id.tab_terminal);
        viewSwitch.setOnCheckedChangeListener((group, checkedId) -> {
            simulatorVisible = checkedId == R.id.tab_simulator;
            boolean monitor = checkedId == R.id.tab_monitor;
            if(monitor != monitorVisible)
                setMonitorVisible(monitor);
            else
                applyMonitorVisible();
        });
        applyMonitorVisible();
        return view;
    }

    @Override
    public void onDestroyView() {
        handler.removeCallbacks(pollRunnable);
        simulatorPanel.setVisible(false);
        super.onDestroyView();
    }

    @Override
    public void onCreateOptionsMenu(@NonNull Menu menu, MenuInflater inflater) {
        inflater.inflate(R.menu.menu_terminal, menu);
    }

    public void onPrepareOptionsMenu(@NonNull Menu menu) {
        menu.findItem(R.id.clear).setVisible(!monitorVisible);
        menu.findItem(R.id.hex).setChecked(hexEnabled);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            menu.findItem(R.id.backgroundNotification).setChecked(service != null && service.areNotificationsEnabled());
        } else {
            menu.findItem(R.id.backgroundNotification).setChecked(true);
            menu.findItem(R.id.backgroundNotification).setEnabled(false);
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.clear) {
            receiveText.setText("");
            return true;
        } else if (id == R.id.monitorSettings) {
            showMonitorSettings();
            return true;
        } else if (id == R.id.newline) {
            String[] newlineNames = getResources().getStringArray(R.array.newline_names);
            String[] newlineValues = getResources().getStringArray(R.array.newline_values);
            int pos = java.util.Arrays.asList(newlineValues).indexOf(newline);
            AlertDialog.Builder builder = new AlertDialog.Builder(getActivity());
            builder.setTitle("Newline");
            builder.setSingleChoiceItems(newlineNames, pos, (dialog, item1) -> {
                newline = newlineValues[item1];
                dialog.dismiss();
            });
            builder.create().show();
            return true;
        } else if (id == R.id.hex) {
            hexEnabled = !hexEnabled;
            sendText.setText("");
            hexWatcher.enable(hexEnabled);
            sendText.setHint(hexEnabled ? "HEX mode" : "");
            item.setChecked(hexEnabled);
            return true;
        } else if (id == R.id.backgroundNotification) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (!service.areNotificationsEnabled() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 0);
                } else {
                    showNotificationSettings();
                }
            }
            return true;
        } else {
            return super.onOptionsItemSelected(item);
        }
    }

    /*
     * Serial + UI
     */
    private void connect() {
        try {
            status("connecting...");
            connected = Connected.Pending;
            if(SimulatedSocket.isSimulator(deviceAddress)) {
                service.connect(new SimulatedSocket());
                return;
            }
            BluetoothAdapter bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
            BluetoothDevice device = bluetoothAdapter.getRemoteDevice(deviceAddress);
            SerialSocket socket = new SerialSocket(getActivity().getApplicationContext(), device);
            service.connect(socket);
        } catch (Exception e) {
            onSerialConnectError(e);
        }
    }

    private void disconnect() {
        connected = Connected.False;
        service.disconnect();
    }

    private void send(String str) {
        if(connected != Connected.True) {
            Toast.makeText(getActivity(), "not connected", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            String msg;
            byte[] data;
            if(hexEnabled) {
                StringBuilder sb = new StringBuilder();
                TextUtil.toHexString(sb, TextUtil.fromHexString(str));
                TextUtil.toHexString(sb, newline.getBytes());
                msg = sb.toString();
                data = TextUtil.fromHexString(msg);
            } else {
                msg = str;
                data = (str + newline).getBytes();
            }
            SpannableStringBuilder spn = new SpannableStringBuilder(msg + '\n');
            spn.setSpan(new ForegroundColorSpan(getResources().getColor(R.color.colorSendText)), 0, spn.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            receiveText.append(spn);
            service.write(data);
        } catch (Exception e) {
            onSerialIoError(e);
        }
    }

    private void receive(ArrayDeque<byte[]> datas) {
        SpannableStringBuilder spn = new SpannableStringBuilder();
        for (byte[] data : datas) {
            if (hexEnabled) {
                spn.append(TextUtil.toHexString(data)).append('\n');
            } else {
                String msg = new String(data);
                if (newline.equals(TextUtil.newline_crlf) && msg.length() > 0) {
                    // don't show CR as ^M if directly before LF
                    msg = msg.replace(TextUtil.newline_crlf, TextUtil.newline_lf);
                    // special handling if CR and LF come in separate fragments
                    if (pendingNewline && msg.charAt(0) == '\n') {
                        if(spn.length() >= 2) {
                            spn.delete(spn.length() - 2, spn.length());
                        } else {
                            Editable edt = receiveText.getEditableText();
                            if (edt != null && edt.length() >= 2)
                                edt.delete(edt.length() - 2, edt.length());
                        }
                    }
                    pendingNewline = msg.charAt(msg.length() - 1) == '\r';
                }
                spn.append(TextUtil.toCaretString(msg, newline.length() != 0));
            }
        }
        receiveText.append(spn);
    }

    /*
     * BMS4S monitor
     */
    private void setMonitorVisible(boolean visible) {
        if(monitorVisible == visible)
            return;
        monitorVisible = visible;
        applyMonitorVisible();
        if(monitorVisible)
            poll();
        else
            handler.removeCallbacks(pollRunnable);
    }

    private void applySimulatorVisible() {
        simulatorView.setVisibility(simulatorVisible ? View.VISIBLE : View.GONE);
        simulatorPanel.setVisible(simulatorVisible);
    }

    private void applyMonitorVisible() {
        applySimulatorVisible();
        monitorView.setVisibility(monitorVisible ? View.VISIBLE : View.GONE);
        terminalView.setVisibility(monitorVisible || simulatorVisible ? View.GONE : View.VISIBLE);
        if(getActivity() != null)
            getActivity().invalidateOptionsMenu();
    }

    private SharedPreferences prefs() {
        return getActivity().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private long pollIntervalMs() {
        return Math.max(1, prefs().getInt(PREF_INTERVAL, DEFAULT_INTERVAL_S)) * 1000L;
    }

    private String commandNewline() {
        return newline.isEmpty() ? TextUtil.newline_lf : newline;
    }

    /** ask the BMS for its m1 status line, and reschedule */
    private void poll() {
        handler.removeCallbacks(pollRunnable);
        if(!started || !monitorVisible || getActivity() == null)
            return;
        if(connected == Connected.True && service != null) {
            try {
                service.write(("m1" + commandNewline()).getBytes());
            } catch (Exception e) {
                onSerialIoError(e);
                return;
            }
        }
        monitor.refreshAge(connected == Connected.True, pollIntervalMs() * 3 + 2000);
        handler.postDelayed(pollRunnable, pollIntervalMs());
    }

    private void feedLines(byte[] data) {
        for (byte b : data) {
            char c = (char) (b & 0xff);
            if(c == '\n' || c == '\r') {
                if(lineBuffer.length() > 0)
                    handleLine(lineBuffer.toString());
                lineBuffer.setLength(0);
            } else if(lineBuffer.length() < MAX_LINE_LENGTH) {
                lineBuffer.append(c);
            }
        }
    }

    private void handleLine(String line) {
        String trimmed = line.trim();
        if(trimmed.isEmpty())
            return;
        BmsStatus st = BmsStatus.parse(trimmed, System.currentTimeMillis());
        if(st != null) {
            monitor.update(st);
            monitor.refreshAge(connected == Connected.True, pollIntervalMs() * 3 + 2000);
            return;
        }
        if(!monitorVisible || trimmed.equals("m1"))
            return;
        // replies to actions etc. while on the monitor: show there, and keep them in the terminal history
        monitor.addResponse(trimmed);
        receiveText.append(trimmed + '\n');
    }

    /** send a command as text regardless of HEX mode, and log it in the terminal */
    private void sendCommand(String cmd) {
        if(connected != Connected.True) {
            Toast.makeText(getActivity(), "not connected", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            SpannableStringBuilder spn = new SpannableStringBuilder(cmd + '\n');
            spn.setSpan(new ForegroundColorSpan(getResources().getColor(R.color.colorSendText)), 0, spn.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            receiveText.append(spn);
            service.write((cmd + commandNewline()).getBytes());
        } catch (Exception e) {
            onSerialIoError(e);
        }
    }

    /** unlock with the PIN if one is configured, send the command, then refresh the monitor */
    private void sendAction(String cmd) {
        if(connected != Connected.True) {
            Toast.makeText(getActivity(), "not connected", Toast.LENGTH_SHORT).show();
            return;
        }
        monitor.addResponse("> " + cmd);
        String pin = prefs().getString(PREF_PIN, "");
        long delay = 0;
        if(!pin.isEmpty()) {
            sendCommand("du=" + pin);
            delay = 600; // give the BMS time to handle the unlock
        }
        handler.postDelayed(() -> { if(connected == Connected.True) sendCommand(cmd); }, delay);
        handler.removeCallbacks(pollRunnable);
        handler.postDelayed(pollRunnable, delay + 1500);
    }

    private void confirmAction(String title, String message, String cmd) {
        new AlertDialog.Builder(getActivity())
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, (d, w) -> sendAction(cmd))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showLimitDialog() {
        // button held for 2..5 flashes lowers the stop voltage by 0.05..0.20 V per cell
        new AlertDialog.Builder(getActivity())
                .setTitle(R.string.action_limit_title)
                .setItems(R.array.limit_names, (d, which) -> sendAction("bp=" + (which + 2)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showMonitorSettings() {
        LinearLayout layout = new LinearLayout(getActivity());
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        layout.setPadding(pad, pad / 2, pad, 0);

        TextView intervalLabel = new TextView(getActivity());
        intervalLabel.setText(R.string.settings_interval);
        EditText interval = new EditText(getActivity());
        interval.setInputType(InputType.TYPE_CLASS_NUMBER);
        interval.setText(String.valueOf(pollIntervalMs() / 1000));

        TextView pinLabel = new TextView(getActivity());
        pinLabel.setText(R.string.settings_pin);
        EditText pin = new EditText(getActivity());
        pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pin.setText(prefs().getString(PREF_PIN, ""));

        layout.addView(intervalLabel);
        layout.addView(interval);
        layout.addView(pinLabel);
        layout.addView(pin);

        new AlertDialog.Builder(getActivity())
                .setTitle(R.string.settings_title)
                .setView(layout)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    int seconds;
                    try {
                        seconds = Integer.parseInt(interval.getText().toString().trim());
                    } catch (NumberFormatException e) {
                        seconds = DEFAULT_INTERVAL_S;
                    }
                    prefs().edit()
                            .putInt(PREF_INTERVAL, Math.max(1, Math.min(3600, seconds)))
                            .putString(PREF_PIN, pin.getText().toString().trim())
                            .apply();
                    poll();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void status(String str) {
        SpannableStringBuilder spn = new SpannableStringBuilder(str + '\n');
        spn.setSpan(new ForegroundColorSpan(getResources().getColor(R.color.colorStatusText)), 0, spn.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        receiveText.append(spn);
    }

    /*
     * starting with Android 14, notifications are not shown in notification bar by default when App is in background
     */

    private void showNotificationSettings() {
        Intent intent = new Intent();
        intent.setAction("android.settings.APP_NOTIFICATION_SETTINGS");
        intent.putExtra("android.provider.extra.APP_PACKAGE", getActivity().getPackageName());
        startActivity(intent);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        if(Arrays.equals(permissions, new String[]{Manifest.permission.POST_NOTIFICATIONS}) &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !service.areNotificationsEnabled())
            showNotificationSettings();
    }

    /*
     * SerialListener
     */
    @Override
    public void onSerialConnect() {
        status("connected");
        connected = Connected.True;
        lineBuffer.setLength(0);
        if(monitorVisible)
            poll();
    }

    @Override
    public void onSerialConnectError(Exception e) {
        status("connection failed: " + e.getMessage());
        disconnect();
    }

    @Override
    public void onSerialRead(byte[] data) {
        ArrayDeque<byte[]> datas = new ArrayDeque<>();
        datas.add(data);
        onSerialRead(datas);
    }

    public void onSerialRead(ArrayDeque<byte[]> datas) {
        if(!monitorVisible)
            receive(datas); // terminal shows raw data exactly as before
        for (byte[] data : datas)
            feedLines(data); // BMS4S status lines feed the monitor in both views
    }

    @Override
    public void onSerialIoError(Exception e) {
        status("connection lost: " + e.getMessage());
        disconnect();
    }

}
