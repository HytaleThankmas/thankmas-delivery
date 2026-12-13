package acorn.thankmasdelivery.persistence;

import acorn.thankmasdelivery.component.DeliveryPointsComponent;
import acorn.thankmasdelivery.npc.DeliveryDialogue.Outcome;
import acorn.thankmasdelivery.service.DeliveryService;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.melodic.thankmasnet.ThankmasNet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DeliveryAccountTest {
    @TempDir Path directory;
    private final UUID owner = UUID.randomUUID();
    private final UUID session = UUID.randomUUID();
    private final DeliveryDatabase database = mock(DeliveryDatabase.class);
    private final ThankmasNet net = mock(ThankmasNet.class);
    private final PlayerRef player = connection();
    private final DeliveryStore.Profile profile =
        new DeliveryStore.Profile(owner, "Blitz", true, Outcome.NONE, 100, null, null, null);
    private final CountDownLatch entered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private MockedStatic<ThankmasNet> api;
    private DeliveryStore store;
    private DeliveryPointsComponent points;

    private PlayerRef connection() {
        PlayerRef ref = mock(PlayerRef.class);
        when(ref.getUuid()).thenReturn(owner);
        when(ref.getUsername()).thenReturn("Blitz");
        return ref;
    }

    private MockedStatic<ThankmasNet> network() {
        var mock = mockStatic(ThankmasNet.class);
        mock.when(ThankmasNet::get).thenReturn(net);
        return mock;
    }

    @BeforeEach void open() {
        when(net.trackWrite(any(), any())).thenAnswer(call -> call.getArgument(1));
        api = network();
        when(database.load(owner, "Blitz")).thenReturn(new DeliveryDatabase.Player(profile, 7, session));
        store = new DeliveryStore(directory.resolve("deliveries.json"), database);
        store.loadPlayer(owner, "Blitz", player);
        points = new DeliveryPointsComponent(store, owner);
    }

    @AfterEach void close() {
        release.countDown();
        try { store.close(); } finally { api.close(); }
    }

    private void pauseWriter() throws InterruptedException {
        entered.countDown();
        assertTrue(release.await(5, TimeUnit.SECONDS), "Writer was holding a lock needed by gameplay");
    }

    private void pauseSave() {
        doAnswer(call -> { pauseWriter(); return null; }).when(database).save(any(), anyInt(), eq(session));
    }

    private boolean spend(CyclicBarrier start, DeliveryPointsComponent component) throws Exception {
        try (var ignored = network()) {
            start.await(5, TimeUnit.SECONDS);
            return component.removePoints(7);
        }
    }

    @Test void onlyOneConcurrentSpendCanSucceedAcrossClones() throws Exception {
        var start = new CyclicBarrier(2);
        var clone = points.clone();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> spend(start, points));
            var b = pool.submit(() -> spend(start, clone));
            assertNotEquals(a.get(5, TimeUnit.SECONDS), b.get(5, TimeUnit.SECONDS));
        }
        assertEquals(0, points.getPoints());
        store.submit(() -> null).join();
        verify(database).save(profile, 0, session);
        verify(net).trackWrite(eq(owner), any());
    }

    @Test void queuedChangesShareOneWriteAndDisconnectWaitsForIt() throws Exception {
        var blocked = store.submit(() -> {
            try { pauseWriter(); } catch (InterruptedException e) { throw new AssertionError(e); }
            return null;
        });
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        assertTrue(points.removePoints(4));
        assertTrue(points.addPoints(8));
        var save = store.disconnect(player);
        assertSame(save, store.disconnect(player));
        assertFalse(save.isDone());
        assertFalse(points.removePoints(1));
        assertFalse(points.clone().addPoints(1));
        points.setPoints(1000);
        release.countDown();
        blocked.join();
        save.join();
        verify(database).save(profile, 11, session);
        verify(net).trackWrite(eq(owner), any());
        assertFalse(store.isCurrentPlayer(player));
        assertThrows(IllegalStateException.class, () -> store.points(owner));
        assertEquals(0, store.profile(owner, "Blitz").score());
    }

    @Test void worldTransferKeepsBalanceButOldLoginCannotWriteOrCloseNewOne() {
        var old = points.clone();
        store.leave(owner);
        assertTrue(old.removePoints(2));
        store.disconnect(player).join();
        var next = connection();
        UUID nextSession = UUID.randomUUID();
        when(database.load(owner, "Blitz")).thenReturn(new DeliveryDatabase.Player(profile, 55, nextSession));
        store.loadPlayer(owner, "Blitz", next);
        store.disconnect(player).join();
        old.setPoints(10);
        assertFalse(old.addPoints(1));
        assertFalse(old.clone().removePoints(1));
        assertTrue(store.isCurrentPlayer(next));
        assertEquals(55, store.points(owner));
        store.submit(() -> null).join();
        verify(database).save(profile, 5, session);
        verify(database, never()).save(any(), anyInt(), eq(nextSession));
    }

    @Test void serviceKeepsWorldTransfersSeparateFromDisconnectEvenWithoutAnEntity() throws Exception {
        var service = new DeliveryService(null, null, null, null, null, store);
        try {
            registerRecipient();
            var offers = store.offers(owner, "Blitz");
            store.begin(owner, "Blitz", offers.token(), 1, Set.of("target"));
            service.leftWorld(player);
            assertNull(store.profile(owner, "Blitz").active());
            assertEquals(7, points.getPoints());
            service.joinedWorld(player);
            pauseSave();
            assertTrue(points.removePoints(5));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            service.disconnect(player);
            assertFalse(points.addPoints(1));
            var finalSave = store.disconnect(player);
            assertFalse(finalSave.isDone());
            verify(net).trackWrite(owner, finalSave);
            release.countDown();
            finalSave.join();
            assertEquals(0, store.profile(owner, "Blitz").score());
            verify(database).save(profile, 2, session);
        } finally {
            release.countDown();
            service.shutdown();
        }
    }

    @Test void blockedFlushDoesNotBlockGameReadsOrLoseLaterChanges() throws Exception {
        var destination = registerRecipient();
        pauseSave();
        assertTrue(points.removePoints(1));
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        assertEquals(destination, store.recipient("target"));
        assertEquals(6, points.getPoints());
        assertTrue(points.removePoints(3));
        assertEquals(3, store.points(owner));
        release.countDown();
        store.disconnect(player).join();
        var order = inOrder(database);
        order.verify(database).save(profile, 6, session);
        order.verify(database).save(profile, 3, session);
    }

    private DeliveryStore.Destination registerRecipient() {
        var dest = new DeliveryStore.Destination("target", "Target", "default", 0, 0, 0,
            "", UUID.randomUUID(), UUID.randomUUID(), false);
        store.register(dest);
        return dest;
    }

    @Test void spendingDuringCompletionPreservesTheDebitAndCreditsTheRewardOnce() throws Exception {
        var dest = registerRecipient();
        var offers = store.offers(owner, "Blitz");
        var run = store.begin(owner, "Blitz", offers.token(), 1, Set.of("target"));
        int reward = run.option().points();
        UUID assignment = run.identity().assignmentId();
        pauseSave();
        var completed = store.submit(() -> store.finishAtRecipient(owner, "Blitz", assignment, "target"));
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        assertEquals(dest, store.recipient("target"));
        assertFalse(store.finishAtRecipient(owner, "Blitz", assignment, "target"));
        assertEquals(7, points.getPoints());
        assertTrue(points.removePoints(5));
        release.countDown();
        assertTrue(completed.join());
        store.submit(() -> null).join();
        assertEquals(2 + reward, points.getPoints());
        assertEquals(100 + reward, store.profile(owner, "Blitz").score());
        verify(database).save(argThat(p -> p.score() == 100 + reward), eq(2 + reward), eq(session));
    }

    @Test void failedFinalSaveKeepsOnlyAnInactiveAccountUntilRetrySucceeds() {
        doThrow(new IllegalStateException("unavailable")).when(database).save(any(), anyInt(), any());
        assertTrue(points.addPoints(4));
        assertThrows(CompletionException.class, () -> store.disconnect(player).join());
        assertFalse(points.addPoints(1));
        assertFalse(store.isCurrentPlayer(player));
        assertEquals(100, store.profile(owner, "Blitz").score());
        doNothing().when(database).save(any(), anyInt(), any());
        store.retryFailedDisconnect();
        store.submit(() -> null).join();
        verify(database, times(3)).save(profile, 11, session);
        assertEquals(0, store.profile(owner, "Blitz").score());
    }

    @Test void anotherServersSessionRejectsAndRetiresTheOldWriter() {
        doThrow(new DeliveryDatabase.ExpiredSessionException(owner)).when(database).save(any(), anyInt(), eq(session));
        assertTrue(points.addPoints(4));
        store.submit(() -> null).join();
        assertFalse(points.removePoints(1));
        assertFalse(store.isCurrentPlayer(player));
        store.disconnect(player).join();
        verify(database).save(profile, 11, session);
    }

    @Test void shutdownDrainsPendingWritesAndRetriesDirtyBalances() {
        doThrow(new IllegalStateException("transient failure")).doNothing()
            .when(database).save(any(), anyInt(), eq(session));
        assertTrue(points.removePoints(7));
        store.close();
        verify(database, times(2)).save(profile, 0, session);
        assertFalse(points.addPoints(1));
    }

    @Test void disconnectDuringLoadCannotLeaveAnAccountBehind() throws Exception {
        store.disconnect(player).join();
        var next = connection();
        when(database.load(owner, "Blitz")).thenAnswer(call -> {
            pauseWriter();
            return new DeliveryDatabase.Player(profile, 25, UUID.randomUUID());
        });
        var service = new DeliveryService(null, null, null, null, null, store);
        try {
            var load = store.submit(() -> { service.loadPlayer(next); return null; });
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            service.disconnect(next);
            release.countDown();
            assertThrows(CompletionException.class, load::join);
            store.submit(() -> null).join();
            assertFalse(store.isCurrentPlayer(next));
            verify(database, never()).save(any(), anyInt(), any());
        } finally {
            release.countDown();
            service.shutdown();
        }
    }
}
