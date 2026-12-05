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
import android.view.View;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.disastermesh.meshapp.db.AppDatabase;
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
 * MainActivity — the integrated controller.
 *
 * <p>Person 1's UI, Nearby Connections flow, GPS and CloudSync, connected to
 * Person 2's components through one Room database and one repository:
 *
 * <ul>
 *   <li>report creation: {@link UrgencyScorer} runs once, then
 *       {@link MessageRepository#saveWithMerge} persists the report as local;</li>
 *   <li>IDS/NEED: set differences come from {@link SyncDiff} through the
 *       repository, oversized loops are avoided by never answering IDS with IDS;</li>
 *   <li>MSG: reports are sent in {@link SendQueue} order through
 *       {@link MeshManager#sendReport}, which suppresses duplicates per peer;</li>
 *   <li>upload: stored reports are POSTed to the backend and kept locally if the
 *       upload fails.</li>
 * </ul>
 */
public class MainActivity extends AppCompatActivity implements MeshManager.MeshCallback {

    private static final String TAG = "MainActivity";
    private static final int PERMISSION_REQUEST_CODE = 1001;

    private static final String TYPE_NEED = "NEED";
    private static final String TYPE_RESOURCE = "RESOURCE";
    private static final String STATUS_OPEN = "OPEN";
    private static final String STATUS_RESOLVED = "RESOLVED";
    private static final String UNKNOWN_ORIGIN = "unknown";
    private static final String NO_DESCRIPTION = "No description provided";

    private static final int IDS_PREFIX_LENGTH = "IDS:".length();
    private static final int NEED_PREFIX_LENGTH = "NEED:".length();
    private static final int MSG_PREFIX_LENGTH = "MSG:".length();
    private static final int TXT_PREFIX_LENGTH = "TXT:".length();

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
    private ScrollView logScroll;

    // ========== Core Components ==========
    private MeshManager meshManager;
    private CloudSync cloudSync;
    private Gson gson;

    // The one repository over the one Room database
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
        applySystemBarInsets();

        deviceId = Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID);
        if (deviceId == null || deviceId.trim().isEmpty()) {
            deviceId = "device-" + UUID.randomUUID().toString().substring(0, 8);
        }

        gson = new Gson();

        // One database, one repository (Person 1 foundation + Person 2 algorithms)
        messageRepository = new MessageRepository(AppDatabase.getInstance(getApplicationContext()));

        initializeUI();
        setupRecyclerViews();
        setupButtonListeners();

        // Initialize MeshManager (Person 1)
        meshManager = new MeshManager(this, this);
        meshManager.setLocalDeviceName(Build.MODEL + "_" + shortDeviceSuffix());
        cloudSync = new CloudSync();

        // Initialize Location
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

        checkAndRequestPermissions();

        appendLog("Device ID: " + deviceId);
        appendLog("Ready. Tap 'Start Mesh Network' to begin.");

        refreshUI();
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
        logScroll = findViewById(R.id.logScroll);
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

    /**
     * targetSdk 35 draws the window edge to edge on Android 15+. Without this the
     * title is painted under the status bar and the last card under the
     * navigation bar.
     */
    private void applySystemBarInsets() {
        View root = findViewById(R.id.rootScroll);
        if (root == null) {
            return;
        }

        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return windowInsets;
        });

        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        // Light background: the system icons have to be dark to stay readable.
        controller.setAppearanceLightStatusBars(true);
        controller.setAppearanceLightNavigationBars(true);
    }

    /** True when every runtime permission Nearby Connections needs is granted. */
    private boolean hasMeshPermissions() {
        String[] required;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            required = new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.NEARBY_WIFI_DEVICES,
            };
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            required = new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN,
            };
        } else {
            required = new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
        }

        for (String permission : required) {
            if (ContextCompat.checkSelfPermission(this, permission)
                    != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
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
        // Nearby returns an error (not a dialog) if permissions are missing or
        // Bluetooth is off, so guard here instead of showing a "starting" log
        // for a mesh that will never come up.
        if (!hasMeshPermissions()) {
            Toast.makeText(this, "Grant Bluetooth and Location permissions first.",
                    Toast.LENGTH_LONG).show();
            appendLog("Cannot start mesh: permissions missing.");
            checkAndRequestPermissions();
            return;
        }

        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            Toast.makeText(this, "Turn on Bluetooth to start the mesh.", Toast.LENGTH_LONG).show();
            appendLog("Cannot start mesh: Bluetooth is off.");
            tvDiscoveryStatus.setText("Bluetooth: Disabled");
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

    // ========== CREATE REPORT ==========

    private void createReport() {
        String description = etDescription.getText().toString().trim();
        if (description.isEmpty()) {
            etDescription.setError("Please describe the emergency");
            return;
        }

        int selectedUrgency = spinnerUrgency.getSelectedItemPosition() + 1;

        // Person 2's heuristic runs exactly once, before persistence. It only
        // raises the user's choice; it never lowers it.
        int urgency = UrgencyScorer.score(description, selectedUrgency);

        String type = spinnerType.getSelectedItemPosition() == 1 ? TYPE_RESOURCE : TYPE_NEED;

        Message message = new Message(
                UUID.randomUUID().toString(),
                type,
                urgency,
                description,
                currentLatitude,
                currentLongitude,
                System.currentTimeMillis(),
                deviceId,
                STATUS_OPEN
        );

        messageRepository.saveWithMerge(message, true, new MessageRepository.SaveCallback() {
            @Override
            public void onSaved(Message saved, boolean changed) {
                refreshUI();
                appendLog("Report created & stored: [" + saved.getType() + " urgency "
                        + saved.getUrgency() + "] " + preview(saved.getDescription()));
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

    /** Reads the unified repository; isLocal decides local vs received. */
    private void refreshUI() {
        messageRepository.loadAll(new MessageRepository.SnapshotCallback() {
            @Override
            public void onSnapshot(MessageRepository.Snapshot snapshot) {
                localAdapter.updateReports(snapshot.getLocal());
                receivedAdapter.updateReports(snapshot.getReceived());
                tvLocalReportCount.setText(snapshot.getLocal().size() + " reports");
                tvReceivedReportCount.setText(snapshot.getReceived().size() + " reports");
                tvConnectedDevices.setText("Connected Devices: " + meshManager.getConnectedCount());
            }

            @Override
            public void onError(Exception error) {
                appendLog("Room DB read error: " + error.getMessage());
            }
        });
    }

    // ========== MULTI-HOP PROTOCOL (Person 1 + Person 2) ==========

    private void sendReportsToNearby() {
        if (meshManager.getConnectedCount() == 0) {
            Toast.makeText(this, "No connected devices. Start mesh first.", Toast.LENGTH_SHORT).show();
            return;
        }

        messageRepository.loadAll(new MessageRepository.SnapshotCallback() {
            @Override
            public void onSnapshot(MessageRepository.Snapshot snapshot) {
                if (snapshot.size() == 0) {
                    Toast.makeText(MainActivity.this, "No reports to send.", Toast.LENGTH_SHORT).show();
                    return;
                }

                meshManager.sendToAll(buildIdMessage(snapshot.getAll()));
                appendLog("Sent " + snapshot.size()
                        + " message ID(s) to nearby devices (ordered by urgency).");
            }

            @Override
            public void onError(Exception error) {
                appendLog("Cannot read reports: " + error.getMessage());
            }
        });
    }

    private void handleSyncProtocol(String endpointId, String rawMessage) {
        if (rawMessage == null || endpointId == null) {
            return;
        }

        try {
            if (rawMessage.startsWith("TXT:")) {
                appendLog("TXT from " + endpointId + ": "
                        + preview(rawMessage.substring(TXT_PREFIX_LENGTH)));

            } else if (rawMessage.startsWith("MSG:")) {
                handleIncomingReport(endpointId, rawMessage.substring(MSG_PREFIX_LENGTH));

            } else if (rawMessage.startsWith("IDS:")) {
                handlePeerIds(endpointId, rawMessage.substring(IDS_PREFIX_LENGTH));

            } else if (rawMessage.startsWith("NEED:")) {
                handleNeed(endpointId, rawMessage.substring(NEED_PREFIX_LENGTH));
            }
        } catch (Exception e) {
            appendLog("Ignored malformed mesh message from " + endpointId + ": " + e.getMessage());
        }
    }

    /**
     * MSG: validate, merge and persist. The report keeps its original id,
     * timestamp and originDeviceId; nothing is regenerated during relay.
     */
    private void handleIncomingReport(String endpointId, String json) {
        Message incoming;
        try {
            incoming = gson.fromJson(json, Message.class);
        } catch (Exception e) {
            appendLog("Failed to parse report from " + endpointId + ": " + e.getMessage());
            return;
        }

        Message normalized = normalizeIncoming(incoming);
        if (normalized == null) {
            appendLog("Rejected malformed report from " + endpointId);
            return;
        }

        messageRepository.saveWithMerge(normalized, false, new MessageRepository.SaveCallback() {
            @Override
            public void onSaved(Message saved, boolean changed) {
                refreshUI();
                appendLog("Received report (" + (changed ? "stored" : "already have this version")
                        + "): [" + saved.getType() + " urgency " + saved.getUrgency() + "] "
                        + preview(saved.getDescription()));
            }

            @Override
            public void onError(Exception error) {
                appendLog("Merge error: " + error.getMessage());
            }
        });
    }

    /**
     * IDS: ask for what we lack and push what the peer lacks. This handler never
     * sends IDS back, so two phones cannot ping-pong IDS forever.
     */
    private void handlePeerIds(String endpointId, String idsPart) {
        Set<String> theirIds = parseIdList(idsPart);

        messageRepository.computeDiff(theirIds, new MessageRepository.DiffCallback() {
            @Override
            public void onDiff(Set<String> missing, Set<String> outgoing, List<Message> messages) {
                if (!missing.isEmpty()) {
                    meshManager.sendTo(endpointId, "NEED:" + String.join(",", missing));
                    appendLog("Requesting " + missing.size() + " missing message(s).");
                }

                int sentCount = 0;
                for (Message message : messages) {
                    if (outgoing.contains(message.getId())
                            && meshManager.sendReport(endpointId, message.getId(),
                            "MSG:" + gson.toJson(message))) {
                        sentCount++;
                    }
                }

                if (sentCount > 0) {
                    appendLog("Sent " + sentCount + " report(s) the peer was missing.");
                }
            }

            @Override
            public void onError(Exception error) {
                appendLog("IDS diff error: " + error.getMessage());
            }
        });
    }

    /** NEED: send only the requested reports, in send-priority order. */
    private void handleNeed(String endpointId, String idsPart) {
        Set<String> neededIds = parseIdList(idsPart);
        if (neededIds.isEmpty()) {
            return;
        }

        messageRepository.loadAll(new MessageRepository.SnapshotCallback() {
            @Override
            public void onSnapshot(MessageRepository.Snapshot snapshot) {
                int sentCount = 0;
                for (Message message : snapshot.getAll()) {
                    if (neededIds.contains(message.getId())
                            && meshManager.sendReport(endpointId, message.getId(),
                            "MSG:" + gson.toJson(message))) {
                        sentCount++;
                    }
                }
                appendLog("Sent " + sentCount + " requested report(s) to " + endpointId);
            }

            @Override
            public void onError(Exception error) {
                appendLog("NEED handling error: " + error.getMessage());
            }
        });
    }

    // ========== CLOUD SYNC (Person 1 -> Person 3) ==========

    private void syncToServer() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkInfo net = cm == null ? null : cm.getActiveNetworkInfo();
        if (net == null || !net.isConnected()) {
            Toast.makeText(this, "No internet connection. Sync when online.", Toast.LENGTH_SHORT).show();
            tvSyncStatus.setText("Sync: No connection");
            return;
        }

        messageRepository.loadAll(new MessageRepository.SnapshotCallback() {
            @Override
            public void onSnapshot(MessageRepository.Snapshot snapshot) {
                if (snapshot.size() == 0) {
                    Toast.makeText(MainActivity.this, "No reports to sync.", Toast.LENGTH_SHORT).show();
                    return;
                }

                tvSyncStatus.setText("Syncing...");
                appendLog("Uploading " + snapshot.size() + " report(s) to "
                        + CloudSync.getBaseUrl() + "...");

                cloudSync.upload(snapshot.getAll(), result -> runOnUiThread(() -> {
                    tvSyncStatus.setText(result);
                    appendLog(result);
                    Toast.makeText(MainActivity.this, result, Toast.LENGTH_SHORT).show();
                }));
            }

            @Override
            public void onError(Exception error) {
                appendLog("Cannot read reports: " + error.getMessage());
            }
        });
    }

    // ========== MeshManager Callbacks ==========

    @Override
    public void onDeviceConnected(String endpointId, String deviceName) {
        runOnUiThread(() -> {
            tvConnectedDevices.setText("Connected Devices: " + meshManager.getConnectedCount());
            appendLog("Device connected: " + deviceName);

            // One bounded handshake per connection: advertise our ids once.
            messageRepository.loadAll(new MessageRepository.SnapshotCallback() {
                @Override
                public void onSnapshot(MessageRepository.Snapshot snapshot) {
                    if (snapshot.size() == 0) {
                        return;
                    }
                    meshManager.sendTo(endpointId, buildIdMessage(snapshot.getAll()));
                    appendLog("Auto-sent " + snapshot.size() + " ID(s) to peer.");
                }

                @Override
                public void onError(Exception error) {
                    appendLog("Cannot advertise ids: " + error.getMessage());
                }
            });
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

    // ========== Helpers ==========

    /**
     * Applies the shared field rules to a report that arrived over the mesh:
     * blank id is rejected, urgency is clamped to 1-5, unknown type/status are
     * normalized, and a blank description becomes a safe placeholder (the
     * backend rejects empty descriptions). Ids, timestamps and the origin device
     * are preserved so relay never forges a report.
     */
    private Message normalizeIncoming(Message incoming) {
        if (incoming == null) {
            return null;
        }

        String id = incoming.getId();
        if (id == null || id.trim().isEmpty()) {
            return null;
        }

        String type = TYPE_RESOURCE.equalsIgnoreCase(incoming.getType())
                ? TYPE_RESOURCE
                : TYPE_NEED;

        String status = STATUS_RESOLVED.equalsIgnoreCase(incoming.getStatus())
                ? STATUS_RESOLVED
                : STATUS_OPEN;

        String description = incoming.getDescription() == null
                ? ""
                : incoming.getDescription().trim();
        if (description.isEmpty()) {
            description = NO_DESCRIPTION;
        }

        String origin = incoming.getOriginDeviceId();
        if (origin == null || origin.trim().isEmpty()) {
            origin = UNKNOWN_ORIGIN;
        }

        long timestamp = incoming.getTimestamp() > 0
                ? incoming.getTimestamp()
                : System.currentTimeMillis();

        return new Message(
                id,
                type,
                Math.min(5, Math.max(1, incoming.getUrgency())),
                description,
                incoming.getLatitude(),
                incoming.getLongitude(),
                timestamp,
                origin,
                status
        );
    }

    private Set<String> parseIdList(String csv) {
        Set<String> ids = new HashSet<>();
        if (csv == null) {
            return ids;
        }
        for (String id : csv.split(",")) {
            String trimmed = id.trim();
            if (!trimmed.isEmpty()) {
                ids.add(trimmed);
            }
        }
        return ids;
    }

    private String buildIdMessage(List<Message> messages) {
        StringBuilder builder = new StringBuilder("IDS:");
        for (int i = 0; i < messages.size(); i++) {
            if (i > 0) {
                builder.append(',');
            }
            builder.append(messages.get(i).getId());
        }
        return builder.toString();
    }

    private String preview(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= 30 ? text : text.substring(0, 30) + "...";
    }

    private String shortDeviceSuffix() {
        if (deviceId != null && deviceId.length() >= 4) {
            return deviceId.substring(0, 4);
        }
        return String.valueOf(System.currentTimeMillis() % 10000);
    }

    private void appendLog(String message) {
        String time = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
                .format(new java.util.Date());
        if (tvLog != null) {
            tvLog.append("[" + time + "] " + message + "\n");
            // Keep the newest line visible: the log scrolls inside a fixed-height
            // box, so appending alone leaves it below the fold.
            if (logScroll != null) {
                logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
            }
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
