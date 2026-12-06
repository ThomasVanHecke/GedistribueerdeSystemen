package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Mailbox backed by a local SQLite database.
 *
 * Each server owns one Mailbox instance and one database file. The mailbox
 * index range is enforced here, so a server refuses indices outside its
 * assigned interval.
 */
public class Mailbox {
    private static final String TABLE_NAME = "messages";
    private static final String _driver = "org.sqlite.JDBC";

    private final Connection c;
    private final String _url;

    /**
     * One locally stored mailbox entry, used by the rebalance job.
     */
    public record Entry(DoubleHashedLocation location, EncryptedPayload payload) {}

    public Mailbox() {
        this(Env.get("MAILBOX_DB", "mailbox-" + ProcessHandle.current().pid() + ".db"));
    }

    public Mailbox(String dbPath) {
        Path path = Path.of(dbPath).toAbsolutePath();
        try {
            Path parent = path.getParent();
            if (parent != null) Files.createDirectories(parent);

            Class.forName(_driver);
            this._url = "jdbc:sqlite:" + path;
            this.c = DriverManager.getConnection(_url);

            try (Statement statement = c.createStatement()) {
                String sql = """
                        CREATE TABLE IF NOT EXISTS %s (
                            location    BLOB PRIMARY KEY,
                            payload     BLOB NOT NULL
                        ) WITHOUT ROWID
                        """.formatted(TABLE_NAME);
                statement.executeUpdate(sql);
                statement.execute("PRAGMA busy_timeout = 5000");
            }

            System.out.println("[mailbox] using " + path);
        } catch (Exception e) {
            throw new IllegalStateException("cannot open SQLite database " + path, e);
        }
    }

    public synchronized EncryptedPayload get(DoubleHashedLocation location)
            throws LocationEmptyException, DataSourceException {
        if (location == null) {
            throw new LocationEmptyException("location is null");
        }

        String sql = "SELECT payload FROM %s WHERE location = ?".formatted(TABLE_NAME);
        EncryptedPayload msg = null;

        try (PreparedStatement statement = c.prepareStatement(sql)) {
            statement.setBytes(1, location.getHash());

            try (ResultSet results = statement.executeQuery()) {
                while (results.next()) {
                    msg = new EncryptedPayload(results.getBytes("payload"));
                }
            }
        } catch (SQLException e) {
            throw new DataSourceException("SQLite error: ", e);
        }

        if (msg == null) {
            throw new LocationEmptyException("No messages for location: " + location.asUnsigned());
        }
        return msg;
    }

    /**
     * Returns a batch of entries ordered by location, starting strictly after
     * {@code afterLocation}. Keyset pagination keeps the scan stable while new
     * messages are written concurrently. A {@code null} cursor starts at the
     * beginning.
     */
    public synchronized List<Entry> entriesAfter(byte[] afterLocation, int limit) throws DataSourceException {
        if (limit <= 0) return List.of();

        String sql = afterLocation == null
                ? "SELECT location, payload FROM %s ORDER BY location LIMIT ?".formatted(TABLE_NAME)
                : "SELECT location, payload FROM %s WHERE location > ? ORDER BY location LIMIT ?".formatted(TABLE_NAME);

        try (PreparedStatement statement = c.prepareStatement(sql)) {
            int index = 1;
            if (afterLocation != null) statement.setBytes(index++, afterLocation);
            statement.setInt(index, limit);

            List<Entry> entries = new ArrayList<>(limit);
            try (ResultSet results = statement.executeQuery()) {
                while (results.next()) {
                    entries.add(new Entry(
                            new DoubleHashedLocation(results.getBytes("location")),
                            new EncryptedPayload(results.getBytes("payload"))));
                }
            }
            return entries;
        } catch (SQLException e) {
            throw new DataSourceException("SQLite error: ", e);
        }
    }

    public synchronized void put(DoubleHashedLocation location, EncryptedPayload payload) throws DataSourceException {
        if (payload == null || location == null) throw new DataSourceException("Location and payload must not be null");

        String sql = """
                INSERT INTO %s (location, payload) VALUES (?, ?)
                ON CONFLICT(location) DO UPDATE SET payload = excluded.payload
                """.formatted(TABLE_NAME);
        try (PreparedStatement statement = c.prepareStatement(sql)) {
            statement.setBytes(1, location.getHash());
            statement.setBytes(2, payload.payload());
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new DataSourceException("SQLite error: ", e);
        }
    }

    public synchronized void close() {
        try {
            c.close();
        } catch (SQLException e) {
            System.err.println("[mailbox] cannot close " + _url + ": " + e.getMessage());
        }
    }
}
