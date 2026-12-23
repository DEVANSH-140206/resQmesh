import React from 'react';
import { useIncidents } from '../../context/IncidentContext';
import { FilterBar } from './FilterBar';
import { IncidentCard } from './IncidentCard';
import { Inbox, RefreshCw } from 'lucide-react';

export const IncidentQueue: React.FC = () => {
  const {
    filteredIncidents,
    incidents,
    selectedIncidentId,
    selectIncident,
    isLoading,
    error,
    refreshIncidents,
  } = useIncidents();

  return (
    <div className="flex flex-col h-full bg-eoc-surface border-r border-eoc-border overflow-hidden">
      {/* Queue Header */}
      <div className="flex items-center justify-between px-3 py-2 bg-slate-900 border-b border-eoc-border">
        <div className="flex items-center space-x-2">
          <span className="font-mono text-xs font-bold text-slate-200 tracking-wider">
            INCIDENT QUEUE
          </span>
          <span className="px-1.5 py-0.2 rounded bg-blue-950 text-blue-300 font-mono text-[11px] border border-blue-800">
            {filteredIncidents.length} / {incidents.length}
          </span>
        </div>
        <button
          onClick={() => refreshIncidents()}
          title="Refresh Feed"
          disabled={isLoading}
          className="p-1 rounded text-slate-400 hover:text-slate-200 hover:bg-slate-800 transition-colors"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${isLoading ? 'animate-spin text-blue-400' : ''}`} />
        </button>
      </div>

      {/* Filter and Search Bar */}
      <FilterBar />

      {/* Incidents Card List */}
      <div className="flex-1 overflow-y-auto divide-y divide-slate-800/60">
        {isLoading && incidents.length === 0 ? (
          <div className="flex flex-col items-center justify-center h-48 text-slate-500 space-y-2">
            <RefreshCw className="w-6 h-6 animate-spin text-blue-400" />
            <span className="text-xs font-mono">RETRIEVING MESH TELEMETRY...</span>
          </div>
        ) : error ? (
          <div className="flex flex-col items-center justify-center h-48 p-4 text-center">
            <div className="p-2 rounded-full bg-red-950/60 border border-red-700/50 text-red-400 mb-2">
              <Inbox className="w-6 h-6" />
            </div>
            <p className="text-xs font-semibold text-red-300">Connection Alert</p>
            <p className="text-[11px] text-slate-400 mt-1 max-w-xs">{error}</p>
            <button
              onClick={() => refreshIncidents()}
              className="mt-3 px-2.5 py-1 text-xs font-mono rounded bg-slate-800 hover:bg-slate-700 text-blue-400 border border-slate-700 transition-colors"
            >
              Retry Connection
            </button>
          </div>
        ) : filteredIncidents.length === 0 ? (
          <div className="flex flex-col items-center justify-center h-48 text-slate-500 p-4 text-center">
            <Inbox className="w-8 h-8 text-slate-600 mb-2" />
            <p className="text-xs font-medium text-slate-400">No active emergency alerts in queue</p>
            <p className="text-[11px] text-slate-500 mt-1">Awaiting incoming mesh telemetry via gateway uplink.</p>
          </div>
        ) : (
          filteredIncidents.map((incident) => (
            <IncidentCard
              key={incident.messageId}
              incident={incident}
              isSelected={selectedIncidentId === incident.messageId}
              onSelect={() => selectIncident(incident.messageId)}
            />
          ))
        )}
      </div>
    </div>
  );
};
