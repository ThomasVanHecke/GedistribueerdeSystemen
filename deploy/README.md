# CI/CD & deployment scaffolding

This directory contains the pipeline and Kubernetes scaffolding for the
Distributed Systems project. It deploys the **current** `server` and `client`
modules as-is; the later stateless/bulletin-board rework drops in without
changing the pipeline.

```
.gitea/workflows/ci-cd.yml     Gitea Actions: build -> minikube deploy
.github/workflows/ci-cd.yml     GitHub Actions: build -> GHCR -> deploy
deploy/docker/                  Multi-stage Dockerfiles (server, client)
deploy/compose/                 Local docker-compose (server container)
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

Fastest path:

```bash
cd Project
./gradlew :server:run          # terminal 1
./gradlew :client:run          # terminal 2
```

Or run the server in a container and the client from the host (Linux; the
server uses host networking because the current code exports on an ephemeral
RMI port):

```bash
cd Project
docker compose -f deploy/compose/docker-compose.yml up --build   # terminal 1
./gradlew :client:run                                            # terminal 2
```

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

The `chatclient-load` Job runs scripted client sessions. Increase load by
raising `parallelism`/`completions` in `deploy/k8s/base/client-load-job.yaml`:

```bash
kubectl -n bulletinboard get hpa chatserver -w
kubectl -n bulletinboard get pods -w
kubectl -n bulletinboard logs job/chatclient-load
```

The HPA scales `chatserver` between 1 and 10 replicas at 70% CPU.

> Note: the current server keeps clients/groups in memory, so each replica is
> an isolated chat room. The HPA and load Job demonstrate the deployment and
> scaling mechanics; a single shared chat requires the stateless, DB-backed
> rework (see the project plan).

## 8. Known limitations of the current (outdated) code

- The client hardcodes `localhost:1099`; the load Job uses an `rmi-proxy`
  sidecar to bridge it to the Service. Remove the sidecar once the client
  reads its address from config.
- The server exports its RMI object on an ephemeral port. Stubs advertise the
  pod IP (`java.rmi.server.hostname=$(POD_IP)`), so in-cluster clients reach
  it directly; only the registry port (1099) is in the Service.
- Server state is in memory; replicas do not share it.
