package com.disastermesh.meshapp;

import android.util.Log;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import retrofit2.http.Body;
import retrofit2.http.POST;

/**
 * CloudSync — Person 1's Retrofit cloud synchronization.
 *
 * Integrates with Person 3's backend API.
 * Endpoint: POST /api/sync
 *
 * Sends local reports to the backend when internet is available.
 * The backend performs server-side LWW merging.
 *
 * BASE_URL must be configured to point to the backend server.
 * For physical phone testing, use the laptop's LAN IP (not localhost).
 */
public class CloudSync {

    private static final String TAG = "CloudSync";

    /**
     * Default base URL pointing to the laptop's Wi-Fi LAN IP (192.168.1.8).
     * Automatically configured for physical phone testing.
     */
    private static String BASE_URL = "http://192.168.1.8:3000/";

    private final MeshApi api;
    private final Gson gson;

    /**
     * Callback interface for sync operations.
     */
    public interface SyncCallback {
        void onSyncSuccess(SyncResponse response);
        void onSyncFailure(String error);
    }

    // ========== API Interface ==========

    /**
     * Retrofit API interface matching Person 3's backend.
     */
    public interface MeshApi {
        @POST("api/sync")
        Call<SyncResponse> syncMessages(@Body SyncRequest request);
    }

    // ========== Request/Response Models ==========

    /**
     * Request body for POST /api/sync.
     * Contains a list of messages to sync with the backend.
     */
    public static class SyncRequest {
        public List<MessageDTO> messages;

        public SyncRequest(List<MessageDTO> messages) {
            this.messages = messages;
        }
    }

    /**
     * Response from POST /api/sync.
     * Contains synced messages and any new messages from the server.
     */
    public static class SyncResponse {
        public List<MessageDTO> messages;
        public String status;
        public int syncedCount;
    }

    /**
     * Data Transfer Object matching the shared JSON contract.
     * Uses the exact field names agreed upon with all team members.
     *
     * NOTE: This mirrors Person 2's Message fields.
     * When Person 2's actual Message.java is integrated,
     * use their class directly or map to/from this DTO.
     */
    public static class MessageDTO {
        public String id;
        public String type;          // "NEED" or "RESOURCE"
        public int urgency;          // 1-5
        public String description;
        public double latitude;
        public double longitude;
        public long timestamp;
        public String originDeviceId;
        public String status;        // "OPEN" or "RESOLVED"

        public MessageDTO() {}

        public MessageDTO(String id, String type, int urgency, String description,
                          double latitude, double longitude, long timestamp,
                          String originDeviceId, String status) {
            this.id = id;
            this.type = type;
            this.urgency = urgency;
            this.description = description;
            this.latitude = latitude;
            this.longitude = longitude;
            this.timestamp = timestamp;
            this.originDeviceId = originDeviceId;
            this.status = status;
        }
    }

    // ========== Constructor ==========

    public CloudSync() {
        gson = new GsonBuilder().create();

        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(BASE_URL)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build();

        api = retrofit.create(MeshApi.class);
    }

    public CloudSync(String baseUrl) {
        BASE_URL = baseUrl;
        gson = new GsonBuilder().create();

        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(BASE_URL)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build();

        api = retrofit.create(MeshApi.class);
    }

    // ========== Sync Operations ==========

    /**
     * Sync a list of messages with Person 3's backend.
     * Runs on a background thread via Retrofit's enqueue.
     *
     * @param messages List of messages to sync.
     * @param callback Callback for success/failure.
     */
    public void syncMessages(List<MessageDTO> messages, SyncCallback callback) {
        if (messages == null || messages.isEmpty()) {
            callback.onSyncFailure("No messages to sync.");
            return;
        }

        SyncRequest request = new SyncRequest(messages);

        Log.d(TAG, "Syncing " + messages.size() + " message(s) to " + BASE_URL);

        api.syncMessages(request).enqueue(new Callback<SyncResponse>() {
            @Override
            public void onResponse(Call<SyncResponse> call, Response<SyncResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    SyncResponse syncResponse = response.body();
                    Log.d(TAG, "Sync successful. Server synced: " +
                            (syncResponse.syncedCount > 0 ? syncResponse.syncedCount : "unknown"));
                    callback.onSyncSuccess(syncResponse);
                } else {
                    String error = "Sync failed: HTTP " + response.code();
                    if (response.errorBody() != null) {
                        try {
                            error += " - " + response.errorBody().string();
                        } catch (Exception e) {
                            // Ignore read errors
                        }
                    }
                    Log.e(TAG, error);
                    callback.onSyncFailure(error);
                }
            }

            @Override
            public void onFailure(Call<SyncResponse> call, Throwable t) {
                String error = "Sync network error: " + t.getMessage();
                Log.e(TAG, error, t);
                callback.onSyncFailure(error);
            }
        });
    }

    // ========== Utility ==========

    /**
     * Get the current base URL.
     */
    public static String getBaseUrl() {
        return BASE_URL;
    }

    /**
     * Convert a MessageDTO to JSON string.
     */
    public String toJson(MessageDTO message) {
        return gson.toJson(message);
    }

    /**
     * Parse a JSON string into a MessageDTO.
     */
    public MessageDTO fromJson(String json) {
        return gson.fromJson(json, MessageDTO.class);
    }

    /**
     * Get the Gson instance for external use.
     */
    public Gson getGson() {
        return gson;
    }
}
