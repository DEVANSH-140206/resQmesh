// =============================================================================
// ResQMesh Supabase Edge Function: register-device
// Description: Registers or updates device presence in the mesh topology.
//              Enforces authenticated gateway role and validates device fields.
// =============================================================================

import { serve } from "https://deno.land/std@0.168.0/http/server.ts";
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.39.0";

export const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
};

export interface DeviceRegistrationRequest {
  device_id: string;
  device_name?: string | null;
  device_type?: "GATEWAY_NODE" | "PEER_NODE" | "AUTHORING_NODE";
  last_seen?: number;
  first_seen?: number;
  total_hops_relayed?: number;
  last_known_latitude?: number | null;
  last_known_longitude?: number | null;
  is_online?: boolean;
}

export async function handleRegisterDeviceRequest(req: Request): Promise<Response> {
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

    const body: DeviceRegistrationRequest = await req.json();
    if (!body.device_id || typeof body.device_id !== "string" || body.device_id.trim() === "") {
      return new Response(JSON.stringify({ error: "Validation failed: device_id is required" }), {
        status: 400,
        headers: { ...corsHeaders, "Content-Type": "application/json" },
      });
    }

    const now = Date.now();
    const deviceRecord = {
      device_id: body.device_id.trim(),
      device_name: body.device_name || body.device_id.trim(),
      device_type: body.device_type || "PEER_NODE",
      last_seen: body.last_seen || now,
      first_seen: body.first_seen || now,
      total_hops_relayed: body.total_hops_relayed ?? 0,
      last_known_latitude: body.last_known_latitude ?? null,
      last_known_longitude: body.last_known_longitude ?? null,
      is_online: body.is_online ?? true,
    };

    const supabase = createClient(supabaseUrl, supabaseServiceKey);
    const { error: upsertError } = await supabase.from("devices").upsert(deviceRecord, {
      onConflict: "device_id",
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
        status: "registered",
        device_id: deviceRecord.device_id,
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
  serve((req: Request) => handleRegisterDeviceRequest(req));
}
