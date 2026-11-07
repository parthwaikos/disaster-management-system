package com.disastermesh.meshapp;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.disastermesh.meshapp.db.MessageDatabase;
import com.disastermesh.meshapp.db.MessageRepository;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.gson.Gson;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * MainActivity — Integrated controller combining:
 * - Person 1: Nearby Connections mesh transport, UI controls, GPS tracking, CloudSync.
 * - Person 2: MessageStore, Room database (MessageDatabase & MessageRepository), SyncDiff, SendQueue.
 * - Person 3: Cloud sync trigger to backend (/api/sync).
 */
public class MainActivity extends AppCompatActivity implements MeshManager.MeshCallback {

    private static final String TAG = "MainActivity";
    private static final int PERMISSION_REQUEST_CODE = 1001;

    // ========== UI Elements ==========
    private TextView tvConnectionStatus;
    private TextView tvDiscoveryStatus;
    private TextView tvConnectedDevices;
    private Button btnStartMesh;
    private Button btnStopMesh;
    private EditText etDescription;
    private Spinner spinnerUrgency;
    private Spinner spinnerType;
    private Button btnCreateReport;
    private Button btnSendNearby;
    private Button btnSyncServer;
    private TextView tvSyncStatus;
    private TextView tvLocalReportCount;
    private TextView tvReceivedReportCount;
    private RecyclerView rvLocalReports;
    private RecyclerView rvReceivedReports;
    private TextView tvLog;

    // ========== Core Components ==========
    private MeshManager meshManager;
    private CloudSync cloudSync;
    private Gson gson;

    // ========== Person 2 Store & DB ==========
    private MessageStore messageStore;
    private MessageRepository messageRepository;

    // ========== Adapters ==========
    private ReportAdapter localAdapter;
    private ReportAdapter receivedAdapter;

    // ========== Device Info ==========
    private String deviceId;

    // ========== GPS Location ==========
    private FusedLocationProviderClient fusedLocationClient;
    private LocationCallback locationCallback;
    private double currentLatitude = 18.5204;
    private double currentLongitude = 73.8567;
    private boolean hasGpsFix = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        deviceId = Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID);
        if (deviceId == null || deviceId.isEmpty()) {
            deviceId = UUID.randomUUID().toString().substring(0, 8);
        }

        gson = new Gson();

        // Initialize Person 2 MessageStore and Room Database
        messageStore = new MessageStore();
        MessageDatabase database = MessageDatabase.create(getApplicationContext());
        messageRepository = new MessageRepository(database, messageStore);

        initializeUI();
        setupRecyclerViews();
        setupButtonListeners();

        // Load existing Room DB messages into memory and update UI
        messageRepository.loadAll(new MessageRepository.LoadCallback() {
            @Override
            public void onLoaded(List<Message> messages) {
                appendLog("Room DB: Loaded " + messages.size() + " messages.");
                refreshUI();
            }

            @Override
            public void onError(Exception error) {
                appendLog("Room DB load error: " + error.getMessage());
            }
        });

        // Initialize MeshManager (Person 1)
        meshManager = new MeshManager(this, this);
        meshManager.setLocalDeviceName(Build.MODEL + "_" + deviceId.substring(0, 4));
        cloudSync = new CloudSync();

        // Initialize Location
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

        // Request runtime permissions
        checkAndRequestPermissions();

        appendLog("Device ID: " + deviceId);
        appendLog("Ready. Tap 'Start Mesh Network' to begin.");
    }

    private void initializeUI() {
        tvConnectionStatus = findViewById(R.id.tvConnectionStatus);
        tvDiscoveryStatus = findViewById(R.id.tvDiscoveryStatus);
        tvConnectedDevices = findViewById(R.id.tvConnectedDevices);
        btnStartMesh = findViewById(R.id.btnStartMesh);
        btnStopMesh = findViewById(R.id.btnStopMesh);
        etDescription = findViewById(R.id.etDescription);
        spinnerUrgency = findViewById(R.id.spinnerUrgency);
        spinnerType = findViewById(R.id.spinnerType);
        btnCreateReport = findViewById(R.id.btnCreateReport);
        btnSendNearby = findViewById(R.id.btnSendNearby);
        btnSyncServer = findViewById(R.id.btnSyncServer);
        tvSyncStatus = findViewById(R.id.tvSyncStatus);
        tvLocalReportCount = findViewById(R.id.tvLocalReportCount);
        tvReceivedReportCount = findViewById(R.id.tvReceivedReportCount);
        rvLocalReports = findViewById(R.id.rvLocalReports);
        rvReceivedReports = findViewById(R.id.rvReceivedReports);
        tvLog = findViewById(R.id.tvLog);
    }

    private void setupRecyclerViews() {
        localAdapter = new ReportAdapter();
        rvLocalReports.setLayoutManager(new LinearLayoutManager(this));
        rvLocalReports.setAdapter(localAdapter);

        receivedAdapter = new ReportAdapter();
        rvReceivedReports.setLayoutManager(new LinearLayoutManager(this));
        rvReceivedReports.setAdapter(receivedAdapter);
    }

    private void setupButtonListeners() {
        btnStartMesh.setOnClickListener(v -> startMesh());
        btnStopMesh.setOnClickListener(v -> stopMesh());
        btnCreateReport.setOnClickListener(v -> createReport());
        btnSendNearby.setOnClickListener(v -> sendReportsToNearby());
        btnSyncServer.setOnClickListener(v -> syncToServer());
    }

    // ========== PERMISSIONS ==========

    private void checkAndRequestPermissions() {
        List<String> needed = new ArrayList<>();

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_ADVERTISE)
                    != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_ADVERTISE);
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN)
                    != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_SCAN);
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES)
                    != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.NEARBY_WIFI_DEVICES);
            }
        }

        if (!needed.isEmpty()) {
            ActivityCompat.requestPermissions(this,
                    needed.toArray(new String[0]), PERMISSION_REQUEST_CODE);
        } else {
            appendLog("All permissions granted.");
            onPermissionsReady();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == PERMISSION_REQUEST_CODE) {
            boolean allGranted = true;
            for (int result : grantResults) {
                if (result != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                    break;
                }
            }

            if (allGranted) {
                appendLog("All permissions granted.");
                onPermissionsReady();
            } else {
                appendLog("WARNING: Some permissions denied. Mesh may not work.");
                Toast.makeText(this,
                        "Permissions required for mesh networking. Please grant all permissions.",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private void onPermissionsReady() {
        checkBluetoothAndLocation();
        startLocationUpdates();
    }

    private void checkBluetoothAndLocation() {
        BluetoothAdapter bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
        if (bluetoothAdapter == null) {
            appendLog("WARNING: No Bluetooth adapter found.");
            tvDiscoveryStatus.setText("Bluetooth: Not Available");
        } else if (!bluetoothAdapter.isEnabled()) {
            appendLog("WARNING: Bluetooth is disabled. Please enable it.");
            tvDiscoveryStatus.setText("Bluetooth: Disabled");
            Toast.makeText(this, "Turn on Bluetooth and Location.", Toast.LENGTH_LONG).show();
        } else {
            tvDiscoveryStatus.setText("Bluetooth: Ready");
        }

        LocationManager locationManager =
                (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (locationManager != null) {
            boolean gpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
            boolean networkEnabled = locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
            if (!gpsEnabled && !networkEnabled) {
                appendLog("WARNING: Location is disabled. Nearby Connections requires it.");
                Toast.makeText(this, "Turn on Bluetooth and Location.", Toast.LENGTH_LONG).show();
            }
        }
    }

    // ========== GPS LOCATION ==========

    @SuppressLint("MissingPermission")
    private void startLocationUpdates() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        fusedLocationClient.getLastLocation().addOnSuccessListener(location -> {
            if (location != null) {
                currentLatitude = location.getLatitude();
                currentLongitude = location.getLongitude();
                hasGpsFix = true;
                appendLog(String.format("GPS: Fix %.4f, %.4f", currentLatitude, currentLongitude));
            }
        });

        LocationRequest locationRequest = new LocationRequest.Builder(
                Priority.PRIORITY_HIGH_ACCURACY, 30000)
                .setMinUpdateIntervalMillis(10000)
                .build();

        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                Location location = locationResult.getLastLocation();
                if (location != null) {
                    currentLatitude = location.getLatitude();
                    currentLongitude = location.getLongitude();
                    hasGpsFix = true;
                }
            }
        };

        fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper());
    }

    private void stopLocationUpdates() {
        if (fusedLocationClient != null && locationCallback != null) {
            fusedLocationClient.removeLocationUpdates(locationCallback);
        }
    }

    // ========== MESH CONTROL ==========

    private void startMesh() {
        meshManager.start();
        btnStartMesh.setEnabled(false);
        btnStopMesh.setEnabled(true);
        appendLog("Mesh network starting...");
    }

    private void stopMesh() {
        meshManager.stop();
        btnStartMesh.setEnabled(true);
        btnStopMesh.setEnabled(false);
        appendLog("Mesh network stopped.");
    }

    // ========== CREATE REPORT ==========

    private void createReport() {
        String description = etDescription.getText().toString().trim();
        if (description.isEmpty()) {
            etDescription.setError("Please describe the emergency");
            return;
        }

        int urgency = spinnerUrgency.getSelectedItemPosition() + 1;
        String type = spinnerType.getSelectedItem().toString();

        Message message = new Message(
                UUID.randomUUID().toString(),
                type,
                urgency,
                description,
                currentLatitude,
                currentLongitude,
                System.currentTimeMillis(),
                deviceId,
                "OPEN"
        );

        // Save into Person 2's store and Room DB
        messageRepository.mergeIncoming(message, new MessageRepository.SaveCallback() {
            @Override
            public void onSaved(Message saved) {
                refreshUI();
                appendLog("Report created & stored: [" + saved.getType() + "] " +
                        saved.getDescription().substring(0, Math.min(30, saved.getDescription().length())));
            }

            @Override
            public void onError(Exception error) {
                appendLog("Error saving report: " + error.getMessage());
            }
        });

        etDescription.setText("");
        Toast.makeText(this, "Report created!", Toast.LENGTH_SHORT).show();
    }

    // ========== UI REFRESH ==========

    private void refreshUI() {
        runOnUiThread(() -> {
            List<Message> all = messageStore.getAll();
            List<Message> local = new ArrayList<>();
            List<Message> received = new ArrayList<>();

            for (Message m : all) {
                if (deviceId.equals(m.getOriginDeviceId())) {
                    local.add(m);
                } else {
                    received.add(m);
                }
            }

            localAdapter.updateReports(local);
            receivedAdapter.updateReports(received);
            tvLocalReportCount.setText(local.size() + " reports");
            tvReceivedReportCount.setText(received.size() + " reports");
            tvConnectedDevices.setText("Connected Devices: " + meshManager.getConnectedCount());
        });
    }

    // ========== MULTI-HOP PROTOCOL (Person 1 + Person 2) ==========

    private void sendReportsToNearby() {
        if (meshManager.getConnectedCount() == 0) {
            Toast.makeText(this, "No connected devices. Start mesh first.", Toast.LENGTH_SHORT).show();
            return;
        }

        // Use Person 2's SendQueue.ordered to prioritize high urgency messages
        List<Message> ordered = SendQueue.ordered(messageStore.getAll());
        if (ordered.isEmpty()) {
            Toast.makeText(this, "No reports to send.", Toast.LENGTH_SHORT).show();
            return;
        }

        StringBuilder ids = new StringBuilder("IDS:");
        for (int i = 0; i < ordered.size(); i++) {
            if (i > 0) ids.append(",");
            ids.append(ordered.get(i).getId());
        }

        meshManager.sendToAll(ids.toString());
        appendLog("Sent " + ordered.size() + " message ID(s) to nearby devices (ordered by urgency).");
    }

    private void handleSyncProtocol(String endpointId, String rawMessage) {
        if (rawMessage.startsWith("TXT:")) {
            appendLog("TXT from " + endpointId + ": " + rawMessage.substring(4));

        } else if (rawMessage.startsWith("MSG:")) {
            try {
                String json = rawMessage.substring(4);
                Message incoming = gson.fromJson(json, Message.class);
                if (incoming != null && incoming.getId() != null) {
                    messageRepository.mergeIncoming(incoming, new MessageRepository.SaveCallback() {
                        @Override
                        public void onSaved(Message saved) {
                            refreshUI();
                            appendLog("Received report: [" + saved.getType() + "] " +
                                    saved.getDescription().substring(0, Math.min(30, saved.getDescription().length())));
                        }

                        @Override
                        public void onError(Exception error) {
                            appendLog("Merge error: " + error.getMessage());
                        }
                    });
                }
            } catch (Exception e) {
                appendLog("Failed to parse MSG: " + e.getMessage());
            }

        } else if (rawMessage.startsWith("IDS:")) {
            String idsPart = rawMessage.substring(4);
            Set<String> theirIds = new HashSet<>();
            for (String id : idsPart.split(",")) {
                if (!id.trim().isEmpty()) theirIds.add(id.trim());
            }

            Set<String> myIds = new HashSet<>();
            for (Message m : messageStore.getAll()) {
                myIds.add(m.getId());
            }

            // Person 2: SyncDiff.computeMissing
            Set<String> weLack = SyncDiff.computeMissing(myIds, theirIds);
            if (!weLack.isEmpty()) {
                meshManager.sendTo(endpointId, "NEED:" + String.join(",", weLack));
                appendLog("Requesting " + weLack.size() + " missing message(s).");
            }

            // Person 2: SyncDiff.computeOutgoing
            Set<String> theyLack = SyncDiff.computeOutgoing(myIds, theirIds);
            for (Message m : SendQueue.ordered(messageStore.getAll())) {
                if (theyLack.contains(m.getId())) {
                    meshManager.sendTo(endpointId, "MSG:" + gson.toJson(m));
                }
            }

        } else if (rawMessage.startsWith("NEED:")) {
            String needStr = rawMessage.substring(5);
            Set<String> neededIds = new HashSet<>();
            for (String id : needStr.split(",")) {
                if (!id.trim().isEmpty()) neededIds.add(id.trim());
            }

            int sentCount = 0;
            for (Message m : SendQueue.ordered(messageStore.getAll())) {
                if (neededIds.contains(m.getId())) {
                    meshManager.sendTo(endpointId, "MSG:" + gson.toJson(m));
                    sentCount++;
                }
            }
            appendLog("Sent " + sentCount + " requested report(s) to " + endpointId);
        }
    }

    // ========== CLOUD SYNC (Person 1 -> Person 3) ==========

    private void syncToServer() {
        List<Message> allMessages = messageStore.getAll();
        if (allMessages.isEmpty()) {
            Toast.makeText(this, "No reports to sync.", Toast.LENGTH_SHORT).show();
            return;
        }

        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkInfo net = cm.getActiveNetworkInfo();
        if (net == null || !net.isConnected()) {
            Toast.makeText(this, "No internet connection. Sync when online.", Toast.LENGTH_SHORT).show();
            tvSyncStatus.setText("Sync: No connection");
            return;
        }

        tvSyncStatus.setText("Syncing...");
        appendLog("Uploading " + allMessages.size() + " report(s) to backend...");

        cloudSync.upload(allMessages, result -> runOnUiThread(() -> {
            tvSyncStatus.setText(result);
            appendLog(result);
            Toast.makeText(MainActivity.this, result, Toast.LENGTH_SHORT).show();
        }));
    }

    // ========== MeshManager Callbacks ==========

    @Override
    public void onDeviceConnected(String endpointId, String deviceName) {
        runOnUiThread(() -> {
            tvConnectedDevices.setText("Connected Devices: " + meshManager.getConnectedCount());
            appendLog("Device connected: " + deviceName);

            // Handshake: auto-send our IDs (ordered by urgency)
            List<Message> ordered = SendQueue.ordered(messageStore.getAll());
            if (!ordered.isEmpty()) {
                StringBuilder ids = new StringBuilder("IDS:");
                for (int i = 0; i < ordered.size(); i++) {
                    if (i > 0) ids.append(",");
                    ids.append(ordered.get(i).getId());
                }
                meshManager.sendTo(endpointId, ids.toString());
                appendLog("Auto-sent " + ordered.size() + " ID(s) to peer.");
            }
        });
    }

    @Override
    public void onDeviceDisconnected(String endpointId) {
        runOnUiThread(() -> {
            tvConnectedDevices.setText("Connected Devices: " + meshManager.getConnectedCount());
            appendLog("Device disconnected: " + endpointId);
        });
    }

    @Override
    public void onMessageReceived(String endpointId, String message) {
        runOnUiThread(() -> handleSyncProtocol(endpointId, message));
    }

    @Override
    public void onLog(String message) {
        runOnUiThread(() -> appendLog(message));
    }

    @Override
    public void onConnectionStatusChanged(String status) {
        runOnUiThread(() -> {
            tvConnectionStatus.setText("Status: " + status);
            if (status.contains("Connected")) {
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.status_connected));
            } else if (status.contains("Advertising") || status.contains("Discovering")) {
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.status_discovering));
            } else {
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.status_disconnected));
            }
        });
    }

    private void appendLog(String message) {
        String time = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(new java.util.Date());
        if (tvLog != null) {
            tvLog.append("[" + time + "] " + message + "\n");
        }
        Log.d(TAG, message);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (meshManager != null) {
            meshManager.stop();
        }
        if (messageRepository != null) {
            messageRepository.shutdown();
        }
        stopLocationUpdates();
    }
}
