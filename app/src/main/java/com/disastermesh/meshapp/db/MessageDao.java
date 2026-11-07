
package com.disastermesh.meshapp.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

@Dao
public interface MessageDao {

    @Query("SELECT * FROM messages ORDER BY timestamp DESC")
    List<MessageEntity> getAll();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(MessageEntity entity);
}
