# ResQMesh Backend & Supabase Integration Guide

This directory contains the database schema, security policies, Edge Function, and setup documentation for integrating ResQMesh Android Gateway devices and the Emergency Command Center Dashboard with Supabase PostgreSQL and its PostgREST/Realtime APIs.

---

## Architecture Overview

```mermaid
flowchart TD
    subgraph Offline Mesh Zone
        NodeA["Phone A (Victim)<br/>No Internet"] -->|"Nearby Connections (P2P Cluster)"| Relay["Phone B (Relay)<br/>No Internet"]
        Relay -->|"Nearby Connections"| GatewayNode["Phone C (Gateway Device)<br/>Room Database"]
    end

    subgraph Internet Connectivity
        GatewayNode -->|"Network Connectivity Observer"| OnlineCheck{"Internet Available?"}
        OnlineCheck -->|"No"| OutboxStore["Persisted in Room Gateway Outbox<br/>Status: PENDING_UPLOAD"]
        OutboxStore -->|"When Connected / WorkManager"| GatewayUploader["Gateway Upload Worker<br/>Idempotent HTTPS POST"]
        OnlineCheck -->|"Yes"| GatewayUploader
    end

    subgraph Supabase Cloud Backend
        GatewayUploader -->|"HTTPS POST (Bearer JWT Access Token)"| EdgeFn["Supabase Edge Function<br/>/functions/v1/upload-incident"]
        EdgeFn -->|"Verify JWT & app_metadata.role == gateway"| Validation{"Valid?"}
        Validation -->|"No"| Err401["401 Unauthorized / 403 Forbidden"]
        Validation -->|"Yes"| IdempotentUpsert["Idempotent Insert / Upsert<br/>service_role (Server-Side Only)"]
        IdempotentUpsert --> IncidentsTable[("PostgreSQL: public.incidents<br/>PK: message_id")]
    end

    subgraph Command Center Dashboard
        CommandCenter["Emergency Command Center<br/>(React / Vite Dashboard)"] -->|"Authenticated Read/Update (JWT: role=dispatcher)"| IncidentsTable
        IncidentsTable -.->|"Live Postgres Changes (WebSocket)"| CommandCenter
    end
```

---

## Security Model & Threat Mitigation

### 1. Threat: Fabrication by Arbitrary Users with Public Anon Key
- In standard Supabase client setups, the `anon` key is bundled into mobile apps or public web frontends and is accessible to any user who inspects client assets.
- If RLS permits `TO anon` for `INSERT`, **any malicious actor with the anon key could spam fabricated emergency alerts directly into the database**, overloading first responders.

### 2. Mitigation: Dual-Layer Gateway Authentication
1. **Direct PostgREST Anon Access is Revoked**:
   - `REVOKE ALL ON public.incidents FROM anon;`
   - Anonymous requests possessing only the public anon key receive `401 Unauthorized` / `403 Forbidden` if attempting to query or write directly to `public.incidents`.
2. **Server-Side Edge Function (`upload-incident`)**:
   - Sits in front of the database.
   - Cryptographically verifies the caller's Supabase access token (JWT) via Supabase Auth (`getUser`).
   - Strictly enforces server-assigned `user.app_metadata.role === "gateway"` (rejecting any role supplied in user-editable metadata or request payload).
   - Rejects the public anon key as proof of gateway authorization.
   - Validates latitude (-90 to 90), longitude (-180 to 180), timestamps, and non-empty IDs.
   - Executes idempotent insertion using the protected server-side `service_role` key.
   - **The `service_role` key never leaves the Supabase server.**

---

## Step 1: Create a Supabase Project

1. Navigate to [Supabase](https://supabase.com) and sign in or create an account.
2. Click **New Project**.
3. Fill in the project details:
   - **Name**: `ResQMesh`
   - **Database Password**: Choose a strong password and save it securely.
   - **Region**: Select the region closest to your operational deployment.
4. Wait approximately 1–2 minutes for the database cluster to provision.
5. In **Authentication > Providers > Email**, ensure Email sign-in is enabled. (For closed operational deployments, toggle off "Confirm email" or pre-confirm users upon creation).

---

## Step 2: Execute SQL Migrations

The database schema is organized into two sequential, compatible migrations:

1. In the Supabase project dashboard, open the **SQL Editor** from the left navigation menu.
2. **First Migration**: Open [`001_create_incidents.sql`](supabase/migrations/001_create_incidents.sql), copy its entire contents, paste into the SQL Editor, and click **Run**.
   - Creates the `public.incidents` table with idempotency constraints, geographic bounds, and indexes.
   - Enables RLS, revokes public access from `anon`, and configures gateway-only `INSERT` and dispatcher-only `SELECT`/`UPDATE` policies.
3. **Second Migration**: Open [`002_add_dispatcher_controls.sql`](supabase/migrations/002_add_dispatcher_controls.sql), copy its entire contents, paste into the SQL Editor, and click **Run**.
   - Adds dispatcher lifecycle columns: `status`, `assigned_to`, `dispatcher_notes`, `acknowledged_at`, `resolved_at`, and `updated_at`.
   - Creates an automated trigger (`handle_incidents_updated_at`) enforcing server-side UTC timestamps on update.
   - Enables Supabase Realtime publication for live incident status streaming.

*(If using Supabase CLI, you can link the project and execute `supabase db push`).*

---

## Step 3: Deploy the Edge Function

The `upload-incident` Edge Function handles authenticated gateway ingest:

```bash
# 1. From the backend/ directory, link your remote Supabase project
supabase link --project-ref your-project-id

# 2. Deploy the Edge Function (no custom secrets needed; Supabase auto-injects URL, anon key, and service_role key)
supabase functions deploy upload-incident --no-verify-jwt
```

> **Note**: Custom static secrets (such as legacy `GATEWAY_SHARED_SECRET`) are **not required**. The Edge Function verifies short-lived Supabase Auth JWTs dynamically using `auth.getUser(token)`. Deploying with `--no-verify-jwt` routes unauthenticated requests directly to the Edge Function, allowing it to return structured JSON 401/403 responses.

---

## Step 4: Provision Gateway & Dispatcher Users

To maintain strict security boundaries, users must be created through the standard **Supabase Auth Dashboard** (or via Supabase Admin API), and then assigned server-controlled `app_metadata` roles. 

> **Important**: Do not manually insert rows directly into `auth.users` in production. Always create accounts through Supabase Auth to guarantee proper salt hashing, instance isolation, and trigger initialization.

### A. Create the Accounts
1. Go to **Authentication > Users** in the Supabase Console.
2. Click **Add user** > **Create user**.
3. Create accounts for your field gateways and dispatchers (e.g. `gateway-station-1@resqmesh.local` and `dispatcher.vance@resqmesh.gov`).

### B. Assign Server-Controlled Roles via SQL Editor
Run the following SQL in the **SQL Editor** to assign the immutable `role` in `app_metadata` (users cannot edit their own `app_metadata`):

```sql
-- Assign gateway role
UPDATE auth.users
SET raw_app_meta_data = raw_app_meta_data || '{"role": "gateway"}'::jsonb
WHERE email = 'gateway-station-1@resqmesh.local';

-- Assign dispatcher role
UPDATE auth.users
SET raw_app_meta_data = raw_app_meta_data || '{"role": "dispatcher"}'::jsonb
WHERE email = 'dispatcher.vance@resqmesh.gov';
```

---

## Step 5: Client Configuration

### Android Gateway Device (`local.properties`)
ResQMesh Android connects using public project endpoints; credentials are never hardcoded in version control:

1. In the Android project root, open or create `local.properties`:
   ```properties
   supabase.url=https://xyzprojectid.supabase.co
   supabase.anon.key=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...
   ```
2. When launching the app, toggle on **Gateway Mode** on the Gateway tab and enroll the device using the provisioned gateway email and password.
3. The app encrypts the resulting short-lived access token and refresh token in the hardware-backed **Android Keystore (AES-256-GCM)**. Tokens are refreshed proactively every 60 seconds.

### Emergency Command Center Dashboard (`dashboard/.env`)
1. In `dashboard/`, copy `.env.example` to `.env`:
   ```properties
   VITE_APP_MODE=supabase
   VITE_SUPABASE_URL=https://xyzprojectid.supabase.co
   VITE_SUPABASE_ANON_KEY=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...
   ```
2. Run `npm run dev` or build the production bundle with `npm run build`.
3. Log in using the provisioned dispatcher credentials to monitor, acknowledge, and resolve incoming mesh incidents in real time.

---

## Step 6: How Gateway Upload Works & Idempotency

1. **Role Selection**: A user toggles **Gateway Mode** in the app UI. (Disabled by default on victim and peer relay nodes).
2. **Outbox Persistence**: When an SOS is received over Nearby Connections or created locally, the gateway persists a queue record in Room with status `PENDING_UPLOAD`.
3. **Durable Scheduling via WorkManager**:
   - `GatewayUploadWorker` executes with `Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()`.
   - Enqueued using `ExistingWorkPolicy.KEEP` to ensure **no duplicate or overlapping upload jobs**.
   - Survives process death, Activity destruction, and device reboot.
4. **Idempotent Upsert & 409 Disambiguation**:
   - Every incident upload uses `message_id` as primary idempotency key.
   - If Supabase returns HTTP 200/201 with duplicate reconciliation or HTTP 409 strictly indicating unique violation (`23505` on `incidents_pkey`), the item is confirmed as accepted (`UPLOADED`).
   - If an HTTP 409 occurs due to another constraint (e.g. check violation), it is strictly treated as an unrecoverable `ClientError` / `UPLOAD_FAILED`.
5. **Decoupled Status**:
   - Successful upload marks the gateway outbox record as `UPLOADED`.
   - The message's original mesh delivery status (`SENT`, `FORWARDED`, `TRANSFERRED_TO_PEER`) is **never mutated** by backend activity.

---

## Step 7: Dispatcher Action Tracking Notice

The current schema in `002_add_dispatcher_controls.sql` provides **in-row status and lifecycle timestamp tracking**:
- `status`: `PENDING` -> `ACKNOWLEDGED` -> `ASSIGNED` -> `RESOLVED`.
- `acknowledged_at` & `resolved_at`: UTC epoch milliseconds recorded upon state change.
- `assigned_to` & `dispatcher_notes`: Current assignee and tactical notes.
- `updated_at`: Enforced automatically by database trigger `tr_incidents_updated_at`.

> **Note on Audit Trails**: The current implementation is an **in-row state tracker**, not an immutable, append-only history log. Each update modifies the current state of the incident row. If multi-event historical audit logging (capturing every individual reassignment or note edit over time) is mandated by statutory compliance, an append-only `incident_audit_events` table can be introduced in a future migration.

---

## Step 8: Security & Role Matrix

| Actor | Credentials Used | Permissions on `public.incidents` | Restrictions |
|---|---|---|---|
| **Public User / Decompiled App** | `anon` key only | **NONE** (`REVOKE ALL`) | Cannot insert, view, update, or delete. |
| **Designated Android Gateway** | JWT Auth Token (`role: gateway`) | `INSERT` only via Edge Function / PostgREST | Cannot `SELECT` or view other victims' incidents; cannot `UPDATE` or `DELETE`. |
| **Command Center Dispatcher** | JWT Auth Token (`role: dispatcher`) | `SELECT`, `UPDATE` (status, notes, assignee) | Authenticated staff only. Cannot insert fake raw incidents directly without gateway role. |
| **Backend Worker / Admin** | `service_role` (Server-Side Only) | Full CRUD | Never bundled into Android APK or dashboard assets. |
