# 0022 · Rehearse deferred leave in a disposable project

The Recovery scenario uses the existing lab launcher, Docker context checks, generated project name, random loopback ports and ephemeral credentials. The build stages source under ignored target output. Nexus uses Testcontainers. Continuity uses a temporary PostgreSQL instance on a random loopback port with its own test schema. Optional AI tests remain separate from leave recovery.

The recovery overlay shares one temporary delivery credential between the two containers. Only the backup container receives RECOVERY_LAB=true. That switch selects the fixed Compose address http://nexus:18080. Ordinary launches still use loopback. No arbitrary destination is accepted.

## Assertions

1. Start both applications and confirm recovery readiness. Verify the manager cannot read the backup employee inbox.
2. Stop only the lab Nexus process. Submit a fictional request from the authenticated browser. Retry the identical save and reject a changed reason under the same ID.
3. Restart backup while retaining its database. Sign in again. Require one identical queued receipt with no additional attempt.
4. Start Nexus. Check exactly one recorded delivery and the transition from QUEUED to SUBMITTED. Use the authenticated employee endpoint to replay the same operation and compare the returned leave ID. Check the employee and manager views each contain one matching PENDING request.

The restore interval includes container startup, polling and HTTP delivery. The replay exercises the same primary idempotency key after a confirmed commit. It does not drop a real network acknowledgement. The backup database remains up throughout. This is a single-host process outage. The drill does not establish host redundancy or measure availability over time.

Evidence uses recovery.json to stay separate from incident diagnosis inputs. Keep screenshots and reports local. Do not attach credentials, session data or raw logs.

## Interview practice

- Why restart the queue process before recovery?
- How can two successful requests result in one database record?
