import { describe, it, expect, beforeEach } from 'vitest';
import { MockIncidentRepository } from '../services/mockIncidentRepository';
import { INITIAL_MOCK_INCIDENTS } from '../utils/mockData';

describe('Mock Incident Repository Operations', () => {
  let repo: MockIncidentRepository;

  beforeEach(() => {
    repo = new MockIncidentRepository(INITIAL_MOCK_INCIDENTS);
  });

  it('fetches all initial mock incidents', async () => {
    const list = await repo.fetchIncidents();
    expect(list.length).toBeGreaterThanOrEqual(5);
  });

  it('acknowledges an incident and records dispatcher notes and timestamp', async () => {
    const target = INITIAL_MOCK_INCIDENTS[0];
    const updated = await repo.acknowledgeIncident(target.messageId, 'Dispatcher Unit-1');

    expect(updated.status).toBe('ACKNOWLEDGED');
    expect(updated.acknowledgedAt).not.toBeNull();
    expect(updated.dispatcherNotes).toContain('Acknowledged by Dispatcher Unit-1');

    const fromRepo = await repo.getIncidentById(target.messageId);
    expect(fromRepo?.status).toBe('ACKNOWLEDGED');
  });

  it('assigns an incident to a response unit', async () => {
    const target = INITIAL_MOCK_INCIDENTS[0];
    const updated = await repo.assignIncident(target.messageId, 'SAR Team Alpha', 'Lead Dispatcher');

    expect(updated.status).toBe('ASSIGNED');
    expect(updated.assignedTo).toBe('SAR Team Alpha');
    expect(updated.dispatcherNotes).toContain('Assigned to "SAR Team Alpha"');
  });

  it('resolves an incident and records resolution timestamp', async () => {
    const target = INITIAL_MOCK_INCIDENTS[0];
    const updated = await repo.resolveIncident(
      target.messageId,
      'Lead Dispatcher',
      'Victims safely evacuated via helicopter'
    );

    expect(updated.status).toBe('RESOLVED');
    expect(updated.resolvedAt).not.toBeNull();
    expect(updated.dispatcherNotes).toContain('Victims safely evacuated via helicopter');
  });

  it('updates dispatcher notes independently', async () => {
    const target = INITIAL_MOCK_INCIDENTS[0];
    const updated = await repo.updateNotes(target.messageId, 'Secondary perimeter secure.');

    expect(updated.dispatcherNotes).toBe('Secondary perimeter secure.');
  });

  it('fails and throws error when shouldFailNextCall is enabled', async () => {
    repo.shouldFailNextCall = true;
    repo.simulatedErrorMessage = 'Simulated Supabase 503 Outage';

    await expect(
      repo.acknowledgeIncident('any-id', 'Dispatcher')
    ).rejects.toThrow('Simulated Supabase 503 Outage');

    // Should clear the failure flag after one throw
    expect(repo.shouldFailNextCall).toBe(false);
  });

  it('notifies subscribers when new incidents are injected', async () => {
    let capturedInsert: any = null;
    const unsubscribe = repo.subscribeToChanges(
      (newIncident) => {
        capturedInsert = newIncident;
      },
      () => {}
    );

    const mockItem = { ...INITIAL_MOCK_INCIDENTS[0], messageId: 'simulated-new-alert-99' };
    repo.injectIncident(mockItem);

    expect(capturedInsert).not.toBeNull();
    expect(capturedInsert.messageId).toBe('simulated-new-alert-99');

    unsubscribe();
  });
});
