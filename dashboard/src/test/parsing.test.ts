import { describe, it, expect } from 'vitest';
import { normalizeDbIncident, DbIncident } from '../types/incident';

describe('Incident Data Parsing & Normalization', () => {
  it('correctly maps raw DbIncident fields into CommandCenterIncident', () => {
    const raw: DbIncident = {
      message_id: 'msg-uuid-1234',
      sender_id: 'sender-device-99',
      emergency_type: 'FIRE',
      emergency_message: 'Spreading grass fire near substation',
      latitude: 23.2599,
      longitude: 77.4126,
      original_timestamp: 1700000000000,
      received_at: 1700000010000,
      hop_count: 2,
      max_hops: 7,
      expires_at: 1700086400000,
      gateway_id: 'GW-NODE-01',
      priority: 'HIGH',
      origin: 'RECEIVED_REMOTELY',
      created_at: '2026-11-08T00:00:10Z',
    };

    const parsed = normalizeDbIncident(raw);

    expect(parsed.messageId).toBe('msg-uuid-1234');
    expect(parsed.senderId).toBe('sender-device-99');
    expect(parsed.emergencyType).toBe('FIRE');
    expect(parsed.emergencyMessage).toBe('Spreading grass fire near substation');
    expect(parsed.latitude).toBe(23.2599);
    expect(parsed.longitude).toBe(77.4126);
    expect(parsed.originalTimestamp).toBe(1700000000000);
    expect(parsed.receivedAt).toBe(1700000010000);
    expect(parsed.hopCount).toBe(2);
    expect(parsed.maxHops).toBe(7);
    expect(parsed.gatewayId).toBe('GW-NODE-01');
    expect(parsed.priority).toBe('HIGH');
    expect(parsed.status).toBe('PENDING'); // default when missing 002 column
    expect(parsed.assignedTo).toBeNull();
    expect(parsed.dispatcherNotes).toBeNull();
  });

  it('safely handles missing or null coordinates without inventing locations', () => {
    const raw: DbIncident = {
      message_id: 'msg-no-coords',
      sender_id: 'sender-01',
      emergency_type: 'SOS',
      emergency_message: null,
      latitude: null,
      longitude: null,
      original_timestamp: 1700000000000,
      received_at: 1700000010000,
      hop_count: 1,
      max_hops: 5,
      expires_at: 1700086400000,
      gateway_id: 'GW-01',
      priority: 'CRITICAL',
      origin: 'CREATED_LOCALLY',
      created_at: '2026-11-08T00:00:10Z',
    };

    const parsed = normalizeDbIncident(raw);

    expect(parsed.latitude).toBeNull();
    expect(parsed.longitude).toBeNull();
    expect(parsed.emergencyMessage).toBe('No additional message text provided.');
  });

  it('preserves extended 002 migration dispatcher fields when present', () => {
    const raw: DbIncident = {
      message_id: 'msg-dispatcher-fields',
      sender_id: 'sender-02',
      emergency_type: 'MEDICAL',
      emergency_message: 'Patient in shock',
      latitude: 23.25,
      longitude: 77.42,
      original_timestamp: 1700000000000,
      received_at: 1700000005000,
      hop_count: 1,
      max_hops: 5,
      expires_at: 1700086400000,
      gateway_id: 'GW-01',
      priority: 'CRITICAL',
      origin: 'RECEIVED_REMOTELY',
      created_at: '2026-11-08T00:00:05Z',
      status: 'ASSIGNED',
      assigned_to: 'SAR Unit 1',
      dispatcher_notes: 'En route via VIP Road',
      acknowledged_at: 1700000020000,
      resolved_at: null,
      updated_at: '2026-11-08T00:00:20Z',
    };

    const parsed = normalizeDbIncident(raw);

    expect(parsed.status).toBe('ASSIGNED');
    expect(parsed.assignedTo).toBe('SAR Unit 1');
    expect(parsed.dispatcherNotes).toBe('En route via VIP Road');
    expect(parsed.acknowledgedAt).toBe(1700000020000);
    expect(parsed.resolvedAt).toBeNull();
  });
});
