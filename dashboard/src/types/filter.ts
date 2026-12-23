import { EmergencyPriority, DispatcherStatus } from './incident';

export interface IncidentFilter {
  emergencyType: string; // 'ALL' or specific EmergencyType
  priority: EmergencyPriority | 'ALL';
  status: DispatcherStatus | 'ALL';
  timeRange: '1h' | '6h' | '24h' | 'ALL';
  searchQuery: string;
}

export type SortField = 'newest' | 'oldest' | 'priority_desc' | 'priority_asc' | 'hops_desc';
