package com.disastermesh.meshapp.db;

import com.disastermesh.meshapp.Message;

public final class Mappers {

    private Mappers() {
    }

    public static MessageEntity toEntity(Message message) {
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
