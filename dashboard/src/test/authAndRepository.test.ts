import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import { getIncidentRepository, resetRepositoryInstance } from '../services/repositoryFactory';
import { MockIncidentRepository } from '../services/mockIncidentRepository';
import { SupabaseIncidentRepository } from '../services/supabaseIncidentRepository';

describe('Authentication & Repository Selection Safety', () => {
  beforeEach(() => {
    resetRepositoryInstance();
  });

  afterEach(() => {
    resetRepositoryInstance();
  });

  it('defaults to MockIncidentRepository when Supabase credentials are not provided', () => {
    const repo = getIncidentRepository();
    expect(repo).toBeInstanceOf(MockIncidentRepository);
  });

  it('rejects SupabaseIncidentRepository construction with empty URL or Anon Key', () => {
    expect(() => new SupabaseIncidentRepository('', '')).toThrow(
      'Supabase URL and Anon Key must be provided'
    );
  });

  it('SupabaseIncidentRepository requires an active dispatcher session before fetching', async () => {
    const repo = new SupabaseIncidentRepository(
      'https://mockproject.supabase.co',
      'mock-anon-publishable-key-abcdef'
    );

    // Attempting to fetch incidents without signing in must reject with unauthorized error
    await expect(repo.fetchIncidents()).rejects.toThrow(/Unauthorized/i);
  });

  it('Supabase client does not contain service_role keys or bypass policies', () => {
    const repo = new SupabaseIncidentRepository(
      'https://mockproject.supabase.co',
      'mock-anon-publishable-key-abcdef'
    );
    const client = repo.getSupabaseClient();

    // Verify client was created with public anon key and not service_role
    expect((client as any).supabaseKey).toBe('mock-anon-publishable-key-abcdef');
    expect((client as any).supabaseKey).not.toContain('service_role');
  });
});
