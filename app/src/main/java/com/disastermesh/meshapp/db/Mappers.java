
package com.disastermesh.meshapp.db;

import com.disastermesh.meshapp.Message;

import java.util.Objects;

public final class Mappers {

    private Mappers() {
    }

    public static MessageEntity toEntity(Message message) {

        Objects.requireNonNull(
                message,
                "Message cannot be null"
        );

        if (message.getId() == null
                || message.getId().trim().isEmpty()) {

            throw new IllegalArgumentException(
                    "Message ID cannot be null or blank"
            );
        }

        return new MessageEntity(
                message.getId(),
                message.getType(),
                message.getUrgency(),
                message.getDescription(),
                message.getLatitude(),
                message.getLongitude(),
                message.getTimestamp(),
                message.getOriginDeviceId(),
                message.getStatus()
        );
    }

    public static Message toMessage(MessageEntity entity) {

        Objects.requireNonNull(
                entity,
                "MessageEntity cannot be null"
        );

        return new Message(
                entity.id,
                entity.type,
                entity.urgency,
                entity.description,
                entity.latitude,
                entity.longitude,
                entity.timestamp,
                entity.originDeviceId,
                entity.status
        );
    }
}
