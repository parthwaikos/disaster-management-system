package com.disastermesh.meshapp.db;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

/**
 * The one Room database of the integrated application.
 *
 * <p>The database file keeps its existing name ({@code mesh.db}) so reports
 * already stored by earlier builds are not orphaned, and version 2 adds the
 * {@code isLocal} column through an explicit migration instead of the previous
 * destructive fallback (which would have erased offline reports).
 */
@Database(entities = {MessageEntity.class}, version = 2, exportSchema = false)
public abstract class AppDatabase extends RoomDatabase {

    public static final String DATABASE_NAME = "mesh.db";

    private static volatile AppDatabase instance;

    public abstract MessageDao messageDao();

    public static AppDatabase getInstance(Context context) {
        if (instance == null) {
            synchronized (AppDatabase.class) {
                if (instance == null) {
                    instance = Room.databaseBuilder(
                                    context.getApplicationContext(),
                                    AppDatabase.class,
                                    DATABASE_NAME
                            )
                            .addMigrations(MIGRATION_1_2)
                            .build();
                }
            }
        }
        return instance;
    }

    static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL(
                    "ALTER TABLE messages ADD COLUMN isLocal INTEGER NOT NULL DEFAULT 0"
            );
        }
    };
}
