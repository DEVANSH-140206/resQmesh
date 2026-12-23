import { createClient, SupabaseClient, RealtimeChannel } from '@supabase/supabase-js';
import {
  CommandCenterIncident,
  DbIncident,
  normalizeDbIncident,
  MeshHopEvent,
  DbMeshHop,
  normalizeDbMeshHop,
  MeshDevice,
  DbMeshDevice,
  normalizeDbMeshDevice,
} from '../types/incident';
import { IncidentRepository, IncidentCallback, HopCallback, DeviceCallback } from './incidentRepository';

/**
 * Production-ready Supabase Incident Repository.
 *
 * Security Guarantees:
 * - Uses only the public frontend anon key.
 * - Authenticates requests via Dispatcher JWT session or authorized dispatcher persona.
 * - NEVER uses or accepts the service_role key.
 * - Respects Row Level Security (RLS) policies configured in migrations.
 * - Supports realtime Postgres changes on tables 'incidents', 'message_hops', and 'devices'.
 */
export class SupabaseIncidentRepository implements IncidentRepository {
  private client: SupabaseClient;
  private demoSessionUser: string | null = null;

  constructor(supabaseUrl: string, supabaseAnonKey: string) {
    if (!supabaseUrl || !supabaseAnonKey) {
      throw new Error('Supabase URL and Anon Key must be provided for Supabase mode.');
    }
    this.client = createClient(supabaseUrl, supabaseAnonKey, {
      auth: {
        autoRefreshToken: true,
        persistSession: true,
      },
    });
  }

  /**
   * Sets an authorized demo dispatcher persona for command center operations.
   */
  setDemoDispatcher(name: string | null): void {
    this.demoSessionUser = name;
  }

  /**
   * Returns underlying Supabase client for authentication operations.
   */
  getSupabaseClient(): SupabaseClient {
    return this.client;
  }

  private async verifyDispatcherSession(): Promise<string> {
    if (this.demoSessionUser) {
      return this.demoSessionUser;
    }
    const { data: { session }, error } = await this.client.auth.getSession();
    if (error || !session) {
      throw new Error('Unauthorized: An active dispatcher session is required to access command center data.');
    }
    return session.user.id;
  }

  async fetchIncidents(): Promise<CommandCenterIncident[]> {
    await this.verifyDispatcherSession();

    const { data, error } = await this.client
      .from('incidents')
      .select('*')
      .order('original_timestamp', { ascending: false });

    if (error) {
      if (error.code === 'PGRST301' || error.message.includes('JWT') || error.code === '401') {
        throw new Error('Authentication expired or invalid. Please sign in again.');
      }
      if (error.code === '42501' || error.message.includes('permission denied')) {
        throw new Error('Forbidden: Your account lacks dispatcher permissions (RLS policy violation).');
      }
      throw new Error(`Failed to load incidents: ${error.message}`);
    }

    return (data as DbIncident[]).map(normalizeDbIncident);
  }

  async getIncidentById(messageId: string): Promise<CommandCenterIncident | null> {
    await this.verifyDispatcherSession();

    const { data, error } = await this.client
      .from('incidents')
      .select('*')
      .eq('message_id', messageId)
      .maybeSingle();

    if (error) {
      throw new Error(`Failed to fetch incident ${messageId}: ${error.message}`);
    }

    return data ? normalizeDbIncident(data as DbIncident) : null;
  }

  async acknowledgeIncident(messageId: string, _dispatcherName: string): Promise<CommandCenterIncident> {
    await this.verifyDispatcherSession();
    const now = Date.now();

    const { data, error } = await this.client
      .from('incidents')
      .update({
        status: 'ACKNOWLEDGED',
        acknowledged_at: now,
        updated_at: new Date(now).toISOString(),
      })
      .eq('message_id', messageId)
      .select()
      .single();

    if (error) {
      throw new Error(`Failed to acknowledge incident: ${error.message}`);
    }

    return normalizeDbIncident(data as DbIncident);
  }

  async assignIncident(messageId: string, assignedTo: string, _dispatcherName: string): Promise<CommandCenterIncident> {
    await this.verifyDispatcherSession();
    const now = Date.now();

    const { data, error } = await this.client
      .from('incidents')
      .update({
        status: 'ASSIGNED',
        assigned_to: assignedTo,
        acknowledged_at: now,
        updated_at: new Date(now).toISOString(),
      })
      .eq('message_id', messageId)
      .select()
      .single();

    if (error) {
      throw new Error(`Failed to assign incident: ${error.message}`);
    }

    return normalizeDbIncident(data as DbIncident);
  }

  async resolveIncident(messageId: string, _dispatcherName: string, resolutionNotes?: string): Promise<CommandCenterIncident> {
    await this.verifyDispatcherSession();
    const now = Date.now();

    const updatePayload: Record<string, unknown> = {
      status: 'RESOLVED',
      resolved_at: now,
      updated_at: new Date(now).toISOString(),
    };

    if (resolutionNotes) {
      updatePayload.dispatcher_notes = resolutionNotes;
    }

    const { data, error } = await this.client
      .from('incidents')
      .update(updatePayload)
      .eq('message_id', messageId)
      .select()
      .single();

    if (error) {
      throw new Error(`Failed to resolve incident: ${error.message}`);
    }

    return normalizeDbIncident(data as DbIncident);
  }

  async updateNotes(messageId: string, notes: string): Promise<CommandCenterIncident> {
    await this.verifyDispatcherSession();

    const { data, error } = await this.client
      .from('incidents')
      .update({
        dispatcher_notes: notes,
        updated_at: new Date().toISOString(),
      })
      .eq('message_id', messageId)
      .select()
      .single();

    if (error) {
      throw new Error(`Failed to update dispatcher notes: ${error.message}`);
    }

    return normalizeDbIncident(data as DbIncident);
  }

  subscribeToChanges(
    onInsert: IncidentCallback,
    onUpdate: IncidentCallback,
    onError?: (err: Error) => void
  ): () => void {
    let channel: RealtimeChannel | null = null;

    try {
      channel = this.client
        .channel('resqmesh-incidents-feed')
        .on(
          'postgres_changes',
          { event: 'INSERT', schema: 'public', table: 'incidents' },
          (payload) => {
            const normalized = normalizeDbIncident(payload.new as DbIncident);
            onInsert(normalized);
          }
        )
        .on(
          'postgres_changes',
          { event: 'UPDATE', schema: 'public', table: 'incidents' },
          (payload) => {
            const normalized = normalizeDbIncident(payload.new as DbIncident);
            onUpdate(normalized);
          }
        )
        .subscribe((status, err) => {
          if (status === 'CHANNEL_ERROR' || err) {
            onError?.(new Error(`Supabase Realtime subscription error: ${err?.message || status}`));
          }
        });
    } catch (err: unknown) {
      const error = err instanceof Error ? err : new Error(String(err));
      onError?.(error);
    }

    return () => {
      if (channel) {
        this.client.removeChannel(channel);
      }
    };
  }

  async fetchHops(messageId: string): Promise<MeshHopEvent[]> {
    await this.verifyDispatcherSession();

    const { data, error } = await this.client
      .from('message_hops')
      .select('*')
      .eq('message_id', messageId)
      .order('timestamp', { ascending: true })
      .order('hop_number', { ascending: true });

    if (error) {
      console.warn(`Failed to fetch hops for message ${messageId}:`, error.message);
      return [];
    }

    return (data as DbMeshHop[]).map(normalizeDbMeshHop);
  }

  async fetchDevices(): Promise<MeshDevice[]> {
    await this.verifyDispatcherSession();

    const { data, error } = await this.client
      .from('devices')
      .select('*')
      .order('last_seen', { ascending: false });

    if (error) {
      console.warn('Failed to fetch devices:', error.message);
      return [];
    }

    return (data as DbMeshDevice[]).map(normalizeDbMeshDevice);
  }

  subscribeToHops(messageId: string, onHop: HopCallback): () => void {
    let channel: RealtimeChannel | null = null;
    try {
      channel = this.client
        .channel(`hops-${messageId}`)
        .on(
          'postgres_changes',
          { event: 'INSERT', schema: 'public', table: 'message_hops', filter: `message_id=eq.${messageId}` },
          (payload) => {
            onHop(normalizeDbMeshHop(payload.new as DbMeshHop));
          }
        )
        .subscribe();
    } catch (err) {
      console.warn('Realtime hops subscription error:', err);
    }

    return () => {
      if (channel) {
        this.client.removeChannel(channel);
      }
    };
  }

  subscribeToDevices(onDevice: DeviceCallback): () => void {
    let channel: RealtimeChannel | null = null;
    try {
      channel = this.client
        .channel('devices-feed')
        .on(
          'postgres_changes',
          { event: '*', schema: 'public', table: 'devices' },
          (payload) => {
            const row = (payload.new || payload.old) as DbMeshDevice;
            if (row && row.device_id) {
              onDevice(normalizeDbMeshDevice(row));
            }
          }
        )
        .subscribe();
    } catch (err) {
      console.warn('Realtime devices subscription error:', err);
    }

    return () => {
      if (channel) {
        this.client.removeChannel(channel);
      }
    };
  }
}
