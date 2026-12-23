import React, { createContext, useContext, useState, useEffect, useMemo, ReactNode, useCallback } from 'react';
import { CommandCenterIncident, IncidentStats, MeshHopEvent, MeshDevice } from '../types/incident';
import { IncidentFilter, SortField } from '../types/filter';
import { getIncidentRepository } from '../services/repositoryFactory';
import { useAuth } from './AuthContext';

interface IncidentContextType {
  incidents: CommandCenterIncident[];
  filteredIncidents: CommandCenterIncident[];
  selectedIncident: CommandCenterIncident | null;
  selectedIncidentId: string | null;
  selectIncident: (id: string | null) => void;
  hops: MeshHopEvent[];
  devices: MeshDevice[];
  isHopsLoading: boolean;
  isDevicesLoading: boolean;
  stats: IncidentStats;
  filters: IncidentFilter;
  setFilters: React.Dispatch<React.SetStateAction<IncidentFilter>>;
  sortField: SortField;
  setSortField: (sort: SortField) => void;
  isLoading: boolean;
  actionLoading: boolean;
  error: string | null;
  clearError: () => void;
  refreshIncidents: () => Promise<void>;

  // Dispatcher actions
  acknowledge: (messageId: string) => Promise<boolean>;
  assign: (messageId: string, assignedTo: string) => Promise<boolean>;
  resolve: (messageId: string, resolutionNotes?: string) => Promise<boolean>;
  updateNotes: (messageId: string, notes: string) => Promise<boolean>;
}

const DEFAULT_FILTERS: IncidentFilter = {
  emergencyType: 'ALL',
  priority: 'ALL',
  status: 'ALL',
  timeRange: 'ALL',
  searchQuery: '',
};

const IncidentContext = createContext<IncidentContextType | undefined>(undefined);

export const IncidentProvider: React.FC<{ children: ReactNode }> = ({ children }) => {
  const { isAuthenticated, user } = useAuth();
  const [incidents, setIncidents] = useState<CommandCenterIncident[]>([]);
  const [selectedIncidentId, setSelectedIncidentId] = useState<string | null>(null);
  const [hops, setHops] = useState<MeshHopEvent[]>([]);
  const [devices, setDevices] = useState<MeshDevice[]>([]);
  const [isHopsLoading, setIsHopsLoading] = useState<boolean>(false);
  const [isDevicesLoading, setIsDevicesLoading] = useState<boolean>(false);
  const [filters, setFilters] = useState<IncidentFilter>(DEFAULT_FILTERS);
  const [sortField, setSortField] = useState<SortField>('newest');
  const [isLoading, setIsLoading] = useState<boolean>(true);
  const [actionLoading, setActionLoading] = useState<boolean>(false);
  const [error, setError] = useState<string | null>(null);

  const repository = useMemo(() => getIncidentRepository(), []);

  const refreshIncidents = useCallback(async () => {
    if (!isAuthenticated) return;
    setIsLoading(true);
    try {
      const data = await repository.fetchIncidents();
      setIncidents(data);
      setError(null);
    } catch (err: unknown) {
      const msg = err instanceof Error ? err.message : 'Failed to fetch incidents';
      setError(msg);
    } finally {
      setIsLoading(false);
    }
  }, [isAuthenticated, repository]);

  useEffect(() => {
    refreshIncidents();

    // Periodic safety poll every 4 seconds to guarantee real-time alert updates
    // even if WebSockets are throttled or reconnecting.
    const interval = setInterval(() => {
      if (isAuthenticated) {
        repository.fetchIncidents()
          .then((data) => {
            setIncidents(data);
            setError(null);
          })
          .catch((err: unknown) => {
            // Keep existing incidents on transient background poll failure
            console.debug('Background poll error:', err);
          });
      }
    }, 4000);

    return () => clearInterval(interval);
  }, [refreshIncidents, isAuthenticated, repository]);

  // Realtime incident subscription
  useEffect(() => {
    if (!isAuthenticated) return;

    const unsubscribe = repository.subscribeToChanges(
      (newIncident) => {
        setIncidents((prev) => {
          if (prev.some((item) => item.messageId === newIncident.messageId)) {
            return prev.map((item) => (item.messageId === newIncident.messageId ? newIncident : item));
          }
          return [newIncident, ...prev];
        });
      },
      (updatedIncident) => {
        setIncidents((prev) =>
          prev.map((item) => (item.messageId === updatedIncident.messageId ? updatedIncident : item))
        );
      },
      (subError) => {
        console.warn('Realtime subscription warning:', subError.message);
      }
    );

    return () => {
      unsubscribe();
    };
  }, [isAuthenticated, repository]);

  // Realtime mesh devices fetch and subscription
  useEffect(() => {
    if (!isAuthenticated) return;
    setIsDevicesLoading(true);

    repository.fetchDevices()
      .then((data) => {
        setDevices(data);
        setIsDevicesLoading(false);
      })
      .catch((err) => {
        console.warn('Error fetching devices:', err);
        setIsDevicesLoading(false);
      });

    const unsubscribeDevices = repository.subscribeToDevices((updatedDevice) => {
      setDevices((prev) => {
        const existingIdx = prev.findIndex((d) => d.deviceId === updatedDevice.deviceId);
        if (existingIdx >= 0) {
          const next = [...prev];
          next[existingIdx] = updatedDevice;
          return next;
        }
        return [updatedDevice, ...prev];
      });
    });

    return () => {
      unsubscribeDevices();
    };
  }, [isAuthenticated, repository]);

  // Fetch hops and subscribe to realtime hops whenever selected incident changes
  useEffect(() => {
    if (!selectedIncidentId) {
      setHops([]);
      return;
    }
    let isCancelled = false;
    setIsHopsLoading(true);

    repository.fetchHops(selectedIncidentId)
      .then((data) => {
        if (!isCancelled) {
          setHops(data);
          setIsHopsLoading(false);
        }
      })
      .catch((err) => {
        console.warn('Error fetching hops for selected incident:', err);
        if (!isCancelled) setIsHopsLoading(false);
      });

    const unsubscribeHops = repository.subscribeToHops(selectedIncidentId, (newHop) => {
      setHops((prev) => {
        if (prev.some((h) => h.id === newHop.id)) return prev;
        return [...prev, newHop].sort((a, b) => a.timestamp - b.timestamp || a.hopNumber - b.hopNumber);
      });
    });

    return () => {
      isCancelled = true;
      unsubscribeHops();
    };
  }, [selectedIncidentId, repository]);

  const selectIncident = useCallback((id: string | null) => {
    setSelectedIncidentId(id);
  }, []);

  const selectedIncident = useMemo(() => {
    if (!selectedIncidentId) return null;
    return incidents.find((i) => i.messageId === selectedIncidentId) || null;
  }, [incidents, selectedIncidentId]);

  // Statistics calculation
  const stats: IncidentStats = useMemo(() => {
    let critical = 0;
    let high = 0;
    let pending = 0;
    let acknowledged = 0;
    let resolved = 0;
    let latestTs: number | null = null;

    incidents.forEach((item) => {
      if (item.priority === 'CRITICAL') critical++;
      if (item.priority === 'HIGH') high++;
      if (item.status === 'PENDING') pending++;
      if (item.status === 'ACKNOWLEDGED' || item.status === 'ASSIGNED') acknowledged++;
      if (item.status === 'RESOLVED') resolved++;

      if (latestTs === null || item.originalTimestamp > latestTs) {
        latestTs = item.originalTimestamp;
      }
    });

    return {
      total: incidents.length,
      critical,
      highPriority: high,
      pending,
      acknowledged,
      resolved,
      latestTimestamp: latestTs,
    };
  }, [incidents]);

  // Filter & sort logic
  const filteredIncidents = useMemo(() => {
    const now = Date.now();

    return incidents
      .filter((incident) => {
        // Filter: Emergency Type
        if (filters.emergencyType !== 'ALL' && incident.emergencyType !== filters.emergencyType) {
          return false;
        }

        // Filter: Priority
        if (filters.priority !== 'ALL' && incident.priority !== filters.priority) {
          return false;
        }

        // Filter: Status
        if (filters.status !== 'ALL' && incident.status !== filters.status) {
          return false;
        }

        // Filter: Time Range
        if (filters.timeRange !== 'ALL') {
          const hours = filters.timeRange === '1h' ? 1 : filters.timeRange === '6h' ? 6 : 24;
          const cutoff = now - hours * 60 * 60 * 1000;
          if (incident.originalTimestamp < cutoff) {
            return false;
          }
        }

        // Filter: Search Query (searches message text, senderId, messageId, assignedTo)
        if (filters.searchQuery.trim() !== '') {
          const q = filters.searchQuery.toLowerCase();
          const matchMsg = incident.emergencyMessage.toLowerCase().includes(q);
          const matchSender = incident.senderId.toLowerCase().includes(q);
          const matchId = incident.messageId.toLowerCase().includes(q);
          const matchAssignee = incident.assignedTo?.toLowerCase().includes(q) ?? false;
          const matchNotes = incident.dispatcherNotes?.toLowerCase().includes(q) ?? false;

          if (!matchMsg && !matchSender && !matchId && !matchAssignee && !matchNotes) {
            return false;
          }
        }

        return true;
      })
      .sort((a, b) => {
        if (sortField === 'newest') {
          return b.originalTimestamp - a.originalTimestamp;
        }
        if (sortField === 'oldest') {
          return a.originalTimestamp - b.originalTimestamp;
        }
        if (sortField === 'priority_desc') {
          const weight = { CRITICAL: 4, HIGH: 3, MEDIUM: 2, LOW: 1 };
          return weight[b.priority] - weight[a.priority];
        }
        if (sortField === 'priority_asc') {
          const weight = { CRITICAL: 4, HIGH: 3, MEDIUM: 2, LOW: 1 };
          return weight[a.priority] - weight[b.priority];
        }
        if (sortField === 'hops_desc') {
          return b.hopCount - a.hopCount;
        }
        return 0;
      });
  }, [incidents, filters, sortField]);

  // Dispatcher Actions with Optimistic UI & Robust Rollback on failure
  const dispatcherName = user?.name || 'Dispatcher';

  const acknowledge = async (messageId: string): Promise<boolean> => {
    setActionLoading(true);
    setError(null);
    const previous = incidents;

    // Optimistic update
    setIncidents((curr) =>
      curr.map((i) =>
        i.messageId === messageId
          ? { ...i, status: 'ACKNOWLEDGED', acknowledgedAt: Date.now() }
          : i
      )
    );

    try {
      const updated = await repository.acknowledgeIncident(messageId, dispatcherName);
      setIncidents((curr) => curr.map((i) => (i.messageId === messageId ? updated : i)));
      return true;
    } catch (err: unknown) {
      // Rollback
      setIncidents(previous);
      const msg = err instanceof Error ? err.message : 'Failed to acknowledge incident';
      setError(msg);
      return false;
    } finally {
      setActionLoading(false);
    }
  };

  const assign = async (messageId: string, assignedTo: string): Promise<boolean> => {
    setActionLoading(true);
    setError(null);
    const previous = incidents;

    // Optimistic update
    setIncidents((curr) =>
      curr.map((i) =>
        i.messageId === messageId
          ? { ...i, status: 'ASSIGNED', assignedTo }
          : i
      )
    );

    try {
      const updated = await repository.assignIncident(messageId, assignedTo, dispatcherName);
      setIncidents((curr) => curr.map((i) => (i.messageId === messageId ? updated : i)));
      return true;
    } catch (err: unknown) {
      // Rollback
      setIncidents(previous);
      const msg = err instanceof Error ? err.message : 'Failed to assign incident';
      setError(msg);
      return false;
    } finally {
      setActionLoading(false);
    }
  };

  const resolve = async (messageId: string, resolutionNotes?: string): Promise<boolean> => {
    setActionLoading(true);
    setError(null);
    const previous = incidents;

    // Optimistic update
    setIncidents((curr) =>
      curr.map((i) =>
        i.messageId === messageId
          ? { ...i, status: 'RESOLVED', resolvedAt: Date.now() }
          : i
      )
    );

    try {
      const updated = await repository.resolveIncident(messageId, dispatcherName, resolutionNotes);
      setIncidents((curr) => curr.map((i) => (i.messageId === messageId ? updated : i)));
      return true;
    } catch (err: unknown) {
      // Rollback
      setIncidents(previous);
      const msg = err instanceof Error ? err.message : 'Failed to resolve incident';
      setError(msg);
      return false;
    } finally {
      setActionLoading(false);
    }
  };

  const updateNotes = async (messageId: string, notes: string): Promise<boolean> => {
    setActionLoading(true);
    setError(null);
    const previous = incidents;

    // Optimistic update
    setIncidents((curr) =>
      curr.map((i) => (i.messageId === messageId ? { ...i, dispatcherNotes: notes } : i))
    );

    try {
      const updated = await repository.updateNotes(messageId, notes);
      setIncidents((curr) => curr.map((i) => (i.messageId === messageId ? updated : i)));
      return true;
    } catch (err: unknown) {
      // Rollback
      setIncidents(previous);
      const msg = err instanceof Error ? err.message : 'Failed to update notes';
      setError(msg);
      return false;
    } finally {
      setActionLoading(false);
    }
  };

  return (
    <IncidentContext.Provider
      value={{
        incidents,
        filteredIncidents,
        selectedIncident,
        selectedIncidentId,
        selectIncident,
        hops,
        devices,
        isHopsLoading,
        isDevicesLoading,
        stats,
        filters,
        setFilters,
        sortField,
        setSortField,
        isLoading,
        actionLoading,
        error,
        clearError: () => setError(null),
        refreshIncidents,
        acknowledge,
        assign,
        resolve,
        updateNotes,
      }}
    >
      {children}
    </IncidentContext.Provider>
  );
};

export const useIncidents = (): IncidentContextType => {
  const context = useContext(IncidentContext);
  if (!context) {
    throw new Error('useIncidents must be used within an IncidentProvider');
  }
  return context;
};
