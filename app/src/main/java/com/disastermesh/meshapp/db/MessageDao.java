package com.disastermesh.meshapp.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

@Dao
public interface MessageDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insertIfAbsent(MessageEntity entity);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(MessageEntity entity);

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    MessageEntity getById(String id);

    @Query("SELECT * FROM messages ORDER BY timestamp DESC")
    List<MessageEntity> getAll();
}