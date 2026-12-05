package com.disastermesh.meshapp;

import android.util.Log;

import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.POST;

public class CloudSync {

    private static final String TAG = "CloudSync";

    public static final String DEFAULT_BASE_URL = "http://10.20.10.195:3000/";

    private static volatile String configuredBaseUrl = DEFAULT_BASE_URL;

    private final MeshApi api;

    public interface ResultListener {
        void onResult(boolean success, String message);
    }

    public static class SyncRequest {
        public List<Message> messages;

        public SyncRequest(List<Message> messages) {
            this.messages = messages;
        }
    }

    public static class SyncResponse {
        public boolean success;
        public Integer count;
        public Integer upserted;
    }

    public static class HealthResponse {
        public boolean success;
        public String status;
        public String store;
        public Integer storedMessages;
        public String time;
    }

    public interface MeshApi {
        @POST("api/sync")
        Call<SyncResponse> sync(@Body SyncRequest body);

        @GET("api/health")
        Call<HealthResponse> health();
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

    public static void setBaseUrl(String baseUrl) {
        configuredBaseUrl = normalizeBaseUrl(baseUrl);
    }

    public static String getBaseUrl() {
        return configuredBaseUrl;
    }

    public void upload(List<Message> messages, ResultListener onResult) {
        if (messages == null || messages.isEmpty()) {
            onResult.onResult(true, "No messages to sync.");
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
                    onResult.onResult(result.success, message);
                } else if (response.isSuccessful()) {
                    String message = "Server returned an empty response.";
                    Log.e(TAG, message);
                    onResult.onResult(false, message);
                } else {
                    String message = "Server error: HTTP " + response.code()
                            + ". Reports kept locally; retry when online.";
                    Log.e(TAG, message);
                    onResult.onResult(false, message);
                }
            }

            @Override
            public void onFailure(Call<SyncResponse> call, Throwable t) {
                String message = "Sync failed: " + t.getMessage()
                        + ". Reports kept locally; retry when online.";
                Log.e(TAG, message, t);
                onResult.onResult(false, message);
            }
        });
    }

    public void testConnection(ResultListener onResult) {
        api.health().enqueue(new Callback<HealthResponse>() {
            @Override
            public void onResponse(Call<HealthResponse> call, Response<HealthResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    HealthResponse h = response.body();
                    String message = "Connected. Store=" + h.store
                            + ", reports on server=" + h.storedMessages;
                    onResult.onResult(true, message);
                } else {
                    onResult.onResult(false, "HTTP " + response.code() + " from controller.");
                }
            }

            @Override
            public void onFailure(Call<HealthResponse> call, Throwable t) {
                onResult.onResult(false, "Cannot reach controller: " + t.getMessage());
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
