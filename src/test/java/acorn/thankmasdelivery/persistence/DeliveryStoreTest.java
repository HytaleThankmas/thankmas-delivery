package acorn.thankmasdelivery.persistence;

import acorn.thankmasdelivery.npc.DeliveryDialogue.Outcome;
import acorn.thankmasdelivery.component.DeliveryPointsComponent;
import com.melodic.thankmasnet.ThankmasNet;
import com.google.gson.Gson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Store tests with mocked persistence. */
class DeliveryStoreTest {
    @TempDir Path directory;
    private final UUID owner = UUID.randomUUID();
    private final UUID session = UUID.randomUUID();
    private final DeliveryDatabase database = mock(DeliveryDatabase.class);

    private DeliveryStore.Profile profile(long score) {
        return new DeliveryStore.Profile(owner, "Blitz", true, Outcome.NONE, score, null, null, null);
    }

    private DeliveryStore open(long score, int balance) {
        when(database.load(owner, "Blitz")).thenReturn(new DeliveryDatabase.Player(profile(score), balance, session));
        var store = new DeliveryStore(directory.resolve("deliveries.json"), database);
        store.loadPlayer(owner, "Blitz");
        return store;
    }

    private DeliveryStore.Run begin(DeliveryStore store) {
        store.register(new DeliveryStore.Destination("recipient", "Recipient", "default", 0, 0, 0,
            "", UUID.randomUUID(), UUID.randomUUID(), false));
        var offers = store.offers(owner, "Blitz");
        return store.begin(owner, "Blitz", offers.token(), 1, Set.of("recipient"));
    }

    @Test void completedDeliveryCommitsScoreAndSpendableBalanceOnce() {
        var store = open(100, 7);
        try {
            var run = begin(store);
            int earned = run.option().points();
            assertTrue(store.finishAtRecipient(owner, "Blitz", run.identity().assignmentId(), "recipient"));
            assertEquals(100 + earned, store.profile(owner, "Blitz").score());
            assertEquals(7 + earned, store.points(owner));
            verify(database).save(argThat(p -> p.score() == 100 + earned && p.outcome() == Outcome.COMPLETED), eq(7 + earned), eq(session));
            assertFalse(store.finishAtRecipient(owner, "Blitz", run.identity().assignmentId(), "recipient"));
            verify(database, times(1)).save(any(), anyInt(), any());
        } finally { store.close(); }
    }

    @Test void failedCommitKeepsTheActiveDeliveryAndBothBalances() {
        var store = open(100, 7);
        try {
            var run = begin(store);
            doThrow(new IllegalStateException("database unavailable")).when(database).save(any(), anyInt(), any());
            assertThrows(IllegalStateException.class,
                () -> store.finishAtRecipient(owner, "Blitz", run.identity().assignmentId(), "recipient"));
            assertEquals(100, store.profile(owner, "Blitz").score());
            assertEquals(7, store.points(owner));
            assertEquals(run, store.profile(owner, "Blitz").active());
        } finally { store.close(); }
    }

    @Test void joinReloadsSharedProgressAndPreservesSpentZeroBalance() {
        var store = open(100, 7);
        try {
            begin(store);
            when(database.load(owner, "Blitz")).thenReturn(new DeliveryDatabase.Player(profile(150), 0, UUID.randomUUID()));
            store.loadPlayer(owner, "Blitz");
            assertEquals(150, store.profile(owner, "Blitz").score());
            assertEquals(0, store.points(owner));
            assertNull(store.profile(owner, "Blitz").active());
        } finally { store.close(); }
    }

    @Test void cappedBalanceDoesNotOverflowOnCompletion() {
        var store = open(100, Integer.MAX_VALUE);
        try {
            var run = begin(store);
            store.finishAtRecipient(owner, "Blitz", run.identity().assignmentId(), "recipient");
            assertEquals(Integer.MAX_VALUE, store.points(owner));
        } finally { store.close(); }
    }

    @Test void pointMutationsPersistAndClonedComponentsShareTheLoadedBalance() {
        var store = open(100, 7);
        try (var staticNet = mockStatic(ThankmasNet.class)) {
            var net = mock(ThankmasNet.class);
            when(net.trackWrite(any(), any())).thenAnswer(call -> call.getArgument(1));
            staticNet.when(ThankmasNet::get).thenReturn(net);
            var component = new DeliveryPointsComponent(store, owner);
            var cloned = component.clone();
            assertTrue(component.removePoints(7));
            assertFalse(component.removePoints(1));
            assertEquals(0, cloned.getPoints());
            store.submit(() -> null).join();
            assertTrue(cloned.addPoints(5));
            assertEquals(5, component.getPoints());
            store.submit(() -> null).join();
            component.setPoints(-1);
            store.submit(() -> null).join();
            assertEquals(0, store.points(owner));
            verify(database, times(2)).save(argThat(p -> p.score() == 100), eq(0), eq(session));
            verify(database).save(any(), eq(5), eq(session));
            verify(net, times(3)).trackWrite(eq(owner), any());
        } finally { store.close(); }
    }

    @Test void finalFlushRetriesFailedBackgroundPointWrites() {
        var store = open(100, 7);
        try (var staticNet = mockStatic(ThankmasNet.class)) {
            var net = mock(ThankmasNet.class);
            when(net.trackWrite(any(), any())).thenAnswer(call -> call.getArgument(1));
            staticNet.when(ThankmasNet::get).thenReturn(net);
            doThrow(new IllegalStateException("database unavailable")).when(database).save(any(), anyInt(), any());
            new DeliveryPointsComponent(store, owner).addPoints(5);
            store.submit(() -> null).join();
            doNothing().when(database).save(any(), anyInt(), any());
            store.submit(() -> { store.flushPlayer(owner); return null; }).join();
            verify(database, times(2)).save(any(), eq(12), eq(session));
        } finally { store.close(); }
    }

    @Test void oldSnapshotAndJournalScoresAreIgnoredWhileRecipientsRemain() throws Exception {
        Path file = directory.resolve("deliveries.json");
        var recipient = new DeliveryStore.Destination("recipient", "Recipient", "default", 0, 0, 0,
            "", UUID.randomUUID(), UUID.randomUUID(), false);
        Files.writeString(file, new Gson().toJson(Map.of("version", 1, "revision", 0,
            "players", Map.of(owner, profile(123)), "recipients", Map.of("recipient", recipient))));
        Files.writeString(file.resolveSibling("deliveries.json.journal"), new Gson().toJson(Map.of(
            "revision", 1, "players", Map.of(owner, profile(456)), "recipients", Map.of(),
            "removedRecipients", Set.of())) + "\n");
        var store = new DeliveryStore(file, database);
        try {
            verifyNoInteractions(database);
            var fresh = new DeliveryStore.Profile(owner, "Blitz", false, Outcome.NONE, 0, null, null, null);
            when(database.load(owner, "Blitz")).thenReturn(new DeliveryDatabase.Player(fresh, 0, session));
            store.loadPlayer(owner, "Blitz");
            assertEquals(0, store.profile(owner, "Blitz").score());
            assertEquals(0, store.points(owner));
            assertFalse(store.profile(owner, "Blitz").talked());
            assertEquals(recipient, store.recipient("recipient"));
            assertFalse(Files.readString(file).contains(owner.toString()));
            assertFalse(Files.readString(file.resolveSibling("deliveries.json.bak")).contains(owner.toString()));
        } finally { store.close(); }
    }
}
