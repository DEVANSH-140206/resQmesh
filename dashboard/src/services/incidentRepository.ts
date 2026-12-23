import { CommandCenterIncident, MeshHopEvent, MeshDevice } from '../types/incident';

export type IncidentCallback = (incident: CommandCenterIncident) => void;
export type HopCallback = (hop: MeshHopEvent) => void;
export type DeviceCallback = (device: MeshDevice) => void;

/**
 * Common repository contract for both Mock and Supabase data sources.
 */
export interface IncidentRepository {
  fetchIncidents(): Promise<CommandCenterIncident[]>;
  getIncidentById(messageId: string): Promise<CommandCenterIncident | null>;
  acknowledgeIncident(messageId: string, dispatcherName: string): Promise<CommandCenterIncident>;
  assignIncident(messageId: string, assignedTo: string, dispatcherName: string): Promise<CommandCenterIncident>;
  resolveIncident(messageId: string, dispatcherName: string, resolutionNotes?: string): Promise<CommandCenterIncident>;
  updateNotes(messageId: string, notes: string): Promise<CommandCenterIncident>;
  subscribeToChanges(
    onInsert: IncidentCallback,
    onUpdate: IncidentCallback,
    onError?: (err: Error) => void
  ): () => void;

  // Real recorded mesh hop and device queries
  fetchHops(messageId: string): Promise<MeshHopEvent[]>;
  fetchDevices(): Promise<MeshDevice[]>;
  subscribeToHops(messageId: string, onHop: HopCallback): () => void;
  subscribeToDevices(onDevice: DeviceCallback): () => void;
}
