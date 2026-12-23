import React, { useState } from 'react';
import { getMockRepository } from '../../services/repositoryFactory';
import { createSimulatedIncident } from '../../utils/mockData';
import { useIncidents } from '../../context/IncidentContext';
import { RefreshCw, AlertTriangle, Zap } from 'lucide-react';

export const DemoControls: React.FC = () => {
  const { refreshIncidents, selectIncident } = useIncidents();
  const [notification, setNotification] = useState<string | null>(null);

  const mockRepo = getMockRepository();
  if (!mockRepo) return null;

  const showNotification = (msg: string) => {
    setNotification(msg);
    setTimeout(() => setNotification(null), 3000);
  };

  const handleInjectSimulatedAlert = () => {
    const newIncident = createSimulatedIncident();
    mockRepo.injectIncident(newIncident);
    selectIncident(newIncident.messageId);
    showNotification(`New ${newIncident.emergencyType} (${newIncident.priority}) injected into live queue!`);
  };

  const handleReset = async () => {
    mockRepo.resetData();
    await refreshIncidents();
    selectIncident(null);
    showNotification('Demo seed incidents reset to initial Bhopal disaster exercise state.');
  };

  const handleToggleErrorSimulation = () => {
    mockRepo.shouldFailNextCall = true;
    showNotification('Simulated 503 Backend Failure primed! Next dispatcher action will fail & rollback.');
  };

  return (
    <div className="bg-slate-900 border-b border-amber-500/40 px-4 py-2 flex flex-wrap items-center justify-between gap-2 text-xs">
      {/* Indicator */}
      <div className="flex items-center space-x-2">
        <span className="flex h-2 w-2 relative">
          <span className="animate-ping absolute inline-flex h-full w-full rounded-full bg-amber-400 opacity-75"></span>
          <span className="relative inline-flex rounded-full h-2 w-2 bg-amber-500"></span>
        </span>
        <span className="font-mono font-bold text-amber-300">DEMO MODE — FICTIONAL BHOPAL INCIDENTS:</span>
        <span className="text-slate-400 text-[11px] hidden sm:inline">
          Test live mesh arrival, map plotting & dispatch workflows
        </span>
      </div>

      {/* Simulator buttons */}
      <div className="flex items-center space-x-2">
        {notification && (
          <span className="text-[11px] font-mono text-emerald-400 bg-emerald-950/80 px-2 py-0.5 rounded border border-emerald-700 animate-fadeIn truncate max-w-xs">
            {notification}
          </span>
        )}

        <button
          onClick={handleInjectSimulatedAlert}
          className="flex items-center space-x-1 px-2.5 py-1 rounded bg-amber-500 hover:bg-amber-400 text-slate-950 font-bold font-mono transition-colors shadow-sm"
          title="Inject a newly arrived mesh emergency broadcast into the queue"
        >
          <Zap className="w-3.5 h-3.5 fill-slate-950" />
          <span>+ INJECT SIMULATED SOS</span>
        </button>

        <button
          onClick={handleToggleErrorSimulation}
          className="flex items-center space-x-1 px-2 py-1 rounded bg-slate-800 hover:bg-slate-700 text-slate-300 font-mono text-[11px] border border-slate-700 transition-colors"
          title="Primes the repository to fail on the next action so you can observe the UI rollback and error banner"
        >
          <AlertTriangle className="w-3 h-3 text-red-400" />
          <span>TEST ERROR ROLLBACK</span>
        </button>

        <button
          onClick={handleReset}
          className="flex items-center space-x-1 px-2 py-1 rounded bg-slate-800 hover:bg-slate-700 text-slate-400 hover:text-white font-mono text-[11px] border border-slate-700 transition-colors"
          title="Reset to initial 6 mock disaster incidents"
        >
          <RefreshCw className="w-3 h-3" />
          <span>RESET DEMO</span>
        </button>
      </div>
    </div>
  );
};
