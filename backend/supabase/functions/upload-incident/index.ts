// =============================================================================
// ResQMesh Supabase Edge Function: upload-incident
// Description: Server-side gateway incident and mesh hop ingestion endpoint.
//              Cryptographically verifies gateway access token via Supabase Auth,
//              enforces user.app_metadata.role === "gateway", validates payload
//              integrity, and executes idempotent upsert into public.incidents,
//              public.message_hops, public.devices, and public.gateway_uploads
//              using the server-side service_role key.
// =============================================================================

import { serve } from "https://deno.land/std@0.168.0/http/server.ts";
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.39.0";

export const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
};

export interface HopRequest {
  id?: string;
  message_id: string;
  sender_device: string;
  receiving_device: string;
  hop_number: number;
  timestamp: number;
  latitude?: number | null;
  longitude?: number | null;
  event_type: string;
  gateway_id?: string | null;
}

export interface DevicePresenceRequest {
  device_id: string;
  device_name?: string | null;
  device_type?: "GATEWAY_NODE" | "PEER_NODE" | "AUTHORING_NODE";
  last_seen?: number;
  latitude?: number | null;
  longitude?: number | null;
}

export interface IncidentRequest {
  message_id: string;
  sender_id: string;
  emergency_type: string;
  emergency_message?: string | null;
  latitude?: number | null;
  longitude?: number | null;
  original_timestamp: number;
  received_at: number;
  hop_count: number;
  max_hops: number;
  expires_at: number;
  gateway_id: string;
  priority: string;
  origin: string;
  hops?: HopRequest[];
  device?: DevicePresenceRequest;
}

export interface AuthUser {
  id: string;
  app_metadata?: Record<string, unknown>;
  user_metadata?: Record<string, unknown>;
}

export interface SupabaseAuthVerifier {
  getUser(token: string): Promise<{ data: { user: AuthUser | null }; error: { message: string } | null }>;
}

export interface IncidentDatabaseClient {
  findIncident(messageId: string): Promise<{ data: { message_id: string } | null; error: unknown }>;
  insertIncident(record: Record<string, unknown>): Promise<{ error: { code?: string; message: string } | null }>;
  insertHops?(hops: Record<string, unknown>[]): Promise<{ error: { code?: string; message: string } | null }>;
  registerDevice?(device: Record<string, unknown>): Promise<{ error: { code?: string; message: string } | null }>;
  recordGatewayUpload?(upload: Record<string, unknown>): Promise<{ error: { code?: string; message: string } | null }>;
}

export interface HandlerDependencies {
  authVerifier?: SupabaseAuthVerifier;
  dbClient?: IncidentDatabaseClient;
  anonKey?: string;
}

export async function handleUploadIncidentRequest(
  req: Request,
  deps?: HandlerDependencies
): Promise<Response> {
  // 1. Handle CORS preflight
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }

  // 2. Only allow POST requests
  if (req.method !== "POST") {
    return new Response(JSON.stringify({ error: "Method not allowed" }), {
      status: 405,
      headers: { ...corsHeaders, "Content-Type": "application/json" },
    });
  }

  try {
    // 3. Authenticate the gateway request
    const authHeader = req.headers.get("authorization") || req.headers.get("Authorization") || "";
    if (!authHeader.startsWith("Bearer ")) {
      return new Response(
        JSON.stringify({
          error: "Unauthorized: Missing or malformed Authorization header. Bearer token required.",
        }),
        {
          status: 401,
          headers: { ...corsHeaders, "Content-Type": "application/json" },
        }
      );
    }

    const token = authHeader.replace(/^Bearer\s+/i, "").trim();
    if (!token) {
      return new Response(
        JSON.stringify({
          error: "Unauthorized: Empty bearer token provided.",
        }),
        {
          status: 401,
          headers: { ...corsHeaders, "Content-Type": "application/json" },
        }
      );
    }

    // Never accept the public anon key as proof of gateway authorization
    const envAnonKey = typeof Deno !== "undefined" ? Deno.env.get("SUPABASE_ANON_KEY") ?? "" : "";
    const effectiveAnonKey = deps?.anonKey ?? envAnonKey;
    if (effectiveAnonKey && token === effectiveAnonKey) {
      return new Response(
        JSON.stringify({
          error: "Forbidden: Public anon key cannot be used as gateway authorization.",
        }),
        {
          status: 403,
          headers: { ...corsHeaders, "Content-Type": "application/json" },
        }
      );
    }

    // Cryptographically verify access token using Supabase Auth
    let user: AuthUser | null = null;
    let authErrorMessage: string | null = null;

    if (deps?.authVerifier) {
      const { data, error } = await deps.authVerifier.getUser(token);
      user = data.user;
      authErrorMessage = error?.message ?? null;
    } else {
      const supabaseUrl = typeof Deno !== "undefined" ? Deno.env.get("SUPABASE_URL") ?? "" : "";
      const authClient = createClient(supabaseUrl, effectiveAnonKey, {
        auth: { persistSession: false, autoRefreshToken: false },
      });
      const { data, error } = await authClient.auth.getUser(token);
      user = data.user;
      authErrorMessage = error?.message ?? null;
    }

    if (!user || authErrorMessage) {
      return new Response(
        JSON.stringify({
          error: "Unauthorized: Invalid or expired Supabase access token",
          details: authErrorMessage ?? "User session not found",
        }),
        {
          status: 401,
          headers: { ...corsHeaders, "Content-Type": "application/json" },
        }
      );
    }

    // Strictly require app_metadata.role === 'gateway'.
    const assignedRole = user.app_metadata?.role;
    if (assignedRole !== "gateway") {
      return new Response(
        JSON.stringify({
          error: "Forbidden: Gateway role required in app_metadata",
          currentRole: assignedRole ?? "none",
        }),
        {
          status: 403,
          headers: { ...corsHeaders, "Content-Type": "application/json" },
        }
      );
    }

    // 4. Parse and validate payload
    let body: IncidentRequest;
    try {
      body = await req.json();
    } catch {
      return new Response(JSON.stringify({ error: "Validation failed: invalid JSON body" }), {
        status: 400,
        headers: { ...corsHeaders, "Content-Type": "application/json" },
      });
    }

    if (!body.message_id || typeof body.message_id !== "string" || body.message_id.trim() === "") {
      return new Response(JSON.stringify({ error: "Validation failed: message_id is required" }), {
        status: 400,
        headers: { ...corsHeaders, "Content-Type": "application/json" },
      });
    }

    if (!body.sender_id || !body.emergency_type || !body.gateway_id) {
      return new Response(JSON.stringify({ error: "Validation failed: missing required fields" }), {
        status: 400,
        headers: { ...corsHeaders, "Content-Type": "application/json" },
      });
    }

    // Coordinate validation
    if (body.latitude !== null && body.latitude !== undefined) {
      if (typeof body.latitude !== "number" || body.latitude < -90.0 || body.latitude > 90.0) {
        return new Response(JSON.stringify({ error: "Validation failed: latitude out of range [-90, 90]" }), {
          status: 400,
          headers: { ...corsHeaders, "Content-Type": "application/json" },
        });
      }
    }

    if (body.longitude !== null && body.longitude !== undefined) {
      if (typeof body.longitude !== "number" || body.longitude < -180.0 || body.longitude > 180.0) {
        return new Response(JSON.stringify({ error: "Validation failed: longitude out of range [-180, 180]" }), {
          status: 400,
          headers: { ...corsHeaders, "Content-Type": "application/json" },
        });
      }
    }

    if (typeof body.hop_count !== "number" || body.hop_count < 0) {
      return new Response(JSON.stringify({ error: "Validation failed: hop_count must be >= 0" }), {
        status: 400,
        headers: { ...corsHeaders, "Content-Type": "application/json" },
      });
    }

    // Validate hops if present
    if (body.hops && Array.isArray(body.hops)) {
      for (const hop of body.hops) {
        if (!hop.message_id || !hop.sender_device || !hop.receiving_device || typeof hop.hop_number !== "number") {
          return new Response(JSON.stringify({ error: "Validation failed: invalid hop structure" }), {
            status: 400,
            headers: { ...corsHeaders, "Content-Type": "application/json" },
          });
        }
      }
    }

    // 5. Connect to Supabase using server-side service_role key
    if (deps?.dbClient) {
      const existing = await deps.dbClient.findIncident(body.message_id);
      if (existing.data) {
        return new Response(
          JSON.stringify({
            status: "duplicate_reconciled",
            message: "Incident already recorded on backend",
            message_id: body.message_id,
          }),
          {
            status: 200,
            headers: { ...corsHeaders, "Content-Type": "application/json" },
          }
        );
      }

      const insertResult = await deps.dbClient.insertIncident({
        message_id: body.message_id,
        sender_id: body.sender_id,
        emergency_type: body.emergency_type,
        emergency_message: body.emergency_message ?? null,
        latitude: body.latitude ?? null,
        longitude: body.longitude ?? null,
        original_timestamp: body.original_timestamp,
        received_at: body.received_at,
        hop_count: body.hop_count,
        max_hops: body.max_hops,
        expires_at: body.expires_at,
        gateway_id: body.gateway_id,
        priority: body.priority,
        origin: body.origin,
      });

      if (insertResult.error) {
        if (insertResult.error.code === "23505") {
          return new Response(
            JSON.stringify({
              status: "duplicate_reconciled",
              message_id: body.message_id,
            }),
            {
              status: 200,
              headers: { ...corsHeaders, "Content-Type": "application/json" },
            }
          );
        }
        return new Response(JSON.stringify({ error: insertResult.error.message }), {
          status: 500,
          headers: { ...corsHeaders, "Content-Type": "application/json" },
        });
      }

      return new Response(
        JSON.stringify({
          status: "created",
          message_id: body.message_id,
        }),
        {
          status: 201,
          headers: { ...corsHeaders, "Content-Type": "application/json" },
        }
      );
    }

    const supabaseUrl = typeof Deno !== "undefined" ? Deno.env.get("SUPABASE_URL") ?? "" : "";
    const supabaseServiceKey = typeof Deno !== "undefined" ? Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "" : "";
    const supabase = createClient(supabaseUrl, supabaseServiceKey);

    // 6. Check if incident already exists (idempotency check)
    const { data: existing } = await supabase
      .from("incidents")
      .select("message_id")
      .eq("message_id", body.message_id)
      .maybeSingle();

    let isDuplicate = !!existing;

    if (!isDuplicate) {
      // 7. Insert new incident record
      const { error: insertError } = await supabase.from("incidents").insert({
        message_id: body.message_id,
        sender_id: body.sender_id,
        emergency_type: body.emergency_type,
        emergency_message: body.emergency_message ?? null,
        latitude: body.latitude ?? null,
        longitude: body.longitude ?? null,
        original_timestamp: body.original_timestamp,
        received_at: body.received_at,
        hop_count: body.hop_count,
        max_hops: body.max_hops,
        expires_at: body.expires_at,
        gateway_id: body.gateway_id,
        priority: body.priority,
        origin: body.origin,
      });

      if (insertError) {
        if (insertError.code === "23505") {
          isDuplicate = true;
        } else {
          return new Response(JSON.stringify({ error: insertError.message }), {
            status: 500,
            headers: { ...corsHeaders, "Content-Type": "application/json" },
          });
        }
      }
    }

    // 8. Ingest confirmed message hops if provided
    if (body.hops && Array.isArray(body.hops) && body.hops.length > 0) {
      const hopRows = body.hops.map((h) => ({
        id: h.id || `${h.message_id}_${h.sender_device}_${h.receiving_device}_${h.event_type}`,
        message_id: body.message_id,
        sender_device: h.sender_device,
        receiving_device: h.receiving_device,
        hop_number: h.hop_number,
        timestamp: h.timestamp,
        latitude: h.latitude ?? null,
        longitude: h.longitude ?? null,
        event_type: h.event_type,
        gateway_id: body.gateway_id,
      }));

      // Upsert hops to ensure idempotency across retries or multiple gateways
      await supabase.from("message_hops").upsert(hopRows, {
        onConflict: "message_id,sender_device,receiving_device,event_type",
        ignoreDuplicates: false,
      });
    }

    // 9. Register/update device presence for gateway and sender
    const nowEpoch = Date.now();
    const deviceRows = [
      {
        device_id: body.sender_id,
        device_name: body.sender_id,
        device_type: "AUTHORING_NODE",
        last_seen: body.original_timestamp,
        first_seen: body.original_timestamp,
        last_known_latitude: body.latitude ?? null,
        last_known_longitude: body.longitude ?? null,
        is_online: true,
      },
      {
        device_id: body.gateway_id,
        device_name: body.gateway_id,
        device_type: "GATEWAY_NODE",
        last_seen: nowEpoch,
        first_seen: body.received_at,
        is_online: true,
      },
    ];

    await supabase.from("devices").upsert(deviceRows, {
      onConflict: "device_id",
      ignoreDuplicates: false,
    });

    // 10. Record multi-gateway delivery event
    await supabase.from("gateway_uploads").upsert(
      {
        message_id: body.message_id,
        gateway_id: body.gateway_id,
        uploaded_at: nowEpoch,
        delivery_status: "DELIVERED",
      },
      {
        onConflict: "message_id,gateway_id",
        ignoreDuplicates: true,
      }
    );

    return new Response(
      JSON.stringify({
        status: isDuplicate ? "duplicate_reconciled" : "created",
        message: isDuplicate ? "Incident already recorded on backend" : "Incident successfully ingested",
        message_id: body.message_id,
      }),
      {
        status: isDuplicate ? 200 : 201,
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
  serve((req: Request) => handleUploadIncidentRequest(req));
}
