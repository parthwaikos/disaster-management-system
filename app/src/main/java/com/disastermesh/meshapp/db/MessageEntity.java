
package com.disastermesh.meshapp.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "messages")
public class MessageEntity {

    @NonNull
    @PrimaryKey
    public String id;

    public String type;
    public int urgency;
    public String description;
    public double latitude;
    public double longitude;
    public long timestamp;
    public String originDeviceId;
    public String status;

    public MessageEntity(
            @NonNull String id,
            String type,
            int urgency,
            String description,
            double latitude,
            double longitude,
            long timestamp,
            String originDeviceId,
            String status
    ) {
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
