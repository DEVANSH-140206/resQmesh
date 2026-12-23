import React, { useState, useEffect } from 'react';
import { useAuth } from '../../context/AuthContext';
import { getAppConfig } from '../../config/env';
import { Radio, Shield, LogOut, Clock, Activity, LogIn } from 'lucide-react';

interface HeaderProps {
  onOpenLogin: () => void;
}

export const Header: React.FC<HeaderProps> = ({ onOpenLogin }) => {
  const { user, isAuthenticated, logout, isDemoUser } = useAuth();
  const config = getAppConfig();
  const [currentTime, setCurrentTime] = useState<string>('');

  useEffect(() => {
    const updateTime = () => {
      const now = new Date();
      setCurrentTime(
        `${now.toISOString().replace('T', ' ').slice(0, 19)} UTC`
      );
    };
    updateTime();
    const interval = setInterval(updateTime, 1000);
    return () => clearInterval(interval);
  }, []);

  return (
    <header className="bg-eoc-surface border-b border-eoc-border px-4 py-2.5 flex flex-wrap items-center justify-between gap-3 text-sm">
      {/* Brand & Sector */}
      <div className="flex items-center space-x-3">
        <div className="flex items-center justify-center w-8 h-8 rounded bg-blue-600/20 border border-blue-500/40 text-blue-400">
          <Radio className="w-5 h-5 animate-pulse" />
        </div>
        <div>
          <div className="flex items-center space-x-2">
            <span className="font-extrabold tracking-widest text-slate-100 text-base">
              RESQMESH
            </span>
            <span className="text-xs px-1.5 py-0.5 rounded bg-slate-800 text-slate-400 font-mono border border-slate-700">
              EOC DISPATCH
            </span>
          </div>
          <p className="text-xs text-slate-400 hidden sm:block">
            Decentralized Mesh & Cloud Telemetry Command Center
          </p>
        </div>
      </div>

      {/* Mode Indicator & Time */}
      <div className="flex items-center space-x-3">
        {/* Mode badge */}
        {config.mode === 'mock' || isDemoUser ? (
          <div className="flex items-center space-x-1.5 px-2.5 py-1 rounded bg-amber-950/80 border border-amber-600/70 text-amber-300 font-mono text-xs font-semibold shadow-inner">
            <span className="w-2 h-2 rounded-full bg-amber-400 animate-ping" />
            <span>DEMO MODE — FICTIONAL BHOPAL INCIDENTS</span>
          </div>
        ) : (
          <div className="flex items-center space-x-1.5 px-2.5 py-1 rounded bg-emerald-950/80 border border-emerald-600/70 text-emerald-300 font-mono text-xs font-semibold">
            <Activity className="w-3.5 h-3.5 text-emerald-400" />
            <span>SUPABASE LIVE BACKEND</span>
          </div>
        )}

        {/* UTC Clock */}
        <div className="hidden md:flex items-center space-x-1.5 px-2.5 py-1 rounded bg-slate-900 border border-slate-800 text-slate-300 font-mono text-xs">
          <Clock className="w-3.5 h-3.5 text-slate-400" />
          <span>{currentTime || 'SYNCHRONIZING...'}</span>
        </div>
      </div>

      {/* User & Dispatcher Session */}
      <div className="flex items-center space-x-3">
        {isAuthenticated && user ? (
          <div className="flex items-center space-x-3">
            <div className="flex items-center space-x-2 bg-slate-900/90 border border-slate-700/80 rounded px-2.5 py-1">
              <Shield className="w-4 h-4 text-blue-400" />
              <div className="text-left">
                <div className="text-xs font-medium text-slate-200 leading-tight">
                  {user.name}
                </div>
                <div className="text-[10px] font-mono text-slate-400 leading-tight">
                  BADGE: {user.badgeId}
                </div>
              </div>
            </div>

            <button
              onClick={() => logout()}
              title="Sign Out"
              className="p-1.5 rounded hover:bg-slate-800 text-slate-400 hover:text-red-400 border border-transparent hover:border-slate-700 transition-colors"
            >
              <LogOut className="w-4 h-4" />
            </button>
          </div>
        ) : (
          <button
            onClick={onOpenLogin}
            className="flex items-center space-x-1.5 px-3 py-1.5 rounded bg-blue-600 hover:bg-blue-500 text-white text-xs font-medium transition-colors shadow-sm"
          >
            <LogIn className="w-3.5 h-3.5" />
            <span>Dispatcher Login</span>
          </button>
        )}
      </div>
    </header>
  );
};
