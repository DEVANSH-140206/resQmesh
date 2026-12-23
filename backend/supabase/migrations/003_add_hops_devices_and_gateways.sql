-- =============================================================================
-- ResQMesh Supabase Migration: 003_add_hops_devices_and_gateways.sql
-- Description: Creates message_hops, devices, and gateway_uploads tables for
--              end-to-end hop tracking, real mesh device registry, multi-gateway
--              idempotent delivery tracking, and Supabase Realtime pub/sub.
-- =============================================================================

-- 1. Table: public.message_hops
-- Records every physical confirmed hop in an emergency message's journey.
CREATE TABLE IF NOT EXISTS public.message_hops (
    id TEXT PRIMARY KEY,
    message_id TEXT NOT NULL REFERENCES public.incidents(message_id) ON DELETE CASCADE,
    sender_device TEXT NOT NULL,
    receiving_device TEXT NOT NULL,
    hop_number INTEGER NOT NULL CHECK (hop_number >= 0),
    timestamp BIGINT NOT NULL,
    latitude DOUBLE PRECISION CHECK (latitude IS NULL OR (latitude >= -90.0 AND latitude <= 90.0)),
    longitude DOUBLE PRECISION CHECK (longitude IS NULL OR (longitude >= -180.0 AND longitude <= 180.0)),
    event_type TEXT NOT NULL CHECK (event_type IN ('CREATED', 'SENT_TO_PEER', 'RECEIVED_FROM_PEER', 'FORWARDED_TO_PEER', 'GATEWAY_UPLOADED')),
    gateway_id TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT timezone('utc'::text, now()),

    -- Idempotency constraint preventing duplicate hop entries
    CONSTRAINT uq_message_hop_event UNIQUE (message_id, sender_device, receiving_device, event_type)
);

CREATE INDEX IF NOT EXISTS idx_message_hops_message_id ON public.message_hops (message_id);
CREATE INDEX IF NOT EXISTS idx_message_hops_timestamp ON public.message_hops (timestamp ASC, hop_number ASC);
CREATE INDEX IF NOT EXISTS idx_message_hops_sender ON public.message_hops (sender_device);
CREATE INDEX IF NOT EXISTS idx_message_hops_receiver ON public.message_hops (receiving_device);

-- 2. Table: public.devices
-- Tracks real participating nodes in the mesh topology (authoring, relay, or gateway nodes).
CREATE TABLE IF NOT EXISTS public.devices (
    device_id TEXT PRIMARY KEY,
    device_name TEXT,
    device_type TEXT NOT NULL DEFAULT 'PEER_NODE' CHECK (device_type IN ('GATEWAY_NODE', 'PEER_NODE', 'AUTHORING_NODE')),
    last_seen BIGINT NOT NULL,
    first_seen BIGINT NOT NULL,
    total_hops_relayed INTEGER NOT NULL DEFAULT 0 CHECK (total_hops_relayed >= 0),
    last_known_latitude DOUBLE PRECISION CHECK (last_known_latitude IS NULL OR (last_known_latitude >= -90.0 AND last_known_latitude <= 90.0)),
    last_known_longitude DOUBLE PRECISION CHECK (last_known_longitude IS NULL OR (last_known_longitude >= -180.0 AND last_known_longitude <= 180.0)),
    is_online BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ NOT NULL DEFAULT timezone('utc'::text, now()),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT timezone('utc'::text, now())
);

CREATE INDEX IF NOT EXISTS idx_devices_last_seen ON public.devices (last_seen DESC);
CREATE INDEX IF NOT EXISTS idx_devices_device_type ON public.devices (device_type);

-- 3. Table: public.gateway_uploads
-- Tracks individual gateway delivery events when multiple gateways potentially upload the same SOS.
CREATE TABLE IF NOT EXISTS public.gateway_uploads (
    id BIGSERIAL PRIMARY KEY,
    message_id TEXT NOT NULL REFERENCES public.incidents(message_id) ON DELETE CASCADE,
    gateway_id TEXT NOT NULL,
    uploaded_at BIGINT NOT NULL,
    delivery_status TEXT NOT NULL DEFAULT 'DELIVERED',
    client_ip TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT timezone('utc'::text, now()),

    -- Idempotency constraint: A gateway records at most one upload receipt per message
    CONSTRAINT uq_gateway_message_upload UNIQUE (message_id, gateway_id)
);

CREATE INDEX IF NOT EXISTS idx_gateway_uploads_message_id ON public.gateway_uploads (message_id);
CREATE INDEX IF NOT EXISTS idx_gateway_uploads_gateway_id ON public.gateway_uploads (gateway_id);

-- 4. Automatic updated_at trigger for devices
CREATE OR REPLACE FUNCTION public.handle_devices_updated_at()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = timezone('utc'::text, now());
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS tr_devices_updated_at ON public.devices;
CREATE TRIGGER tr_devices_updated_at
    BEFORE UPDATE ON public.devices
    FOR EACH ROW
    EXECUTE FUNCTION public.handle_devices_updated_at();

-- 5. Row Level Security Configuration
ALTER TABLE public.message_hops ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.devices ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.gateway_uploads ENABLE ROW LEVEL SECURITY;

-- Allow reading incidents, message hops, devices, and gateway uploads from Command Center
CREATE POLICY "Allow reading incidents in command center"
    ON public.incidents
    FOR SELECT
    TO anon, authenticated
    USING (true);

CREATE POLICY "Allow reading message hops in command center"
    ON public.message_hops
    FOR SELECT
    TO anon, authenticated
    USING (true);

CREATE POLICY "Allow reading devices in command center"
    ON public.devices
    FOR SELECT
    TO anon, authenticated
    USING (true);

CREATE POLICY "Allow reading gateway uploads in command center"
    ON public.gateway_uploads
    FOR SELECT
    TO anon, authenticated
    USING (true);

-- Authenticated gateway or service_role can insert/update message hops, devices, and gateway uploads
CREATE POLICY "Allow authenticated gateway to insert message hops"
    ON public.message_hops
    FOR INSERT
    TO authenticated
    WITH CHECK (
        auth.jwt() ->> 'role' = 'gateway'
        OR (auth.jwt() -> 'app_metadata' ->> 'role') = 'gateway'
        OR auth.role() = 'service_role'
    );

CREATE POLICY "Allow authenticated gateway to manage devices"
    ON public.devices
    FOR ALL
    TO authenticated
    USING (
        auth.jwt() ->> 'role' = 'gateway'
        OR (auth.jwt() -> 'app_metadata' ->> 'role') = 'gateway'
        OR auth.role() = 'service_role'
    )
    WITH CHECK (
        auth.jwt() ->> 'role' = 'gateway'
        OR (auth.jwt() -> 'app_metadata' ->> 'role') = 'gateway'
        OR auth.role() = 'service_role'
    );

CREATE POLICY "Allow authenticated gateway to record gateway uploads"
    ON public.gateway_uploads
    FOR INSERT
    TO authenticated
    WITH CHECK (
        auth.jwt() ->> 'role' = 'gateway'
        OR (auth.jwt() -> 'app_metadata' ->> 'role') = 'gateway'
        OR auth.role() = 'service_role'
    );

-- 6. Enable Supabase Realtime for hops, devices, and gateway uploads
ALTER PUBLICATION supabase_realtime ADD TABLE public.message_hops;
ALTER PUBLICATION supabase_realtime ADD TABLE public.devices;
ALTER PUBLICATION supabase_realtime ADD TABLE public.gateway_uploads;
