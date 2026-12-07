package acorn.thankmasdelivery.persistence;

import acorn.thankmasdelivery.npc.DeliveryDialogue.Outcome;
import com.melodic.thankmasnet.Db;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

/** Player persistence through ThankmasNet. */
public final class DeliveryDatabase {
    private final Db db;

    public DeliveryDatabase(Db db) {
        this.db = db;
        db.migrate("thankmasdelivery", getClass().getClassLoader(), "db/thankmasdelivery/V1__players.sql",
            "db/thankmasdelivery/V2__zero_default_points.sql");
    }

    public record Player(DeliveryStore.Profile profile, int points) { }

    private static void insert(Connection connection, DeliveryStore.Profile p) throws SQLException {
        try (var statement = connection.prepareStatement("""
            INSERT INTO td_players(owner, name, talked, outcome, score, last_finished, points)
            VALUES (?, ?, ?, ?, ?, ?, 0) ON CONFLICT (owner) DO NOTHING
            """)) {
            statement.setObject(1, p.owner());
            statement.setString(2, p.name());
            statement.setBoolean(3, p.talked());
            statement.setString(4, p.outcome().name());
            statement.setLong(5, p.score());
            statement.setObject(6, p.lastFinished());
            statement.executeUpdate();
        }
    }

    public Player load(UUID owner, String name) {
        return db.transaction(connection -> {
            insert(connection, new DeliveryStore.Profile(owner, name, false, Outcome.NONE, 0, null, null, null));
            try (var statement = connection.prepareStatement("SELECT * FROM td_players WHERE owner = ?")) {
                statement.setObject(1, owner);
                try (var rows = statement.executeQuery()) {
                    if (!rows.next()) throw new SQLException("Delivery player disappeared: " + owner);
                    return new Player(new DeliveryStore.Profile(owner, name, rows.getBoolean("talked"),
                        Outcome.valueOf(rows.getString("outcome")), rows.getLong("score"), null,
                        rows.getObject("last_finished", UUID.class), null), rows.getInt("points"));
                }
            }
        });
    }

    public void save(DeliveryStore.Profile profile, int points) {
        db.transaction(connection -> {
            insert(connection, profile);
            try (var statement = connection.prepareStatement("""
                UPDATE td_players SET name = ?, talked = ?, outcome = ?, score = ?,
                    last_finished = ?, points = ? WHERE owner = ?
                """)) {
                statement.setString(1, profile.name());
                statement.setBoolean(2, profile.talked());
                statement.setString(3, profile.outcome().name());
                statement.setLong(4, profile.score());
                statement.setObject(5, profile.lastFinished());
                statement.setInt(6, points);
                statement.setObject(7, profile.owner());
                statement.executeUpdate();
            }
            return null;
        });
    }
}
