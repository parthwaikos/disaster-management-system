package com.disastermesh.meshapp.db;

import android.os.Handler;
import android.os.Looper;

import com.disastermesh.meshapp.Message;
import com.disastermesh.meshapp.MessageStore;
import com.disastermesh.meshapp.SendQueue;
import com.disastermesh.meshapp.SyncDiff;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The single report repository. Room is the only source of truth: every write
 * goes through {@link MessageStore#merge} and is persisted immediately, and
 * every read comes from the DAO, so no in-memory copy can drift from the phone's
 * stored reports.
 *
 * <p>All database work runs on a background executor; callbacks are delivered on
 * the main thread.
 */
public class MessageRepository {

    /** Immutable view of the stored reports, newest-priority order. */
    public static final class Snapshot {
        private final List<Message> all;
        private final List<Message> local;
        private final List<Message> received;

        Snapshot(List<Message> all, List<Message> local, List<Message> received) {
            this.all = all;
            this.local = local;
            this.received = received;
        }

        public List<Message> getAll() {
            return all;
        }

        public List<Message> getLocal() {
            return local;
        }

        public List<Message> getReceived() {
            return received;
        }

        public int size() {
            return all.size();
        }
    }

    public interface SnapshotCallback {
        void onSnapshot(Snapshot snapshot);

        void onError(Exception error);
    }

    public interface IdsCallback {
        void onIds(Set<String> ids);

        void onError(Exception error);
    }

    /**
     * Result of an IDS comparison: the ids this phone needs, the ids the peer
     * lacks, and the stored reports in send order.
     */
    public interface DiffCallback {
        void onDiff(Set<String> missing, Set<String> outgoing, List<Message> messages);

        void onError(Exception error);
    }

    public interface SaveCallback {
        void onSaved(Message winner, boolean changed);

        void onError(Exception error);
    }

    private final MessageDao messageDao;
    private final ExecutorService executor;
    private final Handler mainHandler;

    private volatile boolean shutdown = false;

    public MessageRepository(AppDatabase database) {
        this.messageDao = database.messageDao();
        this.executor = Executors.newSingleThreadExecutor();
        this.mainHandler = new Handler(Looper.getMainLooper());
    }

    /** Reads every stored report, split into local and received. */
    public void loadAll(SnapshotCallback callback) {
        if (shutdown) {
            return;
        }

        executor.execute(() -> {
            try {
                Snapshot snapshot = readSnapshot();
                mainHandler.post(() -> callback.onSnapshot(snapshot));
            } catch (Exception error) {
                mainHandler.post(() -> callback.onError(error));
            }
        });
    }

    /** Reads the stored ids in send order. */
    public void getAllIdsPrioritized(IdsCallback callback) {
        if (shutdown) {
            return;
        }

        executor.execute(() -> {
            try {
                Set<String> ids = new HashSet<>(readSnapshotIds());
                mainHandler.post(() -> callback.onIds(ids));
            } catch (Exception error) {
                mainHandler.post(() -> callback.onError(error));
            }
        });
    }

    /**
     * Compares the peer's advertised ids with the stored ids using
     * {@link SyncDiff}, returning the reports to request and the reports to send.
     */
    public void computeDiff(Set<String> peerIds, DiffCallback callback) {
        if (shutdown) {
            return;
        }

        Set<String> safePeerIds = peerIds == null ? new HashSet<>() : new HashSet<>(peerIds);

        executor.execute(() -> {
            try {
                Snapshot snapshot = readSnapshot();
                Set<String> myIds = new HashSet<>();
                for (Message message : snapshot.getAll()) {
                    myIds.add(message.getId());
                }

                Set<String> missing = SyncDiff.computeMissing(myIds, safePeerIds);
                Set<String> outgoing = SyncDiff.computeOutgoing(myIds, safePeerIds);
                List<Message> messages = snapshot.getAll();

                mainHandler.post(() -> callback.onDiff(missing, outgoing, messages));
            } catch (Exception error) {
                mainHandler.post(() -> callback.onError(error));
            }
        });
    }

    /**
     * Merges one report into the database and persists the winning version.
     *
     * @param incoming the report to store; its id must be non-blank
     * @param isLocal  true only when this phone created the report; ignored when
     *                 the row already exists because the stored metadata wins
     */
    public void saveWithMerge(Message incoming, boolean isLocal, SaveCallback callback) {
        if (incoming == null || incoming.getId() == null || incoming.getId().trim().isEmpty()) {
            mainHandler.post(() -> callback.onError(
                    new IllegalArgumentException("Report id must not be blank")
            ));
            return;
        }

        if (shutdown) {
            return;
        }

        executor.execute(() -> {
            try {
                MessageEntity existingEntity = messageDao.getById(incoming.getId());
                Message existing = existingEntity == null
                        ? null
                        : Mappers.toMessage(existingEntity);

                Message winner = MessageStore.merge(existing, incoming);
                boolean changed = existing == null || !winner.equals(existing);

                if (changed) {
                    MessageEntity entity = Mappers.toEntity(winner, existingEntity);
                    if (existingEntity == null) {
                        if (messageDao.insertIgnore(entity) == -1L) {
                            messageDao.update(entity);
                        }
                    } else {
                        messageDao.update(entity);
                    }
                }

                mainHandler.post(() -> callback.onSaved(winner, changed));
            } catch (Exception error) {
                mainHandler.post(() -> callback.onError(error));
            }
        });
    }

    public void shutdown() {
        shutdown = true;
        executor.shutdown();
    }

    private Snapshot readSnapshot() {
        List<MessageEntity> entities = messageDao.getAll();

        List<Message> all = new ArrayList<>(entities.size());
        List<Message> local = new ArrayList<>();
        List<Message> received = new ArrayList<>();

        for (MessageEntity entity : entities) {
            Message message = Mappers.toMessage(entity);
            all.add(message);
            if (entity.isLocal) {
                local.add(message);
            } else {
                received.add(message);
            }
        }

        return new Snapshot(
                SendQueue.ordered(all),
                SendQueue.ordered(local),
                SendQueue.ordered(received)
        );
    }

    private List<String> readSnapshotIds() {
        return messageDao.getAllIdsPrioritized();
    }
}
