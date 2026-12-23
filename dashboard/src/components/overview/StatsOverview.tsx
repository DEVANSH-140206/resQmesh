import React from 'react';
import { useIncidents } from '../../context/IncidentContext';
import { formatTimeAgo } from '../../utils/formatters';
import { AlertTriangle, Flame, ShieldAlert, CheckCircle, Clock, Inbox } from 'lucide-react';

export const StatsOverview: React.FC = () => {
  const { stats, setFilters, filters, devices } = useIncidents();

  const handleCardClick = (priority?: string, status?: string) => {
    if (priority) {
      setFilters((prev) => ({
        ...prev,
        priority: prev.priority === priority ? 'ALL' : (priority as any),
      }));
    } else if (status) {
      setFilters((prev) => ({
        ...prev,
        status: prev.status === status ? 'ALL' : (status as any),
      }));
    }
  };

  return (
    <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-7 gap-2.5 p-3 bg-eoc-dark border-b border-eoc-border">
      {/* 1. Total Incidents */}
      <div
        onClick={() => setFilters((prev) => ({ ...prev, priority: 'ALL', status: 'ALL' }))}
        className="bg-eoc-surface/90 border border-slate-800 rounded p-2.5 cursor-pointer hover:border-slate-700 transition-all flex flex-col justify-between"
      >
        <div className="flex items-center justify-between text-slate-400">
          <span className="text-[11px] font-mono tracking-wider">TOTAL ALERTS</span>
          <Inbox className="w-3.5 h-3.5 text-slate-400" />
        </div>
        <div className="text-2xl font-bold font-mono text-slate-100 mt-1">{stats.total}</div>
        <div className="text-[10px] text-slate-400 mt-0.5 truncate">
          {devices.length > 0 ? `${devices.length} nodes tracked` : 'Active mesh telemetry'}
        </div>
      </div>

      {/* 2. Critical Incidents */}
      <div
        onClick={() => handleCardClick('CRITICAL', undefined)}
        className={`bg-eoc-surface/90 border rounded p-2.5 cursor-pointer transition-all flex flex-col justify-between ${
          filters.priority === 'CRITICAL'
            ? 'border-red-500 bg-red-950/40 ring-1 ring-red-500/50'
            : 'border-red-900/40 hover:border-red-700/60'
        }`}
      >
        <div className="flex items-center justify-between text-red-400">
          <span className="text-[11px] font-mono tracking-wider">CRITICAL</span>
          <Flame className="w-3.5 h-3.5 text-red-400 animate-pulse" />
        </div>
        <div className="text-2xl font-bold font-mono text-red-400 mt-1">{stats.critical}</div>
        <div className="text-[10px] text-red-400/70 mt-0.5">Immediate threat to life</div>
      </div>

      {/* 3. High Priority */}
      <div
        onClick={() => handleCardClick('HIGH', undefined)}
        className={`bg-eoc-surface/90 border rounded p-2.5 cursor-pointer transition-all flex flex-col justify-between ${
          filters.priority === 'HIGH'
            ? 'border-amber-500 bg-amber-950/40 ring-1 ring-amber-500/50'
            : 'border-amber-900/40 hover:border-amber-700/60'
        }`}
      >
        <div className="flex items-center justify-between text-amber-400">
          <span className="text-[11px] font-mono tracking-wider">HIGH PRIORITY</span>
          <AlertTriangle className="w-3.5 h-3.5 text-amber-400" />
        </div>
        <div className="text-2xl font-bold font-mono text-amber-400 mt-1">{stats.highPriority}</div>
        <div className="text-[10px] text-amber-400/70 mt-0.5">Urgent triage needed</div>
      </div>

      {/* 4. Pending */}
      <div
        onClick={() => handleCardClick(undefined, 'PENDING')}
        className={`bg-eoc-surface/90 border rounded p-2.5 cursor-pointer transition-all flex flex-col justify-between ${
          filters.status === 'PENDING'
            ? 'border-red-500 bg-red-950/40 ring-1 ring-red-500/50'
            : 'border-red-900/30 hover:border-red-700/50'
        }`}
      >
        <div className="flex items-center justify-between text-red-300">
          <span className="text-[11px] font-mono tracking-wider">PENDING</span>
          <span className="w-2 h-2 rounded-full bg-red-500 animate-ping" />
        </div>
        <div className="text-2xl font-bold font-mono text-red-300 mt-1">{stats.pending}</div>
        <div className="text-[10px] text-slate-500 mt-0.5">Unacknowledged</div>
      </div>

      {/* 5. Acknowledged */}
      <div
        onClick={() => handleCardClick(undefined, 'ACKNOWLEDGED')}
        className={`bg-eoc-surface/90 border rounded p-2.5 cursor-pointer transition-all flex flex-col justify-between ${
          filters.status === 'ACKNOWLEDGED' || filters.status === 'ASSIGNED'
            ? 'border-blue-500 bg-blue-950/40 ring-1 ring-blue-500/50'
            : 'border-blue-900/30 hover:border-blue-700/50'
        }`}
      >
        <div className="flex items-center justify-between text-blue-300">
          <span className="text-[11px] font-mono tracking-wider">IN PROGRESS</span>
          <ShieldAlert className="w-3.5 h-3.5 text-blue-400" />
        </div>
        <div className="text-2xl font-bold font-mono text-blue-300 mt-1">{stats.acknowledged}</div>
        <div className="text-[10px] text-slate-500 mt-0.5">Assigned to units</div>
      </div>

      {/* 6. Resolved */}
      <div
        onClick={() => handleCardClick(undefined, 'RESOLVED')}
        className={`bg-eoc-surface/90 border rounded p-2.5 cursor-pointer transition-all flex flex-col justify-between ${
          filters.status === 'RESOLVED'
            ? 'border-emerald-500 bg-emerald-950/40 ring-1 ring-emerald-500/50'
            : 'border-emerald-900/30 hover:border-emerald-700/50'
        }`}
      >
        <div className="flex items-center justify-between text-emerald-300">
          <span className="text-[11px] font-mono tracking-wider">RESOLVED</span>
          <CheckCircle className="w-3.5 h-3.5 text-emerald-400" />
        </div>
        <div className="text-2xl font-bold font-mono text-emerald-400 mt-1">{stats.resolved}</div>
        <div className="text-[10px] text-slate-500 mt-0.5">Incident closed</div>
      </div>

      {/* 7. Latest Incident */}
      <div className="bg-eoc-surface/90 border border-slate-800 rounded p-2.5 flex flex-col justify-between">
        <div className="flex items-center justify-between text-slate-400">
          <span className="text-[11px] font-mono tracking-wider">LATEST ALERT</span>
          <Clock className="w-3.5 h-3.5 text-slate-400" />
        </div>
        <div className="text-lg font-bold font-mono text-slate-200 mt-1 truncate">
          {stats.latestTimestamp ? formatTimeAgo(stats.latestTimestamp) : 'NONE'}
        </div>
        <div className="flex items-center justify-between text-[10px] text-slate-500 truncate">
          <span className="truncate">{stats.latestTimestamp ? new Date(stats.latestTimestamp).toLocaleTimeString() : 'Awaiting input'}</span>
          <span className="text-[9px] font-mono text-emerald-400 bg-emerald-950/80 px-1 rounded ml-1">SYNCED</span>
        </div>
      </div>
    </div>
  );
};
