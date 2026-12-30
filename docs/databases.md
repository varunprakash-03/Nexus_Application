# Connect the databases on your PC

Each developer runs their own Docker containers. **You do not need to install PostgreSQL on Windows or manually create the application tables.** Choose either pgAdmin Desktop or DBeaver Desktop if you want to inspect the data. Both are clients. The database servers run in Docker.

## What the names mean

A **container** runs a server. A Docker **volume** keeps its data across restarts. The **port** tells your Windows client which server to contact. A **database** holds related data. A **schema** groups tables inside that database. Three independent PostgreSQL servers can all listen on port 5432 internally because Windows exposes them through three different ports.

All connection rows use **PostgreSQL**, host **127.0.0.1**. Use these settings from a desktop client on the same Windows PC. Pick the actual value from the local entry specified, never the name of the variable.

| Saved connection | Port | Database | Username | Schema | Password source |
|---|---|---|---|---|---|
| Nexus primary | 15432 | nexus | nexus | nexus_portal | Root `.env` → `CM_DB_PASSWORD` |
| Shared backups | 25432 | continuity | continuity | public | Root `.env` → `CM_BACKUP_PASSWORD` |
| Incident archive | 35432 | investigations | cm_investigator | investigation_history | File `infrastructure/history/secrets/investigator` |

The employee and manager passwords are application logins. They cannot log into PostgreSQL. The history role is **cm_investigator**. Keep its separate bootstrap administrator credential private. Never paste secrets into chat, connection URLs, screenshots or scripts committed to Git.

## Step 1 · Let the applications initialize storage

Use the [Windows run guide](start.md). Start Nexus and continuity in separate terminals. Start the investigator for the third database. The main portal and continuity use Flyway to apply numbered SQL migrations. The history container creates a dedicated role and schema on its first initialization. The investigator creates and updates its tables on startup.

In a spare window run the first command for the employee systems. Run the second after starting the investigator.

```powershell
docker compose --profile continuity ps
docker compose -f infrastructure/history/compose.yaml ps
```

Look for **db**, **continuity-db**, **objects** and **history-db**. Confirm the port mappings and PostgreSQL health. If only Nexus is running, the backup and archive containers may be absent. You can connect one at a time.

## Step 2A · Register a server in pgAdmin

1. Open the desktop app. Its local master password, if requested, protects saved connections. The server password comes from the table above.
2. Right-click **Servers** and choose **Register → Server**. On **General**, enter a label such as **Nexus primary**.
3. Open **Connection**. Enter **Host name/address** as `127.0.0.1`, **Port** as `15432`, **Maintenance database** as `nexus`, and **Username** as `nexus`. Enter the matching password privately. Leave password saving off on a shared computer.
4. Select **Save**. Expand **Databases → nexus → Schemas → nexus_portal → Tables**. Right-click the database and open **Query Tool**.
5. Repeat with the backup and archive rows. Substitute all four connection fields and the password. Refresh the tree after a service first starts.

See the [pgAdmin server dialog](https://www.pgadmin.org/docs/pgadmin4/latest/server_dialog.html) for field descriptions.

## Step 2B · Create a connection in DBeaver

1. Choose **Database → New Database Connection** and select **PostgreSQL**.
2. Use host-based configuration. Copy **Host**, **Port**, **Database**, **Username** and the corresponding password from the mapping above. Start with `127.0.0.1`, `15432`, `nexus`, `nexus`.
3. Select **Test Connection**. DBeaver may offer its PostgreSQL driver on first use. Use the driver approved for your computer. Select **Finish** after a successful test.
4. In **Database Navigator**, expand your connection and the correct database, then **Schemas → nexus_portal → Tables**. Open an SQL editor on that connection.
5. Repeat for **continuity** and **investigations**. Make the connection names distinct so you can see which database an editor is using.

See the [DBeaver connection wizard](https://dbeaver.com/docs/dbeaver/Create-Connection/). Use one client or the other. The applications do not need either client running.

## Step 3 · Verify the right connection

Run this in each connection. Every example in this guide reads data only. Development roles have broader privileges than these queries need.

```sql
SELECT current_database() AS database_name, current_user AS login,
       current_schema() AS default_schema;

SELECT table_schema, table_name
FROM information_schema.tables
WHERE table_schema IN ('nexus_portal', 'public', 'investigation_history')
  AND table_type = 'BASE TABLE'
ORDER BY table_schema, table_name;
```

A desktop client can default to **public** even when the portal connects to **nexus_portal**. The queries below explicitly name their schema. Do not change the server search path to fix an empty tree.

## Step 4 · Follow a document through the system

Upload one Shared and one Private fictional file. Use the **Nexus primary** editor. The application stores document identity and visibility in one table, and a row per revision in another. The uploaded bytes live in the SeaweedFS bucket named **documents**.

```sql
SELECT d.id, d.classification, v.revision, v.size_bytes, v.checksum
FROM nexus_portal.documents AS d
JOIN nexus_portal.document_versions AS v ON v.document_id = d.id
ORDER BY v.created_at DESC
LIMIT 10;
```

Note the shared file ID, revision and checksum. Wait for the backup screen to report a successful check. Switch to **Shared backups** and run these queries.

```sql
SELECT checked_at, sync_status, skipped FROM public.sync_state;

SELECT id, revision, octet_length(body) AS size_bytes, checksum
FROM public.copies
ORDER BY modified_at DESC
LIMIT 10;
```

A selected shared revision should have matching ID, revision, byte count and checksum. A private item should never be copied. Only the latest eligible revision is retained. A file can be absent because of the 20 MiB budget or an unsuccessful verification. The query avoids dumping file contents.

## Step 5 · Trace leave and incident records

On **Shared backups**, inspect the request lifecycle. On **Nexus primary**, use the second query in its own editor. Compare `leave_id` with the primary `id` after submission. A backup receipt marked SUBMITTED can still correspond to a PENDING manager decision.

```sql
SELECT q.id, q.status, q.leave_id, e.attempt, e.detail, e.recorded_at
FROM public.deferred_leave AS q
JOIN public.leave_events AS e ON e.request_id = q.id
ORDER BY e.recorded_at DESC
LIMIT 20;
```

```sql
SELECT id, request_key, starts, ends, status
FROM nexus_portal.leave_requests
ORDER BY created_at DESC
LIMIT 10;
```

On **Incident archive**, run the next query. A zero count on a fresh PC is normal. The archive imports eligible local incident reports, not the portfolio or recovery benchmark files.

```sql
SELECT application, origin, target, count(*) AS incidents,
       count(*) FILTER (WHERE resolved IS NULL) AS without_resolution
FROM investigation_history.incidents
GROUP BY application, origin, target
ORDER BY application, origin, target;
```

An unresolved archived event is not proof of a current outage. Check the detector for live status.

## Storage ownership and locations

| System | How it connects | What persists |
|---|---|---|
| Nexus | Spring datasource and Flyway in `portal.ps1` | Volume `pg` holds employees, leave, documents, versions, pending uploads and retry keys |
| SeaweedFS | AWS S3 client at `http://127.0.0.1:18333` | Volume `objects` holds original bytes. This is an object API, so pgAdmin cannot browse it |
| Continuity | Spring datasource plus a read-only source connection in `platform/continuity-service/src/main/resources/application.properties` | Volume `continuity` holds selected bytes, sync state, queue and audit events |
| Investigator | Python psycopg in `ai/investigator/history.py` | Volume `history` holds application registrations, incidents, investigations and review receipts |
| Detector and dashboard | Detector keeps recent events in memory. Dashboard reads service APIs | Neither needs another SQL connection |
| Monitoring | Prometheus scrapes the detector. Grafana queries configured sources | Separate metrics and Grafana volumes. Loki and Tempo are optional lab services |
| Local AI and MCP | Local model files and constrained service calls | No separate vector database. Embeddings are computed per question |

Compose prefixes volume names with the project name. Do not connect to ports shown by disposable lab runs. Their data disappears at teardown. Browser tests use `nexus_tests`, and development continuity tests use `continuity_tests`. Keep both separate from the serving schemas.

## If the database connection fails

- **Connection refused** usually means the container is stopped, the mapped port is wrong, or Docker is starting. Check `docker compose --profile continuity ps`.
- **Password authentication failed** means you reached a server. Recheck the row, username and local secret. An existing PostgreSQL volume retains its initialized password even if you edit the file. Recover the matching secret before attempting a planned rotation.
- **Database exists but no application tables** usually means the Java service has not completed Flyway startup or the wrong schema is selected. Check the application terminal. Do not create replacement tables manually.
- **Port already in use** calls for checking the existing listener before starting another instance. Within a Compose network services use their internal names and ports. The table above applies to desktop clients on Windows.
- **Moving to a second PC** starts an independent empty environment. Git carries migrations and code. To preserve actual data you would need a planned database and object-store backup and restore. This project does not replicate across developer machines.
