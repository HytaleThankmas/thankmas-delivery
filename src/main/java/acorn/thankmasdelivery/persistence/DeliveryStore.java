package acorn.thankmasdelivery.persistence;

import acorn.thankmasdelivery.effect.DeliveryEffectRules;
import acorn.thankmasdelivery.effect.DeliveryEffect;
import acorn.thankmasdelivery.model.DeliveryIdentity;
import acorn.thankmasdelivery.model.DeliveryOfferSummary;
import acorn.thankmasdelivery.model.DeliveryOption;
import acorn.thankmasdelivery.npc.DeliveryDialogue.Outcome;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.PlayerRef;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.function.IntUnaryOperator;

/** Player progress, recipient configuration, and active delivery sessions. */
public final class DeliveryStore {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    public record Offers(UUID token, List<DeliveryOption> options, List<Integer> bonusPoints, List<Destination> recipients) {
        public Offers(UUID token, List<DeliveryOption> options, List<Integer> bonusPoints, List<Destination> recipients) {
            this.token = Objects.requireNonNull(token);
            this.options = List.copyOf(options);
            this.bonusPoints = List.copyOf(bonusPoints);
            this.recipients = List.copyOf(recipients);
            if (this.options.size() != 3) {
                throw new IllegalArgumentException("Invalid offers");
            }
        }
        public Offers(UUID token, List<DeliveryOption> options, int bonusPoints, Destination recipient) {
            this(token, options, List.of(bonusPoints, bonusPoints, bonusPoints),
                recipient != null ? List.of(recipient, recipient, recipient) : List.of());
        }
        public Offers(UUID token, List<DeliveryOption> options, int bonusPoints) {
            this(token, options, bonusPoints, null);
        }
        public Offers(UUID token, List<DeliveryOption> options) {
            this(token, options, 0, null);
        }
        public Destination recipient(int index) {
            return (index >= 0 && index < recipients.size()) ? recipients.get(index) : null;
        }
        public int bonusPoints(int index) {
            return (index >= 0 && index < bonusPoints.size()) ? bonusPoints.get(index) : 0;
        }
        public List<DeliveryOfferSummary> summaries() {
            List<DeliveryOfferSummary> summaries = new ArrayList<>();
            for (int i = 0; i < options.size(); i++) {
                int bonus = (i < bonusPoints.size()) ? bonusPoints.get(i) : 0;
                Destination dest = (i < recipients.size()) ? recipients.get(i) : null;
                String destName = dest != null ? dest.name() : "";
                summaries.add(DeliveryOfferSummary.of(i + 1, options.get(i), bonus, destName));
            }
            return List.copyOf(summaries);
        }
    }
    public record Destination(String id, String name, String world, double x, double y, double z, String hint, UUID entityId, UUID worldId, boolean disabled, String celebrationEmote, int bonusPoints) {
        public Destination {
            if (id == null || !id.matches("[a-z0-9_-]{1,64}") || name == null || name.isBlank()
                || world == null || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
                throw new IllegalArgumentException("Invalid recipient");
            }
            Objects.requireNonNull(entityId);
            Objects.requireNonNull(worldId);
            hint = Objects.requireNonNull(hint).strip();
            celebrationEmote = Objects.requireNonNull(celebrationEmote).strip();
        }
        public Destination(String id, String name, String world, double x, double y, double z, String hint, UUID entityId, UUID worldId, boolean disabled, String celebrationEmote) {
            this(id, name, world, x, y, z, hint, entityId, worldId, disabled, celebrationEmote, 0);
        }
        public Destination(String id, String name, String world, double x, double y, double z, String hint, UUID entityId, UUID worldId, boolean disabled) {
            this(id, name, world, x, y, z, hint, entityId, worldId, disabled, "", 0);
        }
    }
    public record Run(DeliveryIdentity identity, DeliveryOption option, Destination recipient, boolean testMode, int bonusPoints, int difficulty) {
        public Run(DeliveryIdentity identity, DeliveryOption option, Destination recipient, boolean testMode, int bonusPoints) {
            this(identity, option, recipient, testMode, bonusPoints, 0);
        }
        public Run(DeliveryIdentity identity, DeliveryOption option, Destination recipient) {
            this(identity, option, recipient, false, 0);
        }
        public Run(DeliveryIdentity identity, DeliveryOption option, Destination recipient, boolean testMode) {
            this(identity, option, recipient, testMode, 0);
        }
        public Run {
            Objects.requireNonNull(identity);
            Objects.requireNonNull(option);
            Objects.requireNonNull(recipient);
            // Infer difficulty when no offer slot is specified.
            if (difficulty == 0) {
                difficulty = option.effects().contains(DeliveryEffect.BLINDNESS) ? 3
                    : option.points() <= 4 ? 1 : option.points() <= 9 ? 2 : 3;
            }
            if (difficulty < 1 || difficulty > DeliveryOption.CHOICE_COUNT) {
                throw new IllegalArgumentException("Invalid delivery difficulty");
            }
        }
    }
    public record Profile(UUID owner, String name, boolean talked, Outcome outcome, long score,
        Run active, UUID lastFinished, String notice) {
        public Profile {
            Objects.requireNonNull(owner); Objects.requireNonNull(name); Objects.requireNonNull(outcome);
            if (score < 0 || (active != null && !owner.equals(active.identity.ownerId()))) {
                throw new IllegalArgumentException("Invalid player record");
            }
        }
        private Profile withRun(Run run) {
            return new Profile(owner, name, talked, outcome, score, run, lastFinished, notice);
        }
    }
    private record Snapshot(int version, Map<UUID, Profile> players, Map<String, Destination> recipients, long revision) {
        Snapshot(int version, Map<UUID, Profile> players, Map<String, Destination> recipients) {
            this(version, players, recipients, 0);
        }
    }
    private record Change(long revision, Map<UUID, Profile> players, Map<String, Destination> recipients,
        Set<String> removedRecipients) { }
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> new Thread(r, "thankmasDelivery-save"));
    private static final Gson JOURNAL_JSON = new Gson();
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private int writesSinceCheckpoint;
    private final DeliveryDatabase database;
    private final ConcurrentMap<UUID, DeliveryAccount> accounts = new ConcurrentHashMap<>();
    private final LinkedHashSet<DeliveryAccount> failedDisconnects = new LinkedHashSet<>();
    private volatile boolean closing;
    private boolean journalPoisoned;

    public <T> CompletableFuture<T> submit(Supplier<T> action) {
        return CompletableFuture.supplyAsync(action, writer);
    }
    public void close() {
        synchronized (this) {
            if (closing) return;
            closing = true;
            accounts.values().forEach(DeliveryAccount::close);
        }
        // Drain queued completions before retrying outstanding balances on the same writer.
        submit(() -> {
            for (DeliveryAccount account : accounts.values()) {
                account.close();
                try {
                    flush(account);
                } catch (RuntimeException error) {
                    LOGGER.atSevere().withCause(error).log("Failed final delivery save for %s", account.saved().owner());
                }
            }
            accounts.clear();
            return null;
        });
        writer.shutdown();
        try {
            if (!writer.awaitTermination(30, TimeUnit.SECONDS)) {
                LOGGER.atSevere().log("Delivery writer did not finish within 30 seconds");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        synchronized (this) {
            sessionOffers.clear();
            sessionProfiles.clear();
            failedDisconnects.clear();
        }
    }
    private final Path file;
    private volatile Snapshot state;
    // Active deliveries and offers are session-only.
    private final Map<UUID, Offers> sessionOffers = new HashMap<>();
    private final ConcurrentMap<UUID, Profile> sessionProfiles = new ConcurrentHashMap<>();

    /** Loads recipient configuration and replays its journal. */
    public DeliveryStore(Path file, DeliveryDatabase database) {
        this.database = Objects.requireNonNull(database);
        this.file = file.toAbsolutePath();
        try {
            Snapshot best = null;
            Path selected = null;
            boolean found = false;
            for (Path candidate : List.of(this.file, sibling(".bak"), sibling(".tmp"))) {
                if (!Files.exists(candidate)) {
                    continue;
                }
                found = true;
                try {
                    Snapshot snapshot = readSnapshot(candidate);
                    if (best == null || snapshot.revision > best.revision) {
                        best = snapshot;
                        selected = candidate;
                    }
                } catch (RuntimeException | IOException invalid) {
                    LOGGER.atWarning().withCause(invalid).log("Invalid delivery snapshot: %s", candidate);
                }
            }
            if (best == null && found) {
                throw new IOException("No valid delivery snapshot; restore a matching backup");
            }
            state = best == null ? new Snapshot(1, Map.of(), Map.of()) : best;
            if (selected != null && !selected.equals(this.file)) {
                LOGGER.atSevere().log("Recovering delivery snapshot from %s at revision %s. Check matching world backup; recent progress may have rolled back.", selected, state.revision);
            }
            replayJournal();
            state = new Snapshot(1, Map.of(), state.recipients, state.revision);
            checkpoint();
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private Snapshot readSnapshot(Path source) throws IOException {
        Snapshot snapshot = JSON.fromJson(configurationJson(Files.readString(source)), Snapshot.class);
        validate(snapshot);
        return snapshot;
    }

    /** Excludes player records from local configuration. */
    private static JsonObject configurationJson(String json) {
        JsonObject configuration = JsonParser.parseString(json).getAsJsonObject();
        configuration.add("players", new JsonObject());
        return configuration;
    }

    private static void validate(Snapshot snapshot) throws IOException {
        if (snapshot == null || snapshot.version != 1 || snapshot.players == null || snapshot.recipients == null || snapshot.revision < 0) {
            throw new IOException("Unsupported or invalid delivery snapshot");
        }
        for (Entry<UUID, Profile> e : snapshot.players.entrySet()) {
            Profile p = e.getValue();
            if (p == null || !e.getKey().equals(p.owner)) {
                throw new IOException("Mismatched player record");
            }
        }
        for (Entry<String, Destination> e : snapshot.recipients.entrySet()) {
            if (e.getValue() == null || !e.getKey().equals(e.getValue().id)) {
                throw new IOException("Mismatched recipient record");
            }
        }
    }

    private Path sibling(String suffix) {
        return file.resolveSibling(file.getFileName() + suffix);
    }

    private void replayJournal() throws IOException {
        Path journal = sibling(".journal");
        if (!Files.exists(journal)) {
            return;
        }
        String data = Files.readString(journal);
        int complete = data.lastIndexOf('\n') + 1;
        if (complete != data.length()) {
            LOGGER.atWarning().log("Ignoring unfinished trailing delivery journal write");
        }
        for (String line : data.substring(0, complete).split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            final Change change;
            try { change = JOURNAL_JSON.fromJson(configurationJson(line), Change.class); }
            catch (RuntimeException invalid) {
                throw new IOException("Corrupt delivery journal; restore a matching backup", invalid);
            }
            if (change == null || change.revision < 1 || change.players == null || change.recipients == null || change.removedRecipients == null) {
                throw new IOException("Invalid delivery journal record");
            }
            if (change.revision <= state.revision) {
                continue;
            }
            if (change.revision != state.revision + 1) {
                throw new IOException("Gap in delivery journal revisions");
            }
            Map<UUID, Profile> players = new HashMap<>(state.players); players.putAll(change.players);
            Map<String, Destination> recipients = new HashMap<>(state.recipients); recipients.putAll(change.recipients);
            change.removedRecipients.forEach(recipients::remove);
            Snapshot next = new Snapshot(1, Map.copyOf(players), Map.copyOf(recipients), change.revision);
            validate(next); state = next;
        }
    }

    /** Loads after ThankmasNet acquires the player session, off the world thread. */
    public void loadPlayer(UUID owner, String name) {
        loadPlayer(owner, name, null);
    }

    public void loadPlayer(UUID owner, String name, PlayerRef player) {
        if (closing) throw new IllegalStateException("Delivery storage is closing.");
        DeliveryAccount previous = accounts.get(owner);
        if (previous != null) {
            previous.close();
            // Retry an unsuccessful final save before acquiring a new database session.
            try {
                flush(previous);
                evict(previous);
            } catch (DeliveryDatabase.ExpiredSessionException ignored) {
                // Another server already owns a newer balance.
            }
        }
        DeliveryDatabase.Player loaded = database.load(owner, name);
        synchronized (this) {
            leave(owner);
            accounts.put(owner, new DeliveryAccount(this, player, loaded));
        }
    }

    public DeliveryAccount account(UUID owner) {
        DeliveryAccount account = accounts.get(owner);
        if (account == null || account.closed()) throw new IllegalStateException("Delivery data has not loaded for " + owner);
        return account;
    }

    public int points(UUID owner) { return account(owner).points(); }

    public int updatePoints(UUID owner, IntUnaryOperator update) {
        return account(owner).updatePoints(update);
    }

    public void flushPlayer(UUID owner) {
        DeliveryAccount account = accounts.get(owner);
        if (account != null) flush(account);
    }

    void flush(DeliveryAccount account) {
        if (accounts.get(account.saved().owner()) == account) persist(account, account.saved());
    }

    private void persist(DeliveryAccount account, Profile saved) {
        try {
            account.persist(database, saved);
        } catch (DeliveryDatabase.ExpiredSessionException expired) {
            account.close();
            evict(account);
            throw expired;
        }
    }

    private synchronized void evict(DeliveryAccount account) {
        UUID owner = account.saved().owner();
        failedDisconnects.remove(account);
        if (accounts.remove(owner, account)) leave(owner);
    }

    public boolean isCurrentPlayer(PlayerRef player) {
        DeliveryAccount account = accounts.get(player.getUuid());
        return account != null && !account.closed() && account.belongsTo(player);
    }

    /** Both disconnect paths share the same save. A late event must never close a new login. */
    public synchronized CompletableFuture<Void> disconnect(PlayerRef player) {
        UUID owner = player.getUuid();
        DeliveryAccount account = accounts.get(owner);
        if (account == null || !account.belongsTo(player) || closing) return CompletableFuture.completedFuture(null);
        if (account.finalSave != null && !account.finalSave.isCompletedExceptionally()) return account.finalSave;
        account.close();
        leave(owner);
        failedDisconnects.remove(account);
        return saveAndEvict(account);
    }

    private CompletableFuture<Void> saveAndEvict(DeliveryAccount account) {
        account.finalSave = submit(() -> {
            try {
                flush(account);
                evict(account);
            } catch (RuntimeException failure) {
                synchronized (this) {
                    if (!closing && accounts.get(account.saved().owner()) == account) failedDisconnects.addLast(account);
                }
                throw failure;
            }
            return null;
        });
        return account.finalSave;
    }

    /** One retry per existing maintenance tick, even after a mass disconnect during an outage. */
    public synchronized void retryFailedDisconnect() {
        if (closing || failedDisconnects.isEmpty()) return;
        DeliveryAccount account = failedDisconnects.removeFirst();
        if (accounts.get(account.saved().owner()) == account) {
            saveAndEvict(account).whenComplete((ignored, error) -> {
                if (error != null) LOGGER.atWarning().withCause(error)
                    .log("Delivery save retry failed for %s", account.saved().owner());
            });
        }
    }

    public Profile profile(UUID owner, String name) {
        Profile profile = sessionProfiles.get(owner);
        if (profile == null) {
            DeliveryAccount account = accounts.get(owner);
            if (account != null) profile = account.saved();
        }
        return profile != null ? profile : new Profile(owner, name, false, Outcome.NONE, 0, null, null, null);
    }

    public void talked(UUID owner, String name) {
        DeliveryAccount account = account(owner);
        Profile p = profile(owner, name);
        Profile saved = new Profile(owner, name, true, p.outcome, p.score, null, p.lastFinished, null);
        if (!saved.equals(account.saved())) persist(account, saved);
        synchronized (this) {
            if (accounts.get(owner) == account && !account.closed()) {
                sessionProfiles.computeIfPresent(owner, (id, live) ->
                    new Profile(owner, name, true, live.outcome, live.score, live.active, live.lastFinished, live.notice));
            }
        }
    }

    public synchronized Offers offers(UUID owner, String name) {
        if (sessionOffers.containsKey(owner)) {
            return sessionOffers.get(owner);
        }
        return offers(owner, name, 0, java.util.Collections.emptySet());
    }

    public synchronized Offers offers(UUID owner, String name, int dispatcherBonus) {
        return offers(owner, name, dispatcherBonus, java.util.Collections.emptySet());
    }

    public synchronized Offers offers(UUID owner, String name, int dispatcherBonus, Set<String> eligible) {
        account(owner);
        Profile p = profile(owner, name);
        if (p.active != null) {
            throw new IllegalStateException("Finish your current delivery first.");
        }
        if (state.recipients.isEmpty()) {
            throw new IllegalStateException("No recipients are configured yet.");
        }

        List<Destination> picked = pickDistinctRecipients(eligible, 3);
        List<Integer> bonuses = new ArrayList<>(3);
        for (Destination d : picked) {
            bonuses.add(dispatcherBonus + (d != null ? d.bonusPoints() : 0));
        }

        if (sessionOffers.containsKey(owner)) {
            Offers existing = sessionOffers.get(owner);
            boolean allValid = existing.recipients() != null && existing.recipients().size() == 3
                && existing.recipients().stream().allMatch(d -> d != null && (eligible == null || eligible.isEmpty() || eligible.contains(d.id())));
            if (allValid && existing.bonusPoints.equals(bonuses)) {
                return existing;
            }
            List<Destination> targetRecipients = allValid ? existing.recipients() : picked;
            List<Integer> effectiveBonuses = new ArrayList<>(3);
            for (Destination d : targetRecipients) {
                effectiveBonuses.add(dispatcherBonus + (d != null ? d.bonusPoints() : 0));
            }
            Offers updated = new Offers(existing.token(), existing.options(), effectiveBonuses, targetRecipients);
            sessionOffers.put(owner, updated);
            return updated;
        }

        Offers offers = new Offers(UUID.randomUUID(), DeliveryOption.randomChoices(ThreadLocalRandom.current()), bonuses, picked);
        sessionOffers.put(owner, offers);
        return offers;
    }

    private List<Destination> pickDistinctRecipients(Set<String> eligible, int count) {
        List<Destination> reachable = (eligible != null && !eligible.isEmpty())
            ? eligible.stream().map(state.recipients::get).filter(Objects::nonNull).filter(d -> !d.disabled).toList()
            : state.recipients.values().stream().filter(d -> !d.disabled).toList();
        if (reachable.isEmpty()) {
            throw new IllegalStateException("No reachable recipients are available in this world.");
        }
        List<Destination> shuffled = new ArrayList<>(reachable);
        Collections.shuffle(shuffled, ThreadLocalRandom.current());
        List<Destination> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            result.add(shuffled.get(i % shuffled.size()));
        }
        return List.copyOf(result);
    }

    /** Clears active deliveries and offers. */
    public synchronized void leave(UUID owner) {
        sessionOffers.remove(owner);
        sessionProfiles.remove(owner);
    }

    public synchronized void discardOffers(UUID owner, Offers offers) {
        sessionOffers.remove(owner, offers);
    }

    public synchronized Run begin(UUID owner, String name, UUID offerToken, int index, Set<String> eligible) {
        if (account(owner).completing) throw new IllegalStateException("Please wait for your delivery to finish.");
        Profile p = profile(owner, name);
        Offers offers = sessionOffers.get(owner);
        if (p.active != null || offers == null || !offers.token.equals(offerToken) || index < 1 || index > DeliveryOption.CHOICE_COUNT) {
            throw new IllegalStateException("Those parcel choices are out of date. Talk to the dispatcher again.");
        }
        int optionIndex = index - 1;
        Destination recipient = offers.recipient(optionIndex);
        if (recipient == null || (eligible != null && !eligible.isEmpty() && !eligible.contains(recipient.id()))) {
            recipient = randomRecipient(eligible);
        }
        int totalBonus = offers.bonusPoints(optionIndex);
        Run run = new Run(new DeliveryIdentity(owner, UUID.randomUUID()), offers.options.get(optionIndex), recipient, false, totalBonus, index);
        remember(owner, p.withRun(run));
        sessionOffers.remove(owner);
        return run;
    }

    /** Starts an admin test that uses normal delivery rules but never awards points. */
    public synchronized Run beginTest(UUID owner, String name, DeliveryOption option, Set<String> eligible) {
        if (account(owner).completing) throw new IllegalStateException("Please wait for your delivery to finish.");
        Profile p = profile(owner, name);
        if (p.active != null) {
            throw new IllegalStateException("Stop your current delivery with /parcel stop before starting a test.");
        }
        if (!DeliveryEffectRules.canOffer(option.effects())) {
            throw new IllegalArgumentException("These effects cannot be combined.");
        }
        Destination recipient = randomRecipient(eligible);
        Run run = new Run(new DeliveryIdentity(owner, UUID.randomUUID()), option, recipient, true);
        remember(owner, p.withRun(run));
        return run;
    }

    private Destination randomRecipient(Set<String> eligible) {
        List<Destination> reachable = eligible.stream().map(state.recipients::get)
            .filter(Objects::nonNull).filter(destination -> !destination.disabled).toList();
        if (reachable.isEmpty()) {
            throw new IllegalStateException("No reachable recipients are available in this world.");
        }
        return reachable.get(ThreadLocalRandom.current().nextInt(reachable.size()));
    }

    public boolean finishAtRecipient(UUID owner, String name, UUID assignment, String recipient) {
        return finishAtRecipient(owner, name, assignment, recipient, 0);
    }

    public boolean finishAtRecipient(UUID owner, String name, UUID assignment, String recipient, int bonusPoints) {
        return recipient != null && finish(owner, name, assignment, Outcome.COMPLETED, bonusPoints, null, recipient);
    }

    public boolean finish(UUID owner, String name, UUID assignment, Outcome outcome) {
        return finish(owner, name, assignment, outcome, 0, null);
    }
    public boolean finish(UUID owner, String name, UUID assignment, Outcome outcome, String notice) {
        return finish(owner, name, assignment, outcome, 0, notice);
    }
    public boolean finish(UUID owner, String name, UUID assignment, Outcome outcome, int bonusPoints) {
        return finish(owner, name, assignment, outcome, bonusPoints, null);
    }
    public boolean finish(UUID owner, String name, UUID assignment, Outcome outcome, int bonusPoints, String notice) {
        return finish(owner, name, assignment, outcome, bonusPoints, notice, null);
    }

    private boolean finish(UUID owner, String name, UUID assignment, Outcome outcome, int bonusPoints,
                           String notice, String recipient) {
        if (outcome == Outcome.NONE) {
            throw new IllegalArgumentException("A delivery must have a final outcome");
        }
        DeliveryAccount account;
        Profile ended;
        synchronized (this) {
            Profile p = profile(owner, name);
            if (p.active == null || !p.active.identity.assignmentId().equals(assignment)) return false;
            if (recipient != null) {
                Destination current = state.recipients.get(recipient);
                if (!p.active.recipient.id.equals(recipient) || current == null || current.disabled) return false;
            }
            account = account(owner);
            if (outcome == Outcome.ABANDONED) {
                // If a completion already started, its commit wins. Never restore a cancelled run on failure.
                remember(owner, new Profile(owner, name, p.talked, outcome, p.score, null, assignment, notice));
                return !account.completing;
            }
            if (account.completing) return false;
            int finalBonus = Math.max(p.active.bonusPoints(), bonusPoints);
            long earned = (long) p.active.option.points() + finalBonus;
            long score = p.active.testMode ? p.score : Math.addExact(p.score, earned);
            ended = new Profile(owner, name, p.talked, outcome, score, null, assignment, notice);
            account.completing = true;
        }
        try {
            persist(account, persistentProfile(ended));
            synchronized (this) {
                if (accounts.get(owner) == account && sessionProfiles.containsKey(owner)) remember(owner, ended);
            }
            return true;
        } finally {
            synchronized (this) { account.completing = false; }
        }
    }

    private void remember(UUID owner, Profile profile) {
        // Session changes avoid copying saved profiles.
        sessionProfiles.put(owner, profile);
    }

    private static Profile persistentProfile(Profile p) {
        return new Profile(p.owner, p.name, p.talked, p.outcome, p.score, null, p.lastFinished, null);
    }

    private Snapshot nextState(Map<UUID, Profile> players, Map<String, Destination> recipients) {
        return new Snapshot(1, players, recipients, state.revision);
    }

    public synchronized void register(Destination destination) {
        if (destination.equals(state.recipients.get(destination.id))) {
            return;
        }
        Map<String, Destination> recipients = new HashMap<>(state.recipients);
        recipients.put(destination.id, destination);
        commit(nextState(state.players, Map.copyOf(recipients)));
    }

    public synchronized int removeRecipient(String id) {
        return endRecipient(id, true);
    }

    public Destination recipient(String id) {
        return state.recipients.get(id);
    }

    public synchronized Destination setLocationHint(String id, String hint) {
        Destination recipient = state.recipients.get(id);
        if (recipient == null) {
            throw new IllegalStateException("No recipient is registered with ID " + id + ".");
        }
        hint = hint.strip();
        if (hint.length() >= 2 && ((hint.startsWith("\"") && hint.endsWith("\""))
            || (hint.startsWith("'") && hint.endsWith("'")))) {
            hint = hint.substring(1, hint.length() - 1).strip();
        }
        Destination updated = new Destination(recipient.id, recipient.name, recipient.world,
            recipient.x, recipient.y, recipient.z, hint, recipient.entityId, recipient.worldId, recipient.disabled, recipient.celebrationEmote, recipient.bonusPoints);
        register(updated);
        return updated;
    }

    public synchronized Destination setCelebrationEmote(String id, String emote) {
        Destination recipient = state.recipients.get(id);
        if (recipient == null) {
            throw new IllegalStateException("No recipient is registered with ID " + id + ".");
        }
        Destination updated = new Destination(recipient.id, recipient.name, recipient.world, recipient.x, recipient.y, recipient.z,
            recipient.hint, recipient.entityId, recipient.worldId, recipient.disabled, emote, recipient.bonusPoints);
        register(updated);
        return updated;
    }

    public synchronized String takeNotice(UUID owner, String name) {
        Profile p = profile(owner, name);
        if (p.notice == null) {
            return null;
        }
        remember(owner, new Profile(owner, name, p.talked, p.outcome, p.score, p.active, p.lastFinished, null));
        return p.notice;
    }

    public List<Profile> assignmentsFor(String id) {
        return sessionProfiles.values().stream().filter(p -> p.active != null && p.active.recipient.id.equals(id)).toList();
    }

    /** Disables a recipient and abandons its deliveries without points. */
    public synchronized int retire(String id) {
        return endRecipient(id, false);
    }

    private int endRecipient(String id, boolean remove) {
        Destination old = state.recipients.get(id);
        if (old == null) {
            if (remove) {
                return 0;
            }
            throw new IllegalStateException("No recipient is registered with ID " + id + ".");
        }
        Map<String, Destination> recipients = new HashMap<>(state.recipients);
        if (remove) {
            recipients.remove(id);
        } else {
            recipients.put(id, new Destination(old.id, old.name, old.world, old.x, old.y, old.z,
                old.hint, old.entityId, old.worldId, true, old.celebrationEmote, old.bonusPoints));
        }
        List<Profile> affected = assignmentsFor(id);
        // Persist before cancelling affected deliveries.
        commit(nextState(state.players, Map.copyOf(recipients)));
        for (Profile p : affected) {
            finish(p.owner, p.name, p.active.identity.assignmentId(), Outcome.ABANDONED,
                "Your delivery ended because its recipient was removed. No points awarded.");
        }
        return affected.size();
    }

    // Flush recipient changes before publishing them.
    private void commit(Snapshot proposed) {
        if (journalPoisoned) {
            throw new IllegalStateException("Delivery storage requires restart/repair after an incomplete failed write.");
        }
        long start = System.nanoTime();
        Snapshot next = new Snapshot(1, proposed.players, proposed.recipients, state.revision + 1);
        Map<UUID, Profile> players = new HashMap<UUID, Profile>();
        Map<String, Destination> recipients = new HashMap<String, Destination>();
        next.recipients.forEach((id, d) -> { if (!d.equals(state.recipients.get(id))) {
                recipients.put(id, d);
            } });
        Set<String> removed = new HashSet<>(state.recipients.keySet()); removed.removeAll(next.recipients.keySet());
        // Journal deltas are compacted into snapshots.
        byte[] bytes = (JOURNAL_JSON.toJson(new Change(next.revision, players, recipients, removed)) + "\n").getBytes(StandardCharsets.UTF_8);
        Path journal = sibling(".journal");
        try {
            Files.createDirectories(file.getParent());
            try (FileChannel channel = FileChannel.open(journal, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
                long originalSize = channel.size();
                channel.position(originalSize);
                try {
                    writeAll(channel, bytes);
                    channel.force(true);
                } catch (IOException failed) {
                    try {
                        channel.truncate(originalSize);
                        channel.force(true);
                    } catch (IOException rollbackFailed) {
                        journalPoisoned = true;
                        failed.addSuppressed(rollbackFailed);
                    }
                    throw failed;
                }
            }
            state = next;
        } catch (IOException error) {
            throw new UncheckedIOException("Could not save parcel delivery progress", error);
        } finally {
            double writeMillis = (System.nanoTime() - start) / 1_000_000.0;
            if (writeMillis > 100) {
                LOGGER.atWarning().log("Slow delivery journal write: %s ms", Math.round(writeMillis));
            }
        }
        if (++writesSinceCheckpoint >= 128) {
            try {
                checkpoint();
                writesSinceCheckpoint = 0;
            } catch (IOException error) {
                LOGGER.atWarning().withCause(error).log("Delivery checkpoint failed; durable journal retained");
            }
        }
    }

    private static void writeAll(FileChannel channel, byte[] bytes) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        while (buffer.hasRemaining()) {
            channel.write(buffer);
        }
    }

    private void writeSnapshot(Path target, Snapshot snapshot) throws IOException {
        Path temporary = target.resolveSibling(target.getFileName() + ".writing");
        try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            writeAll(channel, JSON.toJson(new Snapshot(1, Map.of(), snapshot.recipients, snapshot.revision)).getBytes(StandardCharsets.UTF_8)); channel.force(true);
        }
        Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    private void checkpoint() throws IOException {
        Files.createDirectories(file.getParent());
        // Flush both snapshots before truncating the journal.
        writeSnapshot(sibling(".bak"), state);
        writeSnapshot(file, state);
        try (FileChannel channel = FileChannel.open(sibling(".journal"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            channel.force(true);
        }
    }
}
