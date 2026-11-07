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
 * CloudSync — Person 1's Retrofit sync client.
 * Connects to Person 3's backend API (POST /api/sync).
 * Operates on Person 2's Message model.
 */
public class CloudSync {

    private static final String TAG = "CloudSync";

    /**
     * Default base URL pointing to the laptop's LAN IP.
     * Trailing slash is required by Retrofit for relative endpoint paths.
     */
    private static String BASE_URL = "http://192.168.1.8:3000/";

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
        this(BASE_URL);
    }

    public CloudSync(String baseUrl) {
        BASE_URL = baseUrl;
        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(BASE_URL)
                .addConverterFactory(GsonConverterFactory.create())
                .build();
        api = retrofit.create(MeshApi.class);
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
                    SyncResponse res = response.body();
                    String msg = "Server: " + response.code() + " (success=" + res.success + ", count=" + res.count + ")";
                    Log.d(TAG, msg);
                    onResult.onResult(msg);
                } else {
                    String err = "Server error: HTTP " + response.code();
                    Log.e(TAG, err);
                    onResult.onResult(err);
                }
            }

            @Override
            public void onFailure(Call<SyncResponse> call, Throwable t) {
                String err = "Sync failed: " + t.getMessage();
                Log.e(TAG, err, t);
                onResult.onResult(err);
            }
        });
    }

    public static String getBaseUrl() {
        return BASE_URL;
    }
}
