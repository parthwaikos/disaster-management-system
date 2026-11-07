package com.disastermesh.meshapp.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

/**
 * Room entity representing an emergency report message.
 * Maps directly to the shared JSON contract (MessageDTO fields).
 *
 * The `timestamp` field is used for LWW (Last-Writer-Wins) merge logic:
 * when two versions of the same message (same `id`) arrive,
 * the one with the higher timestamp wins.
 */
@Entity(tableName = "messages")
public class MessageEntity {

    @PrimaryKey
    @NonNull
    public String id;

    /** "NEED" or "RESOURCE" */
    public String type;

    /** 1-5 urgency level */
    public int urgency;

    /** Free-text emergency description */
    public String description;

    /** GPS latitude */
    public double latitude;

    /** GPS longitude */
    public double longitude;

    /**
     * Millisecond epoch timestamp of when the report was created/last updated.
     * Used for LWW merge — higher timestamp wins.
     */
    public long timestamp;

    /** Device ID of the originating device */
    public String originDeviceId;

    /** "OPEN" or "RESOLVED" */
    public String status;

    /**
     * Whether this message was created locally on this device
     * (true) or received from a peer (false).
     */
    public boolean isLocal;

    public MessageEntity() {}

    @Ignore
    public MessageEntity(@NonNull String id, String type, int urgency, String description,
                         double latitude, double longitude, long timestamp,
                         String originDeviceId, String status, boolean isLocal) {
        this.id = id;
        this.type = type;
        this.urgency = urgency;
        this.description = description;
        this.latitude = latitude;
        this.longitude = longitude;
        this.timestamp = timestamp;
        this.originDeviceId = originDeviceId;
        this.status = status;
        this.isLocal = isLocal;
    }
}
