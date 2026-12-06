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

## Live visualization

An optional monitor renders the cluster as a live web page: connected servers
(green/red for alive/dead), connected clients, their connections and a feed of
every event - chat messages, put/get and forwarding traffic, gossip heartbeats,
membership changes and rebalances.

Start the monitor, then run servers and clients as usual:

```sh
./gradlew :visualization:run
```

Open http://localhost:8787. Servers and clients emit one-line JSON events over
UDP to `VIZ_HOST:VIZ_PORT` (default `127.0.0.1:5454`); packets to a port with
no listener are simply dropped. Gossip heartbeats are noisy, so use the
checkboxes above the feed to toggle each category (they are all on by
default).

In Kubernetes the base manifests include a `monitor` Deployment and Service;
the server pods, gateway and client send events to it (`VIZ_HOST=monitor`).
Forward the UI port and open http://localhost:8787:

```sh
kubectl -n bulletinboard port-forward svc/monitor 8787:8787
```

Set `VIZ_HOST=off` to disable event emission.

## Scaling up at runtime

The ring is scale-up only. Servers are never removed, and a dead server is
expected to return with the same identity. Start one additional server at a
time with the same discovery settings. Gossip adds it to the ring immediately;
the existing servers then run a copy-only rebalance and push the keys the new
server now owns to it. Mailbox entries are never deleted by this job.

If the membership currently has `N` servers, adding one moves roughly
`1/(N+1)` of the key space. Wait until the existing servers log
`[rebalance] ... pending target(s) []` before adding the next one. Scaling down
is not supported.

## Chat between two clients

Chat is contact-based: every contact has its own AES key and its own pair of
mailbox seeds. Copy `.env.example` to `.env` first; the file already contains
two dev-only profiles, `A` (alice) and `B` (bob), that are hardcoded to talk to
each other.

```sh
cp .env.example .env
```

Start the server, then one client per profile:

```sh
./gradlew :server:run
```

```sh
# terminal 1
CLIENT_PROFILE=A MODE=manual ./gradlew :client:run

# terminal 2
CLIENT_PROFILE=B MODE=manual ./gradlew :client:run
```

The clients load their preconfigured contact, perform a three-way handshake
(`HELLO` from A, `ACK` from B, final `ACK` from A), and print
`[contact] <name> is ready` on both sides. Manual commands:

- `/add_contact <name>` starts a new handshake and prints its `CONTACT_KEY` and
  `WRITE_SEED`; paste the peer's `WRITE_SEED` when prompted.
- `/add_contact <name> <key> <seed>` joins using the peer's printed values.
- `/send <name> <message>` sends an encrypted message.
- `/contacts` lists contacts, handshake state and shortened seeds.
- `/quit` exits.

Every message embeds the sender's next write location, so the receiver always
knows where the next message will appear. The client polls each contact's peer
seed every `POLL_INTERVAL_MS`.

### Simulate mode

`MODE=simulate` starts the same handshake and then sends a random sentence from
a built-in list to a random confirmed contact every `SIMULATE_INTERVAL_MS`:

```sh
CLIENT_PROFILE=A MODE=simulate ./gradlew :client:run
CLIENT_PROFILE=B MODE=simulate ./gradlew :client:run
```

## Docker Compose

```sh
cp .env.example .env
docker compose -f deploy/compose/docker-compose.yml up --build
```

This starts three server replicas, two `client-simulate` replicas (profile A
and B) and one `client-auto` verification client. The simulate clients use one
Compose service; `deploy/docker/client-entrypoint.sh` claims profile A or B per
replica through a shared `client-profiles` volume and `flock`.

The scales are configurable:

```sh
SERVER_REPLICAS=5 \
CLIENT_SIMULATE_REPLICAS=2 \
CLIENT_AUTO_REPLICAS=1 \
docker compose -f deploy/compose/docker-compose.yml up --build
```

`CLIENT_SIMULATE_REPLICAS` defaults to `2`; the two replicas need the A and B
profiles. All replicas share the Compose service name `server`, which is used
as `SERVER_SEED_SERVICE` and as the client membership seed
(`CLIENT_SEEDS=server:1099`). `SERVER_HOST=auto` advertises the container IP in
RMI stubs.

## Kubernetes

The base manifests deploy a three-replica `server` StatefulSet, a headless
`server` Service, a `gateway` Deployment and a `client` Deployment.

- `server`: headless Service whose per-pod DNS records are used as gossip seeds
  by `SERVER_SEED_SERVICE`.

Server pods advertise their stable per-pod DNS name
(`server-N.server.<namespace>.svc.cluster.local`) instead of `status.podIP`, so
a recreated pod keeps the same ring identity. They expose:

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
| `SERVER_HOST` | `127.0.0.1` | Host advertised to peers and clients (`auto` = detect container/host address; Kubernetes uses the stable per-pod DNS name) |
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
| `REBALANCE_DELAY_MS` | `3000` | Delay before a join-triggered mailbox copy |
| `REBALANCE_RETRY_MS` | `5000` | Delay between retries when a new owner is not reachable yet |
| `REBALANCE_MAX_ATTEMPTS` | `3` | Maximum rebalance attempts for an unresolved live target |
| `REBALANCE_BATCH_SIZE` | `256` | Mailbox rows copied per batch during a rebalance |
| `CLIENT_SEEDS` | `SERVER_HOST:SERVER_PORT` | Comma-separated membership registry seeds (`host:port`) |
| `SERVER_PORT` | `1099` | Client fallback seed registry port |
| `CONNECT_TIMEOUT_MS` | `30000` | How long the client retries seeds during initial connect |
| `AUTO_INTERVAL_MS` | `5000` | Client auto-mode test interval |
| `POLL_INTERVAL_MS` | `1000` | Client contact polling interval |
| `HANDSHAKE_TIMEOUT_MS` | `30000` | Timeout before the initiator resends HELLO (and reports the pending handshake) |
| `SIMULATE_INTERVAL_MS` | `3000` | Delay between sentences in `simulate` mode |
| `CLIENT_PROFILE` | unset | Local profile selector: `A` or `B` (Compose assigns it per replica) |
| `CONTACT_KEY` | example value | AES-256 key shared by the preconfigured contact pair |
| `CLIENT_A_*` / `CLIENT_B_*` | example values | Per-profile name, peer, write seed, peer seed, initiator flag and location RNG seed |
| `VIZ_HOST` | `127.0.0.1` | UDP destination for visualization events (`off` disables; Kubernetes sets `monitor`) |
| `VIZ_PORT` | `5454` | UDP port events are sent to (also the monitor's listen port) |
| `VIZ_HTTP_PORT` | `8787` | Monitor web UI port |
| `MODE` | `manual` | Client mode: `verify`, `auto`, `manual` or `simulate` |

The internal peer registry port is always `SERVER_REGISTRY_PORT + 100` and is
not advertised to clients.

Each server writes its SQLite database in its working directory. The SQLite
JDBC driver is declared in `server/build.gradle.kts`.

## Current limitations

- Mailbox data is replicated to the current owners, but a scale-up copy does
  not delete the old replicas. Storage therefore keeps duplicate copies.
- Scaling down is not supported. A removed server stays `DEAD` on the ring and
  keeps its hash ranges.
- Server identity is `host:gossipPort`. In Kubernetes `SERVER_HOST` is the
  StatefulSet's stable per-pod DNS name, so a recreated pod keeps its ring
  identity. Host/Compose deployments still need a stable host or
  `SERVER_INDEX` for the "dead server returns with the same identity"
  assumption.
- If the server holding the client's current membership stub dies,
  `renewConnection()` retries three times and then reconnects through the
  configured seeds.
- Gossip messages are not authenticated.
