import React, { useState } from 'react';
import { useAuth } from '../../context/AuthContext';
import { getAppConfig } from '../../config/env';
import { Shield, X, AlertCircle, Lock, User, CheckCircle2 } from 'lucide-react';

interface LoginModalProps {
  isOpen: boolean;
  onClose: () => void;
}

export const LoginModal: React.FC<LoginModalProps> = ({ isOpen, onClose }) => {
  const { loginWithSupabase, loginDemoDispatcher, isLoading, error } = useAuth();
  const config = getAppConfig();

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [localError, setLocalError] = useState<string | null>(null);

  if (!isOpen) return null;

  const handleSupabaseLogin = async (e: React.FormEvent) => {
    e.preventDefault();
    setLocalError(null);
    try {
      await loginWithSupabase(email, password);
      onClose();
    } catch (err: unknown) {
      const msg = err instanceof Error ? err.message : 'Login failed';
      setLocalError(msg);
    }
  };

  const handleDemoLogin = (name: string) => {
    loginDemoDispatcher(name);
    onClose();
  };

  return (
    <div className="fixed inset-0 z-50 bg-slate-950/80 backdrop-blur-sm flex items-center justify-center p-4">
      <div className="bg-eoc-surface border border-slate-700 rounded-lg max-w-md w-full shadow-2xl overflow-hidden animate-scaleIn">
        {/* Modal Header */}
        <div className="bg-slate-900 px-4 py-3 border-b border-slate-700 flex items-center justify-between">
          <div className="flex items-center space-x-2">
            <Shield className="w-5 h-5 text-blue-400" />
            <span className="font-extrabold tracking-wider text-slate-100 text-sm">
              DISPATCHER AUTHENTICATION
            </span>
          </div>
          <button
            onClick={onClose}
            className="p-1 rounded text-slate-400 hover:text-white hover:bg-slate-800"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="p-5 space-y-4">
          {/* Status banner */}
          {config.isSupabaseConfigured ? (
            <div className="p-2.5 rounded bg-blue-950/60 border border-blue-800 text-xs text-blue-200">
              <span className="font-bold">Supabase Cloud Configured:</span> Sign in with your registered emergency dispatcher account.
            </div>
          ) : (
            <div className="p-3 rounded bg-amber-950/60 border border-amber-800/80 text-xs text-amber-200 space-y-1">
              <div className="flex items-center space-x-1 font-bold text-amber-300">
                <AlertCircle className="w-3.5 h-3.5 text-amber-400" />
                <span>Backend Notice: Supabase Not Configured</span>
              </div>
              <p className="text-[11px] text-amber-200/90 leading-relaxed">
                No active Supabase project URL or anon key provided in frontend environment. Running in Demo Mode with local state.
              </p>
            </div>
          )}

          {(localError || error) && (
            <div className="p-2.5 rounded bg-red-950/80 border border-red-700 text-red-200 text-xs flex items-center space-x-2">
              <AlertCircle className="w-4 h-4 text-red-400 flex-shrink-0" />
              <span>{localError || error}</span>
            </div>
          )}

          {/* Demo Dispatcher Personas */}
          <div className="border border-slate-800 rounded p-3 bg-slate-950/60 space-y-2">
            <span className="text-xs font-mono font-bold text-slate-300 block">
              QUICK DEMO DISPATCHER PERSONAS:
            </span>
            <div className="grid grid-cols-1 gap-1.5">
              <button
                type="button"
                onClick={() => handleDemoLogin('Lead Dispatcher Vance (EOC Lead)')}
                className="w-full text-left p-2 rounded bg-slate-900 hover:bg-blue-950 border border-slate-800 hover:border-blue-600 transition-colors flex items-center justify-between text-xs text-slate-200"
              >
                <div>
                  <span className="font-bold block">Lead Dispatcher Vance</span>
                  <span className="text-[10px] text-slate-400 font-mono">BADGE: EOC-ALPHA-9 · Full Triage Control</span>
                </div>
                <CheckCircle2 className="w-4 h-4 text-blue-400" />
              </button>

              <button
                type="button"
                onClick={() => handleDemoLogin('Dispatcher Miller (Medical/Triage)')}
                className="w-full text-left p-2 rounded bg-slate-900 hover:bg-blue-950 border border-slate-800 hover:border-blue-600 transition-colors flex items-center justify-between text-xs text-slate-200"
              >
                <div>
                  <span className="font-bold block">Dispatcher Miller</span>
                  <span className="text-[10px] text-slate-400 font-mono">BADGE: EOC-MED-4 · Triage Specialist</span>
                </div>
                <CheckCircle2 className="w-4 h-4 text-blue-400" />
              </button>

              <button
                type="button"
                onClick={() => handleDemoLogin('Dispatcher Zhang (Search & Rescue)')}
                className="w-full text-left p-2 rounded bg-slate-900 hover:bg-blue-950 border border-slate-800 hover:border-blue-600 transition-colors flex items-center justify-between text-xs text-slate-200"
              >
                <div>
                  <span className="font-bold block">Dispatcher Zhang</span>
                  <span className="text-[10px] text-slate-400 font-mono">BADGE: EOC-SAR-2 · Field Unit Coordinator</span>
                </div>
                <CheckCircle2 className="w-4 h-4 text-blue-400" />
              </button>
            </div>
          </div>

          {/* Supabase Email/Password Form (Active when configured) */}
          {config.isSupabaseConfigured && (
            <form onSubmit={handleSupabaseLogin} className="space-y-3 pt-2 border-t border-slate-800">
              <span className="text-xs font-mono font-bold text-slate-300 block">
                SUPABASE CLOUD CREDENTIALS:
              </span>
              <div>
                <label className="block text-[11px] font-mono text-slate-400 mb-1">
                  DISPATCHER EMAIL
                </label>
                <div className="relative">
                  <User className="w-4 h-4 absolute left-2.5 top-2.5 text-slate-500" />
                  <input
                    type="email"
                    required
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    placeholder="dispatcher@resqmesh.gov"
                    className="w-full bg-slate-900 border border-slate-700 rounded pl-8 pr-3 py-1.5 text-xs text-slate-200 focus:outline-none focus:border-blue-500 font-mono"
                  />
                </div>
              </div>

              <div>
                <label className="block text-[11px] font-mono text-slate-400 mb-1">
                  PASSWORD
                </label>
                <div className="relative">
                  <Lock className="w-4 h-4 absolute left-2.5 top-2.5 text-slate-500" />
                  <input
                    type="password"
                    required
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    placeholder="••••••••••••"
                    className="w-full bg-slate-900 border border-slate-700 rounded pl-8 pr-3 py-1.5 text-xs text-slate-200 focus:outline-none focus:border-blue-500 font-mono"
                  />
                </div>
              </div>

              <button
                type="submit"
                disabled={isLoading}
                className="w-full py-2 rounded bg-blue-600 hover:bg-blue-500 text-white font-bold text-xs tracking-wider font-mono transition-colors shadow-md disabled:opacity-50"
              >
                {isLoading ? 'AUTHENTICATING...' : 'SIGN IN WITH SUPABASE'}
              </button>
            </form>
          )}
        </div>
      </div>
    </div>
  );
};
