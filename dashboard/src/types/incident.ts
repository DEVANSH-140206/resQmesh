/**
 * ResQMesh Incident Types & Data Models
 * Matching PostgreSQL Schema from 001_create_incidents.sql & 002_add_dispatcher_controls.sql
 */

export type EmergencyType =
  | 'SOS'
  | 'MEDICAL'
  | 'FIRE'
  | 'FLOOD'
  | 'EARTHQUAKE'
  | 'TRAPPED_PERSON'
  | 'ACCIDENT'
  | 'VIOLENCE_SECURITY'
  | 'NATURAL_DISASTER'
  | 'OTHER';

export type EmergencyPriority = 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW';

export type MessageOrigin = 'CREATED_LOCALLY' | 'RECEIVED_REMOTELY';

export type DispatcherStatus = 'PENDING' | 'ACKNOWLEDGED' | 'ASSIGNED' | 'RESOLVED';

/**
 * Raw database record structure from PostgreSQL public.incidents
 * (001_create_incidents.sql + 002_add_dispatcher_controls.sql)
 */
export interface DbIncident {
  message_id: string;
  sender_id: string;
  emergency_type: string;
  emergency_message: string | null;
  latitude: number | null;
  longitude: number | null;
  original_timestamp: number;
  received_at: number;
  hop_count: number;
  max_hops: number;
  expires_at: number;
  gateway_id: string;
  priority: EmergencyPriority;
  origin: MessageOrigin;
  created_at: string;

  // Extended dispatcher columns (002_add_dispatcher_controls.sql)
  status?: DispatcherStatus;
  assigned_to?: string | null;
  dispatcher_notes?: string | null;
  acknowledged_at?: number | null;
  resolved_at?: number | null;
  updated_at?: string | null;
}

/**
 * Domain model used throughout the Emergency Command Center.
 * Provides normalized, safe fallbacks if the raw DB table lacks 002 columns.
 */
export interface CommandCenterIncident {
  messageId: string;
  senderId: string;
  emergencyType: EmergencyType;
  emergencyMessage: string;
  latitude: number | null;
  longitude: number | null;
  originalTimestamp: number;
  receivedAt: number;
  hopCount: number;
  maxHops: number;
  expiresAt: number;
  gatewayId: string;
  priority: EmergencyPriority;
  origin: MessageOrigin;
  createdAt: string;

  // Dispatcher controls
  status: DispatcherStatus;
  assignedTo: string | null;
  dispatcherNotes: string | null;
  acknowledgedAt: number | null;
  resolvedAt: number | null;
  updatedAt: string | null;
}

export interface IncidentStats {
  total: number;
  critical: number;
  highPriority: number;
  pending: number;
  acknowledged: number;
  resolved: number;
  latestTimestamp: number | null;
}

export interface IncidentUpdatePayload {
  status?: DispatcherStatus;
  assignedTo?: string | null;
  dispatcherNotes?: string | null;
  acknowledgedAt?: number | null;
  resolvedAt?: number | null;
}

/**
 * Normalizes a raw DbIncident row into a clean CommandCenterIncident domain model.
 */
export function normalizeDbIncident(row: DbIncident): CommandCenterIncident {
  return {
    messageId: row.message_id,
    senderId: row.sender_id,
    emergencyType: (row.emergency_type as EmergencyType) || 'OTHER',
    emergencyMessage: row.emergency_message || 'No additional message text provided.',
    latitude: typeof row.latitude === 'number' && !isNaN(row.latitude) ? row.latitude : null,
    longitude: typeof row.longitude === 'number' && !isNaN(row.longitude) ? row.longitude : null,
    originalTimestamp: Number(row.original_timestamp),
    receivedAt: Number(row.received_at),
    hopCount: Number(row.hop_count),
    maxHops: Number(row.max_hops),
    expiresAt: Number(row.expires_at),
    gatewayId: row.gateway_id,
    priority: row.priority || 'MEDIUM',
    origin: row.origin || 'RECEIVED_REMOTELY',
    createdAt: row.created_at,

    // Dispatcher fields default to PENDING if not present in DB
    status: row.status || 'PENDING',
    assignedTo: row.assigned_to ?? null,
    dispatcherNotes: row.dispatcher_notes ?? null,
    acknowledgedAt: row.acknowledged_at ? Number(row.acknowledged_at) : null,
    resolvedAt: row.resolved_at ? Number(row.resolved_at) : null,
    updatedAt: row.updated_at ?? null,
  };
}

export type HopEventType =
  | 'CREATED'
  | 'SENT_TO_PEER'
  | 'RECEIVED_FROM_PEER'
  | 'FORWARDED_TO_PEER'
  | 'GATEWAY_UPLOADED';

export interface MeshHopEvent {
  id: string;
  messageId: string;
  senderDevice: string;
  receivingDevice: string;
  hopNumber: number;
  timestamp: number;
  latitude: number | null;
  longitude: number | null;
  eventType: HopEventType;
  gatewayId?: string | null;
}

export interface DbMeshHop {
  id: string;
  message_id: string;
  sender_device: string;
  receiving_device: string;
  hop_number: number;
  timestamp: number;
  latitude: number | null;
  longitude: number | null;
  event_type: HopEventType;
  gateway_id?: string | null;
  created_at?: string;
}

export function normalizeDbMeshHop(row: DbMeshHop): MeshHopEvent {
  return {
    id: row.id,
    messageId: row.message_id,
    senderDevice: row.sender_device,
    receivingDevice: row.receiving_device,
    hopNumber: Number(row.hop_number),
    timestamp: Number(row.timestamp),
    latitude: typeof row.latitude === 'number' && !isNaN(row.latitude) ? row.latitude : null,
    longitude: typeof row.longitude === 'number' && !isNaN(row.longitude) ? row.longitude : null,
    eventType: row.event_type || 'CREATED',
    gatewayId: row.gateway_id || null,
  };
}

export interface MeshDevice {
  deviceId: string;
  deviceName: string;
  deviceType: 'GATEWAY_NODE' | 'PEER_NODE' | 'AUTHORING_NODE';
  lastSeen: number;
  firstSeen: number;
  totalHopsRelayed: number;
  lastKnownLatitude: number | null;
  lastKnownLongitude: number | null;
  isOnline: boolean;
}

export interface DbMeshDevice {
  device_id: string;
  device_name: string | null;
  device_type: 'GATEWAY_NODE' | 'PEER_NODE' | 'AUTHORING_NODE';
  last_seen: number;
  first_seen: number;
  total_hops_relayed: number;
  last_known_latitude: number | null;
  last_known_longitude: number | null;
  is_online: boolean;
  created_at?: string;
  updated_at?: string;
}

export function normalizeDbMeshDevice(row: DbMeshDevice): MeshDevice {
  const now = Date.now();
  const lastSeenMs = Number(row.last_seen);
  // An honest device status: considered online if activity reported within the last 5 minutes
  const isOnlineHonest = (now - lastSeenMs) < (5 * 60 * 1000) && (row.is_online !== false);

  return {
    deviceId: row.device_id,
    deviceName: row.device_name || row.device_id,
    deviceType: row.device_type || 'PEER_NODE',
    lastSeen: lastSeenMs,
    firstSeen: Number(row.first_seen || row.last_seen),
    totalHopsRelayed: Number(row.total_hops_relayed || 0),
    lastKnownLatitude: typeof row.last_known_latitude === 'number' && !isNaN(row.last_known_latitude) ? row.last_known_latitude : null,
    lastKnownLongitude: typeof row.last_known_longitude === 'number' && !isNaN(row.last_known_longitude) ? row.last_known_longitude : null,
    isOnline: isOnlineHonest,
  };
}
