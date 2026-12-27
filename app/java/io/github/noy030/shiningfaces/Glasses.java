package io.github.noy030.shiningfaces;

import android.annotation.SuppressLint;
import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.os.*;
import android.util.Base64;
import android.widget.ArrayAdapter;
import java.util.*;
import org.json.*;

/** Bluetooth for the page. Everything runs on the main thread; one operation at a time. */
@SuppressLint("MissingPermission")
@SuppressWarnings("deprecation")
class Glasses extends BluetoothGattCallback {
  private static final UUID SERVICE = UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb");
  private static final UUID CONFIG = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
  private final MainActivity app;
  private final Handler main = new Handler(Looper.getMainLooper());
  private BluetoothGatt gatt;
  private int pending;          // the page's call that waits for an answer
  private boolean connecting, asked;
  private ScanCallback scan;

  Glasses(MainActivity app) { this.app = app; }

  private BluetoothAdapter adapter() { return ((BluetoothManager) app.getSystemService(Context.BLUETOOTH_SERVICE)).getAdapter(); }

  private final Runnable late = () -> { fail("המשקפיים לא ענו"); if (connecting) drop(); };
  private void expect(int id, int ms) { pending = id; main.removeCallbacks(late); main.postDelayed(late, ms); }
  private void ok(Object value) { main.removeCallbacks(late); int id = pending; pending = 0; if (id != 0) app.done(id, true, value); }
  private void fail(String why) { main.removeCallbacks(late); int id = pending; pending = 0; if (id != 0) app.done(id, false, why); }

  void scan(int id, boolean all) {
    BluetoothAdapter a = adapter();
    if (a == null) { app.done(id, false, "אין בלוטות' במכשיר הזה"); return; }
    BluetoothLeScanner scanner = a.isEnabled() ? a.getBluetoothLeScanner() : null;
    if (scanner == null) { app.done(id, false, "הבלוטות' כבוי. הדליקו אותו ונסו שוב"); return; }
    stopScan();
    List<BluetoothDevice> found = new ArrayList<>();
    ArrayAdapter<String> names = new ArrayAdapter<>(app, android.R.layout.simple_list_item_1);
    boolean[] over = {false};
    AlertDialog[] list = {null};
    java.util.function.Consumer<BluetoothDevice> finish = d -> {
      if (over[0]) return;
      over[0] = true;
      stopScan();
      if (list[0] != null) list[0].dismiss();
      if (d == null) { app.done(id, false, "none"); return; }
      try { app.done(id, true, new JSONObject().put("address", d.getAddress()).put("name", String.valueOf(d.getName()))); }
      catch (JSONException e) { app.done(id, false, e.getMessage()); }
    };
    scan = new ScanCallback() {
      @Override public void onScanResult(int type, ScanResult r) {
        BluetoothDevice d = r.getDevice();
        if (!all) { finish.accept(d); return; }
        if (d.getName() == null || found.contains(d)) return;
        found.add(d);
        names.add(d.getName());
      }
      @Override public void onScanFailed(int code) {
        if (over[0]) return;
        over[0] = true;
        if (list[0] != null) list[0].dismiss();
        app.done(id, false, "החיפוש לא התחיל (" + code + ")");
      }
    };
    List<ScanFilter> filters = new ArrayList<>();
    if (!all) filters.add(new ScanFilter.Builder().setManufacturerData(0x5254, new byte[] {0, 0x41}).build());
    scanner.startScan(filters, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scan);
    if (all) list[0] = new AlertDialog.Builder(app).setTitle("בחרו את המשקפיים")
      .setAdapter(names, (x, k) -> finish.accept(found.get(k))).setNegativeButton("ביטול", null).setOnDismissListener(x -> finish.accept(null)).show();
    else main.postDelayed(() -> finish.accept(null), 12000);
  }

  private void stopScan() {
    if (scan == null) return;
    BluetoothAdapter a = adapter();
    if (a != null && a.isEnabled() && a.getBluetoothLeScanner() != null) a.getBluetoothLeScanner().stopScan(scan);
    scan = null;
  }

  void connect(int id, String address) {
    drop();
    connecting = true;
    asked = false;
    expect(id, 15000);
    gatt = adapter().getRemoteDevice(address).connectGatt(app, false, this, BluetoothDevice.TRANSPORT_LE);
  }

  void write(int id, String uuid, byte[] data, boolean answer) {
    BluetoothGattCharacteristic c = find(uuid);
    if (c == null) { app.done(id, false, "אין חיבור למשקפיים"); return; }
    if (pending != 0) { app.done(id, false, "הבלוטות' עסוק"); return; }
    c.setWriteType(answer ? BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT : BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
    c.setValue(data);
    expect(id, 5000);
    push(c, 0);
  }
  // Android refuses a write while the previous one is still leaving; try again shortly.
  private void push(BluetoothGattCharacteristic c, int tries) {
    if (gatt == null) { fail("אין חיבור למשקפיים"); return; }
    if (gatt.writeCharacteristic(c)) return;
    if (tries > 50) fail("השליחה נדחתה"); else main.postDelayed(() -> push(c, tries + 1), 10);
  }

  void listen(int id, String uuid) {
    BluetoothGattCharacteristic c = find(uuid);
    if (c == null) { app.done(id, false, "אין חיבור למשקפיים"); return; }
    gatt.setCharacteristicNotification(c, true);
    BluetoothGattDescriptor d = c.getDescriptor(CONFIG);
    if (d == null) { app.done(id, true, null); return; }
    d.setValue((c.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
      ? BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE : BluetoothGattDescriptor.ENABLE_INDICATION_VALUE);
    expect(id, 5000);
    if (!gatt.writeDescriptor(d)) fail("ההאזנה למשקפיים נדחתה");
  }

  private BluetoothGattCharacteristic find(String uuid) {
    BluetoothGattService s = gatt == null ? null : gatt.getService(SERVICE);
    return s == null ? null : s.getCharacteristic(UUID.fromString(uuid));
  }

  /** Ends the connection and tells the page. */
  void drop() {
    BluetoothGatt g = gatt;
    gatt = null;
    connecting = false;
    if (g == null) return;
    g.disconnect();
    g.close();
    fail("החיבור נותק");
    app.event("gone", null);
  }

  private void discover(BluetoothGatt g) {
    if (g != gatt || asked) return;
    asked = true;
    g.discoverServices();
  }

  @Override public void onConnectionStateChange(BluetoothGatt g, int status, int state) {
    main.post(() -> {
      if (g != gatt) return;
      if (state == BluetoothProfile.STATE_CONNECTED) {
        g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);
        if (!g.requestMtu(103)) discover(g);
        main.postDelayed(() -> discover(g), 2500);
      } else if (state == BluetoothProfile.STATE_DISCONNECTED) drop();
    });
  }
  @Override public void onMtuChanged(BluetoothGatt g, int mtu, int status) { main.post(() -> discover(g)); }
  @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
    main.post(() -> {
      if (g != gatt || !connecting) return;
      connecting = false;
      JSONObject all = new JSONObject();
      BluetoothGattService s = g.getService(SERVICE);
      try {
        if (s != null) for (BluetoothGattCharacteristic c : s.getCharacteristics()) all.put(c.getUuid().toString(), new JSONObject()
          .put("write", (c.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0)
          .put("writeWithoutResponse", (c.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0));
      } catch (JSONException e) { fail(e.getMessage()); return; }
      ok(all);
    });
  }
  @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
    main.post(() -> { if (g == gatt) { if (status == 0) ok(null); else fail("השליחה נכשלה (" + status + ")"); } });
  }
  @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
    main.post(() -> { if (g == gatt) { if (status == 0) ok(null); else fail("ההאזנה למשקפיים נכשלה (" + status + ")"); } });
  }
  @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
    String data = Base64.encodeToString(c.getValue(), Base64.NO_WRAP), uuid = c.getUuid().toString();
    main.post(() -> {
      if (g != gatt) return;
      try { app.event("changed", new JSONObject().put("uuid", uuid).put("data", data)); } catch (JSONException e) { /* not possible */ }
    });
  }
}
