package com.disastermesh.meshapp.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

/**
 * Room DAO for message CRUD operations.
 * All queries run synchronously on the caller's thread —
 * wrap in a background thread or use Room's allowMainThreadQueries() for debugging.
 */
@Dao
public interface MessageDao {

    /** Insert a new message. Ignores if a row with the same ID already exists. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insert(MessageEntity message);

    /** Update an existing message (matched by primary key). */
    @Update
    void update(MessageEntity message);

    /** Get all messages ordered by timestamp descending (newest first). */
    @Query("SELECT * FROM messages ORDER BY timestamp DESC")
    List<MessageEntity> getAll();

    /** Get all messages ordered by urgency descending (5 down to 1), then timestamp descending (Section J hardening). */
    @Query("SELECT * FROM messages ORDER BY urgency DESC, timestamp DESC")
    List<MessageEntity> getAllPrioritized();

    /** Get all message IDs ordered by urgency descending, then timestamp descending. */
    @Query("SELECT id FROM messages ORDER BY urgency DESC, timestamp DESC")
    List<String> getAllIdsPrioritized();

    /** Get only locally created messages. */
    @Query("SELECT * FROM messages WHERE isLocal = 1 ORDER BY timestamp DESC")
    List<MessageEntity> getLocalMessages();

    /** Get only received (non-local) messages. */
    @Query("SELECT * FROM messages WHERE isLocal = 0 ORDER BY timestamp DESC")
    List<MessageEntity> getReceivedMessages();

    /** Get a single message by ID. */
    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    MessageEntity getById(String id);

    /** Get all message IDs (for sync protocol). */
    @Query("SELECT id FROM messages")
    List<String> getAllIds();

    /** Get the count of all messages. */
    @Query("SELECT COUNT(*) FROM messages")
    int getCount();

    /** Get the count of local messages. */
    @Query("SELECT COUNT(*) FROM messages WHERE isLocal = 1")
    int getLocalCount();

    /** Get the count of received messages. */
    @Query("SELECT COUNT(*) FROM messages WHERE isLocal = 0")
    int getReceivedCount();

    /** Delete a message by ID. */
    @Query("DELETE FROM messages WHERE id = :id")
    void deleteById(String id);

    /** Delete all messages. */
    @Query("DELETE FROM messages")
    void deleteAll();
}
