
package com.disastermesh.meshapp;

import java.util.Objects;

public class Message {

    private String id;
    private String type;
    private int urgency;
    private String description;
    private double latitude;
    private double longitude;
    private long timestamp;
    private String originDeviceId;
    private String status;

    public Message() {
        // Required for Gson deserialization
    }

    public Message(
            String id,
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

    public String getId() {
        return id;
    }

    public String getType() {
        return type;
    }

    public int getUrgency() {
        return urgency;
    }

    public String getDescription() {
        return description;
    }

    public double getLatitude() {
        return latitude;
    }

    public double getLongitude() {
        return longitude;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public String getOriginDeviceId() {
        return originDeviceId;
    }

    public String getStatus() {
        return status;
    }

    @Override
    public boolean equals(Object o) {

        if (this == o) {
            return true;
        }

        if (!(o instanceof Message)) {
            return false;
        }

        Message other = (Message) o;

        return urgency == other.urgency
                && Double.compare(latitude, other.latitude) == 0
                && Double.compare(longitude, other.longitude) == 0
                && timestamp == other.timestamp
                && Objects.equals(id, other.id)
                && Objects.equals(type, other.type)
                && Objects.equals(description, other.description)
                && Objects.equals(originDeviceId, other.originDeviceId)
                && Objects.equals(status, other.status);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                id,
                type,
                urgency,
                description,
                latitude,
                longitude,
                timestamp,
                originDeviceId,
                status
        );
    }
}
