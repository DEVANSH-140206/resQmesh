-- =============================================================================
-- ResQMesh Supabase Migration: 002_add_dispatcher_controls.sql
-- Description: Extends the incidents table to support Emergency Command Center
--              dispatcher operations: incident status workflow, team assignment,
--              dispatcher notes, and lifecycle timestamps.
-- Notice:      Proposed for review alongside Prompt 5 Web Emergency Command Center.
-- =============================================================================

-- 1. Add status and dispatcher tracking columns
ALTER TABLE public.incidents
    ADD COLUMN IF NOT EXISTS status TEXT NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'ACKNOWLEDGED', 'ASSIGNED', 'RESOLVED')),
    ADD COLUMN IF NOT EXISTS assigned_to TEXT,
    ADD COLUMN IF NOT EXISTS dispatcher_notes TEXT,
    ADD COLUMN IF NOT EXISTS acknowledged_at BIGINT,
    ADD COLUMN IF NOT EXISTS resolved_at BIGINT,
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ DEFAULT timezone('utc'::text, now());

-- 2. Create index on status for high-speed dashboard filtering
CREATE INDEX IF NOT EXISTS idx_incidents_status ON public.incidents (status);
CREATE INDEX IF NOT EXISTS idx_incidents_assigned_to ON public.incidents (assigned_to);

-- 3. Automatic updated_at trigger
CREATE OR REPLACE FUNCTION public.handle_incidents_updated_at()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = timezone('utc'::text, now());
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS tr_incidents_updated_at ON public.incidents;
CREATE TRIGGER tr_incidents_updated_at
    BEFORE UPDATE ON public.incidents
    FOR EACH ROW
    EXECUTE FUNCTION public.handle_incidents_updated_at();

-- 4. Enable Supabase Realtime for incidents table
-- Allows authenticated dispatchers to receive live postgres_changes events
ALTER PUBLICATION supabase_realtime ADD TABLE public.incidents;
