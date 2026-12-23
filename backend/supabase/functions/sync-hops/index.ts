// =============================================================================
// ResQMesh Supabase Edge Function: sync-hops
// Description: Synchronizes confirmed mesh hop events for emergency messages.
//              Verifies gateway authorization, validates hop structures,
//              and executes idempotent upsert into public.message_hops using service_role.
// =============================================================================

import { serve } from "https://deno.land/std@0.168.0/http/server.ts";
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.39.0";

export const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
};

export interface SyncHopsRequest {
  gateway_id: string;
  hops: Array<{
    id?: string;
    message_id: string;
    sender_device: string;
    receiving_device: string;
    hop_number: number;
    timestamp: number;
    latitude?: number | null;
    longitude?: number | null;
    event_type: string;
  }>;
}

export async function handleSyncHopsRequest(req: Request): Promise<Response> {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }

  if (req.method !== "POST") {
    return new Response(JSON.stringify({ error: "Method not allowed" }), {
      status: 405,
      headers: { ...corsHeaders, "Content-Type": "application/json" },
    });
  }

  try {
    const authHeader = req.headers.get("authorization") || req.headers.get("Authorization") || "";
    if (!authHeader.startsWith("Bearer ")) {
      return new Response(JSON.stringify({ error: "Unauthorized: Bearer token required" }), {
        status: 401,
        headers: { ...corsHeaders, "Content-Type": "application/json" },
      });
    }

    const token = authHeader.replace(/^Bearer\s+/i, "").trim();
    const envAnonKey = typeof Deno !== "undefined" ? Deno.env.get("SUPABASE_ANON_KEY") ?? "" : "";
    if (envAnonKey && token === envAnonKey) {
      return new Response(JSON.stringify({ error: "Forbidden: Anon key not permitted for gateway operations" }), {
        status: 403,
        headers: { ...corsHeaders, "Content-Type": "application/json" },
      });
    }

    const supabaseUrl = typeof Deno !== "undefined" ? Deno.env.get("SUPABASE_URL") ?? "" : "";
    const supabaseServiceKey = typeof Deno !== "undefined" ? Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "" : "";
    const authClient = createClient(supabaseUrl, envAnonKey, {
      auth: { persistSession: false, autoRefreshToken: false },
    });

    const { data: { user }, error: authError } = await authClient.auth.getUser(token);
    if (!user || authError || user.app_metadata?.role !== "gateway") {
      return new Response(JSON.stringify({ error: "Forbidden: Gateway role required" }), {
        status: 403,
        headers: { ...corsHeaders, "Content-Type": "application/json" },
      });
    }

    const body: SyncHopsRequest = await req.json();
    if (!body.hops || !Array.isArray(body.hops) || body.hops.length === 0) {
      return new Response(JSON.stringify({ error: "Validation failed: hops array must not be empty" }), {
        status: 400,
        headers: { ...corsHeaders, "Content-Type": "application/json" },
      });
    }

    const validEventTypes = new Set([
      "CREATED",
      "SENT_TO_PEER",
      "RECEIVED_FROM_PEER",
      "FORWARDED_TO_PEER",
      "GATEWAY_UPLOADED",
    ]);

    const sanitizedRows = [];
    for (const hop of body.hops) {
      if (!hop.message_id || !hop.sender_device || !hop.receiving_device || typeof hop.hop_number !== "number") {
        return new Response(JSON.stringify({ error: "Validation failed: invalid hop fields" }), {
          status: 400,
          headers: { ...corsHeaders, "Content-Type": "application/json" },
        });
      }
      if (!validEventTypes.has(hop.event_type)) {
        return new Response(JSON.stringify({ error: `Validation failed: invalid event_type ${hop.event_type}` }), {
          status: 400,
          headers: { ...corsHeaders, "Content-Type": "application/json" },
        });
      }

      sanitizedRows.push({
        id: hop.id || `${hop.message_id}_${hop.sender_device}_${hop.receiving_device}_${hop.event_type}`,
        message_id: hop.message_id,
        sender_device: hop.sender_device,
        receiving_device: hop.receiving_device,
        hop_number: hop.hop_number,
        timestamp: hop.timestamp,
        latitude: hop.latitude ?? null,
        longitude: hop.longitude ?? null,
        event_type: hop.event_type,
        gateway_id: body.gateway_id || "GATEWAY",
      });
    }

    const supabase = createClient(supabaseUrl, supabaseServiceKey);
    const { error: upsertError } = await supabase.from("message_hops").upsert(sanitizedRows, {
      onConflict: "message_id,sender_device,receiving_device,event_type",
      ignoreDuplicates: false,
    });

    if (upsertError) {
      return new Response(JSON.stringify({ error: upsertError.message }), {
        status: 500,
        headers: { ...corsHeaders, "Content-Type": "application/json" },
      });
    }

    return new Response(
      JSON.stringify({
        status: "synced",
        synced_count: sanitizedRows.length,
      }),
      {
        status: 200,
        headers: { ...corsHeaders, "Content-Type": "application/json" },
      }
    );
  } catch (err: unknown) {
    const message = err instanceof Error ? err.message : "Unknown error";
    return new Response(JSON.stringify({ error: message }), {
      status: 500,
      headers: { ...corsHeaders, "Content-Type": "application/json" },
    });
  }
}

if (typeof Deno !== "undefined" && typeof serve === "function") {
  serve((req: Request) => handleSyncHopsRequest(req));
}
