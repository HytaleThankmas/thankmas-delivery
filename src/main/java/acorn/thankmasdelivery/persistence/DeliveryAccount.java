package acorn.thankmasdelivery.persistence;

import acorn.thankmasdelivery.persistence.DeliveryStore.Profile;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.melodic.thankmasnet.ThankmasNet;

import java.lang.ref.WeakReference;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntUnaryOperator;

/** One login's balance. Components and their clones keep this exact account across world transfers. */
public final class DeliveryAccount {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private final DeliveryStore store;
    private final WeakReference<PlayerRef> player;
    private final UUID sessionId;
    private volatile Profile saved;
    private int balance;
    private boolean dirty;
    private boolean flushQueued;
    private volatile boolean closed;

    // Accessed under the store's short-lived gameplay lock.
    boolean completing;
    CompletableFuture<Void> finalSave;

    DeliveryAccount(DeliveryStore store, PlayerRef player, DeliveryDatabase.Player loaded) {
        this.store = store;
        this.player = new WeakReference<>(player);
        this.sessionId = loaded.sessionId();
        this.saved = loaded.profile();
        this.balance = loaded.points();
    }

    boolean belongsTo(PlayerRef connection) { return player.get() == connection; }
    Profile saved() { return saved; }
    boolean closed() { return closed; }
    synchronized void close() { closed = true; }

    public synchronized int points() { return closed ? 0 : balance; }

    public synchronized boolean tryRemovePoints(int amount) {
        if (amount <= 0 || balance < amount) return false;
        return change(balance - amount);
    }

    public synchronized boolean addPoints(int amount) {
        return amount > 0 && change(credit(balance, amount));
    }

    public synchronized void setPoints(int amount) {
        change(Math.max(0, amount));
    }

    synchronized int updatePoints(IntUnaryOperator update) {
        if (closed) throw new IllegalStateException("Delivery session has ended.");
        change(Math.max(0, update.applyAsInt(balance)));
        return balance;
    }

    private static int credit(int balance, long amount) {
        return (int) Math.min(Integer.MAX_VALUE, balance + amount);
    }

    // Called under this account's monitor. Queue before publishing so a rejected submission cannot spend points.
    private boolean change(int next) {
        if (closed) return false;
        if (next == balance) return true;
        if (!flushQueued) {
            UUID owner = saved.owner();
            var net = ThankmasNet.get();
            var write = store.submit(() -> {
                synchronized (this) { flushQueued = false; }
                store.flush(this);
                return null;
            });
            flushQueued = true;
            net.trackWrite(owner, write).whenComplete((ignored, error) -> {
                if (error != null) LOGGER.atSevere().withCause(error)
                    .log("Could not persist delivery points for %s", owner);
            });
        }
        balance = next;
        dirty = true;
        return true;
    }

    /** Writer only. World threads can read or spend the existing balance while a save is in flight. */
    void persist(DeliveryDatabase database, Profile next) {
        long earned = Math.max(0, next.score() - saved.score());
        int snapshot;
        synchronized (this) {
            if (!dirty && saved.equals(next)) return;
            snapshot = credit(balance, earned);
        }
        database.save(next, snapshot, sessionId);
        synchronized (this) {
            // Apply the reward once to the latest balance, preserving any intervening mutations.
            balance = credit(balance, earned);
            dirty = balance != snapshot;
            saved = next;
        }
    }
}
