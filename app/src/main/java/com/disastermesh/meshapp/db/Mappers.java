package com.disastermesh.meshapp.db;

import com.disastermesh.meshapp.Message;

/**
 * Conversions between the canonical network model ({@link Message}) and the
 * Room entity. The nine contract fields are copied one by one so a field can
 * never be silently dropped; {@code isLocal} is carried explicitly because it
 * has no counterpart on the wire.
 */
public final class Mappers {

    private Mappers() {
    }

    public static MessageEntity toEntity(Message message, boolean isLocal) {
        return new MessageEntity(
                message.getId(),
                message.getType(),
                message.getUrgency(),
                message.getDescription(),
                message.getLatitude(),
                message.getLongitude(),
                message.getTimestamp(),
                message.getOriginDeviceId(),
                message.getStatus(),
                isLocal
        );
    }

    /**
     * Builds the entity for an update of an existing row, keeping the stored
     * local/received metadata. An incoming relayed report must never turn a
     * locally created row into a received one (or the other way round).
     */
    public static MessageEntity toEntity(Message message, MessageEntity existing) {
        return toEntity(message, existing != null && existing.isLocal);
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
