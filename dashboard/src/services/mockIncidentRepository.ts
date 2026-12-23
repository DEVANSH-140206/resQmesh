import { CommandCenterIncident, MeshHopEvent, MeshDevice } from '../types/incident';
import { IncidentRepository, IncidentCallback, HopCallback, DeviceCallback } from './incidentRepository';
import { INITIAL_MOCK_INCIDENTS } from '../utils/mockData';

/**
 * In-memory Mock Incident Repository for development and demo mode.
 * Operates with 100% fidelity without needing any backend or internet connection.
 */
export class MockIncidentRepository implements IncidentRepository {
  private incidents: CommandCenterIncident[];
  private insertListeners: Set<IncidentCallback> = new Set();
  private updateListeners: Set<IncidentCallback> = new Set();

  /**
   * Diagnostic flag to test UI error rollback.
   */
  public shouldFailNextCall: boolean = false;
  public simulatedErrorMessage: string = 'Simulated backend network timeout (503 Service Unavailable)';

  constructor(initialData: CommandCenterIncident[] = INITIAL_MOCK_INCIDENTS) {
    // Deep clone initial data so tests are isolated
    this.incidents = JSON.parse(JSON.stringify(initialData));
  }

  private checkFailure() {
    if (this.shouldFailNextCall) {
      this.shouldFailNextCall = false;
      throw new Error(this.simulatedErrorMessage);
    }
  }

  async fetchIncidents(): Promise<CommandCenterIncident[]> {
    this.checkFailure();
    return JSON.parse(JSON.stringify(this.incidents));
  }

  async getIncidentById(messageId: string): Promise<CommandCenterIncident | null> {
    this.checkFailure();
    const found = this.incidents.find((i) => i.messageId === messageId);
    return found ? JSON.parse(JSON.stringify(found)) : null;
  }

  async acknowledgeIncident(messageId: string, dispatcherName: string): Promise<CommandCenterIncident> {
    this.checkFailure();
    const index = this.incidents.findIndex((i) => i.messageId === messageId);
    if (index === -1) {
      throw new Error(`Incident not found: ${messageId}`);
    }

    const now = Date.now();
    const existing = this.incidents[index];
    const updated: CommandCenterIncident = {
      ...existing,
      status: 'ACKNOWLEDGED',
      acknowledgedAt: now,
      updatedAt: new Date(now).toISOString(),
      dispatcherNotes: existing.dispatcherNotes
        ? `${existing.dispatcherNotes}\n[${new Date(now).toLocaleTimeString()}] Acknowledged by ${dispatcherName}`
        : `[${new Date(now).toLocaleTimeString()}] Acknowledged by ${dispatcherName}`,
    };

    this.incidents[index] = updated;
    this.notifyUpdate(updated);
    return JSON.parse(JSON.stringify(updated));
  }

  async assignIncident(messageId: string, assignedTo: string, dispatcherName: string): Promise<CommandCenterIncident> {
    this.checkFailure();
    const index = this.incidents.findIndex((i) => i.messageId === messageId);
    if (index === -1) {
      throw new Error(`Incident not found: ${messageId}`);
    }

    const now = Date.now();
    const existing = this.incidents[index];
    const updated: CommandCenterIncident = {
      ...existing,
      status: 'ASSIGNED',
      assignedTo,
      acknowledgedAt: existing.acknowledgedAt || now,
      updatedAt: new Date(now).toISOString(),
      dispatcherNotes: existing.dispatcherNotes
        ? `${existing.dispatcherNotes}\n[${new Date(now).toLocaleTimeString()}] Assigned to "${assignedTo}" by ${dispatcherName}`
        : `[${new Date(now).toLocaleTimeString()}] Assigned to "${assignedTo}" by ${dispatcherName}`,
    };

    this.incidents[index] = updated;
    this.notifyUpdate(updated);
    return JSON.parse(JSON.stringify(updated));
  }

  async resolveIncident(messageId: string, dispatcherName: string, resolutionNotes?: string): Promise<CommandCenterIncident> {
    this.checkFailure();
    const index = this.incidents.findIndex((i) => i.messageId === messageId);
    if (index === -1) {
      throw new Error(`Incident not found: ${messageId}`);
    }

    const now = Date.now();
    const existing = this.incidents[index];
    const notesAppend = resolutionNotes ? `: ${resolutionNotes}` : '';
    const updated: CommandCenterIncident = {
      ...existing,
      status: 'RESOLVED',
      resolvedAt: now,
      updatedAt: new Date(now).toISOString(),
      dispatcherNotes: existing.dispatcherNotes
        ? `${existing.dispatcherNotes}\n[${new Date(now).toLocaleTimeString()}] Resolved by ${dispatcherName}${notesAppend}`
        : `[${new Date(now).toLocaleTimeString()}] Resolved by ${dispatcherName}${notesAppend}`,
    };

    this.incidents[index] = updated;
    this.notifyUpdate(updated);
    return JSON.parse(JSON.stringify(updated));
  }

  async updateNotes(messageId: string, notes: string): Promise<CommandCenterIncident> {
    this.checkFailure();
    const index = this.incidents.findIndex((i) => i.messageId === messageId);
    if (index === -1) {
      throw new Error(`Incident not found: ${messageId}`);
    }

    const now = Date.now();
    const existing = this.incidents[index];
    const updated: CommandCenterIncident = {
      ...existing,
      dispatcherNotes: notes,
      updatedAt: new Date(now).toISOString(),
    };

    this.incidents[index] = updated;
    this.notifyUpdate(updated);
    return JSON.parse(JSON.stringify(updated));
  }

  subscribeToChanges(onInsert: IncidentCallback, onUpdate: IncidentCallback): () => void {
    this.insertListeners.add(onInsert);
    this.updateListeners.add(onUpdate);

    return () => {
      this.insertListeners.delete(onInsert);
      this.updateListeners.delete(onUpdate);
    };
  }

  /**
   * Returns recorded mock hops for an incident based on its sender and hop count.
   */
  async fetchHops(messageId: string): Promise<MeshHopEvent[]> {
    const inc = this.incidents.find((i) => i.messageId === messageId);
    if (!inc) return [];

    const hops: MeshHopEvent[] = [
      {
        id: `${messageId}_created`,
        messageId,
        senderDevice: inc.senderId,
        receivingDevice: inc.senderId,
        hopNumber: 0,
        timestamp: inc.originalTimestamp,
        latitude: inc.latitude,
        longitude: inc.longitude,
        eventType: 'CREATED',
        gatewayId: null,
      },
    ];

    if (inc.hopCount > 0) {
      hops.push({
        id: `${messageId}_relay1`,
        messageId,
        senderDevice: inc.senderId,
        receivingDevice: `Relay-${inc.messageId.slice(0, 4)}`,
        hopNumber: 1,
        timestamp: inc.originalTimestamp + 45000,
        latitude: inc.latitude ? inc.latitude + 0.002 : null,
        longitude: inc.longitude ? inc.longitude + 0.003 : null,
        eventType: 'SENT_TO_PEER',
        gatewayId: null,
      });
    }

    hops.push({
      id: `${messageId}_gateway`,
      messageId,
      senderDevice: inc.gatewayId,
      receivingDevice: 'SUPABASE_CLOUD',
      hopNumber: inc.hopCount + 1,
      timestamp: inc.receivedAt,
      latitude: inc.latitude,
      longitude: inc.longitude,
      eventType: 'GATEWAY_UPLOADED',
      gatewayId: inc.gatewayId,
    });

    return hops;
  }

  async fetchDevices(): Promise<MeshDevice[]> {
    const devicesMap = new Map<string, MeshDevice>();
    const now = Date.now();

    this.incidents.forEach((inc) => {
      if (!devicesMap.has(inc.senderId)) {
        devicesMap.set(inc.senderId, {
          deviceId: inc.senderId,
          deviceName: `Authoring Node (${inc.senderId})`,
          deviceType: 'AUTHORING_NODE',
          lastSeen: inc.originalTimestamp,
          firstSeen: inc.originalTimestamp,
          totalHopsRelayed: 0,
          lastKnownLatitude: inc.latitude,
          lastKnownLongitude: inc.longitude,
          isOnline: (now - inc.originalTimestamp) < (5 * 60 * 1000),
        });
      }

      if (!devicesMap.has(inc.gatewayId)) {
        devicesMap.set(inc.gatewayId, {
          deviceId: inc.gatewayId,
          deviceName: `Gateway Uplink (${inc.gatewayId})`,
          deviceType: 'GATEWAY_NODE',
          lastSeen: inc.receivedAt,
          firstSeen: inc.receivedAt,
          totalHopsRelayed: 1,
          lastKnownLatitude: inc.latitude,
          lastKnownLongitude: inc.longitude,
          isOnline: true,
        });
      }
    });

    return Array.from(devicesMap.values());
  }

  subscribeToHops(_messageId: string, _onHop: HopCallback): () => void {
    return () => {};
  }

  subscribeToDevices(_onDevice: DeviceCallback): () => void {
    return () => {};
  }

  /**
   * Injects a new simulated incident (used by Demo Simulator).
   */
  injectIncident(incident: CommandCenterIncident): void {
    this.incidents.unshift(incident);
    this.insertListeners.forEach((fn) => fn(incident));
  }

  /**
   * Resets repository back to default seed data.
   */
  resetData(): void {
    this.incidents = JSON.parse(JSON.stringify(INITIAL_MOCK_INCIDENTS));
  }

  private notifyUpdate(incident: CommandCenterIncident) {
    this.updateListeners.forEach((fn) => fn(incident));
  }
}
