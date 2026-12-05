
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
import java.util.function.Consumer;

public class MessageRepository {

    // Result of a save operation
    public enum SaveOutcome {
        INSERTED,
        ALREADY_EXISTS,
        MERGED
    }

    // Callback for saving reports
    public interface SaveCallback {
        void onSaved(Message message, SaveOutcome outcome);
        void onError(Exception error);
    }

    // Callback for loading multiple reports
    public interface LoadCallback {
        void onLoaded(List<Message> messages);
        void onError(Exception error);
    }

    // Callback for retrieving one report
    public interface ReportCallback {
        void onLoaded(Message message);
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

    // Load database records into the in-memory store.
    // Must run on the repository executor.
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

    // Save a report created locally on this phone.
    // Existing IDs are not overwritten.
    public void saveCreatedReport(
            Message message,
            SaveCallback callback
    ) {
        saveCreatedReportInternal(message, callback);
    }

    private void saveCreatedReportInternal(
            Message message,
            SaveCallback callback
    ) {
        Objects.requireNonNull(callback, "Callback cannot be null");

        execute(() -> {

            ensureLoaded();

            MessageEntity entity = Mappers.toEntity(message);

            Message existing = messageStore.getById(message.getId());

            if (existing != null) {
                postSaved(callback, existing, SaveOutcome.ALREADY_EXISTS);
                return;
            }

            long result = messageDao.insertIfAbsent(entity);

            if (result == -1L) {
                MessageEntity storedEntity =
                        messageDao.getById(message.getId());

                if (storedEntity == null) {
                    throw new IllegalStateException(
                            "Report insert was ignored but no existing record was found"
                    );
                }

                Message stored = Mappers.toMessage(storedEntity);

                messageStore.mergeIncomingList(
                        Collections.singletonList(stored)
                );

                postSaved(callback, stored, SaveOutcome.ALREADY_EXISTS);
                return;
            }

            messageStore.mergeIncomingList(
                    Collections.singletonList(message)
            );

            postSaved(callback, message, SaveOutcome.INSERTED);

        }, callback::onError);
    }

    // Save a report received from another phone.
    // Existing reports are merged according to MessageStore rules.
    public void saveIncomingReport(
            Message incoming,
            SaveCallback callback
    ) {
        Objects.requireNonNull(callback, "Callback cannot be null");

        execute(() -> {

            ensureLoaded();

            Mappers.toEntity(incoming); // Validate incoming report.

            Message existing =
                    messageStore.getById(incoming.getId());

            Message winner =
                    messageStore.merge(incoming, existing);

            SaveOutcome outcome;

            if (existing == null) {

                long result = messageDao.insertIfAbsent(
                        Mappers.toEntity(winner)
                );

                if (result == -1L) {
                    MessageEntity storedEntity =
                            messageDao.getById(incoming.getId());

                    if (storedEntity == null) {
                        throw new IllegalStateException(
                                "Could not retrieve report after ignored insert"
                        );
                    }

                    Message stored = Mappers.toMessage(storedEntity);

                    winner = messageStore.merge(incoming, stored);
                    messageDao.upsert(Mappers.toEntity(winner));
                    outcome = SaveOutcome.MERGED;

                } else {
                    outcome = SaveOutcome.INSERTED;
                }

            } else if (winner.equals(existing)) {

                outcome = SaveOutcome.ALREADY_EXISTS;

            } else {

                messageDao.upsert(Mappers.toEntity(winner));
                outcome = SaveOutcome.MERGED;
            }

            // Update memory only after persistence succeeds.
            messageStore.mergeIncomingList(
                    Collections.singletonList(winner)
            );

            postSaved(callback, winner, outcome);

        }, callback::onError);
    }

    // Retrieve a report using its ID.
    public void getReportById(
            String reportId,
            ReportCallback callback
    ) {
        Objects.requireNonNull(callback, "Callback cannot be null");

        execute(() -> {

            ensureLoaded();

            if (reportId == null || reportId.trim().isEmpty()) {
                throw new IllegalArgumentException(
                        "Report ID cannot be null or blank"
                );
            }

            MessageEntity entity = messageDao.getById(reportId);

            Message message = entity == null
                    ? null
                    : Mappers.toMessage(entity);

            mainHandler.post(() -> callback.onLoaded(message));

        }, callback::onError);
    }

    // Retrieve all reports.
    public void getAllReports(LoadCallback callback) {
        Objects.requireNonNull(callback, "Callback cannot be null");

        execute(() -> {

            ensureLoaded();

            List<Message> messages = new ArrayList<>(
                    messageStore.getAll()
            );

            mainHandler.post(() ->
                    callback.onLoaded(messages)
            );

        }, callback::onError);
    }

    // Execute database operations on a background thread.
    private void execute(
            Runnable task,
            Consumer<Exception> onError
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

    private void postSaved(
            SaveCallback callback,
            Message message,
            SaveOutcome outcome
    ) {
        mainHandler.post(() ->
                callback.onSaved(message, outcome)
        );
    }

    // Stop repository background execution.
    public void shutdown() {
        shutdown = true;
        executor.shutdown();
    }
}

