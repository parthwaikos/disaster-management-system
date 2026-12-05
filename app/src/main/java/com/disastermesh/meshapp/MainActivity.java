package com.disastermesh.meshapp;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.NetworkRequest;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.EditText;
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

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.gson.Gson;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import com.disastermesh.meshapp.db.AppDatabase;
import com.disastermesh.meshapp.db.MessageRepository;

public class MainActivity extends AppCompatActivity implements MeshManager.MeshCallback {

    private static final String TAG = "MainActivity";
    private static final int PERMISSION_REQUEST_CODE = 1001;

    private static final String PREFS = "mesh_prefs";
    private static final String KEY_SERVER_URL = "server_url";
    private static final String KEY_DASHBOARD_URL = "dashboard_url";
    private static final String KEY_SYNCED_IDS = "synced_ids";
    private static final String KEY_LAST_SYNC = "last_sync_at";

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

    // ========== UI ==========
    private TextView tvConnectionStatus;
    private TextView tvDiscoveryStatus;
    private TextView tvConnectedDevices;
    private Button btnStartMesh;
    private Button btnStopMesh;
    private EditText etDescription;
    private MaterialButtonToggleGroup urgencyGroup;
    private MaterialButtonToggleGroup typeGroup;
    private Button btnCreateReport;
    private Button btnSendNearby;

    private TextView tvDeviceId;
    private TextView tvInternetStatus;

    private TextView tvStatTotal;
    private TextView tvStatOpen;
    private TextView tvStatResolved;
    private TextView tvStatCritical;
    private TextView tvControlSync;
    private Button btnSyncNow;
    private Button btnOpenDashboard;
    private MaterialButtonToggleGroup filterGroup;
    private TextView tvEmptyReports;
    private RecyclerView rvAllReports;
    private TextView tvSyncStatus;

    private EditText etServerUrl;
    private EditText etDashboardUrl;
    private Button btnSaveServer;
    private Button btnTestConnection;
    private TextView tvConnectionResult;
    private TextView tvPendingUpload;
    private Button btnSyncServer;

    private TextView tvLog;
    private ScrollView logScroll;

    private View sectionReport;
    private View sectionControl;
    private View sectionNetwork;

    // ========== Core ==========
    private MeshManager meshManager;
    private CloudSync cloudSync;
    private Gson gson;
    private MessageRepository messageRepository;
    private ReportAdapter allAdapter;
    private String deviceId;

    private FusedLocationProviderClient fusedLocationClient;
    private LocationCallback locationCallback;
    private double currentLatitude = 18.5204;
    private double currentLongitude = 73.8567;
    private boolean hasGpsFix = false;

    private String currentFilter = "all";
    private final List<Message> allReports = new ArrayList<>();

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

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
        messageRepository = new MessageRepository(AppDatabase.getInstance(getApplicationContext()));

        initializeUI();
        setupRecyclerViews();
        setupButtonListeners();
        setupTabs();

        meshManager = new MeshManager(this, this);
        meshManager.setLocalDeviceName(Build.MODEL + "_" + shortDeviceSuffix());

        String serverUrl = prefs().getString(KEY_SERVER_URL, CloudSync.DEFAULT_BASE_URL);
        CloudSync.setBaseUrl(serverUrl);
        cloudSync = new CloudSync(serverUrl);

        etServerUrl.setText(serverUrl);
        etDashboardUrl.setText(prefs().getString(KEY_DASHBOARD_URL, defaultDashboardUrl(serverUrl)));

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

        checkAndRequestPermissions();

        tvDeviceId.setText("This device: " + (Build.MODEL == null ? "phone" : Build.MODEL));
        appendLog("Device ID: " + deviceId);
        appendLog("Ready. Tap 'Start Mesh Network' to begin.");

        registerNetworkCallback();
        updateInternetBadge(isOnline());
        refreshUI();
        updatePendingCount();
    }

    private void initializeUI() {
        tvConnectionStatus = findViewById(R.id.tvConnectionStatus);
        tvDiscoveryStatus = findViewById(R.id.tvDiscoveryStatus);
        tvConnectedDevices = findViewById(R.id.tvConnectedDevices);
        btnStartMesh = findViewById(R.id.btnStartMesh);
        btnStopMesh = findViewById(R.id.btnStopMesh);
        etDescription = findViewById(R.id.etDescription);
        urgencyGroup = findViewById(R.id.urgencyGroup);
        typeGroup = findViewById(R.id.typeGroup);
        btnCreateReport = findViewById(R.id.btnCreateReport);
        btnSendNearby = findViewById(R.id.btnSendNearby);

        tvDeviceId = findViewById(R.id.tvDeviceId);
        tvInternetStatus = findViewById(R.id.tvInternetStatus);

        tvStatTotal = findViewById(R.id.tvStatTotal);
        tvStatOpen = findViewById(R.id.tvStatOpen);
        tvStatResolved = findViewById(R.id.tvStatResolved);
        tvStatCritical = findViewById(R.id.tvStatCritical);
        tvControlSync = findViewById(R.id.tvControlSync);
        btnSyncNow = findViewById(R.id.btnSyncNow);
        btnOpenDashboard = findViewById(R.id.btnOpenDashboard);
        filterGroup = findViewById(R.id.filterGroup);
        tvEmptyReports = findViewById(R.id.tvEmptyReports);
        rvAllReports = findViewById(R.id.rvAllReports);
        tvSyncStatus = findViewById(R.id.tvSyncStatus);

        etServerUrl = findViewById(R.id.etServerUrl);
        etDashboardUrl = findViewById(R.id.etDashboardUrl);
        btnSaveServer = findViewById(R.id.btnSaveServer);
        btnTestConnection = findViewById(R.id.btnTestConnection);
        tvConnectionResult = findViewById(R.id.tvConnectionResult);
        tvPendingUpload = findViewById(R.id.tvPendingUpload);
        btnSyncServer = findViewById(R.id.btnSyncServer);

        tvLog = findViewById(R.id.tvLog);
        logScroll = findViewById(R.id.logScroll);

        sectionReport = findViewById(R.id.sectionReport);
        sectionControl = findViewById(R.id.sectionControl);
        sectionNetwork = findViewById(R.id.sectionNetwork);
    }

    private void setupRecyclerViews() {
        allAdapter = new ReportAdapter();
        allAdapter.setOnReportClickListener(report -> toggleResolved(report));
        rvAllReports.setLayoutManager(new LinearLayoutManager(this));
        rvAllReports.setAdapter(allAdapter);
        rvAllReports.setNestedScrollingEnabled(false);
    }

    private void setupButtonListeners() {
        btnStartMesh.setOnClickListener(v -> startMesh());
        btnStopMesh.setOnClickListener(v -> stopMesh());
        btnCreateReport.setOnClickListener(v -> createReport());
        btnSendNearby.setOnClickListener(v -> sendReportsToNearby());
        btnSyncNow.setOnClickListener(v -> doSync(true));
        btnOpenDashboard.setOnClickListener(v -> openDashboard());
        btnSyncServer.setOnClickListener(v -> doSync(true));
        btnSaveServer.setOnClickListener(v -> saveServerSettings());
        btnTestConnection.setOnClickListener(v -> testConnection());
    }

    private void setupTabs() {
        MaterialButtonToggleGroup tabGroup = findViewById(R.id.tabGroup);
        tabGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            sectionReport.setVisibility(checkedId == R.id.btnTabReport ? View.VISIBLE : View.GONE);
            sectionControl.setVisibility(checkedId == R.id.btnTabControl ? View.VISIBLE : View.GONE);
            sectionNetwork.setVisibility(checkedId == R.id.btnTabNetwork ? View.VISIBLE : View.GONE);
        });
        // default
        tabGroup.check(R.id.btnTabReport);

        filterGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            if (checkedId == R.id.btnFilterOpen) currentFilter = "open";
            else if (checkedId == R.id.btnFilterResolved) currentFilter = "resolved";
            else currentFilter = "all";
            applyFilter();
        });
        filterGroup.check(R.id.btnFilterAll);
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
            for (int r : grantResults) {
                if (r != PackageManager.PERMISSION_GRANTED) { allGranted = false; break; }
            }
            if (allGranted) {
                appendLog("All permissions granted.");
                onPermissionsReady();
            } else {
                appendLog("WARNING: Some permissions denied. Mesh may not work.");
                Toast.makeText(this, "Permissions required for mesh networking.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void onPermissionsReady() {
        checkBluetoothAndLocation();
        startLocationUpdates();
    }

    private void applySystemBarInsets() {
        View root = findViewById(R.id.rootScroll);
        if (root == null) return;
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return windowInsets;
        });
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(true);
        controller.setAppearanceLightNavigationBars(true);
    }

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
        for (String p : required) {
            if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    private void checkBluetoothAndLocation() {
        BluetoothAdapter bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
        if (bluetoothAdapter == null) {
            appendLog("WARNING: No Bluetooth adapter found.");
            tvDiscoveryStatus.setText("Bluetooth: Not Available");
        } else if (!bluetoothAdapter.isEnabled()) {
            appendLog("WARNING: Bluetooth is disabled.");
            tvDiscoveryStatus.setText("Bluetooth: Disabled");
            Toast.makeText(this, "Turn on Bluetooth and Location.", Toast.LENGTH_LONG).show();
        } else {
            tvDiscoveryStatus.setText("Bluetooth: Ready");
        }
        LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm != null) {
            boolean gps = lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
            boolean net = lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
            if (!gps && !net) {
                appendLog("WARNING: Location is disabled.");
                Toast.makeText(this, "Turn on Bluetooth and Location.", Toast.LENGTH_LONG).show();
            }
        }
    }

    @SuppressLint("MissingPermission")
    private void startLocationUpdates() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) return;
        fusedLocationClient.getLastLocation().addOnSuccessListener(loc -> {
            if (loc != null) {
                currentLatitude = loc.getLatitude();
                currentLongitude = loc.getLongitude();
                hasGpsFix = true;
                appendLog(String.format("GPS: Fix %.4f, %.4f", currentLatitude, currentLongitude));
                updateLocationReadout();
            }
        });
        LocationRequest lr = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 30000)
                .setMinUpdateIntervalMillis(10000).build();
        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult r) {
                Location l = r.getLastLocation();
                if (l != null) {
                    currentLatitude = l.getLatitude();
                    currentLongitude = l.getLongitude();
                    hasGpsFix = true;
                    updateLocationReadout();
                }
            }
        };
        fusedLocationClient.requestLocationUpdates(lr, locationCallback, Looper.getMainLooper());
    }

    private void stopLocationUpdates() {
        if (fusedLocationClient != null && locationCallback != null) {
            fusedLocationClient.removeLocationUpdates(locationCallback);
        }
    }

    private void updateLocationReadout() {
        TextView tv = findViewById(R.id.tvLocation);
        if (tv != null) {
            tv.setText(String.format(Locale.getDefault(), "Location: %.4f, %.4f%s",
                    currentLatitude, currentLongitude, hasGpsFix ? "" : " (default)"));
        }
    }

    // ========== MESH ==========
    private void startMesh() {
        if (!hasMeshPermissions()) {
            Toast.makeText(this, "Grant Bluetooth and Location permissions first.", Toast.LENGTH_LONG).show();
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
        int selectedUrgency = checkedUrgency();
        int urgency = UrgencyScorer.score(description, selectedUrgency);
        String type = (typeGroup.getCheckedButtonId() == R.id.btnTypeResource) ? TYPE_RESOURCE : TYPE_NEED;

        Message message = new Message(
                UUID.randomUUID().toString(),
                type, urgency, description,
                currentLatitude, currentLongitude,
                System.currentTimeMillis(), deviceId, STATUS_OPEN);

        messageRepository.saveWithMerge(message, true, new MessageRepository.SaveCallback() {
            @Override
            public void onSaved(Message saved, boolean changed) {
                refreshUI();
                appendLog("Report created & stored: [" + saved.getType() + " urgency "
                        + saved.getUrgency() + "] " + preview(saved.getDescription()));
                unsync(saved.getId());
            }
            @Override
            public void onError(Exception error) {
                appendLog("Error saving report: " + error.getMessage());
            }
        });
        etDescription.setText("");
        Toast.makeText(this, "Report created!", Toast.LENGTH_SHORT).show();
    }

    private int checkedUrgency() {
        int id = urgencyGroup.getCheckedButtonId();
        if (id == R.id.btnUrg1) return 1;
        if (id == R.id.btnUrg2) return 2;
        if (id == R.id.btnUrg3) return 3;
        if (id == R.id.btnUrg4) return 4;
        if (id == R.id.btnUrg5) return 5;
        return 3;
    }

    // ========== REFRESH ==========
    private void refreshUI() {
        messageRepository.loadAll(new MessageRepository.SnapshotCallback() {
            @Override
            public void onSnapshot(MessageRepository.Snapshot snapshot) {
                allReports.clear();
                allReports.addAll(snapshot.getAll());
                applyFilter();
                updateStats(snapshot.getAll());
                tvConnectedDevices.setText("Connected devices: " + meshManager.getConnectedCount());
                updatePendingCount();
            }
            @Override
            public void onError(Exception error) {
                appendLog("Room DB read error: " + error.getMessage());
            }
        });
    }

    private void applyFilter() {
        List<Message> filtered = new ArrayList<>();
        for (Message m : allReports) {
            if ("open".equals(currentFilter) && !"OPEN".equalsIgnoreCase(m.getStatus())) continue;
            if ("resolved".equals(currentFilter) && !"RESOLVED".equalsIgnoreCase(m.getStatus())) continue;
            filtered.add(m);
        }
        allAdapter.updateReports(filtered);
        tvEmptyReports.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void updateStats(List<Message> reports) {
        int total = reports.size();
        int open = 0, resolved = 0, critical = 0;
        for (Message m : reports) {
            if ("RESOLVED".equalsIgnoreCase(m.getStatus())) resolved++;
            else open++;
            if (m.getUrgency() >= 5) critical++;
        }
        tvStatTotal.setText(String.valueOf(total));
        tvStatOpen.setText(String.valueOf(open));
        tvStatResolved.setText(String.valueOf(resolved));
        tvStatCritical.setText(String.valueOf(critical));
    }

    private void toggleResolved(Message report) {
        String newStatus = "RESOLVED".equalsIgnoreCase(report.getStatus()) ? STATUS_OPEN : STATUS_RESOLVED;
        Message updated = new Message(
                report.getId(), report.getType(), report.getUrgency(), report.getDescription(),
                report.getLatitude(), report.getLongitude(), System.currentTimeMillis(),
                report.getOriginDeviceId(), newStatus);
        messageRepository.saveWithMerge(updated, false, new MessageRepository.SaveCallback() {
            @Override
            public void onSaved(Message saved, boolean changed) {
                refreshUI();
                appendLog("Marked " + saved.getId().substring(0, 8) + " as " + saved.getStatus());
                unsync(saved.getId());
            }
            @Override
            public void onError(Exception error) {
                appendLog("Update error: " + error.getMessage());
            }
        });
    }

    // ========== MESH PROTOCOL ==========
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
                appendLog("Sent " + snapshot.size() + " message ID(s) to nearby devices.");
            }
            @Override
            public void onError(Exception error) {
                appendLog("Cannot read reports: " + error.getMessage());
            }
        });
    }

    private void handleSyncProtocol(String endpointId, String rawMessage) {
        if (rawMessage == null || endpointId == null) return;
        try {
            if (rawMessage.startsWith("TXT:")) {
                appendLog("TXT from " + endpointId + ": " + preview(rawMessage.substring(TXT_PREFIX_LENGTH)));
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
                unsync(saved.getId());
            }
            @Override
            public void onError(Exception error) {
                appendLog("Merge error: " + error.getMessage());
            }
        });
    }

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

    private void handleNeed(String endpointId, String idsPart) {
        Set<String> neededIds = parseIdList(idsPart);
        if (neededIds.isEmpty()) return;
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

    // ========== CLOUD SYNC ==========
    private void doSync(boolean userInitiated) {
        if (!isOnline()) {
            if (userInitiated) {
                Toast.makeText(this, "No internet connection. Sync when online.", Toast.LENGTH_SHORT).show();
                tvSyncStatus.setText("Sync: No connection");
            }
            updateInternetBadge(false);
            return;
        }
        messageRepository.loadAll(new MessageRepository.SnapshotCallback() {
            @Override
            public void onSnapshot(MessageRepository.Snapshot snapshot) {
                List<Message> toUpload = new ArrayList<>();
                Set<String> synced = syncedIds();
                for (Message m : snapshot.getAll()) {
                    if (!synced.contains(m.getId())) toUpload.add(m);
                }
                if (toUpload.isEmpty()) {
                    if (userInitiated) {
                        Toast.makeText(MainActivity.this, "Everything already uploaded.", Toast.LENGTH_SHORT).show();
                    }
                    tvSyncStatus.setText("Sync: up to date");
                    return;
                }
                tvSyncStatus.setText("Syncing " + toUpload.size() + "...");
                appendLog("Uploading " + toUpload.size() + " report(s) to " + CloudSync.getBaseUrl() + "...");
                cloudSync.upload(toUpload, (success, message) -> runOnUiThread(() -> {
                    tvSyncStatus.setText(message);
                    appendLog(message);
                    if (userInitiated) {
                        Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
                    }
                    if (success) {
                        List<String> ids = new ArrayList<>();
                        for (Message m : toUpload) ids.add(m.getId());
                        markSynced(ids);
                        tvControlSync.setText("Last upload: " + formatTime(System.currentTimeMillis()));
                    }
                }));
            }
            @Override
            public void onError(Exception error) {
                appendLog("Cannot read reports: " + error.getMessage());
            }
        });
    }

    private void testConnection() {
        saveServerSettings();
        tvConnectionResult.setText("Testing...");
        cloudSync.testConnection((success, message) -> runOnUiThread(() -> {
            tvConnectionResult.setText(message);
            tvConnectionResult.setTextColor(ContextCompatColor(success));
        }));
    }

    private int ContextCompatColor(boolean success) {
        return ContextCompat.getColor(this, success ? R.color.status_connected : R.color.status_disconnected);
    }

    private void saveServerSettings() {
        String server = etServerUrl.getText().toString().trim();
        if (server.isEmpty()) server = CloudSync.DEFAULT_BASE_URL;
        if (!server.endsWith("/")) server = server + "/";
        String dashboard = etDashboardUrl.getText().toString().trim();
        if (dashboard.isEmpty()) dashboard = defaultDashboardUrl(server);
        if (!dashboard.endsWith("/")) dashboard = dashboard + "/";
        prefs().edit().putString(KEY_SERVER_URL, server).putString(KEY_DASHBOARD_URL, dashboard).apply();
        CloudSync.setBaseUrl(server);
        cloudSync = new CloudSync(server);
        appendLog("Controller set to " + server);
        Toast.makeText(this, "Saved controller address.", Toast.LENGTH_SHORT).show();
    }

    private void openDashboard() {
        String url = prefs().getString(KEY_DASHBOARD_URL, defaultDashboardUrl(CloudSync.getBaseUrl()));
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, "Cannot open browser: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private String defaultDashboardUrl(String serverUrl) {
        // swap port 3000 -> 3001
        return serverUrl.replace(":3000/", ":3001/");
    }

    // ========== NETWORK / PREFS ==========
    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private Set<String> syncedIds() {
        return new HashSet<>(prefs().getStringSet(KEY_SYNCED_IDS, new HashSet<>()));
    }

    private void markSynced(java.util.Collection<String> ids) {
        Set<String> s = new HashSet<>(syncedIds());
        s.addAll(ids);
        prefs().edit().putStringSet(KEY_SYNCED_IDS, s)
                .putLong(KEY_LAST_SYNC, System.currentTimeMillis()).apply();
        updatePendingCount();
        tvControlSync.setText("Last upload: " + formatTime(prefs().getLong(KEY_LAST_SYNC, 0)));
    }

    private void unsync(String id) {
        Set<String> s = new HashSet<>(syncedIds());
        s.remove(id);
        prefs().edit().putStringSet(KEY_SYNCED_IDS, s).apply();
        updatePendingCount();
    }

    private void updatePendingCount() {
        Set<String> synced = syncedIds();
        int pending = 0;
        for (Message m : allReports) {
            if (!synced.contains(m.getId())) pending++;
        }
        tvPendingUpload.setText(pending == 0 ? getString(R.string.pending_none)
                : pending + " report(s) waiting to upload");
    }

    private boolean isOnline() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        NetworkInfo net = cm.getActiveNetworkInfo();
        return net != null && net.isConnected();
    }

    private void updateInternetBadge(boolean online) {
        if (tvInternetStatus == null) return;
        tvInternetStatus.setText(online ? "ONLINE" : "OFFLINE");
        tvInternetStatus.setBackgroundResource(online ? R.color.status_connected : R.color.status_disconnected);
    }

    private void registerNetworkCallback() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm == null) return;
        try {
            NetworkRequest req = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build();
            cm.registerNetworkCallback(req, new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    runOnUiThread(() -> {
                        updateInternetBadge(true);
                        mainHandler.postDelayed(() -> doSync(false), 2000);
                    });
                }
                @Override
                public void onLost(@NonNull Network network) {
                    runOnUiThread(() -> updateInternetBadge(false));
                }
            });
        } catch (Exception e) {
            appendLog("Network callback unavailable: " + e.getMessage());
        }
    }

    // ========== MeshManager Callbacks ==========
    @Override
    public void onDeviceConnected(String endpointId, String deviceName) {
        runOnUiThread(() -> {
            tvConnectedDevices.setText("Connected devices: " + meshManager.getConnectedCount());
            appendLog("Device connected: " + deviceName);
            messageRepository.loadAll(new MessageRepository.SnapshotCallback() {
                @Override
                public void onSnapshot(MessageRepository.Snapshot snapshot) {
                    if (snapshot.size() == 0) return;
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
            tvConnectedDevices.setText("Connected devices: " + meshManager.getConnectedCount());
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
    private Message normalizeIncoming(Message incoming) {
        if (incoming == null) return null;
        String id = incoming.getId();
        if (id == null || id.trim().isEmpty()) return null;
        String type = TYPE_RESOURCE.equalsIgnoreCase(incoming.getType()) ? TYPE_RESOURCE : TYPE_NEED;
        String status = STATUS_RESOLVED.equalsIgnoreCase(incoming.getStatus()) ? STATUS_RESOLVED : STATUS_OPEN;
        String description = incoming.getDescription() == null ? "" : incoming.getDescription().trim();
        if (description.isEmpty()) description = NO_DESCRIPTION;
        String origin = incoming.getOriginDeviceId();
        if (origin == null || origin.trim().isEmpty()) origin = UNKNOWN_ORIGIN;
        long timestamp = incoming.getTimestamp() > 0 ? incoming.getTimestamp() : System.currentTimeMillis();
        return new Message(id, type, Math.min(5, Math.max(1, incoming.getUrgency())),
                description, incoming.getLatitude(), incoming.getLongitude(),
                timestamp, origin, status);
    }

    private Set<String> parseIdList(String csv) {
        Set<String> ids = new HashSet<>();
        if (csv == null) return ids;
        for (String id : csv.split(",")) {
            String t = id.trim();
            if (!t.isEmpty()) ids.add(t);
        }
        return ids;
    }

    private String buildIdMessage(List<Message> messages) {
        StringBuilder b = new StringBuilder("IDS:");
        for (int i = 0; i < messages.size(); i++) {
            if (i > 0) b.append(',');
            b.append(messages.get(i).getId());
        }
        return b.toString();
    }

    private String preview(String text) {
        if (text == null) return "";
        return text.length() <= 30 ? text : text.substring(0, 30) + "...";
    }

    private String shortDeviceSuffix() {
        if (deviceId != null && deviceId.length() >= 4) return deviceId.substring(0, 4);
        return String.valueOf(System.currentTimeMillis() % 10000);
    }

    private String formatTime(long ms) {
        if (ms <= 0) return "never";
        return new SimpleDateFormat("HH:mm dd/MM", Locale.getDefault()).format(new Date(ms));
    }

    private void appendLog(String message) {
        String time = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
        if (tvLog != null) {
            tvLog.append("[" + time + "] " + message + "\n");
            if (logScroll != null) {
                logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
            }
        }
        Log.d(TAG, message);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (meshManager != null) meshManager.stop();
        if (messageRepository != null) messageRepository.shutdown();
        stopLocationUpdates();
    }
}
