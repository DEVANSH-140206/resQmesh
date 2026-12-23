import React from 'react';
import { EmergencyPriority } from '../../types/incident';
import { getPriorityColor } from '../../utils/formatters';

interface PriorityBadgeProps {
  priority: EmergencyPriority;
  size?: 'sm' | 'md' | 'lg';
}

export const PriorityBadge: React.FC<PriorityBadgeProps> = ({ priority, size = 'md' }) => {
  const colors = getPriorityColor(priority);

  const sizeClasses = {
    sm: 'text-xs px-1.5 py-0.5',
    md: 'text-xs px-2.5 py-1',
    lg: 'text-sm px-3 py-1.5',
  };

  return (
    <span
      className={`inline-flex items-center font-bold tracking-wider rounded border ${colors.bg} ${colors.text} ${colors.border} ${sizeClasses[size]} ${priority === 'CRITICAL' ? 'animate-pulse ring-1 ring-red-500/40' : ''}`}
    >
      <span
        className={`w-1.5 h-1.5 rounded-full mr-1.5 ${
          priority === 'CRITICAL'
            ? 'bg-red-400'
            : priority === 'HIGH'
            ? 'bg-amber-400'
            : priority === 'MEDIUM'
            ? 'bg-cyan-400'
            : 'bg-emerald-400'
        }`}
      />
      {priority}
    </span>
  );
};
