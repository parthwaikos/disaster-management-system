package com.disastermesh.meshapp;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;

import com.google.android.gms.nearby.Nearby;
import com.google.android.gms.nearby.connection.AdvertisingOptions;
import com.google.android.gms.nearby.connection.ConnectionInfo;
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback;
import com.google.android.gms.nearby.connection.ConnectionResolution;
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes;
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo;
import com.google.android.gms.nearby.connection.DiscoveryOptions;
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback;
import com.google.android.gms.nearby.connection.Payload;
import com.google.android.gms.nearby.connection.PayloadCallback;
import com.google.android.gms.nearby.connection.PayloadTransferUpdate;
import com.google.android.gms.nearby.connection.Strategy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * MeshManager — Person 1's Nearby Connections implementation.
 *
 * Handles:
 * - Advertising this device on the mesh network.
 * - Discovering nearby mesh devices.
 * - Managing connections (accept, track, disconnect).
 * - Sending and receiving byte payloads (UTF-8).
 * - Multi-hop message relay protocol (IDS/NEED/MSG/TXT).
 *
 * Uses Strategy.P2P_CLUSTER for multi-device mesh topology.
 */
public class MeshManager {

    private static final String TAG = "MeshManager";
    public static final String SERVICE_ID = "com.disastermesh.meshapp.SERVICE";
    private static final Strategy STRATEGY = Strategy.P2P_CLUSTER;

    private final Context context;
    private final MeshCallback callback;

    // Track connected endpoint IDs
    private final Set<String> connectedEndpoints = new HashSet<>();

    // Track endpoints we've already requested connection to (prevent duplicates)
    private final Set<String> pendingEndpoints = new HashSet<>();

    private boolean isAdvertising = false;
    private boolean isDiscovering = false;
    private String localDeviceName;

    /**
     * Callback interface for MeshManager events.
     * MainActivity implements this to update the UI.
     */
    public interface MeshCallback {
        void onDeviceConnected(String endpointId, String deviceName);
        void onDeviceDisconnected(String endpointId);
        void onMessageReceived(String endpointId, String message);
        void onLog(String message);
        void onConnectionStatusChanged(String status);
    }

    public MeshManager(Context context, MeshCallback callback) {
        this.context = context;
        this.callback = callback;
        // Build.SERIAL throws SecurityException on API 26+; use a safe fallback
        String suffix;
        try {
            @SuppressWarnings("deprecation")
            String serial = android.os.Build.SERIAL;
            suffix = (serial != null && serial.length() >= 4)
                    ? serial.substring(0, 4)
                    : String.valueOf(System.currentTimeMillis() % 10000);
        } catch (SecurityException e) {
            suffix = String.valueOf(System.currentTimeMillis() % 10000);
        }
        this.localDeviceName = android.os.Build.MODEL + "_" + suffix;
    }

    /**
     * Start advertising this device and discovering nearby devices.
     * Both run simultaneously for P2P_CLUSTER strategy.
     */
    public void start() {
        startAdvertising();
        startDiscovery();
    }

    /**
     * Stop all Nearby Connections activity.
     */
    public void stop() {
        stopAdvertising();
        stopDiscovery();
        disconnectAll();
    }

    // ========== ADVERTISING ==========

    private void startAdvertising() {
        AdvertisingOptions options = new AdvertisingOptions.Builder()
                .setStrategy(STRATEGY)
                .build();

        Nearby.getConnectionsClient(context)
                .startAdvertising(localDeviceName, SERVICE_ID, connectionLifecycleCallback, options)
                .addOnSuccessListener(unused -> {
                    isAdvertising = true;
                    callback.onLog("Advertising started as: " + localDeviceName);
                    updateStatus();
                })
                .addOnFailureListener(e -> {
                    isAdvertising = false;
                    callback.onLog("Advertising failed: " + e.getMessage());
                    updateStatus();
                });
    }

    private void stopAdvertising() {
        Nearby.getConnectionsClient(context).stopAdvertising();
        isAdvertising = false;
        callback.onLog("Advertising stopped.");
        updateStatus();
    }

    // ========== DISCOVERY ==========

    private void startDiscovery() {
        DiscoveryOptions options = new DiscoveryOptions.Builder()
                .setStrategy(STRATEGY)
                .build();

        Nearby.getConnectionsClient(context)
                .startDiscovery(SERVICE_ID, endpointDiscoveryCallback, options)
                .addOnSuccessListener(unused -> {
                    isDiscovering = true;
                    callback.onLog("Discovery started.");
                    updateStatus();
                })
                .addOnFailureListener(e -> {
                    isDiscovering = false;
                    callback.onLog("Discovery failed: " + e.getMessage());
                    updateStatus();
                });
    }

    private void stopDiscovery() {
        Nearby.getConnectionsClient(context).stopDiscovery();
        isDiscovering = false;
        callback.onLog("Discovery stopped.");
        updateStatus();
    }

    // ========== ENDPOINT DISCOVERY CALLBACK ==========

    private final EndpointDiscoveryCallback endpointDiscoveryCallback =
            new EndpointDiscoveryCallback() {
                @Override
                public void onEndpointFound(@NonNull String endpointId,
                                            @NonNull DiscoveredEndpointInfo info) {
                    // Section J Hardening: If connectedCount >= 3, do not requestConnection to more (cap at 3)
                    if (connectedEndpoints.size() >= 3) {
                        callback.onLog("Max peer connections (3) reached; skipping " + info.getEndpointName());
                        return;
                    }

                    // Only connect if not already connected or pending
                    if (connectedEndpoints.contains(endpointId) ||
                            pendingEndpoints.contains(endpointId)) {
                        return;
                    }

                    callback.onLog("Discovered: " + info.getEndpointName() +
                            " (" + endpointId + ")");

                    // Request connection
                    pendingEndpoints.add(endpointId);
                    Nearby.getConnectionsClient(context)
                            .requestConnection(localDeviceName, endpointId,
                                    connectionLifecycleCallback)
                            .addOnSuccessListener(unused ->
                                    callback.onLog("Connection requested to: " + endpointId))
                            .addOnFailureListener(e -> {
                                pendingEndpoints.remove(endpointId);
                                callback.onLog("Connection request failed: " + e.getMessage());
                            });
                }

                @Override
                public void onEndpointLost(@NonNull String endpointId) {
                    pendingEndpoints.remove(endpointId);
                    callback.onLog("Endpoint lost: " + endpointId);
                }
            };

    // ========== CONNECTION LIFECYCLE CALLBACK ==========

    private final ConnectionLifecycleCallback connectionLifecycleCallback =
            new ConnectionLifecycleCallback() {
                @Override
                public void onConnectionInitiated(@NonNull String endpointId,
                                                  @NonNull ConnectionInfo connectionInfo) {
                    // Auto-accept all connections (disaster mesh scenario)
                    callback.onLog("Connection initiated with: " +
                            connectionInfo.getEndpointName());
                    Nearby.getConnectionsClient(context)
                            .acceptConnection(endpointId, payloadCallback);
                }

                @Override
                public void onConnectionResult(@NonNull String endpointId,
                                               @NonNull ConnectionResolution result) {
                    pendingEndpoints.remove(endpointId);

                    switch (result.getStatus().getStatusCode()) {
                        case ConnectionsStatusCodes.STATUS_OK:
                            connectedEndpoints.add(endpointId);
                            callback.onLog("Connected to: " + endpointId);
                            callback.onDeviceConnected(endpointId, endpointId);
                            updateStatus();

                            // Trigger sync protocol after connection
                            triggerSyncProtocol(endpointId);
                            break;

                        case ConnectionsStatusCodes.STATUS_CONNECTION_REJECTED:
                            callback.onLog("Connection rejected by: " + endpointId);
                            break;

                        case ConnectionsStatusCodes.STATUS_ERROR:
                            callback.onLog("Connection error with: " + endpointId);
                            break;

                        default:
                            callback.onLog("Unknown connection result: " +
                                    result.getStatus().getStatusCode());
                            break;
                    }
                }

                @Override
                public void onDisconnected(@NonNull String endpointId) {
                    connectedEndpoints.remove(endpointId);
                    pendingEndpoints.remove(endpointId);
                    callback.onLog("Disconnected from: " + endpointId);
                    callback.onDeviceDisconnected(endpointId);
                    updateStatus();
                }
            };

    // ========== PAYLOAD HANDLING ==========

    private final PayloadCallback payloadCallback = new PayloadCallback() {
        @Override
        public void onPayloadReceived(@NonNull String endpointId,
                                      @NonNull Payload payload) {
            if (payload.getType() == Payload.Type.BYTES) {
                byte[] bytes = payload.asBytes();
                if (bytes != null) {
                    String message = new String(bytes, StandardCharsets.UTF_8);
                    Log.d(TAG, "Received from " + endpointId + ": " + message);
                    callback.onMessageReceived(endpointId, message);
                }
            }
        }

        @Override
        public void onPayloadTransferUpdate(@NonNull String endpointId,
                                            @NonNull PayloadTransferUpdate update) {
            // Log transfer progress for large payloads
            if (update.getStatus() == PayloadTransferUpdate.Status.SUCCESS) {
                Log.d(TAG, "Payload transfer complete from: " + endpointId);
            }
        }
    };

    // ========== SENDING ==========

    /**
     * Send a UTF-8 string message to a specific endpoint.
     */
    public void sendTo(String endpointId, String message) {
        if (!connectedEndpoints.contains(endpointId)) {
            callback.onLog("Cannot send: not connected to " + endpointId);
            return;
        }

        byte[] bytes = message.getBytes(StandardCharsets.UTF_8);
        Nearby.getConnectionsClient(context)
                .sendPayload(endpointId, Payload.fromBytes(bytes))
                .addOnSuccessListener(unused ->
                        Log.d(TAG, "Sent to " + endpointId + ": " +
                                message.substring(0, Math.min(50, message.length()))))
                .addOnFailureListener(e ->
                        callback.onLog("Send failed to " + endpointId + ": " + e.getMessage()));
    }

    /**
     * Send a UTF-8 string message to ALL connected endpoints.
     */
    public void sendToAll(String message) {
        if (connectedEndpoints.isEmpty()) {
            callback.onLog("No connected devices to send to.");
            return;
        }

        for (String endpointId : new ArrayList<>(connectedEndpoints)) {
            sendTo(endpointId, message);
        }
        callback.onLog("Sent to " + connectedEndpoints.size() + " device(s).");
    }

    // ========== MULTI-HOP SYNC PROTOCOL ==========

    /**
     * Trigger the sync protocol when a new device connects.
     * Sends our local message IDs so the remote can determine what's missing.
     *
     * Protocol:
     * 1. Send "IDS:id1,id2,id3" — advertise our local message IDs.
     * 2. Receive "NEED:id4,id5" — remote requests messages we have that they don't.
     * 3. Send "MSG:{json}" — send the requested messages.
     */
    private void triggerSyncProtocol(String endpointId) {
        // Delegate to MainActivity via callback — it has access to the message store
        callback.onLog("Sync protocol triggered for: " + endpointId);
        // The actual ID list is sent by MainActivity.onDeviceConnected()
    }

    // ========== UTILITY ==========

    /**
     * Disconnect from all connected endpoints.
     */
    private void disconnectAll() {
        for (String endpointId : new ArrayList<>(connectedEndpoints)) {
            Nearby.getConnectionsClient(context).disconnectFromEndpoint(endpointId);
        }
        connectedEndpoints.clear();
        pendingEndpoints.clear();
        callback.onLog("Disconnected from all devices.");
        updateStatus();
    }

    /**
     * Update the connection status text.
     */
    private void updateStatus() {
        String status;
        if (!connectedEndpoints.isEmpty()) {
            status = "Connected (" + connectedEndpoints.size() + " device" +
                    (connectedEndpoints.size() > 1 ? "s" : "") + ")";
        } else if (isAdvertising || isDiscovering) {
            status = (isAdvertising ? "Advertising" : "") +
                    (isAdvertising && isDiscovering ? " & " : "") +
                    (isDiscovering ? "Discovering" : "");
        } else {
            status = "Disconnected";
        }
        callback.onConnectionStatusChanged(status);
    }

    /**
     * Get the number of connected devices.
     */
    public int getConnectedCount() {
        return connectedEndpoints.size();
    }

    /**
     * Get the set of connected endpoint IDs.
     */
    public Set<String> getConnectedEndpoints() {
        return new HashSet<>(connectedEndpoints);
    }

    /**
     * Check if the mesh is active.
     */
    public boolean isActive() {
        return isAdvertising || isDiscovering;
    }

    /**
     * Get the local device name used for advertising.
     */
    public String getLocalDeviceName() {
        return localDeviceName;
    }

    /**
     * Set a custom device name for advertising.
     * Must be called before start().
     */
    public void setLocalDeviceName(String name) {
        this.localDeviceName = name;
    }
}
