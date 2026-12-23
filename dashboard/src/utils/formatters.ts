import { EmergencyPriority, DispatcherStatus } from '../types/incident';

export function formatTimestamp(epochMs: number): string {
  if (!epochMs || isNaN(epochMs)) return 'N/A';
  const date = new Date(epochMs);
  return date.toLocaleString('en-US', {
    month: 'short',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hour12: false,
  });
}

export function formatTimeAgo(epochMs: number): string {
  if (!epochMs || isNaN(epochMs)) return 'N/A';
  const elapsedSec = Math.floor((Date.now() - epochMs) / 1000);

  if (elapsedSec < 60) return `${elapsedSec}s ago`;
  const elapsedMin = Math.floor(elapsedSec / 60);
  if (elapsedMin < 60) return `${elapsedMin}m ago`;
  const elapsedHours = Math.floor(elapsedMin / 60);
  if (elapsedHours < 24) return `${elapsedHours}h ago`;
  const elapsedDays = Math.floor(elapsedHours / 24);
  return `${elapsedDays}d ago`;
}

export function formatCoordinates(lat: number | null, lng: number | null): string {
  if (lat === null || lng === null || isNaN(lat) || isNaN(lng)) {
    return 'NO FIX (OFFLINE SENSOR PENDING)';
  }
  const latDir = lat >= 0 ? 'N' : 'S';
  const lngDir = lng >= 0 ? 'E' : 'W';
  return `${Math.abs(lat).toFixed(4)}° ${latDir}, ${Math.abs(lng).toFixed(4)}° ${lngDir}`;
}

export function getPriorityColor(priority: EmergencyPriority): {
  bg: string;
  text: string;
  border: string;
  badge: string;
  pulseClass: string;
} {
  switch (priority) {
    case 'CRITICAL':
      return {
        bg: 'bg-red-950/60',
        text: 'text-red-400',
        border: 'border-red-700/60',
        badge: 'bg-red-500 text-white',
        pulseClass: 'animate-pulse ring-2 ring-red-500/50',
      };
    case 'HIGH':
      return {
        bg: 'bg-amber-950/60',
        text: 'text-amber-400',
        border: 'border-amber-700/60',
        badge: 'bg-amber-500 text-slate-950',
        pulseClass: '',
      };
    case 'MEDIUM':
      return {
        bg: 'bg-cyan-950/60',
        text: 'text-cyan-400',
        border: 'border-cyan-700/60',
        badge: 'bg-cyan-600 text-white',
        pulseClass: '',
      };
    case 'LOW':
      return {
        bg: 'bg-slate-800/60',
        text: 'text-emerald-400',
        border: 'border-emerald-700/60',
        badge: 'bg-emerald-600 text-white',
        pulseClass: '',
      };
  }
}

export function getStatusBadgeConfig(status: DispatcherStatus): {
  label: string;
  className: string;
} {
  switch (status) {
    case 'PENDING':
      return {
        label: 'PENDING ACTION',
        className: 'bg-red-950/80 text-red-300 border border-red-600/70',
      };
    case 'ACKNOWLEDGED':
      return {
        label: 'ACKNOWLEDGED',
        className: 'bg-amber-950/80 text-amber-300 border border-amber-600/70',
      };
    case 'ASSIGNED':
      return {
        label: 'ASSIGNED',
        className: 'bg-blue-950/80 text-blue-300 border border-blue-600/70',
      };
    case 'RESOLVED':
      return {
        label: 'RESOLVED',
        className: 'bg-emerald-950/80 text-emerald-300 border border-emerald-600/70',
      };
  }
}
