
package com.disastermesh.meshapp;

import android.content.Context;

import androidx.room.Room;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.disastermesh.meshapp.db.MessageDatabase;
import com.disastermesh.meshapp.db.MessageEntity;
import com.disastermesh.meshapp.db.MessageRepository;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class MessageRepositoryTest {

    private MessageDatabase database;
    private MessageRepository repository;
    private MessageStore store;

    @Before
    public void setUp() {

        Context context = InstrumentationRegistry
                .getInstrumentation()
                .getTargetContext();

        database = Room.inMemoryDatabaseBuilder(
                context,
                MessageDatabase.class
        ).allowMainThreadQueries().build();

        store = new MessageStore();

        repository = new MessageRepository(database, store);
    }

    @After
    public void tearDown() {

        if (repository != null) {
            repository.shutdown();
        }

        if (database != null) {
            database.close();
        }
    }

    // Create a sample emergency report.
    private Message createMessage(String id) {

        return new Message(
                id,
                "MEDICAL",
                5,
                "Emergency assistance required",
                18.5204,
                73.8567,
                System.currentTimeMillis(),
                "device1",
                "OPEN"
        );
    }

    // Save a locally created report.
    private Message saveCreated(Message message) throws Exception {

        CountDownLatch latch = new CountDownLatch(1);

        AtomicReference<Message> result = new AtomicReference<>();
        AtomicReference<Exception> error = new AtomicReference<>();

        repository.saveCreatedReport(
                message,
                new MessageRepository.SaveCallback() {

                    @Override
                    public void onSaved(
                            Message saved,
                            MessageRepository.SaveOutcome outcome
                    ) {
                        result.set(saved);
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception e) {
                        error.set(e);
                        latch.countDown();
                    }
                }
        );

        assertTrue(
                "Save operation timed out",
                latch.await(5, TimeUnit.SECONDS)
        );

        if (error.get() != null) {
            throw error.get();
        }

        return result.get();
    }

    // Save a report received from another phone.
    private Message saveIncoming(Message message) throws Exception {

        CountDownLatch latch = new CountDownLatch(1);

        AtomicReference<Message> result = new AtomicReference<>();
        AtomicReference<Exception> error = new AtomicReference<>();

        repository.saveIncomingReport(
                message,
                new MessageRepository.SaveCallback() {

                    @Override
                    public void onSaved(
                            Message saved,
                            MessageRepository.SaveOutcome outcome
                    ) {
                        result.set(saved);
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception e) {
                        error.set(e);
                        latch.countDown();
                    }
                }
        );

        assertTrue(
                "Incoming save operation timed out",
                latch.await(5, TimeUnit.SECONDS)
        );

        if (error.get() != null) {
            throw error.get();
        }

        return result.get();
    }

    // Test 1: Locally created report is saved.
    @Test
    public void createdReportIsSaved() throws Exception {

        Message message = createMessage("R1");

        Message saved = saveCreated(message);

        assertEquals(message, saved);

        assertNotNull(
                database.messageDao().getById("R1")
        );
    }

    // Test 2: Incoming report is saved.
    @Test
    public void incomingReportIsSaved() throws Exception {

        Message incoming = createMessage("R2");

        Message saved = saveIncoming(incoming);

        assertEquals(incoming, saved);

        assertNotNull(
                database.messageDao().getById("R2")
        );
    }

    // Test 3: Duplicate report does not create another row.
    @Test
    public void duplicateCreatedReportDoesNotCreateAnotherRow()
            throws Exception {

        Message message = createMessage("R3");

        saveCreated(message);
        saveCreated(message);

        assertEquals(
                1,
                database.messageDao().getAll().size()
        );
    }

    // Test 4: Multiple reports can be stored.
    @Test
    public void multipleReportsAreStored() throws Exception {

        saveCreated(createMessage("R4"));
        saveCreated(createMessage("R5"));

        assertEquals(
                2,
                database.messageDao().getAll().size()
        );
    }

    // Test 5: Older incoming report cannot overwrite a newer report.
    @Test
    public void staleIncomingReportDoesNotOverwriteNewerReport()
            throws Exception {

        Message newer = new Message(
                "R6",
                "MEDICAL",
                5,
                "Newer report",
                18.5204,
                73.8567,
                2000L,
                "device1",
                "OPEN"
        );

        Message older = new Message(
                "R6",
                "MEDICAL",
                3,
                "Older report",
                18.5204,
                73.8567,
                1000L,
                "device1",
                "OPEN"
        );

        saveCreated(newer);

        Message result = saveIncoming(older);

        assertEquals(newer, result);

        assertEquals(
                "Newer report",
                database.messageDao().getById("R6").description
        );
    }

    // Helper for saving through a separate repository.
    private void saveCreatedUsingRepository(
            MessageRepository targetRepository,
            Message message
    ) throws Exception {

        CountDownLatch latch = new CountDownLatch(1);

        AtomicReference<Exception> error = new AtomicReference<>();

        targetRepository.saveCreatedReport(
                message,
                new MessageRepository.SaveCallback() {

                    @Override
                    public void onSaved(
                            Message saved,
                            MessageRepository.SaveOutcome outcome
                    ) {
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception e) {
                        error.set(e);
                        latch.countDown();
                    }
                }
        );

        assertTrue(
                "Save operation timed out",
                latch.await(5, TimeUnit.SECONDS)
        );

        if (error.get() != null) {
            throw error.get();
        }
    }

    // Test 6: Report survives database closing and reopening.
    @Test
    public void reportSurvivesDatabaseReopening() throws Exception {

        Context context = InstrumentationRegistry
                .getInstrumentation()
                .getTargetContext();

        String databaseName = "repository_persistence_test.db";

        // Remove any previous test database.
        context.deleteDatabase(databaseName);

        MessageDatabase firstDatabase = Room.databaseBuilder(
                context,
                MessageDatabase.class,
                databaseName
        ).allowMainThreadQueries().build();

        MessageRepository firstRepository =
                new MessageRepository(
                        firstDatabase,
                        new MessageStore()
                );

        Message original = createMessage("PERSIST-001");

        try {

            // Save report to the file-backed database.
            saveCreatedUsingRepository(
                    firstRepository,
                    original
            );

        } finally {

            firstRepository.shutdown();
            firstDatabase.close();
        }

        // Reopen the same database file.
        MessageDatabase reopenedDatabase = Room.databaseBuilder(
                context,
                MessageDatabase.class,
                databaseName
        ).allowMainThreadQueries().build();

        try {

            MessageEntity stored = reopenedDatabase
                    .messageDao()
                    .getById("PERSIST-001");

            assertNotNull(
                    "Report should survive database reopening",
                    stored
            );

            assertEquals(original.getId(), stored.id);
            assertEquals(original.getType(), stored.type);
            assertEquals(original.getDescription(), stored.description);
            assertEquals(original.getUrgency(), stored.urgency);
            assertEquals(original.getLatitude(), stored.latitude, 0.000001);
            assertEquals(original.getLongitude(), stored.longitude, 0.000001);
            assertEquals(original.getTimestamp(), stored.timestamp);
            assertEquals(original.getOriginDeviceId(), stored.originDeviceId);
            assertEquals(original.getStatus(), stored.status);

        } finally {

            reopenedDatabase.close();

            // Remove temporary database after testing.
            context.deleteDatabase(databaseName);
        }
    }
}
