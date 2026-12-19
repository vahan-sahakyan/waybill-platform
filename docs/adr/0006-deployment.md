# ADR 6: Argo CD deploys digests from a second repo

**Status:** accepted

## Context
What runs must be known exactly, a bad version must not take requests, and going back must not need access to the cluster.

## Decision
- `waybill-gitops` says what runs: an image digest per service and the commit of the charts. Only the pipeline writes them
- The pipeline deploys a commit after its tests, the Compose demos and a rollout in a real k3d cluster have passed
- Argo CD pulls. The pipeline has a key for one repo and none for the cluster
- `maxUnavailable: 0`: the old pod goes after the new one is ready
- `preStop` waits 5 seconds. Without it 5 to 16 of about 130 requests failed per rollout, because they still reached the stopping pod
- Passwords are not in the charts. OpenBao keeps them, External Secrets copies them into the cluster

## What it costs
- The database does not roll back. `git revert` brings back the old code on the new schema, so a migration must work with the version before it: add first, remove one release later
- The pipeline cannot see the cluster, it runs on a laptop. It knows that the commit can roll out, not that it did. Argo CD shows that
- Every commit on `main` replaces all four services, also the ones it did not change
- A changed password reaches the pods only when they restart
- One node and one replica: this survives a rollout, not a lost machine
