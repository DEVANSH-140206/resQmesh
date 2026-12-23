import React from 'react';
import { useIncidents } from '../../context/IncidentContext';
import { EmergencyType, EmergencyPriority, DispatcherStatus } from '../../types/incident';
import { SortField } from '../../types/filter';
import { Search, RotateCcw, ArrowUpDown } from 'lucide-react';

const EMERGENCY_TYPES: Array<EmergencyType | 'ALL'> = [
  'ALL',
  'CRITICAL' as any, // fallback
  'SOS',
  'MEDICAL',
  'FIRE',
  'FLOOD',
  'TRAPPED_PERSON',
  'NATURAL_DISASTER',
  'ACCIDENT',
  'OTHER',
].filter((v, i, a) => a.indexOf(v) === i && v !== ('CRITICAL' as any));

const PRIORITIES: Array<EmergencyPriority | 'ALL'> = ['ALL', 'CRITICAL', 'HIGH', 'MEDIUM', 'LOW'];
const STATUSES: Array<DispatcherStatus | 'ALL'> = ['ALL', 'PENDING', 'ACKNOWLEDGED', 'ASSIGNED', 'RESOLVED'];

export const FilterBar: React.FC = () => {
  const { filters, setFilters, sortField, setSortField } = useIncidents();

  const isFiltered =
    filters.emergencyType !== 'ALL' ||
    filters.priority !== 'ALL' ||
    filters.status !== 'ALL' ||
    filters.timeRange !== 'ALL' ||
    filters.searchQuery.trim() !== '';

  const handleClear = () => {
    setFilters({
      emergencyType: 'ALL',
      priority: 'ALL',
      status: 'ALL',
      timeRange: 'ALL',
      searchQuery: '',
    });
    setSortField('newest');
  };

  return (
    <div className="bg-eoc-surface border-b border-eoc-border p-2.5 space-y-2">
      {/* Search Input */}
      <div className="relative">
        <Search className="w-4 h-4 absolute left-2.5 top-2.5 text-slate-400" />
        <input
          type="text"
          placeholder="Search message text, sender ID, message ID, unit..."
          value={filters.searchQuery}
          onChange={(e) => setFilters((prev) => ({ ...prev, searchQuery: e.target.value }))}
          className="w-full bg-slate-900 border border-slate-700/80 rounded pl-8 pr-3 py-1.5 text-xs text-slate-100 placeholder-slate-500 focus:outline-none focus:border-blue-500"
        />
      </div>

      {/* Filter Selects */}
      <div className="flex flex-wrap items-center gap-1.5 text-xs">
        {/* Type */}
        <select
          value={filters.emergencyType}
          onChange={(e) => setFilters((prev) => ({ ...prev, emergencyType: e.target.value }))}
          className="bg-slate-900 border border-slate-700 rounded px-2 py-1 text-slate-300 focus:outline-none focus:border-blue-500 font-mono text-[11px]"
        >
          <option value="ALL">TYPE: ALL</option>
          {EMERGENCY_TYPES.filter((t) => t !== 'ALL').map((type) => (
            <option key={type} value={type}>
              {type}
            </option>
          ))}
        </select>

        {/* Priority */}
        <select
          value={filters.priority}
          onChange={(e) => setFilters((prev) => ({ ...prev, priority: e.target.value as any }))}
          className="bg-slate-900 border border-slate-700 rounded px-2 py-1 text-slate-300 focus:outline-none focus:border-blue-500 font-mono text-[11px]"
        >
          <option value="ALL">PRIORITY: ALL</option>
          {PRIORITIES.filter((p) => p !== 'ALL').map((pri) => (
            <option key={pri} value={pri}>
              {pri}
            </option>
          ))}
        </select>

        {/* Status */}
        <select
          value={filters.status}
          onChange={(e) => setFilters((prev) => ({ ...prev, status: e.target.value as any }))}
          className="bg-slate-900 border border-slate-700 rounded px-2 py-1 text-slate-300 focus:outline-none focus:border-blue-500 font-mono text-[11px]"
        >
          <option value="ALL">STATUS: ALL</option>
          {STATUSES.filter((s) => s !== 'ALL').map((status) => (
            <option key={status} value={status}>
              {status}
            </option>
          ))}
        </select>

        {/* Time Range */}
        <select
          value={filters.timeRange}
          onChange={(e) => setFilters((prev) => ({ ...prev, timeRange: e.target.value as any }))}
          className="bg-slate-900 border border-slate-700 rounded px-2 py-1 text-slate-300 focus:outline-none focus:border-blue-500 font-mono text-[11px]"
        >
          <option value="ALL">WINDOW: ALL</option>
          <option value="1h">PAST 1 HOUR</option>
          <option value="6h">PAST 6 HOURS</option>
          <option value="24h">PAST 24 HOURS</option>
        </select>

        {/* Sort */}
        <div className="flex items-center space-x-1 ml-auto">
          <ArrowUpDown className="w-3.5 h-3.5 text-slate-400" />
          <select
            value={sortField}
            onChange={(e) => setSortField(e.target.value as SortField)}
            className="bg-slate-900 border border-slate-700 rounded px-2 py-1 text-slate-300 focus:outline-none focus:border-blue-500 font-mono text-[11px]"
          >
            <option value="newest">NEWEST FIRST</option>
            <option value="oldest">OLDEST FIRST</option>
            <option value="priority_desc">HIGHEST PRIORITY</option>
            <option value="priority_asc">LOWEST PRIORITY</option>
            <option value="hops_desc">MOST HOPS (DEEP MESH)</option>
          </select>
        </div>

        {/* Clear Filters Button */}
        {isFiltered && (
          <button
            onClick={handleClear}
            className="flex items-center space-x-1 text-[11px] text-amber-400 hover:text-amber-300 px-2 py-0.5 rounded border border-amber-600/50 hover:bg-amber-950/40 transition-colors"
          >
            <RotateCcw className="w-3 h-3" />
            <span>RESET</span>
          </button>
        )}
      </div>
    </div>
  );
};
