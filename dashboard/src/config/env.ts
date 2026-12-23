/**
 * Environment & Application Configuration
 *
 * Security rules enforced:
 * - Never contains service_role key.
 * - Never contains gateway secret tokens.
 * - Defaults to MOCK mode if Supabase URL / anon key are missing or invalid.
 */

export interface AppConfig {
  mode: 'mock' | 'supabase';
  supabaseUrl: string;
  supabaseAnonKey: string;
  isSupabaseConfigured: boolean;
}

export function getAppConfig(): AppConfig {
  const envMode = (import.meta.env.VITE_APP_MODE as string)?.toLowerCase();
  const supabaseUrl = (import.meta.env.VITE_SUPABASE_URL as string) || '';
  const supabaseAnonKey = (import.meta.env.VITE_SUPABASE_ANON_KEY as string) || '';

  const isSupabaseConfigured =
    supabaseUrl.trim().startsWith('http') &&
    supabaseAnonKey.trim().length > 10;

  // If explicitly set to 'supabase' and configured, use Supabase; otherwise default safely to mock
  const mode = envMode === 'supabase' && isSupabaseConfigured ? 'supabase' : 'mock';

  return {
    mode,
    supabaseUrl,
    supabaseAnonKey,
    isSupabaseConfigured,
  };
}
