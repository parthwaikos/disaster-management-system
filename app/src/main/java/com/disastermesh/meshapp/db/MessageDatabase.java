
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

    private static volatile MessageDatabase INSTANCE;

    public abstract MessageDao messageDao();

    public static MessageDatabase create(Context context) {

        if (INSTANCE == null) {

            synchronized (MessageDatabase.class) {

                if (INSTANCE == null) {

                    INSTANCE = Room.databaseBuilder(
                            context.getApplicationContext(),
                            MessageDatabase.class,
                            "mesh.db"
                    ).build();
                }
            }
        }

        return INSTANCE;
    }
}
