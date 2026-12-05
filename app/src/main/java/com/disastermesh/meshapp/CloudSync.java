package com.disastermesh.meshapp;

import android.util.Log;

import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import retrofit2.http.Body;
import retrofit2.http.POST;

/**
 * CloudSync — Person 1's Retrofit sync client, verified against Person 3's
 * Express backend contract:
 *
 * <ul>
 *   <li>{@code POST /api/sync} with {@code {"messages": [ ...nine fields... ]}}</li>
 *   <li>response {@code {"success": true, "count": n, "upserted": n}}</li>
 *   <li>invalid input returns HTTP 400 with {@code success: false}</li>
 * </ul>
 *
 * <p>The base URL is configurable: a physical phone must reach the laptop's LAN
 * address, never {@code localhost}. Call {@link #setBaseUrl} before creating the
 * client (or pass it to the constructor).
 */
public class CloudSync {

    private static final String TAG = "CloudSync";

    /**
     * Default base URL: the demo laptop's LAN IP (10.20.10.195 at build time).
     * Trailing slash is required. A phone can never use {@code localhost} here.
     */
    public static final String DEFAULT_BASE_URL = "http://10.20.10.195:3000/";

    private static volatile String configuredBaseUrl = DEFAULT_BASE_URL;

    private final MeshApi api;

    public interface ResultListener {
        void onResult(String message);
    }

    public static class SyncRequest {
        public List<Message> messages;

        public SyncRequest(List<Message> messages) {
            this.messages = messages;
        }
    }

    /** Matches the backend's POST /api/sync response. */
    public static class SyncResponse {
        public boolean success;
        public Integer count;
        public Integer upserted;
    }

    public interface MeshApi {
        @POST("api/sync")
        Call<SyncResponse> sync(@Body SyncRequest body);
    }

    public CloudSync() {
        this(configuredBaseUrl);
    }

    public CloudSync(String baseUrl) {
        String normalized = normalizeBaseUrl(baseUrl);
        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(normalized)
                .addConverterFactory(GsonConverterFactory.create())
                .build();
        api = retrofit.create(MeshApi.class);
    }

    /** Sets the server address used by subsequently created clients. */
    public static void setBaseUrl(String baseUrl) {
        configuredBaseUrl = normalizeBaseUrl(baseUrl);
    }

    public static String getBaseUrl() {
        return configuredBaseUrl;
    }

    public void upload(List<Message> messages, ResultListener onResult) {
        if (messages == null || messages.isEmpty()) {
            onResult.onResult("No messages to sync.");
            return;
        }

        api.sync(new SyncRequest(messages)).enqueue(new Callback<SyncResponse>() {
            @Override
            public void onResponse(Call<SyncResponse> call, Response<SyncResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    SyncResponse result = response.body();
                    String message = "Server: " + response.code()
                            + " (success=" + result.success
                            + ", count=" + result.count
                            + ", upserted=" + result.upserted + ")";
                    Log.d(TAG, message);
                    onResult.onResult(message);
                } else if (response.isSuccessful()) {
                    String message = "Server returned an empty response.";
                    Log.e(TAG, message);
                    onResult.onResult(message);
                } else {
                    // Local reports are never deleted because an upload failed
                    String message = "Server error: HTTP " + response.code()
                            + ". Reports kept locally; retry when online.";
                    Log.e(TAG, message);
                    onResult.onResult(message);
                }
            }

            @Override
            public void onFailure(Call<SyncResponse> call, Throwable t) {
                String message = "Sync failed: " + t.getMessage()
                        + ". Reports kept locally; retry when online.";
                Log.e(TAG, message, t);
                onResult.onResult(message);
            }
        });
    }

    private static String normalizeBaseUrl(String baseUrl) {
        String value = (baseUrl == null || baseUrl.trim().isEmpty())
                ? DEFAULT_BASE_URL
                : baseUrl.trim();
        return value.endsWith("/") ? value : value + "/";
    }
}
