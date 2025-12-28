package com.tufancoder.smarthome;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Set;

import ai.bongotech.bt.BongoBT;

public class MainActivity extends AppCompatActivity {

    // UI Components
    private TextView tvStatus, tvDeviceName, tvDeviceMac, tvTerminal;
    private Button btnScan, btnSend, btnClear, btnDisconnect;
    private EditText etCommand;

    // Bluetooth
    private BongoBT bongoBT;
    private BluetoothAdapter bluetoothAdapter;
    private String selectedMacAddress = "";
    private String connectedDeviceName = "";

    // Device list
    private final ArrayList<BluetoothDeviceItem> deviceList = new ArrayList<>();
    private DeviceListAdapter deviceListAdapter;
    private AlertDialog deviceListDialog;
    private ProgressBar progressBar;
    private TextView tvScanStatus;

    // Permissions
    private static final int REQUEST_ENABLE_BT = 1;
    private static final int REQUEST_PERMISSIONS = 2;
    private static final String[] REQUIRED_PERMISSIONS;

    static {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            REQUIRED_PERMISSIONS = new String[]{
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.ACCESS_FINE_LOCATION
            };
        } else {
            REQUIRED_PERMISSIONS = new String[]{
                    Manifest.permission.BLUETOOTH,
                    Manifest.permission.BLUETOOTH_ADMIN,
                    Manifest.permission.ACCESS_FINE_LOCATION
            };
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        initializeViews();
        setupClickListeners();
        checkPermissions();
    }

    private void initializeViews() {
        tvStatus = findViewById(R.id.tv_status);
        tvDeviceName = findViewById(R.id.tv_device_name);
        tvDeviceMac = findViewById(R.id.tv_device_mac);
        tvTerminal = findViewById(R.id.tv_terminal);
        tvTerminal.setMovementMethod(new ScrollingMovementMethod());

        btnScan = findViewById(R.id.btn_scan);
        btnSend = findViewById(R.id.btn_send);
        btnClear = findViewById(R.id.btn_clear);
        btnDisconnect = findViewById(R.id.btn_disconnect);

        etCommand = findViewById(R.id.et_command);
    }

    private void setupClickListeners() {
        btnScan.setOnClickListener(v -> showScanDialog());
        btnSend.setOnClickListener(v -> sendCommand());
        btnClear.setOnClickListener(v -> clearTerminal());
        btnDisconnect.setOnClickListener(v -> disconnectDevice());

        etCommand.setOnEditorActionListener((v, actionId, event) -> {
            sendCommand();
            return true;
        });
    }

    private void checkPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            ArrayList<String> permissionsNeeded = new ArrayList<>();

            for (String permission : REQUIRED_PERMISSIONS) {
                if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
                    permissionsNeeded.add(permission);
                }
            }

            if (!permissionsNeeded.isEmpty()) {
                ActivityCompat.requestPermissions(this,
                        permissionsNeeded.toArray(new String[0]),
                        REQUEST_PERMISSIONS);
            } else {
                initializeBluetooth();
            }
        } else {
            initializeBluetooth();
        }
    }

    private void initializeBluetooth() {
        bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();

        if (bluetoothAdapter == null) {
            showToast("Device doesn't support Bluetooth");
            updateStatus("NOT SUPPORTED", false);
            btnScan.setEnabled(false);
            return;
        }

        if (!bluetoothAdapter.isEnabled()) {
            Intent enableBtIntent = new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE);
            startActivityForResult(enableBtIntent, REQUEST_ENABLE_BT);
        } else {
            setupBongoBT();
        }
    }

    private void setupBongoBT() {
        bongoBT = new BongoBT(this);
        appendToTerminal("> Bluetooth initialized");
        appendToTerminal("> Ready to scan devices");
        showToast("Bluetooth ready");
    }

    private void showScanDialog() {
        // Create custom dialog layout
        LayoutInflater inflater = LayoutInflater.from(this);
        View dialogView = inflater.inflate(R.layout.dialog_device_list, null);

        ListView listView = dialogView.findViewById(R.id.list_view_devices);
        progressBar = dialogView.findViewById(R.id.progress_bar);
        tvScanStatus = dialogView.findViewById(R.id.tv_scan_status);
        Button btnRefresh = dialogView.findViewById(R.id.btn_refresh);
        Button btnCancel = dialogView.findViewById(R.id.btn_cancel);

        // Initialize device list
        deviceList.clear();
        deviceListAdapter = new DeviceListAdapter(this, deviceList);
        listView.setAdapter(deviceListAdapter);

        // Add paired devices first
        addPairedDevices();

        // Create dialog
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setView(dialogView);
        builder.setTitle("Select Bluetooth Device");

        deviceListDialog = builder.create();
        deviceListDialog.show();

        // List item click listener
        listView.setOnItemClickListener((parent, view, position, id) -> {
            BluetoothDeviceItem deviceItem = deviceList.get(position);
            selectedMacAddress = deviceItem.getMacAddress();
            connectedDeviceName = deviceItem.getDeviceName();

            deviceListDialog.dismiss();
            connectToDevice();
        });

        // Refresh button click
        btnRefresh.setOnClickListener(v -> startDiscovery());

        // Cancel button click
        btnCancel.setOnClickListener(v -> deviceListDialog.dismiss());

        // Start discovery
        startDiscovery();
    }

    private void addPairedDevices() {
        if (bluetoothAdapter == null) return;

        Set<BluetoothDevice> pairedDevices = bluetoothAdapter.getBondedDevices();
        if (pairedDevices.size() > 0) {
            for (BluetoothDevice device : pairedDevices) {
                String deviceName = device.getName();
                String deviceAddress = device.getAddress();

                if (deviceName == null || deviceName.isEmpty()) {
                    deviceName = "Unknown Device";
                }

                BluetoothDeviceItem deviceItem = new BluetoothDeviceItem(
                        deviceName + " (Paired)",
                        deviceAddress,
                        R.drawable.ic_bluetooth_paired,
                        true
                );

                // Check if already in list
                if (!isDeviceInList(deviceAddress)) {
                    deviceList.add(deviceItem);
                }
            }
            deviceListAdapter.notifyDataSetChanged();
        }
    }

    private void startDiscovery() {
        if (!checkBluetoothEnabled()) return;

        // Clear previous results
        for (int i = deviceList.size() - 1; i >= 0; i--) {
            if (!deviceList.get(i).isPaired()) {
                deviceList.remove(i);
            }
        }
        deviceListAdapter.notifyDataSetChanged();

        // Start scanning
        progressBar.setVisibility(View.VISIBLE);
        tvScanStatus.setText("Scanning for devices...");

        bongoBT.searchDevices(new BongoBT.BtDiscoveryListener() {
            @Override
            public void onStarted() {
                runOnUiThread(() -> {
                    appendToTerminal("> Started device discovery");
                    tvScanStatus.setText("Scanning...");
                });
            }

            @Override
            public void onDeviceAdded(String name, String mac) {
                runOnUiThread(() -> {
                    String deviceName = (name == null || name.isEmpty()) ? "Unknown Device" : name;

                    // Check if device is already in list
                    if (!isDeviceInList(mac)) {
                        BluetoothDeviceItem deviceItem = new BluetoothDeviceItem(
                                deviceName,
                                mac,
                                R.drawable.ic_bluetooth,
                                false
                        );

                        deviceList.add(deviceItem);
                        deviceListAdapter.notifyDataSetChanged();

                        appendToTerminal("> Found: " + deviceName);
                        tvScanStatus.setText("Found " + deviceList.size() + " devices");
                    }
                });
            }

            @Override
            public void onFinished(ArrayList<HashMap<String, String>> arrayList) {
                runOnUiThread(() -> {
                    progressBar.setVisibility(View.GONE);
                    tvScanStatus.setText("Scan complete. Found " + deviceList.size() + " devices");
                    appendToTerminal("> Scan completed: " + deviceList.size() + " devices found");

                    if (deviceList.isEmpty()) {
                        tvScanStatus.setText("No devices found. Try again.");
                    }
                });
            }

            @Override
            public void onError(String errorReason) {
                runOnUiThread(() -> {
                    progressBar.setVisibility(View.GONE);
                    tvScanStatus.setText("Scan failed: " + errorReason);
                    appendToTerminal("> Scan error: " + errorReason);
                    showToast("Scan failed: " + errorReason);
                });
            }
        });
    }

    private boolean isDeviceInList(String macAddress) {
        for (BluetoothDeviceItem item : deviceList) {
            if (item.getMacAddress().equals(macAddress)) {
                return true;
            }
        }
        return false;
    }

    private void connectToDevice() {
        if (selectedMacAddress.isEmpty()) {
            showToast("No device selected");
            return;
        }

        appendToTerminal("> Connecting to " + connectedDeviceName + "...");
        updateStatus("CONNECTING...", false);

        // Disable scan button during connection
        btnScan.setEnabled(false);

        bongoBT.connectTo(selectedMacAddress, new BongoBT.BtConnectListener() {
            @Override
            public void onConnected() {
                runOnUiThread(() -> {
                    appendToTerminal("✓ Connected to " + connectedDeviceName);
                    updateStatus("CONNECTED", true);

                    // Update device info
                    tvDeviceName.setText(connectedDeviceName);
                    tvDeviceMac.setText("MAC: " + selectedMacAddress);

                    // Enable/disable controls
                    btnScan.setEnabled(false);
                    btnDisconnect.setEnabled(true);
                    btnSend.setEnabled(true);
                    etCommand.setEnabled(true);

                    showToast("Connected to " + connectedDeviceName);
                });
            }

            @Override
            public void onReceived(String message) {
                runOnUiThread(() -> {
                    String timestamp = getCurrentTime();
                    appendToTerminal("[" + timestamp + "] RX: " + message);
                });
            }

            @Override
            public void onError(String reason) {
                runOnUiThread(() -> {
                    appendToTerminal("✗ Connection failed: " + reason);
                    updateStatus("DISCONNECTED", false);

                    // Reset controls
                    btnScan.setEnabled(true);
                    btnDisconnect.setEnabled(false);
                    btnSend.setEnabled(false);
                    etCommand.setEnabled(false);

                    showToast("Connection failed: " + reason);
                });
            }
        });
    }

    private void disconnectDevice() {
        appendToTerminal("> Disconnecting from " + connectedDeviceName + "...");

        // Reset UI
        updateStatus("DISCONNECTED", false);
        tvDeviceName.setText("No Device Connected");
        tvDeviceMac.setText("MAC: --:--:--:--:--:--");

        btnScan.setEnabled(true);
        btnDisconnect.setEnabled(false);
        btnSend.setEnabled(false);
        etCommand.setEnabled(false);

        selectedMacAddress = "";
        connectedDeviceName = "";

        appendToTerminal("✓ Disconnected");
        showToast("Disconnected");
    }

    private void sendCommand() {
        String command = etCommand.getText().toString().trim();

        if (command.isEmpty()) {
            showToast("Please enter a command");
            return;
        }

        if (!checkBluetoothEnabled() || selectedMacAddress.isEmpty()) {
            showToast("Not connected to any device");
            return;
        }

        // Send command
        bongoBT.sendCommand(command);

        // Display in terminal
        String timestamp = getCurrentTime();
        appendToTerminal("[" + timestamp + "] TX: " + command);

        // Clear input
        etCommand.setText("");

        // Auto-scroll
        autoScrollTerminal();
    }

    public void onQuickCommandClick(View view) {
        Button button = (Button) view;
        String command = button.getText().toString();
        etCommand.setText(command);
        sendCommand();
    }

    private void clearTerminal() {
        tvTerminal.setText("> Bluetooth Terminal v1.0\n> Ready to scan and connect to devices\n");
    }

    private void updateStatus(String status, boolean isConnected) {
        tvStatus.setText(status);
        if (isConnected) {
            tvStatus.setBackgroundResource(R.drawable.status_connected);
        } else {
            tvStatus.setBackgroundResource(R.drawable.status_disconnected);
        }
    }

    private void appendToTerminal(String text) {
        String current = tvTerminal.getText().toString();
        tvTerminal.setText(current + "\n" + text);
        autoScrollTerminal();
    }

    private void autoScrollTerminal() {
        final Handler handler = new Handler(Looper.getMainLooper());
        handler.postDelayed(() -> {
            final int scrollAmount = tvTerminal.getLayout().getLineTop(tvTerminal.getLineCount()) - tvTerminal.getHeight();
            if (scrollAmount > 0) {
                tvTerminal.scrollTo(0, scrollAmount);
            }
        }, 100);
    }

    private boolean checkBluetoothEnabled() {
        return bluetoothAdapter != null && bluetoothAdapter.isEnabled();
    }

    private String getCurrentTime() {
        SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
        return sdf.format(new Date());
    }

    private void showToast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_ENABLE_BT) {
            if (resultCode == RESULT_OK) {
                setupBongoBT();
            } else {
                showToast("Bluetooth is required for this app");
                finish();
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == REQUEST_PERMISSIONS) {
            boolean allGranted = true;
            for (int result : grantResults) {
                if (result != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                    break;
                }
            }

            if (allGranted) {
                initializeBluetooth();
            } else {
                showToast("Permissions are required for Bluetooth functionality");
                updateStatus("PERMISSION DENIED", false);
                btnScan.setEnabled(false);
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (deviceListDialog != null && deviceListDialog.isShowing()) {
            deviceListDialog.dismiss();
        }
    }
}

// Device List Item Class
class BluetoothDeviceItem {
    private String deviceName;
    private String macAddress;
    private int iconResource;
    private boolean isPaired;

    public BluetoothDeviceItem(String deviceName, String macAddress, int iconResource, boolean isPaired) {
        this.deviceName = deviceName;
        this.macAddress = macAddress;
        this.iconResource = iconResource;
        this.isPaired = isPaired;
    }

    public String getDeviceName() { return deviceName; }
    public String getMacAddress() { return macAddress; }
    public int getIconResource() { return iconResource; }
    public boolean isPaired() { return isPaired; }
}

// Custom Adapter for Device List
class DeviceListAdapter extends ArrayAdapter<BluetoothDeviceItem> {

    public DeviceListAdapter(Context context, ArrayList<BluetoothDeviceItem> devices) {
        super(context, 0, devices);
    }

    @NonNull
    @Override
    public View getView(int position, View convertView, @NonNull ViewGroup parent) {
        BluetoothDeviceItem device = getItem(position);

        if (convertView == null) {
            convertView = LayoutInflater.from(getContext())
                    .inflate(R.layout.item_device, parent, false);
        }

        ImageView ivIcon = convertView.findViewById(R.id.iv_device_icon);
        TextView tvName = convertView.findViewById(R.id.tv_device_name);
        TextView tvMac = convertView.findViewById(R.id.tv_device_mac);

        if (device != null) {
            ivIcon.setImageResource(device.getIconResource());
            tvName.setText(device.getDeviceName());
            tvMac.setText(device.getMacAddress());

            if (device.isPaired()) {
                tvName.setTextColor(Color.BLUE);
            } else {
                tvName.setTextColor(Color.BLACK);
            }
        }

        return convertView;
    }
}