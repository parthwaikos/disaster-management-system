package com.disastermesh.meshapp.db;

import com.disastermesh.meshapp.Message;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MappersTest {

    private Message message() {
        return new Message(
                "id-1",
                "RESOURCE",
                4,
                "Drinking water needed",
                18.5204,
                73.8567,
                1790000000000L,
                "origin-device",
                "OPEN"
        );
    }

    @Test
    public void roundTripPreservesAllNineFields() {
        Message original = message();
        Message roundTripped = Mappers.toMessage(Mappers.toEntity(original, true));

        assertEquals(original, roundTripped);
    }

    @Test
    public void newLocalReportIsMarkedLocal() {
        assertTrue(Mappers.toEntity(message(), true).isLocal);
    }

    @Test
    public void relayedUpdateKeepsStoredLocalFlag() {
        MessageEntity storedLocalRow = Mappers.toEntity(message(), true);
        MessageEntity update = Mappers.toEntity(message(), storedLocalRow);

        assertTrue(update.isLocal);

        MessageEntity storedReceivedRow = Mappers.toEntity(message(), false);
        MessageEntity relayedUpdate = Mappers.toEntity(message(), storedReceivedRow);

        assertFalse(relayedUpdate.isLocal);
    }
}
