package com.robotkonsol.app.ui;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.robotkonsol.app.R;
import com.robotkonsol.app.bluetooth.BleUartProfile;
import com.robotkonsol.app.bluetooth.RobotTransport;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Açılır açılmaz yakındaki HM-10 / BT05 (BLE) modüllerini otomatik tarayan
 * ve eşleşmiş Klasik (HC-05 / HC-06) cihazları da listeleyen seçim penceresi.
 */
public class DevicePickerDialog {

    public interface Callback {
        void onDeviceSelected(BluetoothDevice device, RobotTransport transport);
        void onOpenBluetoothSettings();
    }

    private static final long BLE_SCAN_DURATION_MS = 12_000L;

    private static final class DeviceItem {
        final BluetoothDevice device;
        String name;
        final String address;
        final RobotTransport transport;
        boolean hasUartService;
        final boolean lastUsed;
        boolean hasRealName;

        DeviceItem(
            BluetoothDevice device,
            String name,
            String address,
            RobotTransport transport,
            boolean hasUartService,
            boolean lastUsed,
            boolean hasRealName
        ) {
            this.device = device;
            this.name = name;
            this.address = address;
            this.transport = transport;
            this.hasUartService = hasUartService;
            this.lastUsed = lastUsed;
            this.hasRealName = hasRealName;
        }

        int priorityScore() {
            if (lastUsed) return 0;
            if (transport == RobotTransport.BLE && (BleUartProfile.isLikelyBleRobotName(name) || hasUartService)) {
                return 1;
            }
            if (hasRealName && BleUartProfile.isLikelyBleRobotName(name)) {
                return 2;
            }
            if (hasRealName) {
                return 3;
            }
            return 4;
        }
    }

    private final Context context;
    private final BluetoothAdapter adapter;
    private final String lastDeviceAddress;
    private final Callback callback;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final List<DeviceItem> items = new ArrayList<>();
    private final Map<String, DeviceItem> itemsByAddress = new HashMap<>();

    private ArrayAdapter<DeviceItem> listAdapter;
    private AlertDialog dialog;
    private View scanStatusRow;
    private TextView tvEmptyDevices;
    private Button btnScanDevices;

    private BluetoothLeScanner leScanner;
    private ScanCallback bleScanCallback;
    private boolean scanning = false;
    private final Runnable stopScanRunnable = this::stopBleScan;

    public DevicePickerDialog(
        Context context,
        BluetoothAdapter adapter,
        String lastDeviceAddress,
        Callback callback
    ) {
        this.context = context;
        this.adapter = adapter;
        this.lastDeviceAddress = lastDeviceAddress;
        this.callback = callback;
    }

    @SuppressLint("MissingPermission")
    public void show() {
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_device_picker, null);
        ListView listView = view.findViewById(R.id.listDevices);
        scanStatusRow = view.findViewById(R.id.scanStatusRow);
        tvEmptyDevices = view.findViewById(R.id.tvEmptyDevices);
        btnScanDevices = view.findViewById(R.id.btnScanDevices);
        Button btnBtSettings = view.findViewById(R.id.btnOpenBtSettings);

        listAdapter = new ArrayAdapter<DeviceItem>(context, R.layout.item_bluetooth_device, items) {
            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                View row = convertView;
                if (row == null) {
                    row = LayoutInflater.from(getContext()).inflate(R.layout.item_bluetooth_device, parent, false);
                }
                DeviceItem item = getItem(position);
                if (item != null) {
                    TextView tvName = row.findViewById(R.id.tvDeviceName);
                    TextView tvAddress = row.findViewById(R.id.tvDeviceAddress);
                    TextView tvBadge = row.findViewById(R.id.tvDeviceBadge);

                    tvName.setText(item.name);
                    tvAddress.setText(item.address);
                    if (item.lastUsed) {
                        tvBadge.setText(R.string.last_used_badge);
                    } else if (item.transport == RobotTransport.BLE) {
                        boolean looksLikeRobot = BleUartProfile.isLikelyBleRobotName(item.name) || item.hasUartService;
                        tvBadge.setText(looksLikeRobot ? R.string.ble_robot_badge : R.string.ble_badge);
                    } else {
                        tvBadge.setText(R.string.classic_paired_badge);
                    }
                }
                return row;
            }
        };
        listView.setAdapter(listAdapter);

        loadPairedDevices();

        listView.setOnItemClickListener((parent, itemView, position, id) -> {
            DeviceItem selected = items.get(position);
            stopBleScan();
            if (dialog != null) {
                dialog.dismiss();
            }
            if (callback != null) {
                callback.onDeviceSelected(selected.device, selected.transport);
            }
        });

        btnBtSettings.setOnClickListener(v -> {
            stopBleScan();
            if (dialog != null) {
                dialog.dismiss();
            }
            if (callback != null) {
                callback.onOpenBluetoothSettings();
            }
        });

        btnScanDevices.setOnClickListener(v -> startBleScan());

        dialog = new AlertDialog.Builder(context)
            .setTitle(R.string.dialog_title_devices)
            .setView(view)
            .setNegativeButton(R.string.dialog_close, (d, which) -> stopBleScan())
            .create();

        dialog.setOnDismissListener(d -> stopBleScan());
        dialog.show();

        // Dabble gibi açılır açılmaz BLE modüllerini (HM-10 / BT05) otomatik tara
        startBleScan();
    }

    @SuppressLint("MissingPermission")
    public void startBleScan() {
        if (adapter == null || dialog == null || !dialog.isShowing()) {
            return;
        }
        stopBleScan();

        leScanner = adapter.getBluetoothLeScanner();
        if (leScanner == null) {
            return;
        }

        bleScanCallback = new ScanCallback() {
            @Override
            public void onScanResult(int callbackType, ScanResult result) {
                handleScanResult(result);
            }

            @Override
            public void onBatchScanResults(List<ScanResult> results) {
                if (results == null) return;
                for (ScanResult result : results) {
                    handleScanResult(result);
                }
            }

            @Override
            public void onScanFailed(int errorCode) {
                mainHandler.post(() -> updateScanningUi(false));
            }
        };

        ScanSettings settings = new ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build();

        try {
            leScanner.startScan(null, settings, bleScanCallback);
            updateScanningUi(true);
            mainHandler.postDelayed(stopScanRunnable, BLE_SCAN_DURATION_MS);
        } catch (SecurityException | IllegalStateException ignored) {
            updateScanningUi(false);
        }
    }

    @SuppressLint("MissingPermission")
    private void handleScanResult(ScanResult result) {
        if (result == null || result.getDevice() == null) {
            return;
        }
        BluetoothDevice device = result.getDevice();
        String address = device.getAddress();
        if (address == null) {
            return;
        }

        ScanRecord record = result.getScanRecord();
        String recordName = record != null ? record.getDeviceName() : null;
        String deviceName = null;
        try {
            deviceName = device.getName();
        } catch (SecurityException ignored) {
        }

        String bestName = firstNonEmpty(recordName, deviceName);
        boolean hasRealName = bestName != null;
        String displayName = hasRealName ? bestName : context.getString(R.string.unnamed_device);
        boolean hasUart = hasKnownUartUuid(record);

        mainHandler.post(() -> {
            if (dialog == null || !dialog.isShowing()) {
                return;
            }
            upsertDevice(device, displayName, address, RobotTransport.BLE, hasUart, hasRealName);
        });
    }

    @SuppressLint("MissingPermission")
    private void loadPairedDevices() {
        items.clear();
        itemsByAddress.clear();

        Set<BluetoothDevice> bonded = null;
        try {
            bonded = adapter.getBondedDevices();
        } catch (SecurityException ignored) {
        }

        if (bonded != null) {
            for (BluetoothDevice device : bonded) {
                String name = null;
                int type = BluetoothDevice.DEVICE_TYPE_UNKNOWN;
                try {
                    name = device.getName();
                    type = device.getType();
                } catch (SecurityException ignored) {
                }

                // Çoğu klasik Bluetooth modülü (HC-05/06) eşleşmiş listeden seçilir;
                // BLE eşleşmiş olanlar BLE olarak işaretlenir.
                RobotTransport transport = (type == BluetoothDevice.DEVICE_TYPE_LE)
                    ? RobotTransport.BLE
                    : RobotTransport.CLASSIC;

                boolean hasRealName = name != null && !name.trim().isEmpty();
                String displayName = hasRealName ? name.trim() : context.getString(R.string.unnamed_device);
                upsertDevice(device, displayName, device.getAddress(), transport, false, hasRealName);
            }
        }

        refreshListOrderAndUi();
    }

    private void upsertDevice(
        BluetoothDevice device,
        String name,
        String address,
        RobotTransport transport,
        boolean hasUartService,
        boolean hasRealName
    ) {
        if (address == null) {
            return;
        }
        String key = address.toUpperCase();
        DeviceItem existing = itemsByAddress.get(key);
        if (existing != null) {
            boolean changed = false;
            if ((!existing.hasRealName && hasRealName)
                || (transport == RobotTransport.BLE && hasRealName && !name.equals(existing.name))) {
                existing.name = name;
                existing.hasRealName = true;
                changed = true;
            }
            if (!existing.hasUartService && hasUartService) {
                existing.hasUartService = true;
                changed = true;
            }
            // BLE taramasıyla bulunan cihazda taşıma türü her zaman BLE tercih edilir
            if (transport == RobotTransport.BLE && existing.transport != RobotTransport.BLE) {
                boolean lastUsed = address.equalsIgnoreCase(lastDeviceAddress);
                DeviceItem replacement = new DeviceItem(
                    device,
                    existing.hasRealName ? existing.name : name,
                    address,
                    RobotTransport.BLE,
                    existing.hasUartService || hasUartService,
                    lastUsed,
                    existing.hasRealName || hasRealName
                );
                itemsByAddress.put(key, replacement);
                int idx = items.indexOf(existing);
                if (idx >= 0) {
                    items.set(idx, replacement);
                }
                changed = true;
            }
            if (changed) {
                refreshListOrderAndUi();
            }
            return;
        }

        boolean lastUsed = address.equalsIgnoreCase(lastDeviceAddress);
        DeviceItem created = new DeviceItem(
            device,
            name,
            address,
            transport,
            hasUartService,
            lastUsed,
            hasRealName
        );
        itemsByAddress.put(key, created);
        items.add(created);
        refreshListOrderAndUi();
    }

    private void refreshListOrderAndUi() {
        Collections.sort(items, (a, b) -> {
            int pCompare = Integer.compare(a.priorityScore(), b.priorityScore());
            if (pCompare != 0) {
                return pCompare;
            }
            return a.name.compareToIgnoreCase(b.name);
        });

        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
        if (tvEmptyDevices != null) {
            tvEmptyDevices.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    @SuppressLint("MissingPermission")
    private void stopBleScan() {
        mainHandler.removeCallbacks(stopScanRunnable);
        if (scanning && leScanner != null && bleScanCallback != null) {
            try {
                leScanner.stopScan(bleScanCallback);
            } catch (SecurityException | IllegalStateException ignored) {
            }
        }
        updateScanningUi(false);
    }

    private void updateScanningUi(boolean isScanning) {
        this.scanning = isScanning;
        if (scanStatusRow != null) {
            scanStatusRow.setVisibility(isScanning ? View.VISIBLE : View.GONE);
        }
        if (btnScanDevices != null) {
            btnScanDevices.setEnabled(!isScanning);
        }
    }

    private static boolean hasKnownUartUuid(ScanRecord record) {
        if (record == null || record.getServiceUuids() == null) {
            return false;
        }
        for (ParcelUuid parcelUuid : record.getServiceUuids()) {
            if (parcelUuid != null && BleUartProfile.isKnownUartService(parcelUuid.getUuid())) {
                return true;
            }
        }
        return false;
    }

    private static String firstNonEmpty(String a, String b) {
        if (a != null && !a.trim().isEmpty()) {
            return a.trim();
        }
        if (b != null && !b.trim().isEmpty()) {
            return b.trim();
        }
        return null;
    }
}
