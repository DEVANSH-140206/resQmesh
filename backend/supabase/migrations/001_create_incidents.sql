-- =============================================================================
-- ResQMesh Supabase Migration: 001_create_incidents.sql
-- Description: Creates the incidents table for offline SOS alerts uploaded by
--              designated ResQMesh gateway devices, with RLS security policies,
--              indexes, and data validation constraints.
-- =============================================================================

-- 1. Create table
CREATE TABLE IF NOT EXISTS public.incidents (
    -- Unique identifier originated by the authoring node. Primary key guarantees idempotency.
    message_id TEXT PRIMARY KEY,

    -- Originating sender identifier (e.g. node ID or public device hash)
    sender_id TEXT NOT NULL,

    -- Emergency classification (SOS, MEDICAL, FIRE, FLOOD, EARTHQUAKE, OTHER)
    emergency_type TEXT NOT NULL,

    -- Optional human-readable message or situational description
    emergency_message TEXT,

    -- WGS84 Geographic coordinates with valid range constraints
    latitude DOUBLE PRECISION CHECK (latitude IS NULL OR (latitude >= -90.0 AND latitude <= 90.0)),
    longitude DOUBLE PRECISION CHECK (longitude IS NULL OR (longitude >= -180.0 AND longitude <= 180.0)),

    -- Original creation timestamp on the authoring device (UTC epoch milliseconds)
    original_timestamp BIGINT NOT NULL,

    -- Timestamp when the gateway device received or queued this alert (UTC epoch milliseconds)
    received_at BIGINT NOT NULL,

    -- Mesh hop count at the time of gateway reception (0 for local, >=1 for relayed)
    hop_count INTEGER NOT NULL CHECK (hop_count >= 0),

    -- Maximum hops permitted by the protocol
    max_hops INTEGER NOT NULL CHECK (max_hops >= 0),

    -- Expiration timestamp computed at creation (UTC epoch milliseconds)
    expires_at BIGINT NOT NULL,

    -- Unique identifier of the gateway device that uploaded this incident
    gateway_id TEXT NOT NULL,

    -- Priority classification (CRITICAL, HIGH, MEDIUM, LOW)
    priority TEXT NOT NULL CHECK (priority IN ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW')),

    -- Origin relative to the gateway (CREATED_LOCALLY or RECEIVED_REMOTELY)
    origin TEXT NOT NULL CHECK (origin IN ('CREATED_LOCALLY', 'RECEIVED_REMOTELY')),

    -- Server-side insertion timestamp
    created_at TIMESTAMPTZ NOT NULL DEFAULT timezone('utc'::text, now())
);

-- 2. Create operational indexes for fast querying by Emergency Command Center
CREATE INDEX IF NOT EXISTS idx_incidents_original_timestamp ON public.incidents (original_timestamp DESC);
CREATE INDEX IF NOT EXISTS idx_incidents_emergency_type ON public.incidents (emergency_type);
CREATE INDEX IF NOT EXISTS idx_incidents_priority ON public.incidents (priority);
CREATE INDEX IF NOT EXISTS idx_incidents_gateway_id ON public.incidents (gateway_id);
CREATE INDEX IF NOT EXISTS idx_incidents_created_at ON public.incidents (created_at DESC);

-- 3. Row Level Security (RLS) Configuration
-- Default: deny all operations unless explicitly permitted by policy
ALTER TABLE public.incidents ENABLE ROW LEVEL SECURITY;

-- Revoke all public/anon direct access.
-- Public anon users CANNOT view, insert, update, or delete incidents directly.
-- An arbitrary person holding only the public anon key CANNOT submit fake incidents.
REVOKE ALL ON public.incidents FROM anon;

-- Gateway Upload Policy (Least Privilege & Authenticated):
-- Direct PostgREST INSERT requires an authenticated gateway credential.
-- Gateway identity is verified via JWT role claim ('gateway') or service-side function.
CREATE POLICY "Allow authenticated gateway incident uploads"
    ON public.incidents
    FOR INSERT
    TO authenticated
    WITH CHECK (
        (auth.jwt() ->> 'role' = 'gateway' OR (auth.jwt() -> 'app_metadata' ->> 'role') = 'gateway')
        AND message_id IS NOT NULL
        AND sender_id IS NOT NULL
        AND emergency_type IS NOT NULL
        AND gateway_id IS NOT NULL
    );

-- Command Center Read Policy:
-- Only authenticated users (e.g. emergency dispatchers logged into Command Center)
-- can view incident records.
CREATE POLICY "Allow command center dispatchers to view incidents"
    ON public.incidents
    FOR SELECT
    TO authenticated
    USING (
        auth.jwt() ->> 'role' = 'dispatcher'
        OR (auth.jwt() -> 'app_metadata' ->> 'role') = 'dispatcher'
        OR auth.role() = 'service_role'
    );

-- Privileged operations (UPDATE/DELETE/RESOLVE):
-- Reserved exclusively for authenticated dispatchers with dispatcher role or service_role key.
CREATE POLICY "Allow command center dispatchers to update incidents"
    ON public.incidents
    FOR UPDATE
    TO authenticated
    USING (
        auth.jwt() ->> 'role' = 'dispatcher'
        OR (auth.jwt() -> 'app_metadata' ->> 'role') = 'dispatcher'
        OR auth.role() = 'service_role'
    )
    WITH CHECK (
        auth.jwt() ->> 'role' = 'dispatcher'
        OR (auth.jwt() -> 'app_metadata' ->> 'role') = 'dispatcher'
        OR auth.role() = 'service_role'
    );
