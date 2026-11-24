# CI/CD & deployment scaffolding

This directory contains the pipeline and Kubernetes scaffolding for the
Distributed Systems project. It deploys the **current** `server` and `client`
modules as-is; the later stateless/bulletin-board rework drops in without
changing the pipeline.

```
.gitea/workflows/ci-cd.yml     Gitea Actions: build -> minikube deploy
.github/workflows/ci-cd.yml     GitHub Actions: build -> GHCR -> deploy
deploy/docker/                  Multi-stage Dockerfiles (server, client)
deploy/compose/                 Local docker-compose (three P2P servers)
deploy/k8s/base/                Namespace, server Deployment/Service/HPA, client Job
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

Or start the scaled server service and client in containers:

```bash
cd Project
docker compose -f deploy/compose/docker-compose.yml up --build
```

The default scale is three servers. Change it with `SERVER_REPLICAS`:

```bash
SERVER_REPLICAS=5 docker compose -f deploy/compose/docker-compose.yml up --build
```

All server replicas share the Compose service name `server`. That name is used
for `SERVER_SEED_SERVICE` and for the client's `CLIENT_SEEDS`, so no individual
`server1`, `server2`, etc. names are required.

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

Server discovery uses the `chatserver-headless` Service. Pods resolve it
through `SERVER_SEED_SERVICE`, while `SERVER_HOST` is set to `status.podIP` so
RMI stubs advertise a directly reachable address.

Optional PostgreSQL store (not used by the current server):

```bash
kubectl apply -k deploy/k8s/postgres
```

## 5. Gitea + minikube (self-hosted test)

Use this to validate the pipeline locally before GitHub/cloud. The Gitea
instance is expected at `http://192.168.0.2:3000` with the repository owned by
`thomas`.

**Runner prerequisites** (on the Gitea host, which already has kubectl +
minikube):

1. Enable Actions: repository → Settings → check **Enable Repository Actions**.
2. Install `act_runner` and register it with a **host-mode** label, e.g.
   `ubuntu-latest:host`. Host mode runs jobs directly on the machine, so they
   can use the host's `docker`, `minikube` and `kubectl`:

   ```bash
   act_runner register --no-interactive \
     --instance http://192.168.0.2:3000 \
     --token <RUNNER_REGISTRATION_TOKEN> \
     --name gitea-host \
     --labels ubuntu-latest:host
   ```

   (or set `labels: ["ubuntu-latest:host"]` in `config.yaml`).

3. Make sure the runner user can run `docker info`, `minikube status` and
   `kubectl get nodes`.

4. Push to Gitea (this repo's `gitea` remote is
   `ssh://git@192.168.0.2:222/thomas/Gedistribueerde_Systemen_Bulletinboard.git`):

   ```bash
   git add .
   git commit -m "CI/CD: Gitea + minikube pipeline and k8s scaffolding"
   git push gitea main
   ```

**What `.gitea/workflows/ci-cd.yml` does:**

1. `build` – `./gradlew build` in `Project/`.
2. `deploy` – builds `bulletinboard-{server,client}:<sha>`, loads them with
   `minikube image load`, pins the tag in
   `Project/deploy/k8s/overlays/minikube`, deletes the old load Job, applies
   the overlay, and waits for the rollout.

No container registry is used, so the HTTP Gitea registry
(`http://192.168.0.2:3000`) needs no insecure-registry or pull-secret setup.
This is the simplest path for a first test; switch to the registry flow
(section 6) for the cloud deployment.

Watch it:

```bash
kubectl -n bulletinboard get pods,hpa -w
kubectl -n bulletinboard logs job/chatclient-load
```

## 6. GitHub Actions setup

The workflow (`.github/workflows/ci-cd.yml`) runs on pushes/PRs:

1. **build** – `./gradlew build` (add tests later; the task picks them up).
2. **image** – builds `server` and `client`, pushes to GHCR as
   `ghcr.io/<owner>/bulletinboard-{server,client}:<sha>` and `:latest`.
3. **deploy** – on `main`, pins both images to the commit SHA and runs
   `kubectl apply -k deploy/k8s/overlays/prod`.

Configure these in the GitHub repository:

- **Secret `KUBE_CONFIG`** – base64-encoded kubeconfig:
  `base64 -w0 k3s.yaml`.
- **Package visibility** – either make the GHCR packages public, or create an
  image-pull secret in the cluster:
  `kubectl -n bulletinboard create secret docker-registry ghcr-pull ...`.
- **Image namespace** – the workflow uses `${{ github.repository_owner }}`.
  If your owner/repo contains uppercase characters, lowercase it (GHCR
  requires lowercase image names).
- **Environment `production`** – optionally add required reviewers as a
  manual deployment gate.

## 7. Driving load and watching scale-out

The `chatclient-load` Job runs client verification sessions. Increase load by
raising `parallelism`/`completions` in `deploy/k8s/base/client-load-job.yaml`:

```bash
kubectl -n bulletinboard get hpa chatserver -w
kubectl -n bulletinboard get pods -w
kubectl -n bulletinboard logs job/chatclient-load
```

The HPA scales `chatserver` between 1 and 10 replicas at 70% CPU.

> Note: mailbox data is local to each server and is not replicated yet. The
> HPA and load Job demonstrate the deployment and scaling mechanics; durable
> partitions require replication across servers.

## 8. Known limitations of the current (outdated) code

- The client bootstraps membership through `CLIENT_SEEDS`, receives one random
  server, and calls only `put`/`get` on it.
- The server exports its RMI object on a fixed port (1100 by default). Stubs
  advertise `SERVER_HOST` (`status.podIP` in Kubernetes), so in-cluster clients
  reach it directly; only the registry port (1099) is in the normal Service.
- Server-to-server forwarding uses `chatstorage` on the internal registry at
  `public registry port + 100`. That registry is not advertised to clients.
- Kubernetes server discovery uses the `chatserver-headless` Service. Its DNS
  addresses are resolved through `SERVER_SEED_SERVICE`.
- Mailbox data is local SQLite and is not replicated between servers.
