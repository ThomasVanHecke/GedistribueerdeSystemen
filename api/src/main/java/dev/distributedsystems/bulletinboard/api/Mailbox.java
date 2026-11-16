package dev.distributedsystems.bulletinboard.api;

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
import java.util.Objects;

/**
 * Mailbox backed by a local SQLite database.
 *
 * Each server owns one Mailbox instance and one database file. The mailbox
 * index range is enforced here, so a server refuses indices outside its
 * assigned interval.
 */
public class Mailbox {

  private static final String _driver = "org.sqlite.JDBC";

  private final Connection c;
  private final String _url;
  private final int max_mailbox_idx;
  private final int min_mailbox_idx;

  public Mailbox(int max_mailbox_idx, int min_mailbox_idx) {
    this(max_mailbox_idx, min_mailbox_idx,
        Env.get("MAILBOX_DB", "mailbox-" + ProcessHandle.current().pid() + ".db"));
  }

  public Mailbox(int max_mailbox_idx, int min_mailbox_idx, String dbPath) {
    this.max_mailbox_idx = max_mailbox_idx;
    this.min_mailbox_idx = min_mailbox_idx;

    Path path = Path.of(dbPath).toAbsolutePath();
    try {
      Path parent = path.getParent();
      if (parent != null) Files.createDirectories(parent);

      Class.forName(_driver);
      this._url = "jdbc:sqlite:" + path;
      this.c = DriverManager.getConnection(_url);

      try (Statement statement = c.createStatement()) {
        statement.executeUpdate("""
            CREATE TABLE IF NOT EXISTS Mailbox (
                idx   INTEGER NOT NULL,
                tag   TEXT    NOT NULL,
                value TEXT    NOT NULL
            )
            """);
        statement.executeUpdate(
            "CREATE INDEX IF NOT EXISTS mailbox_lookup ON Mailbox(idx, tag)");
        statement.execute("PRAGMA busy_timeout = 5000");
      }

      System.out.println("[mailbox] using " + path);
    } catch (Exception e) {
      throw new IllegalStateException("cannot open SQLite database " + path, e);
    }
  }

  public synchronized List<Message> get(int mailbox_idx, String tag)
      throws SQLException, MessageException {
    checkRange(mailbox_idx);

    String sql = "SELECT value FROM Mailbox WHERE idx = ? AND tag = ?";
    List<Message> messages = new ArrayList<>();

    try (PreparedStatement statement = c.prepareStatement(sql)) {
      statement.setInt(1, mailbox_idx);
      statement.setString(2, tag);

      try (ResultSet results = statement.executeQuery()) {
        while (results.next()) {
          messages.add(new Message(results.getString("value"), mailbox_idx, tag));
        }
      }
    }

    if (messages.isEmpty()) {
      throw new MessageException("No messages for idx: " + mailbox_idx + " and tag: " + tag);
    }
    return messages;
  }

  public synchronized void add(int mailbox_idx, Message message)
      throws SQLException, MessageException {
    checkRange(mailbox_idx);
    Objects.requireNonNull(message, "message");

    String tag = message.get_next_message_tag();
    if (tag == null) throw new MessageException("message tag must not be null");

    String sql = "INSERT INTO Mailbox (idx, tag, value) VALUES (?, ?, ?)";
    try (PreparedStatement statement = c.prepareStatement(sql)) {
      statement.setInt(1, mailbox_idx);
      statement.setString(2, tag);
      statement.setString(3, message.get_value());
      statement.executeUpdate();
    }
  }

  public synchronized void close() {
    try {
      c.close();
    } catch (SQLException e) {
      System.err.println("[mailbox] cannot close " + _url + ": " + e.getMessage());
    }
  }

  private void checkRange(int mailbox_idx) throws MessageException {
    if (mailbox_idx > this.max_mailbox_idx || mailbox_idx < this.min_mailbox_idx) {
      throw new MessageException("idx: " + mailbox_idx + " does not belong in range ["
          + this.min_mailbox_idx + ", " + this.max_mailbox_idx + "]");
    }
  }
}
