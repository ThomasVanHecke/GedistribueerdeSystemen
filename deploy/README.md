# CI/CD & deployment scaffolding

This directory contains the pipeline and Kubernetes scaffolding for the
Distributed Systems project. It deploys the **current** `server` and `client`
modules as-is; the later stateless/bulletin-board rework drops in without
changing the pipeline.

```
.gitea/workflows/ci-cd.yml     Gitea Actions: build -> images -> Hetzner Compose
.github/workflows/ci-cd.yml     GitHub Actions: build -> GHCR -> Hetzner Compose
deploy/docker/                  Multi-stage Dockerfiles (server, client, entrypoint)
deploy/compose/                 Local and Hetzner Docker Compose stack
deploy/k8s/base/                Optional Kubernetes scaffolding (manual use)
deploy/k8s/overlays/            dev / prod / minikube overlays (Kustomize)
deploy/k8s/postgres/            Optional PostgreSQL cluster (for the future rework)
```

> Workflow files live at the **root of this repository** (the Project repo).
> Gitea reads `.gitea/workflows` **and** `.github/workflows` by default, so the
> GitHub workflow is guarded to only run on github.com.

## 1. Build locally

```bash
cd Project
./gradlew build
```

## 2. Run locally (manual demo)

Run three servers on one host. `SERVER_INDEX` shifts the gossip, RMI registry
and exported-stub ports so the processes do not collide:

```bash
cd Project
SERVER_INDEX=0 ./gradlew :server:run   # gossip 5001, registry 1099, stub 1100, internal 1199
SERVER_INDEX=1 ./gradlew :server:run   # gossip 5002, registry 1109, stub 1110, internal 1209
SERVER_INDEX=2 ./gradlew :server:run   # gossip 5003, registry 1119, stub 1120, internal 1219
```

The default gossip seed is `127.0.0.1:5001`; the extra servers retry it until
it is available.

With the three servers running, start the client against all registry seeds:

```bash
CLIENT_SEEDS=127.0.0.1:1099,127.0.0.1:1109,127.0.0.1:1119 ./gradlew :client:run
```

Or start the complete Compose stack (servers, simulate clients and the auto
verification client):

```bash
cd Project
cp .env.example .env
docker compose -f deploy/compose/docker-compose.yml up --build
```

The default scale is three servers, two simulate clients and one auto client.
Change the scales with `SERVER_REPLICAS`, `CLIENT_SIMULATE_REPLICAS` (default
`2`) and `CLIENT_AUTO_REPLICAS`:

```bash
SERVER_REPLICAS=5 CLIENT_SIMULATE_REPLICAS=2 \
  docker compose -f deploy/compose/docker-compose.yml up --build
```

All server replicas share the Compose service name `server`. That name is used
for `SERVER_SEED_SERVICE` and for the clients' `CLIENT_SEEDS`, so no individual
`server1`, `server2`, etc. names are required. The simulate clients are one
scaled Compose service; their entrypoint claims profile A or B through the
shared `client-profiles` volume.

## 3. Build container images

```bash
cd Project
docker build -f deploy/docker/server.Dockerfile -t bulletinboard-server:local .
docker build -f deploy/docker/client.Dockerfile -t bulletinboard-client:local .
```

## 4. Deploy to Kubernetes (rented VM + k3s)

On the VM:

```bash
curl -sfL https://get.k3s.io | sh -
sudo cat /etc/rancher/k3s/k3s.yaml    # copy, replace 127.0.0.1 with the VM IP
```

k3s ships `metrics-server` (needed by the HPA) and a `local-path` storage
class (used by the Postgres PVC).

From your machine, with the kubeconfig in place:

```bash
# Replace OWNER in the overlay first, or let the CI pipeline pin the images.
kubectl apply -k deploy/k8s/overlays/dev
kubectl -n bulletinboard get pods,hpa -w
```

Server discovery uses the headless `server` Service. Pods resolve it through
`SERVER_SEED_SERVICE`, while `SERVER_HOST` is set to the StatefulSet's stable
per-pod DNS name (`<pod>.server.<namespace>.svc.cluster.local`) so RMI stubs
stay reachable and a recreated pod keeps the same gossip identity.

Optional PostgreSQL store (not used by the current server):

```bash
kubectl apply -k deploy/k8s/postgres
```

## 5. Gitea + Hetzner (Docker Compose)

Use this to deploy from the self-hosted Gitea runner to a Hetzner VM. The
Gitea instance is expected at `http://192.168.0.2:3000` with the repository
owned by `thomas`.

**Runner prerequisites** (on the Gitea host):

1. Enable Actions: repository → Settings → check **Enable Repository Actions**.
2. Install `act_runner` and register it with a **host-mode** label, e.g.
   `ubuntu-latest:host`, so jobs can use the host's `docker` and `ssh`:

   ```bash
   act_runner register --no-interactive \
     --instance http://192.168.0.2:3000 \
     --token <RUNNER_REGISTRATION_TOKEN> \
     --name gitea-host \
     --labels ubuntu-latest:host
   ```

3. Make sure the runner user can run `docker info` and reach the Hetzner host
   over SSH.

**Hetzner host prerequisites:**

- Docker with the Compose plugin.
- A user allowed to run `docker` (or `sudo docker`).
- `~/bulletinboard` is created by the workflow; the first deploy copies
  `.env.example` to `.env`. Edit `.env` on the host with real profile values
  and secrets, then let subsequent deploys reuse it.
- `gunzip` available for `docker load` streams.

**Repository secrets** (Gitea → Settings → Secrets):

| Secret | Meaning |
|---|---|
| `HETZNER_HOST` | Hetzner IP or DNS name |
| `HETZNER_USER` | SSH user |
| `HETZNER_SSH_KEY` | Private key with access to the host |
| `HETZNER_PORT` | Optional SSH port, defaults to `22` |

**What `.gitea/workflows/ci-cd.yml` does:**

1. `build` – `./gradlew build`.
2. `deploy` – builds `bulletinboard-{server,client}:<sha>`, copies the Compose
   file and `.env.example`, streams both images with `docker save | gzip |
   ssh "gunzip | docker load"`, then runs:

   ```bash
   ENV_FILE=.env SERVER_IMAGE=... CLIENT_IMAGE=... \
     docker compose up -d --no-build --remove-orphans
   ```

No container registry is used, so the HTTP Gitea registry needs no
insecure-registry or pull-secret setup.

Watch it:

```bash
ssh <user>@<hetzner-host> 'cd ~/bulletinboard && docker compose ps'
ssh <user>@<hetzner-host> 'cd ~/bulletinboard && docker compose logs -f --tail=100'
```

## 6. GitHub Actions setup

The workflow (`.github/workflows/ci-cd.yml`) runs on pushes/PRs:

1. **build** – `./gradlew build` (add tests later; the task picks them up).
2. **image** – builds `server` and `client`, pushes to GHCR as
   `ghcr.io/<owner>/bulletinboard-{server,client}:<sha>` and `:latest`.
3. **deploy-hetzner** – on `main`, copies `deploy/compose/docker-compose.yml`
   and `.env.example` to the Hetzner host, logs in to GHCR, pulls the pinned
   images and runs `docker compose up -d --no-build --remove-orphans`.

Configure these in the GitHub repository:

- **Secrets** `HETZNER_HOST`, `HETZNER_USER`, `HETZNER_SSH_KEY`, optional
  `HETZNER_PORT`.
- **Secret `GHCR_TOKEN`** – optional PAT with `read:packages`; if it is not
  set, the workflow uses `GITHUB_TOKEN`. Make the GHCR packages public or give
  the token read access.
- **Image namespace** – the workflow uses `${{ github.repository_owner }}`.
  If your owner/repo contains uppercase characters, lowercase it (GHCR
  requires lowercase image names).
- **Environment `production`** – optionally add required reviewers as a
  manual deployment gate.

The first deploy copies `.env.example` to `~/bulletinboard/.env` on the host.
Edit that file with real `CONTACT_KEY`/profile values and keep it across
deploys.

## 7. Verifying the Hetzner deployment

On the host:

```bash
cd ~/bulletinboard
docker compose ps
docker compose logs --tail=100 client-auto
docker compose logs --tail=100 client-simulate
```

Expected:

- One `server` container (or `SERVER_REPLICAS`) is `Up`.
- `client-auto` logs `CHAT OK` every `AUTO_INTERVAL_MS`.
- Two `client-simulate` containers are `Up`; one logs
  `[simulate] alice starting`, the other `[simulate] bob starting`, followed by
  `is ready` and random sentences in both logs.

The Compose file defaults to two simulate replicas and one auto client:

```bash
SERVER_REPLICAS=1 CLIENT_SIMULATE_REPLICAS=2 CLIENT_AUTO_REPLICAS=1 \
  docker compose up -d --no-build --remove-orphans
```

The Kubernetes manifests under `deploy/k8s/` remain available for manual
cluster deployments, but the CI workflows now target the Hetzner Compose host.

## 8. Known limitations of the current (outdated) code

- The client bootstraps membership through `CLIENT_SEEDS`, receives one random
  server, and calls only `put`/`get` on it.
- The server exports its RMI object on a fixed port (1100 by default). Stubs
  advertise `SERVER_HOST` (the stable per-pod DNS name in Kubernetes), so
  in-cluster clients reach it directly; only the registry port (1099) is in the
  normal Service.
- Server-to-server forwarding uses `chatstorage` on the internal registry at
  `public registry port + 100`. That registry is not advertised to clients.
- Kubernetes server discovery uses the headless `server` Service. Its DNS
  addresses are resolved through `SERVER_SEED_SERVICE`.
- Mailbox data is local SQLite and is not replicated between servers.
