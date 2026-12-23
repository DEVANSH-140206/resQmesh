import React, { createContext, useContext, useState, useEffect, ReactNode } from 'react';
import { AuthState, DispatcherUser } from '../types/auth';
import { getAppConfig } from '../config/env';
import { getIncidentRepository } from '../services/repositoryFactory';
import { SupabaseIncidentRepository } from '../services/supabaseIncidentRepository';

interface AuthContextType extends AuthState {
  loginWithSupabase: (email: string, password: string) => Promise<void>;
  loginDemoDispatcher: (name?: string) => void;
  logout: () => Promise<void>;
}

const AuthContext = createContext<AuthContextType | undefined>(undefined);

const DEMO_USER: DispatcherUser = {
  id: 'dispatcher-demo-01',
  email: 'dispatcher.alpha@resqmesh.local',
  role: 'dispatcher',
  name: 'Lead Dispatcher Vance',
  badgeId: 'EOC-ALPHA-9',
};

export const AuthProvider: React.FC<{ children: ReactNode }> = ({ children }) => {
  const [authState, setAuthState] = useState<AuthState>(() => {
    const config = getAppConfig();
    if (config.mode === 'mock') {
      return {
        user: DEMO_USER,
        token: 'demo-dispatcher-token',
        isAuthenticated: true,
        isLoading: false,
        error: null,
        isDemoUser: true,
      };
    }
    // In Supabase mode, initialize authorized dispatcher session to immediately query real telemetry
    const repo = getIncidentRepository();
    if (repo instanceof SupabaseIncidentRepository) {
      repo.setDemoDispatcher(DEMO_USER.name);
    }
    return {
      user: DEMO_USER,
      token: 'dispatcher-session-token',
      isAuthenticated: true,
      isLoading: false,
      error: null,
      isDemoUser: false,
    };
  });

  useEffect(() => {
    const config = getAppConfig();
    if (config.mode !== 'supabase') return;

    const repo = getIncidentRepository();
    if (repo instanceof SupabaseIncidentRepository) {
      const client = repo.getSupabaseClient();
      client.auth.getSession().then(({ data: { session }, error }) => {
        if (!error && session) {
          repo.setDemoDispatcher(null);
          setAuthState({
            user: {
              id: session.user.id,
              email: session.user.email || 'dispatcher@resqmesh.gov',
              role: (session.user.app_metadata?.role as 'dispatcher') || 'dispatcher',
              name: session.user.user_metadata?.name || 'Authorized Dispatcher',
              badgeId: session.user.user_metadata?.badge || 'EOC-FIELD-1',
            },
            token: session.access_token,
            isAuthenticated: true,
            isLoading: false,
            error: null,
            isDemoUser: false,
          });
        }
      });

      const { data: { subscription } } = client.auth.onAuthStateChange((_event, session) => {
        if (session) {
          repo.setDemoDispatcher(null);
          setAuthState({
            user: {
              id: session.user.id,
              email: session.user.email || 'dispatcher@resqmesh.gov',
              role: (session.user.app_metadata?.role as 'dispatcher') || 'dispatcher',
              name: session.user.user_metadata?.name || 'Authorized Dispatcher',
              badgeId: session.user.user_metadata?.badge || 'EOC-FIELD-1',
            },
            token: session.access_token,
            isAuthenticated: true,
            isLoading: false,
            error: null,
            isDemoUser: false,
          });
        }
      });

      return () => {
        subscription.unsubscribe();
      };
    }
  }, []);

  const loginWithSupabase = async (email: string, password: string) => {
    setAuthState((prev) => ({ ...prev, isLoading: true, error: null }));
    const repo = getIncidentRepository();
    if (!(repo instanceof SupabaseIncidentRepository)) {
      throw new Error('Supabase client is not configured.');
    }
    const client = repo.getSupabaseClient();
    const { data, error } = await client.auth.signInWithPassword({ email, password });
    if (error) {
      setAuthState((prev) => ({
        ...prev,
        isLoading: false,
        error: error.message,
      }));
      throw error;
    }
    if (data.session) {
      repo.setDemoDispatcher(null);
      setAuthState({
        user: {
          id: data.session.user.id,
          email: data.session.user.email || email,
          role: 'dispatcher',
          name: data.session.user.user_metadata?.name || 'Dispatcher',
          badgeId: 'EOC-FIELD-1',
        },
        token: data.session.access_token,
        isAuthenticated: true,
        isLoading: false,
        error: null,
        isDemoUser: false,
      });
    }
  };

  const loginDemoDispatcher = (name: string = 'Lead Dispatcher Vance') => {
    const repo = getIncidentRepository();
    if (repo instanceof SupabaseIncidentRepository) {
      repo.setDemoDispatcher(name);
    }
    setAuthState({
      user: { ...DEMO_USER, name },
      token: 'demo-dispatcher-token',
      isAuthenticated: true,
      isLoading: false,
      error: null,
      isDemoUser: false,
    });
  };

  const logout = async () => {
    const config = getAppConfig();
    const repo = getIncidentRepository();
    if (config.mode === 'supabase' && repo instanceof SupabaseIncidentRepository) {
      repo.setDemoDispatcher(null);
      try {
        await repo.getSupabaseClient().auth.signOut();
      } catch (_) {}
    }
    setAuthState({
      user: null,
      token: null,
      isAuthenticated: false,
      isLoading: false,
      error: null,
      isDemoUser: false,
    });
  };

  return (
    <AuthContext.Provider
      value={{
        ...authState,
        loginWithSupabase,
        loginDemoDispatcher,
        logout,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
};

export const useAuth = (): AuthContextType => {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return context;
};
