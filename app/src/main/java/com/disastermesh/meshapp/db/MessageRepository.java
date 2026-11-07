
package com.disastermesh.meshapp.db;

import android.os.Handler;
import android.os.Looper;

import com.disastermesh.meshapp.Message;
import com.disastermesh.meshapp.MessageStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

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

        Objects.requireNonNull(database, "Database cannot be null");
        Objects.requireNonNull(messageStore, "MessageStore cannot be null");

        this.messageDao = database.messageDao();
        this.messageStore = messageStore;
        this.executor = Executors.newSingleThreadExecutor();
        this.mainHandler = new Handler(Looper.getMainLooper());
    }

    /**
     * Loads existing database messages into the in-memory store.
     * This method must only be called from the repository executor.
     */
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

        Objects.requireNonNull(callback, "LoadCallback cannot be null");

        execute(() -> {

            ensureLoaded();

            List<Message> messages = new ArrayList<>(
                    messageStore.getAll()
            );

            mainHandler.post(() -> callback.onLoaded(messages));

        }, callback::onError);
    }

    public void mergeIncoming(
            Message incoming,
            SaveCallback callback
    ) {

        Objects.requireNonNull(callback, "SaveCallback cannot be null");

        execute(() -> {

            ensureLoaded();

            // Find the existing version of this message.
            Message existing = messageStore.getById(incoming.getId());

            // Determine the winning version without modifying the store.
            Message winner = messageStore.merge(incoming, existing);

            // Persist the winner before updating the in-memory store.
            messageDao.upsert(Mappers.toEntity(winner));

            // Update memory only after successful persistence.
            messageStore.mergeIncomingList(
                    Collections.singletonList(winner)
            );

            mainHandler.post(() -> callback.onSaved(winner));

        }, callback::onError);
    }

    /**
     * Executes database work on the single background thread.
     */
    private void execute(
            Runnable task,
            java.util.function.Consumer<Exception> onError
    ) {

        if (shutdown) {
            mainHandler.post(() ->
                    onError.accept(
                            new IllegalStateException(
                                    "MessageRepository is shut down"
                            )
                    )
            );
            return;
        }

        try {

            executor.execute(() -> {

                try {
                    task.run();

                } catch (Exception e) {
                    mainHandler.post(() -> onError.accept(e));
                }
            });

        } catch (RejectedExecutionException e) {

            mainHandler.post(() ->
                    onError.accept(
                            new IllegalStateException(
                                    "MessageRepository is no longer accepting tasks",
                                    e
                            )
                    )
            );
        }
    }

    public void shutdown() {

        shutdown = true;
        executor.shutdown();
    }
}
