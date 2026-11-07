package com.disastermesh.meshapp.db;

import android.content.Context;

import com.disastermesh.meshapp.CloudSync;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * MessageRepository — high-level API for message storage with LWW merge.
 *
 * Wraps the Room database and provides:
 * - LWW (Last-Writer-Wins) merge on insert: if a message with the same ID
 *   already exists, only update it if the incoming timestamp is higher.
 * - Conversion between MessageEntity (Room) and MessageDTO (network/sync).
 * - Sync diff computation for the multi-hop protocol.
 */
public class MessageRepository {

    private final MessageDao dao;

    public MessageRepository(Context context) {
        this.dao = AppDatabase.getInstance(context).messageDao();
    }

    // ========== LWW MERGE ==========

    /**
     * Save a message with LWW merge logic.
     * If the message ID already exists, only update if the new timestamp is higher.
     *
     * @param dto     The message to save.
     * @param isLocal Whether this message was created locally on this device.
     * @return true if the message was inserted or updated, false if it was a stale duplicate.
     */
    public boolean saveWithMerge(CloudSync.MessageDTO dto, boolean isLocal) {
        MessageEntity existing = dao.getById(dto.id);

        if (existing == null) {
            // New message — insert
            MessageEntity entity = dtoToEntity(dto, isLocal);
            dao.insert(entity);
            return true;
        } else if (dto.timestamp > existing.timestamp) {
            // LWW: incoming is newer — update
            MessageEntity updated = dtoToEntity(dto, existing.isLocal);
            dao.update(updated);
            return true;
        } else {
            // Stale or duplicate — ignore
            return false;
        }
    }

    // ========== QUERIES ==========

    /** Get all messages as DTOs, newest first. */
    public List<CloudSync.MessageDTO> getAll() {
        return entitiesToDtos(dao.getAll());
    }

    /** Get all messages prioritized by urgency (5 -> 1) then newest first (Section J hardening). */
    public List<CloudSync.MessageDTO> getAllPrioritized() {
        return entitiesToDtos(dao.getAllPrioritized());
    }

    /** Get all message IDs prioritized by urgency. */
    public List<String> getAllIdsPrioritized() {
        return dao.getAllIdsPrioritized();
    }

    /** Get only locally created messages as DTOs. */
    public List<CloudSync.MessageDTO> getLocalMessages() {
        return entitiesToDtos(dao.getLocalMessages());
    }

    /** Get only received (non-local) messages as DTOs. */
    public List<CloudSync.MessageDTO> getReceivedMessages() {
        return entitiesToDtos(dao.getReceivedMessages());
    }

    /** Get a single message by ID. */
    public CloudSync.MessageDTO getById(String id) {
        MessageEntity entity = dao.getById(id);
        return entity != null ? entityToDto(entity) : null;
    }

    /** Check if a message with the given ID exists. */
    public boolean exists(String id) {
        return dao.getById(id) != null;
    }

    /** Get all known message IDs (for sync protocol). */
    public Set<String> getAllIds() {
        return new HashSet<>(dao.getAllIds());
    }

    /** Get counts. */
    public int getLocalCount() {
        return dao.getLocalCount();
    }

    public int getReceivedCount() {
        return dao.getReceivedCount();
    }

    public int getTotalCount() {
        return dao.getCount();
    }

    /** Delete all messages. */
    public void deleteAll() {
        dao.deleteAll();
    }

    // ========== SYNC DIFF ==========

    /**
     * Compute which of their IDs we are missing (we need to request these).
     *
     * @param theirIds The set of message IDs advertised by the remote device.
     * @return List of IDs present in theirIds but not in our database.
     */
    public List<String> computeMissing(Set<String> theirIds) {
        Set<String> ourIds = getAllIds();
        List<String> missing = new ArrayList<>();
        for (String id : theirIds) {
            if (!ourIds.contains(id)) {
                missing.add(id);
            }
        }
        return missing;
    }

    /**
     * Compute which of our IDs they are missing (we should offer these).
     *
     * @param theirIds The set of message IDs advertised by the remote device.
     * @return List of IDs present in our database but not in theirIds.
     */
    public List<String> computeOutgoing(Set<String> theirIds) {
        Set<String> ourIds = getAllIds();
        List<String> outgoing = new ArrayList<>();
        for (String id : ourIds) {
            if (!theirIds.contains(id)) {
                outgoing.add(id);
            }
        }
        return outgoing;
    }

    // ========== CONVERSION ==========

    private MessageEntity dtoToEntity(CloudSync.MessageDTO dto, boolean isLocal) {
        return new MessageEntity(
                dto.id, dto.type, dto.urgency, dto.description,
                dto.latitude, dto.longitude, dto.timestamp,
                dto.originDeviceId, dto.status, isLocal
        );
    }

    private CloudSync.MessageDTO entityToDto(MessageEntity entity) {
        return new CloudSync.MessageDTO(
                entity.id, entity.type, entity.urgency, entity.description,
                entity.latitude, entity.longitude, entity.timestamp,
                entity.originDeviceId, entity.status
        );
    }

    private List<CloudSync.MessageDTO> entitiesToDtos(List<MessageEntity> entities) {
        List<CloudSync.MessageDTO> dtos = new ArrayList<>();
        for (MessageEntity entity : entities) {
            dtos.add(entityToDto(entity));
        }
        return dtos;
    }
}
