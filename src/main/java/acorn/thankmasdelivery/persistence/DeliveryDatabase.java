package acorn.thankmasdelivery.persistence;

import acorn.thankmasdelivery.npc.DeliveryDialogue.Outcome;
import com.melodic.thankmasnet.Db;
import java.sql.SQLException;
import java.util.UUID;

/** Player persistence through ThankmasNet. */
public final class DeliveryDatabase {
    private final Db db;

    public DeliveryDatabase(Db db) {
        this.db = db;
        db.migrate("thankmasdelivery", getClass().getClassLoader(), "db/thankmasdelivery/V1__players.sql",
            "db/thankmasdelivery/V2__zero_default_points.sql",
            "db/thankmasdelivery/V3__player_session.sql");
    }

    public record Player(DeliveryStore.Profile profile, int points, UUID sessionId) { }

    static final class ExpiredSessionException extends IllegalStateException {
        ExpiredSessionException(UUID owner) { super("Delivery session expired for " + owner); }
    }

    /** ThankmasNet owns the login. Claim the row and read its balance in the same statement. */
    public Player load(UUID owner, String name) {
        UUID sessionId = UUID.randomUUID();
        return db.transaction(connection -> {
            try (var statement = connection.prepareStatement("""
                INSERT INTO td_players(owner, name, session_id) VALUES (?, ?, ?)
                ON CONFLICT (owner) DO UPDATE SET name = EXCLUDED.name, session_id = EXCLUDED.session_id
                RETURNING talked, outcome, score, last_finished, points
                """)) {
                statement.setObject(1, owner);
                statement.setString(2, name);
                statement.setObject(3, sessionId);
                try (var rows = statement.executeQuery()) {
                    if (!rows.next()) throw new SQLException("Delivery player disappeared: " + owner);
                    return new Player(new DeliveryStore.Profile(owner, name, rows.getBoolean("talked"),
                        Outcome.valueOf(rows.getString("outcome")), rows.getLong("score"), null,
                        rows.getObject("last_finished", UUID.class), null), rows.getInt("points"), sessionId);
                }
            }
        });
    }

    public void save(DeliveryStore.Profile profile, int points, UUID sessionId) {
        db.transaction(connection -> {
            try (var statement = connection.prepareStatement("""
                UPDATE td_players SET name = ?, talked = ?, outcome = ?, score = ?,
                    last_finished = ?, points = ? WHERE owner = ? AND session_id = ?
                """)) {
                statement.setString(1, profile.name());
                statement.setBoolean(2, profile.talked());
                statement.setString(3, profile.outcome().name());
                statement.setLong(4, profile.score());
                statement.setObject(5, profile.lastFinished());
                statement.setInt(6, points);
                statement.setObject(7, profile.owner());
                statement.setObject(8, sessionId);
                if (statement.executeUpdate() != 1) throw new ExpiredSessionException(profile.owner());
            }
            return null;
        });
    }
}
