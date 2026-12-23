import { describe, it, expect } from 'vitest';
import { CommandCenterIncident } from '../types/incident';

const SAMPLE_LIST: CommandCenterIncident[] = [
  {
    messageId: 'id-1',
    senderId: 'alice',
    emergencyType: 'FIRE',
    emergencyMessage: 'Wildfire encroaching canyon ridge',
    latitude: 23.23,
    longitude: 77.40,
    originalTimestamp: 1000,
    receivedAt: 1010,
    hopCount: 1,
    maxHops: 5,
    expiresAt: 50000,
    gatewayId: 'GW-1',
    priority: 'HIGH',
    origin: 'RECEIVED_REMOTELY',
    createdAt: '2026-11-08T00:00:00Z',
    status: 'PENDING',
    assignedTo: null,
    dispatcherNotes: null,
    acknowledgedAt: null,
    resolvedAt: null,
    updatedAt: null,
  },
  {
    messageId: 'id-2',
    senderId: 'bob',
    emergencyType: 'TRAPPED_PERSON',
    emergencyMessage: 'Trapped beneath fallen beam',
    latitude: 23.24,
    longitude: 77.42,
    originalTimestamp: 2000,
    receivedAt: 2020,
    hopCount: 3,
    maxHops: 7,
    expiresAt: 50000,
    gatewayId: 'GW-2',
    priority: 'CRITICAL',
    origin: 'RECEIVED_REMOTELY',
    createdAt: '2026-11-08T00:00:00Z',
    status: 'ACKNOWLEDGED',
    assignedTo: null,
    dispatcherNotes: 'Dispatch notified team',
    acknowledgedAt: 2050,
    resolvedAt: null,
    updatedAt: null,
  },
  {
    messageId: 'id-3',
    senderId: 'carol',
    emergencyType: 'FLOOD',
    emergencyMessage: 'Creek overflowing onto bridge',
    latitude: null, // missing coords
    longitude: null,
    originalTimestamp: 3000,
    receivedAt: 3010,
    hopCount: 4,
    maxHops: 7,
    expiresAt: 50000,
    gatewayId: 'GW-1',
    priority: 'MEDIUM',
    origin: 'RECEIVED_REMOTELY',
    createdAt: '2026-11-08T00:00:00Z',
    status: 'RESOLVED',
    assignedTo: 'Road Crew 4',
    dispatcherNotes: 'Bridge cleared',
    acknowledgedAt: 3050,
    resolvedAt: 4000,
    updatedAt: null,
  },
];

describe('Incident Filtering and Sorting', () => {
  it('filters by emergency priority', () => {
    const criticalOnly = SAMPLE_LIST.filter((i) => i.priority === 'CRITICAL');
    expect(criticalOnly).toHaveLength(1);
    expect(criticalOnly[0].messageId).toBe('id-2');

    const highOnly = SAMPLE_LIST.filter((i) => i.priority === 'HIGH');
    expect(highOnly).toHaveLength(1);
    expect(highOnly[0].messageId).toBe('id-1');
  });

  it('filters by dispatcher status', () => {
    const pendingOnly = SAMPLE_LIST.filter((i) => i.status === 'PENDING');
    expect(pendingOnly).toHaveLength(1);
    expect(pendingOnly[0].messageId).toBe('id-1');

    const resolvedOnly = SAMPLE_LIST.filter((i) => i.status === 'RESOLVED');
    expect(resolvedOnly).toHaveLength(1);
    expect(resolvedOnly[0].messageId).toBe('id-3');
  });

  it('filters by emergency type', () => {
    const floodOnly = SAMPLE_LIST.filter((i) => i.emergencyType === 'FLOOD');
    expect(floodOnly).toHaveLength(1);
    expect(floodOnly[0].messageId).toBe('id-3');
  });

  it('searches across message text and sender ID', () => {
    const searchBeam = SAMPLE_LIST.filter((i) =>
      i.emergencyMessage.toLowerCase().includes('fallen beam')
    );
    expect(searchBeam).toHaveLength(1);
    expect(searchBeam[0].messageId).toBe('id-2');

    const searchSender = SAMPLE_LIST.filter((i) =>
      i.senderId.toLowerCase().includes('carol')
    );
    expect(searchSender).toHaveLength(1);
    expect(searchSender[0].messageId).toBe('id-3');
  });

  it('sorts newest first and oldest first correctly', () => {
    const newestFirst = [...SAMPLE_LIST].sort((a, b) => b.originalTimestamp - a.originalTimestamp);
    expect(newestFirst[0].messageId).toBe('id-3');
    expect(newestFirst[2].messageId).toBe('id-1');

    const oldestFirst = [...SAMPLE_LIST].sort((a, b) => a.originalTimestamp - b.originalTimestamp);
    expect(oldestFirst[0].messageId).toBe('id-1');
    expect(oldestFirst[2].messageId).toBe('id-3');
  });

  it('sorts by priority descending (CRITICAL -> HIGH -> MEDIUM -> LOW)', () => {
    const weight = { CRITICAL: 4, HIGH: 3, MEDIUM: 2, LOW: 1 };
    const priorityDesc = [...SAMPLE_LIST].sort((a, b) => weight[b.priority] - weight[a.priority]);

    expect(priorityDesc[0].priority).toBe('CRITICAL');
    expect(priorityDesc[1].priority).toBe('HIGH');
    expect(priorityDesc[2].priority).toBe('MEDIUM');
  });

  it('sorts by mesh hop count descending', () => {
    const hopsDesc = [...SAMPLE_LIST].sort((a, b) => b.hopCount - a.hopCount);
    expect(hopsDesc[0].hopCount).toBe(4);
    expect(hopsDesc[1].hopCount).toBe(3);
    expect(hopsDesc[2].hopCount).toBe(1);
  });
});
