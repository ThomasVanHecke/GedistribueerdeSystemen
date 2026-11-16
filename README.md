# Distributed chatroom prototype

Minimal Java RMI chatroom with a ZooKeeper-like server registry and SQLite-backed mailboxes.

## Architecture

- **ZooKeeper** exposes an RMI registry on a fixed port and keeps an index-addressed list of server stubs.
- **Servers** export a `ChatService` remote object, subscribe to ZooKeeper to receive an index, then derive their mailbox interval from that index.
- **Clients** poll ZooKeeper for the server list and route a mailbox index to the owning server with integer division.

With `MAILBOX_INTERVAL=100`:

```text
server 0 -> mailbox indices   0..99
server 1 -> mailbox indices 100..199
server 2 -> mailbox indices 200..299
```

`serverIdx = mailboxIdx / MAILBOX_INTERVAL`.

## Build

```sh
./gradlew clean build
```

## Run

```sh
# terminal 1: ZooKeeper
./gradlew :zookeeper:run

# terminal 2: first server, receives index 0
./gradlew :server:run

# terminal 3: second server, receives index 1
./gradlew :server:run

# terminal 4: third server, receives index 2
./gradlew :server:run

# terminal 5: client self-test
./gradlew :client:run
```

> `./gradlew run` from the project root matches the `run` task in every module,
> so it starts ZooKeeper, a server and a client together. Use the explicit
> `:zookeeper:run`, `:server:run` and `:client:run` tasks instead.

Expected client output:

```text
CHAT OK serverIdx=0 mailboxIdx=... tag=...
CHAT OK serverIdx=1 mailboxIdx=... tag=...
CHAT OK serverIdx=2 mailboxIdx=... tag=...
```

Use `MODE=auto` to keep the client running and repeat the test:

```sh
MODE=auto DISCOVERY_INTERVAL_MS=2000 ./gradlew :client:run
```

## Configuration

Values can be set in `.env` at the project root or overridden by environment variables.

| Variable | Default | Meaning |
|---|---|---|
| `ZOOKEEPER_HOST` | `localhost` | ZooKeeper host |
| `ZOOKEEPER_PORT` | `1099` | ZooKeeper registry port |
| `ZOOKEEPER_EXPORT_PORT` | `0` | ZooKeeper remote-object port (`0` = ephemeral) |
| `MAILBOX_INTERVAL` | `100` | Number of mailbox indices owned by each server |
| `DISCOVERY_INTERVAL_MS` | `30000` | Client server-list poll interval |
| `AUTO_INTERVAL_MS` | `5000` | Client auto-mode test interval |
| `MAILBOX_DB` | `mailbox-<index>.db` | Optional per-server SQLite file override |
| `MODE` | `verify` | Client mode: `verify` or `auto` |

Each server writes `mailbox-<index>.db` in its working directory. The SQLite JDBC driver is
declared in `server/build.gradle.kts`.
