# BMS4S Monitor

This fork adds a **Monitor** view for the HLPdata BMS4S battery management system next to the
original terminal. After connecting, the app opens on the Monitor tab; the Terminal tab is the
unchanged terminal for any command from the BMS4S manual.

- Polls the BMS4S `m1` status line (comma separated: 4 cell voltages, current, SoC, charge/load
  state, extra battery voltage, stop-voltage adjust, alarm, LED and named temperature sensors).
  `m1` is not in the user manual; it is the command the Venus OS dbus-serialbattery driver uses.
- Shows SoC, pack voltage, current and power, cell voltages with spread, temperatures (battery
  `b*` / alternator `a*` sensors as named with `n1=`..`n5=`), alarms, and charge/load state.
- Counts Ah/Wh charged in and used while the app is connected (integrated from the current).
- Action buttons use the remote button press `bp=`: stop charging (`bp=6`, stop voltage −2 V),
  charge less before leaving the boat (`bp=2`..`bp=5`, −0.05..−0.20 V), and back to normal /
  mute alarm (`bp=1`). An optional PIN under *Monitor settings* is sent as `du=` first.
- The screen stays on while the Monitor tab is showing. Update interval defaults to 5 s.

The app installs as "BMS4S Monitor" next to the original Simple BLE Terminal. A debug APK is
built by GitHub Actions on every push (see the Actions tab, artifact `bms4s-monitor-debug-apk`).

---

[![Codacy Badge](https://api.codacy.com/project/badge/Grade/3f9ba45b5c5449179150010659311f57)](https://www.codacy.com/manual/kai-morich/SimpleBluetoothLeTerminal?utm_source=github.com&amp;utm_medium=referral&amp;utm_content=kai-morich/SimpleBluetoothLeTerminal&amp;utm_campaign=Badge_Grade)

# SimpleBluetoothLeTerminal

This Android app provides a line-oriented terminal / console for Bluetooth LE (4.x) devices implementing a custom serial profile

For an overview on Android BLE communication see 
[Android Bluetooth LE Overview](https://developer.android.com/guide/topics/connectivity/bluetooth/ble-overview).

In contrast to classic Bluetooth, there is no predefined serial profile for Bluetooth LE, 
so each vendor uses GATT services with different service and characteristic UUIDs.

This app includes UUIDs for widely used serial profiles:
- Nordic Semiconductor nRF51822  
- Texas Instruments CC254x
- Microchip RN4870/1
- Telit Bluemod

## Motivation

I got various requests asking for help with Android development or source code for my
[Serial Bluetooth Terminal](https://play.google.com/store/apps/details?id=de.kai_morich.serial_bluetooth_terminal) app.
Here you find a simplified version of my app.
