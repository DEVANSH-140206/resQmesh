import React from 'react';
import { DispatcherStatus } from '../../types/incident';
import { getStatusBadgeConfig } from '../../utils/formatters';

interface StatusBadgeProps {
  status: DispatcherStatus;
  size?: 'sm' | 'md';
}

export const StatusBadge: React.FC<StatusBadgeProps> = ({ status, size = 'md' }) => {
  const config = getStatusBadgeConfig(status);

  const sizeClasses = {
    sm: 'text-xs px-1.5 py-0.5',
    md: 'text-xs px-2 py-0.5',
  };

  return (
    <span
      className={`inline-flex items-center font-semibold rounded tracking-wider ${config.className} ${sizeClasses[size]}`}
    >
      <span
        className={`w-1.5 h-1.5 rounded-full mr-1.5 ${
          status === 'PENDING'
            ? 'bg-red-400 animate-ping'
            : status === 'ACKNOWLEDGED'
            ? 'bg-amber-400'
            : status === 'ASSIGNED'
            ? 'bg-blue-400'
            : 'bg-emerald-400'
        }`}
      />
      {config.label}
    </span>
  );
};
