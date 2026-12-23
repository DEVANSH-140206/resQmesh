import React from 'react';
import { CommandCenterIncident } from '../../types/incident';
import { PriorityBadge } from '../common/PriorityBadge';
import { StatusBadge } from '../common/StatusBadge';
import { EmergencyTypeIcon } from '../common/EmergencyTypeIcon';
import { formatTimeAgo } from '../../utils/formatters';
import { Radio, MapPin, MapPinOff } from 'lucide-react';

interface IncidentCardProps {
  incident: CommandCenterIncident;
  isSelected: boolean;
  onSelect: () => void;
}

export const IncidentCard: React.FC<IncidentCardProps> = ({ incident, isSelected, onSelect }) => {
  const hasCoords = incident.latitude !== null && incident.longitude !== null;

  return (
    <div
      onClick={onSelect}
      className={`p-3 border-b border-slate-800 cursor-pointer transition-all ${
        isSelected
          ? 'bg-blue-950/40 border-l-4 border-l-blue-500 bg-gradient-to-r from-blue-950/50 to-transparent'
          : 'hover:bg-slate-900/60'
      }`}
    >
      {/* Top row: Type + Priority + Time Ago */}
      <div className="flex items-center justify-between gap-2 mb-1.5">
        <div className="flex items-center space-x-1.5 truncate">
          <EmergencyTypeIcon type={incident.emergencyType} className="w-4 h-4 flex-shrink-0" />
          <span className="font-bold text-xs text-slate-200 tracking-wide truncate">
            {incident.emergencyType}
          </span>
        </div>
        <div className="flex items-center space-x-2 flex-shrink-0">
          <PriorityBadge priority={incident.priority} size="sm" />
          <span className="text-[11px] font-mono text-slate-400">
            {formatTimeAgo(incident.originalTimestamp)}
          </span>
        </div>
      </div>

      {/* Message snippet */}
      <p className="text-xs text-slate-300 line-clamp-2 mb-2 font-sans leading-relaxed">
        {incident.emergencyMessage}
      </p>

      {/* Bottom Telemetry Bar */}
      <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] font-mono text-slate-400 pt-1 border-t border-slate-800/80">
        {/* Status */}
        <StatusBadge status={incident.status} size="sm" />

        {/* Location badge */}
        <div className="flex items-center space-x-1">
          {hasCoords ? (
            <>
              <MapPin className="w-3 h-3 text-cyan-400" />
              <span className="text-slate-300">
                {incident.latitude!.toFixed(3)}°, {incident.longitude!.toFixed(3)}°
              </span>
            </>
          ) : (
            <>
              <MapPinOff className="w-3 h-3 text-amber-500" />
              <span className="text-amber-400 text-[10px]">NO GPS FIX</span>
            </>
          )}
        </div>

        {/* Mesh telemetry: hops & message id */}
        <div className="flex items-center space-x-2">
          <span className="flex items-center text-slate-400" title={`Relayed over ${incident.hopCount} mesh hops`}>
            <Radio className="w-3 h-3 mr-0.5 text-blue-400" />
            {incident.hopCount} {incident.hopCount === 1 ? 'hop' : 'hops'}
          </span>
          <span className="text-[10px] text-slate-500 truncate max-w-[80px]" title={incident.messageId}>
            #{incident.messageId.slice(0, 8)}
          </span>
        </div>
      </div>
    </div>
  );
};
