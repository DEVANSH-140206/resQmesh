/**
 * Dispatcher Authentication Types
 */

export interface DispatcherUser {
  id: string;
  email: string;
  role: 'dispatcher' | 'admin';
  name: string;
  badgeId: string;
}

export interface AuthState {
  user: DispatcherUser | null;
  token: string | null;
  isAuthenticated: boolean;
  isLoading: boolean;
  error: string | null;
  isDemoUser: boolean;
}
