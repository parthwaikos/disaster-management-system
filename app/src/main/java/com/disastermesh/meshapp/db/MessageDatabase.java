
package com.disastermesh.meshapp.db;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;

@Database(
        entities = {MessageEntity.class},
        version = 1,
        exportSchema = false
)
public abstract class MessageDatabase extends RoomDatabase {

    public abstract MessageDao messageDao();

    public static MessageDatabase create(Context context) {
        return Room.databaseBuilder(
                context.getApplicationContext(),
                MessageDatabase.class,
                "mesh.db"
        ).build();
    }
}
