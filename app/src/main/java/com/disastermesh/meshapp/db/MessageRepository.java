
package com.disastermesh.meshapp.db;

import android.os.Handler;
import android.os.Looper;

import com.disastermesh.meshapp.Message;
import com.disastermesh.meshapp.MessageStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MessageRepository {

    public interface LoadCallback {
        void onLoaded(List<Message> messages);
        void onError(Exception error);
    }

    public interface SaveCallback {
        void onSaved(Message message);
        void onError(Exception error);
    }

    private final MessageDao messageDao;
    private final MessageStore messageStore;
    private final ExecutorService executor;
    private final Handler mainHandler;

    private boolean initialized = false;
    private volatile boolean shutdown = false;

    public MessageRepository(
            MessageDatabase database,
            MessageStore messageStore
    ) {
        this.messageDao = database.messageDao();
        this.messageStore = messageStore;
        this.executor = Executors.newSingleThreadExecutor();
        this.mainHandler = new Handler(Looper.getMainLooper());
    }

    private void ensureLoaded() {
        if (initialized) {
            return;
        }

        List<MessageEntity> entities = messageDao.getAll();

        for (MessageEntity entity : entities) {
            Message storedMessage = Mappers.toMessage(entity);

            messageStore.mergeIncomingList(
                    Collections.singletonList(storedMessage)
            );
        }

        initialized = true;
    }

    public void loadAll(LoadCallback callback) {
        if (shutdown) {
            return;
        }

        executor.execute(() -> {
            try {
                ensureLoaded();

                List<Message> messages = new ArrayList<>(
                        messageStore.getAll()
                );

                mainHandler.post(() -> callback.onLoaded(messages));

            } catch (Exception e) {
                mainHandler.post(() -> callback.onError(e));
            }
        });
    }

    public void mergeIncoming(
            Message incoming,
            SaveCallback callback
    ) {
        if (shutdown) {
            return;
        }

        executor.execute(() -> {
            try {
                ensureLoaded();

                messageStore.mergeIncomingList(
                        Collections.singletonList(incoming)
                );

                Message winner = messageStore.getById(incoming.getId());

                messageDao.upsert(Mappers.toEntity(winner));

                mainHandler.post(() -> callback.onSaved(winner));

            } catch (Exception e) {
                mainHandler.post(() -> callback.onError(e));
            }
        });
    }

    public void shutdown() {
        shutdown = true;
        executor.shutdown();
    }
}
