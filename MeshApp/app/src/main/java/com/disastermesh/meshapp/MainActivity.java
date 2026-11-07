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
 * MainActivity — main application controller for the Disaster Mesh Network app.
 *
 * Responsibilities:
 * - UI management and user input handling.
 * - Runtime permission handling for Bluetooth, Location, and Wi-Fi.
 * - Coordinates MeshManager for Nearby Connections.
 * - Creates and stores emergency reports via Room database.
 * - Implements multi-hop sync protocol (IDS/NEED/MSG).
 * - Triggers cloud sync via CloudSync/Retrofit.
 * - Displays local and received reports.
 * - Acquires GPS location via FusedLocationProviderClient.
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
    private MessageRepository messageRepository;

    // ========== Adapters ==========
    private ReportAdapter localAdapter;
    private ReportAdapter receivedAdapter;

    // ========== Device ==========
    private String deviceId;

    // ========== GPS Location ==========
    private FusedLocationProviderClient fusedLocationClient;
    private LocationCallback locationCallback;
    private double currentLatitude = 18.5204;   // Fallback: Pune
    private double currentLongitude = 73.8567;
    private boolean hasGpsFix = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // Generate a stable device ID
        deviceId = Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID);
        if (deviceId == null || deviceId.isEmpty()) {
            deviceId = UUID.randomUUID().toString().substring(0, 8);
        }

        gson = new Gson();

        // Initialize Room database repository
        messageRepository = new MessageRepository(this);

        initializeUI();
        setupRecyclerViews();
        setupButtonListeners();

        // Load persisted messages from Room
        refreshUI();

        // Initialize core components
        meshManager = new MeshManager(this, this);
        meshManager.setLocalDeviceName(Build.MODEL + "_" + deviceId.substring(0, 4));
        cloudSync = new CloudSync();

        // Initialize GPS
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

        // Check and request permissions
        checkAndRequestPermissions();

        appendLog("Device ID: " + deviceId);
        appendLog("Ready. Tap 'Start Mesh Network' to begin.");
    }

    // ========== UI INITIALIZATION ==========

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

        // Location permissions (required for Nearby Connections)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }

        // Bluetooth permissions (API 31+)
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

        // Nearby Wi-Fi Devices (API 33+)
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

    /**
     * Called when all permissions are granted.
     * Starts GPS tracking and checks hardware readiness.
     */
    private void onPermissionsReady() {
        checkBluetoothAndLocation();
        startLocationUpdates();
    }

    /**
     * Check if Bluetooth and Location are enabled.
     */
    private void checkBluetoothAndLocation() {
        // Check Bluetooth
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

        // Check Location
        LocationManager locationManager =
                (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (locationManager != null) {
            boolean gpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
            boolean networkEnabled = locationManager.isProviderEnabled(
                    LocationManager.NETWORK_PROVIDER);
            if (!gpsEnabled && !networkEnabled) {
                appendLog("WARNING: Location is disabled. Nearby Connections requires it.");
                Toast.makeText(this, "Turn on Bluetooth and Location.", Toast.LENGTH_LONG).show();
            }
        }
    }

    // ========== GPS LOCATION ==========

    /**
     * Start receiving GPS location updates via FusedLocationProviderClient.
     * Updates every 30 seconds with high accuracy priority.
     */
    @SuppressLint("MissingPermission")
    private void startLocationUpdates() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            appendLog("GPS: No location permission, using fallback coordinates.");
            return;
        }

        // Try to get last known location immediately
        fusedLocationClient.getLastLocation().addOnSuccessListener(location -> {
            if (location != null) {
                currentLatitude = location.getLatitude();
                currentLongitude = location.getLongitude();
                hasGpsFix = true;
                appendLog(String.format("GPS: Last known location %.4f, %.4f",
                        currentLatitude, currentLongitude));
            }
        });

        // Request periodic updates
        LocationRequest locationRequest = new LocationRequest.Builder(
                Priority.PRIORITY_HIGH_ACCURACY, 30000)  // 30 seconds
                .setMinUpdateIntervalMillis(10000)        // 10 seconds minimum
                .setWaitForAccurateLocation(false)
                .build();

        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                Location location = locationResult.getLastLocation();
                if (location != null) {
                    currentLatitude = location.getLatitude();
                    currentLongitude = location.getLongitude();
                    if (!hasGpsFix) {
                        hasGpsFix = true;
                        appendLog(String.format("GPS: Fix acquired — %.4f, %.4f",
                                currentLatitude, currentLongitude));
                    }
                }
            }
        };

        fusedLocationClient.requestLocationUpdates(
                locationRequest, locationCallback, Looper.getMainLooper());
        appendLog("GPS: Location updates started.");
    }

    private void stopLocationUpdates() {
        if (fusedLocationClient != null && locationCallback != null) {
            fusedLocationClient.removeLocationUpdates(locationCallback);
        }
    }

    // ========== MESH CONTROL ==========

    private void startMesh() {
        if (!hasRequiredPermissions()) {
            Toast.makeText(this, "Required permissions not granted.", Toast.LENGTH_SHORT).show();
            checkAndRequestPermissions();
            return;
        }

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

    private boolean hasRequiredPermissions() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_ADVERTISE)
                    != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN)
                    != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    // ========== CREATE REPORT ==========

    private void createReport() {
        String description = etDescription.getText().toString().trim();

        // Validate input
        if (description.isEmpty()) {
            etDescription.setError("Please describe the emergency");
            return;
        }

        if (description.length() < 5) {
            etDescription.setError("Description too short (min 5 characters)");
            return;
        }

        // Get urgency (spinner index + 1)
        int urgency = spinnerUrgency.getSelectedItemPosition() + 1;

        // Get type
        String type = spinnerType.getSelectedItem().toString();

        // Create message DTO with actual GPS coordinates
        CloudSync.MessageDTO message = new CloudSync.MessageDTO();
        message.id = UUID.randomUUID().toString();
        message.type = type;
        message.urgency = urgency;
        message.description = description;
        message.latitude = currentLatitude;
        message.longitude = currentLongitude;
        message.timestamp = System.currentTimeMillis();
        message.originDeviceId = deviceId;
        message.status = "OPEN";

        // Store in Room database with LWW merge
        messageRepository.saveWithMerge(message, true);

        // Clear input
        etDescription.setText("");

        refreshUI();

        String locInfo = hasGpsFix ? String.format("GPS %.4f,%.4f", currentLatitude, currentLongitude)
                                   : "fallback location";
        appendLog("Report created: [" + type + "] Urgency " + urgency +
                " — " + description.substring(0, Math.min(30, description.length())) +
                " (" + locInfo + ")");
        Toast.makeText(this, "Report created!", Toast.LENGTH_SHORT).show();
    }

    // ========== UI REFRESH ==========

    private void refreshUI() {
        runOnUiThread(() -> {
            List<CloudSync.MessageDTO> localMsgs = messageRepository.getLocalMessages();
            List<CloudSync.MessageDTO> receivedMsgs = messageRepository.getReceivedMessages();

            localAdapter.updateReports(localMsgs);
            receivedAdapter.updateReports(receivedMsgs);
            tvLocalReportCount.setText(localMsgs.size() + " reports");
            tvReceivedReportCount.setText(receivedMsgs.size() + " reports");
            tvConnectedDevices.setText("Connected Devices: " + meshManager.getConnectedCount());
        });
    }

    // ========== MULTI-HOP SYNC PROTOCOL ==========

    /**
     * Send all local reports to nearby devices.
     * Uses the multi-hop sync protocol:
     * 1. Send IDS (list of our message IDs).
     * 2. Wait for NEED (list of IDs the other device wants).
     * 3. Send MSG (full message JSON for each requested ID).
     */
    private void sendReportsToNearby() {
        if (meshManager.getConnectedCount() == 0) {
            Toast.makeText(this, "No connected devices. Start mesh first.",
                    Toast.LENGTH_SHORT).show();
            return;
        }

        // Section J Hardening: Send high-urgency reports first
        List<String> allIds = messageRepository.getAllIdsPrioritized();
        if (allIds.isEmpty()) {
            Toast.makeText(this, "No reports to send.", Toast.LENGTH_SHORT).show();
            return;
        }

        // Send our message IDs to all connected devices (prioritized)
        StringBuilder ids = new StringBuilder("IDS:");
        boolean first = true;
        for (String id : allIds) {
            if (!first) ids.append(",");
            ids.append(id);
            first = false;
        }

        meshManager.sendToAll(ids.toString());
        appendLog("Sent " + allIds.size() + " message ID(s) to nearby devices (high-urgency first).");
    }

    /**
     * Handle incoming sync protocol messages.
     *
     * Protocol prefixes:
     * - TXT: Plain text test message.
     * - MSG: JSON-encoded emergency report.
     * - IDS: Comma-separated list of message IDs from the sender.
     * - NEED: Comma-separated list of IDs the sender is requesting.
     */
    private void handleSyncProtocol(String endpointId, String rawMessage) {
        if (rawMessage.startsWith("TXT:")) {
            // Plain text test message
            String text = rawMessage.substring(4);
            appendLog("TXT from " + endpointId + ": " + text);

        } else if (rawMessage.startsWith("MSG:")) {
            // Structured JSON report
            String json = rawMessage.substring(4);
            try {
                CloudSync.MessageDTO message = gson.fromJson(json, CloudSync.MessageDTO.class);
                if (message != null && message.id != null) {
                    boolean saved = messageRepository.saveWithMerge(message, false);
                    if (saved) {
                        refreshUI();
                        appendLog("Received report: [" + message.type + "] " +
                                message.description.substring(0,
                                        Math.min(30, message.description.length())));
                    } else {
                        appendLog("Duplicate/stale report ignored: " +
                                message.id.substring(0, 8));
                    }
                }
            } catch (Exception e) {
                appendLog("Failed to parse MSG: " + e.getMessage());
            }

        } else if (rawMessage.startsWith("IDS:")) {
            // Other device advertises their message IDs
            String idsStr = rawMessage.substring(4);
            if (idsStr.isEmpty()) return;

            String[] theirIds = idsStr.split(",");
            Set<String> theirIdSet = new HashSet<>();
            for (String id : theirIds) {
                theirIdSet.add(id.trim());
            }

            // Use MessageRepository's sync diff methods
            List<String> missing = messageRepository.computeMissing(theirIdSet);

            if (!missing.isEmpty()) {
                // Request missing messages
                StringBuilder need = new StringBuilder("NEED:");
                for (int i = 0; i < missing.size(); i++) {
                    if (i > 0) need.append(",");
                    need.append(missing.get(i));
                }
                meshManager.sendTo(endpointId, need.toString());
                appendLog("Requesting " + missing.size() + " missing message(s).");
            } else {
                appendLog("Already have all messages from " + endpointId);
            }

            // Also send IDs they might be missing
            List<String> outgoing = messageRepository.computeOutgoing(theirIdSet);

            if (!outgoing.isEmpty()) {
                StringBuilder ourIds = new StringBuilder("IDS:");
                for (int i = 0; i < outgoing.size(); i++) {
                    if (i > 0) ourIds.append(",");
                    ourIds.append(outgoing.get(i));
                }
                meshManager.sendTo(endpointId, ourIds.toString());
            }

        } else if (rawMessage.startsWith("NEED:")) {
            // Other device requests specific messages by ID
            String needStr = rawMessage.substring(5);
            if (needStr.isEmpty()) return;

            String[] neededIds = needStr.split(",");
            int sentCount = 0;

            for (String neededId : neededIds) {
                String id = neededId.trim();
                CloudSync.MessageDTO msg = messageRepository.getById(id);
                if (msg != null) {
                    String json = "MSG:" + gson.toJson(msg);
                    meshManager.sendTo(endpointId, json);
                    sentCount++;
                }
            }

            appendLog("Sent " + sentCount + " requested message(s) to " + endpointId);

        } else {
            // Unknown format — treat as plain text
            appendLog("Unknown message from " + endpointId + ": " +
                    rawMessage.substring(0, Math.min(50, rawMessage.length())));
        }
    }

    // ========== CLOUD SYNC ==========

    private void syncToServer() {
        List<CloudSync.MessageDTO> allMessages = messageRepository.getAll();
        if (allMessages.isEmpty()) {
            Toast.makeText(this, "No reports to sync.", Toast.LENGTH_SHORT).show();
            return;
        }

        // Check network connectivity
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkInfo activeNetwork = cm.getActiveNetworkInfo();
        if (activeNetwork == null || !activeNetwork.isConnected()) {
            Toast.makeText(this, "No internet connection. Sync when online.",
                    Toast.LENGTH_SHORT).show();
            tvSyncStatus.setText("Sync: No connection");
            return;
        }

        tvSyncStatus.setText("Syncing...");
        appendLog("Starting cloud sync with " + allMessages.size() + " message(s)...");

        cloudSync.syncMessages(allMessages, new CloudSync.SyncCallback() {
            @Override
            public void onSyncSuccess(CloudSync.SyncResponse response) {
                runOnUiThread(() -> {
                    // Merge any new messages from the server into local DB
                    if (response.messages != null) {
                        for (CloudSync.MessageDTO serverMsg : response.messages) {
                            messageRepository.saveWithMerge(serverMsg, false);
                        }
                        refreshUI();
                    }

                    String msg = "Sync successful!";
                    if (response.syncedCount > 0) {
                        msg += " " + response.syncedCount + " message(s) synced.";
                    }
                    tvSyncStatus.setText("Sync: " + msg);
                    appendLog(msg);
                    Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show();
                });
            }

            @Override
            public void onSyncFailure(String error) {
                runOnUiThread(() -> {
                    tvSyncStatus.setText("Sync failed: " + error);
                    appendLog("Sync failed: " + error);
                    Toast.makeText(MainActivity.this,
                            "Sync failed. Will retry when connected.", Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    // ========== MeshManager.MeshCallback Implementation ==========

    @Override
    public void onDeviceConnected(String endpointId, String deviceName) {
        runOnUiThread(() -> {
            tvConnectedDevices.setText("Connected Devices: " + meshManager.getConnectedCount());
            appendLog("Device connected: " + deviceName);

            // Auto-send our message IDs to the newly connected device (high-urgency first)
            List<String> allIds = messageRepository.getAllIdsPrioritized();
            if (!allIds.isEmpty()) {
                StringBuilder ids = new StringBuilder("IDS:");
                boolean first = true;
                for (String id : allIds) {
                    if (!first) ids.append(",");
                    ids.append(id);
                    first = false;
                }
                meshManager.sendTo(endpointId, ids.toString());
                appendLog("Auto-sent " + allIds.size() + " ID(s) to new peer.");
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

            // Update colors based on status
            if (status.contains("Connected")) {
                tvConnectionStatus.setTextColor(
                        ContextCompat.getColor(this, R.color.status_connected));
            } else if (status.contains("Advertising") || status.contains("Discovering")) {
                tvConnectionStatus.setTextColor(
                        ContextCompat.getColor(this, R.color.status_discovering));
            } else {
                tvConnectionStatus.setTextColor(
                        ContextCompat.getColor(this, R.color.status_disconnected));
            }
        });
    }

    // ========== LOGGING ==========

    private void appendLog(String message) {
        String timestamp = new java.text.SimpleDateFormat("HH:mm:ss",
                java.util.Locale.getDefault()).format(new java.util.Date());
        String logLine = "[" + timestamp + "] " + message + "\n";

        if (tvLog != null) {
            tvLog.append(logLine);
            // Auto-scroll the log
            final android.view.ViewParent parent = tvLog.getParent();
            if (parent instanceof android.widget.ScrollView) {
                ((android.widget.ScrollView) parent).post(() ->
                        ((android.widget.ScrollView) parent).fullScroll(
                                android.widget.ScrollView.FOCUS_DOWN));
            }
        }
        Log.d(TAG, message);
    }

    // ========== LIFECYCLE ==========

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (meshManager != null) {
            meshManager.stop();
        }
        stopLocationUpdates();
    }
}
