import { IncidentRepository } from './incidentRepository';
import { MockIncidentRepository } from './mockIncidentRepository';
import { SupabaseIncidentRepository } from './supabaseIncidentRepository';
import { getAppConfig } from '../config/env';

let repositoryInstance: IncidentRepository | null = null;
let mockRepoInstance: MockIncidentRepository | null = null;

/**
 * Creates or retrieves the singleton IncidentRepository based on configuration.
 */
export function getIncidentRepository(): IncidentRepository {
  if (repositoryInstance) {
    return repositoryInstance;
  }

  const config = getAppConfig();

  if (config.mode === 'supabase' && config.isSupabaseConfigured) {
    try {
      repositoryInstance = new SupabaseIncidentRepository(
        config.supabaseUrl,
        config.supabaseAnonKey
      );
      return repositoryInstance;
    } catch (err) {
      console.warn('Falling back to Mock repository due to initialization error:', err);
    }
  }

  mockRepoInstance = new MockIncidentRepository();
  repositoryInstance = mockRepoInstance;
  return repositoryInstance;
}

/**
 * Exposes direct MockIncidentRepository access when running in demo/test mode.
 */
export function getMockRepository(): MockIncidentRepository | null {
  if (!mockRepoInstance) {
    getIncidentRepository();
  }
  return mockRepoInstance;
}

/**
 * Resets repository singleton for testing.
 */
export function resetRepositoryInstance(): void {
  repositoryInstance = null;
  mockRepoInstance = null;
}
