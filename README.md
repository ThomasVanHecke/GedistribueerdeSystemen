# Distributed chatroom prototype

Java RMI bulletin-board servers with UDP gossip-based peer discovery and
SQLite-backed mailboxes.

## Architecture

- **Servers** export a public `ChatService` RMI object and advertise their
  registry endpoint through UDP gossip.
- **Gossip membership** is a peer-to-peer protocol: servers exchange heartbeat
  records, discover new peers, and mark unreachable peers dead.
- **Clients** bootstrap a membership stub from configured seeds, ask it for one
  random server, and call only `put`/`get` on that server.
- **Servers forward internally** when the entry server is not the mailbox owner
  on the consistent-hash ring. Forwarding uses a separate internal registry that
  clients never see.
- **Mailboxes** are local SQLite databases, one per server.

## Build

```sh
./gradlew clean build
```

## Run on a host

The defaults already work for one server:

```sh
./gradlew :server:run
```

For several servers on one host, use a different `SERVER_INDEX` per process.
The index shifts the ports so the processes do not collide:

```sh
SERVER_INDEX=0 ./gradlew :server:run   # gossip 5001, registry 1099, stub 1100
SERVER_INDEX=1 ./gradlew :server:run   # gossip 5002, registry 1109, stub 1110
SERVER_INDEX=2 ./gradlew :server:run   # gossip 5003, registry 1119, stub 1120
```

The default seed is `127.0.0.1:5001`; the other servers retry it until it is
available.

Run the client. With no configuration it uses `127.0.0.1:1099` as its
membership seed. For the local three-server setup, provide all registry seeds:

```sh
CLIENT_SEEDS=127.0.0.1:1099,127.0.0.1:1109,127.0.0.1:1119 ./gradlew :client:run
```

The client picks one random available server for its connection and calls only
`put`/`get` on that server.

## Chat between two clients

Two client processes can chat when they share the same `CHAT_KEY` and
`LOCATION`. Both are pre-filled in the git-ignored `.env`, so start the server
and then two clients in separate terminals, each with a different role:

```powershell
.\gradlew.bat :server:run
```

```powershell
# terminal 1 (role A)
.\gradlew.bat :client:run
```

```powershell
# terminal 2 (role B)
$env:CLIENT_ROLE='B'; .\gradlew.bat :client:run
```

Both clients derive their own message chain from the shared `LOCATION` seed:
role A writes on chain A and follows chain B, role B does the opposite. Every
message embeds the sender's next write location, so the follower always knows
where the next message will appear. The client polls the peer's chain every
`POLL_INTERVAL_MS`.

Manual-mode commands: `/send <text>` posts a message, `/receive` polls once,
`/location <hex>` restarts the chat at another initial location, `/bye` exits.
When `CHAT_KEY` or `LOCATION` is unset, the client generates a random value
and prints it so it can be copied to the other client.

## Docker Compose

Start the default three server replicas and the client:

```sh
docker compose -f deploy/compose/docker-compose.yml up --build
```

The number of servers is configurable:

```sh
SERVER_REPLICAS=5 docker compose -f deploy/compose/docker-compose.yml up --build
```

All replicas share one Compose service name, `server`. The servers use it as
their seed service (`SERVER_SEED_SERVICE=server`) and the client uses it as its
membership seed (`CLIENT_SEEDS=server:1099`). No hardcoded `server1`,
`server2`, etc. are needed. The replicas use the same internal ports because
each has its own network namespace. `SERVER_HOST=auto` advertises the container
IP in RMI stubs.

## Kubernetes

The base manifests deploy a `chatserver` Deployment and two Services:

- `chatserver`: normal ClusterIP service used for bootstrap lookups.
- `chatserver-headless`: headless Service whose DNS records are used as gossip
  seeds by `SERVER_SEED_SERVICE`.

Server pods advertise `status.podIP` and expose:

| Port | Protocol | Purpose |
|---:|---|---|
| 5001 | UDP | gossip |
| 1099 | TCP | public RMI registry (`chatservice`, `membership`) |
| 1100 | TCP | exported `ChatService` stub |
| 1199 | TCP | internal peer registry (`chatstorage`, public port + 100) |

Apply an overlay with:

```sh
kubectl apply -k deploy/k8s/overlays/dev
```

## Configuration

Values can be set in `.env` at the project root or overridden by environment
variables. System properties take precedence over environment variables.

| Variable | Default | Meaning |
|---|---|---|
| `SERVER_HOST` | `127.0.0.1` | Host advertised to peers and clients (`auto` = detect container/host address) |
| `SERVER_INDEX` | `0` | Convenience index for running several servers on one host |
| `SERVER_GOSSIP_PORT` | `5001 + SERVER_INDEX` | Local UDP gossip port |
| `SERVER_REGISTRY_PORT` | `1099 + SERVER_INDEX * 10` | Local RMI registry port |
| `SERVER_CHATSERVICE_STUB_PORT` | `1100 + SERVER_INDEX * 10` | Exported `ChatService` stub port |
| `SERVER_SEEDS` | `127.0.0.1:5001` fallback | Comma-separated seed gossip endpoints (`host[:port]`) |
| `SERVER_SEED_HOST` | `SERVER_HOST` | Fallback seed host when `SERVER_SEEDS` is unset |
| `SERVER_SEED_PORT` | `5001` | Fallback seed gossip port |
| `SERVER_SEED_SERVICE` | unset | DNS name resolved to multiple seed addresses (Kubernetes headless Service) |
| `SERVER_SEED_SERVICE_PORT` | `SERVER_SEED_PORT` | Port used for `SERVER_SEED_SERVICE` addresses |
| `MAILBOX_DB` | `mailbox-<id>.db` | Optional per-server SQLite file override |
| `CLIENT_SEEDS` | `SERVER_HOST:SERVER_PORT` | Comma-separated membership registry seeds (`host:port`) |
| `SERVER_PORT` | `1099` | Client fallback seed registry port |
| `CONNECT_TIMEOUT_MS` | `30000` | How long the client retries seeds during initial connect |
| `AUTO_INTERVAL_MS` | `5000` | Client auto-mode test interval |
| `CHAT_KEY` | generated and printed | Shared AES-256 key (hex); every client must use the same value |
| `LOCATION` | generated and printed | Initial chat location seed (hex); every client must use the same value |
| `CLIENT_ROLE` | `A` | Which chain this client writes on: `A` or `B` |
| `POLL_INTERVAL_MS` | `1000` | Client chat poll interval |
| `MODE` | `verify` | Client mode: `verify`, `auto` or `manual` |

The internal peer registry port is always `SERVER_REGISTRY_PORT + 100` and is
not advertised to clients.

Each server writes its SQLite database in its working directory. The SQLite
JDBC driver is declared in `server/build.gradle.kts`.

## Current limitations

- Mailbox data is not replicated. If a server dies, its local mailbox data is
  unavailable.
- Ring changes can move a mailbox key to a new owner without migrating existing
  data.
- If the server holding the client's current membership stub dies,
  `renewConnection()` retries three times and then reconnects through the
  configured seeds.
- Gossip messages are not authenticated.
