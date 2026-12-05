package com.disastermesh.meshapp.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

@Dao
public interface MessageDao {

    /** Orders used everywhere: urgency DESC, timestamp DESC, id ASC. */
    String ORDER = " ORDER BY urgency DESC, timestamp DESC, id ASC";

    @Query("SELECT * FROM messages")
    List<MessageEntity> getAll();

    @Query("SELECT * FROM messages" + ORDER)
    List<MessageEntity> getAllPrioritized();

    @Query("SELECT * FROM messages WHERE isLocal = 1" + ORDER)
    List<MessageEntity> getLocalMessages();

    @Query("SELECT * FROM messages WHERE isLocal = 0" + ORDER)
    List<MessageEntity> getReceivedMessages();

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    MessageEntity getById(String id);

    @Query("SELECT id FROM messages" + ORDER)
    List<String> getAllIdsPrioritized();

    @Query("SELECT id FROM messages")
    List<String> getAllIds();

    @Query("SELECT COUNT(*) FROM messages")
    int count();

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insertIgnore(MessageEntity entity);

    @Update
    int update(MessageEntity entity);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(MessageEntity entity);

    @Query("DELETE FROM messages WHERE id = :id")
    void deleteById(String id);

    @Query("DELETE FROM messages")
    void deleteAll();
}
