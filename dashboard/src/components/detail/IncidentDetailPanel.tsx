import React, { useState } from 'react';
import { useIncidents } from '../../context/IncidentContext';
import { PriorityBadge } from '../common/PriorityBadge';
import { StatusBadge } from '../common/StatusBadge';
import { EmergencyTypeIcon } from '../common/EmergencyTypeIcon';
import { DispatcherControls } from './DispatcherControls';
import { formatTimestamp, formatTimeAgo } from '../../utils/formatters';
import {
  X,
  Radio,
  MapPin,
  MapPinOff,
  Clock,
  Copy,
  Check,
  Layers,
  Route,
  Smartphone,
  Server,
  ArrowDown,
  Wifi,
  WifiOff,
  CheckCircle2,
  Share2,
} from 'lucide-react';

export const IncidentDetailPanel: React.FC = () => {
  const { selectedIncident, selectIncident, hops, devices, isHopsLoading } = useIncidents();
  const [copied, setCopied] = useState<boolean>(false);
  const [activeTab, setActiveTab] = useState<'overview' | 'journey' | 'devices'>('overview');

  if (!selectedIncident) {
    return (
      <div className="flex flex-col items-center justify-center h-full p-6 text-center bg-eoc-surface text-slate-500">
        <div className="w-12 h-12 rounded-full bg-slate-900 border border-slate-800 flex items-center justify-center mb-3 text-slate-600">
          <Layers className="w-6 h-6" />
        </div>
        <p className="text-sm font-semibold text-slate-300">NO INCIDENT SELECTED</p>
        <p className="text-xs text-slate-500 max-w-xs mt-1">
          Select an emergency alert from the queue or click any marker on the live map to inspect full telemetry.
        </p>
      </div>
    );
  }

  const handleCopyId = () => {
    navigator.clipboard.writeText(selectedIncident.messageId);
    setCopied(true);
    setTimeout(() => setCopied(false), 2000);
  };

  const hasCoords = selectedIncident.latitude !== null && selectedIncident.longitude !== null;

  return (
    <div className="flex flex-col h-full bg-eoc-surface overflow-y-auto">
      {/* Top Header */}
      <div className="sticky top-0 z-10 bg-slate-900 border-b border-eoc-border p-3 flex items-center justify-between gap-2 shadow-md">
        <div className="flex items-center space-x-2 truncate">
          <EmergencyTypeIcon type={selectedIncident.emergencyType} className="w-5 h-5 flex-shrink-0" />
          <div className="truncate">
            <span className="font-extrabold text-sm text-slate-100 tracking-wide">
              {selectedIncident.emergencyType}
            </span>
            <div className="text-[10px] font-mono text-slate-400">
              ORIGIN: {selectedIncident.origin}
            </div>
          </div>
        </div>

        <div className="flex items-center space-x-2 flex-shrink-0">
          <PriorityBadge priority={selectedIncident.priority} size="md" />
          <StatusBadge status={selectedIncident.status} size="md" />
          <button
            onClick={() => selectIncident(null)}
            className="p-1.5 rounded hover:bg-slate-800 text-slate-400 hover:text-white transition-colors"
            title="Close Panel"
          >
            <X className="w-4 h-4" />
          </button>
        </div>
      </div>

      {/* Tab Navigation */}
      <div className="flex border-b border-slate-800 bg-slate-950 px-3 pt-2 gap-2 text-xs font-mono">
        <button
          onClick={() => setActiveTab('overview')}
          className={`pb-2 px-2.5 font-bold transition-all border-b-2 flex items-center space-x-1.5 ${
            activeTab === 'overview'
              ? 'border-blue-500 text-blue-400'
              : 'border-transparent text-slate-400 hover:text-slate-200'
          }`}
        >
          <Layers className="w-3.5 h-3.5" />
          <span>OVERVIEW</span>
        </button>

        <button
          onClick={() => setActiveTab('journey')}
          className={`pb-2 px-2.5 font-bold transition-all border-b-2 flex items-center space-x-1.5 ${
            activeTab === 'journey'
              ? 'border-blue-500 text-blue-400'
              : 'border-transparent text-slate-400 hover:text-slate-200'
          }`}
        >
          <Route className="w-3.5 h-3.5" />
          <span>MESH JOURNEY</span>
          {hops.length > 0 && (
            <span className="px-1.5 py-0.2 rounded-full bg-blue-900/60 text-blue-300 text-[10px]">
              {hops.length}
            </span>
          )}
        </button>

        <button
          onClick={() => setActiveTab('devices')}
          className={`pb-2 px-2.5 font-bold transition-all border-b-2 flex items-center space-x-1.5 ${
            activeTab === 'devices'
              ? 'border-blue-500 text-blue-400'
              : 'border-transparent text-slate-400 hover:text-slate-200'
          }`}
        >
          <Smartphone className="w-3.5 h-3.5" />
          <span>DEVICES</span>
          {devices.length > 0 && (
            <span className="px-1.5 py-0.2 rounded-full bg-slate-800 text-slate-300 text-[10px]">
              {devices.length}
            </span>
          )}
        </button>
      </div>

      <div className="p-4 space-y-4 flex-1">
        {/* ================= TAB 1: OVERVIEW ================= */}
        {activeTab === 'overview' && (
          <>
            {/* Full Emergency Message */}
            <div>
              <label className="block text-[11px] font-mono tracking-wider text-slate-400 mb-1">
                EMERGENCY SITUATION REPORT / PAYLOAD:
              </label>
              <div className="p-3.5 rounded bg-slate-950 border border-slate-700/80 text-slate-100 text-sm leading-relaxed font-sans shadow-inner">
                {selectedIncident.emergencyMessage}
              </div>
            </div>

            {/* Dispatcher Operations Box */}
            <DispatcherControls incident={selectedIncident} />

            {/* Location Telemetry */}
            <div className="bg-slate-900/90 border border-slate-800 rounded p-3">
              <div className="flex items-center justify-between text-xs font-mono font-bold text-slate-200 border-b border-slate-800 pb-2 mb-2">
                <div className="flex items-center space-x-1.5">
                  <MapPin className="w-4 h-4 text-cyan-400" />
                  <span>GEOGRAPHIC TELEMETRY (WGS84)</span>
                </div>
                {hasCoords ? (
                  <span className="text-[10px] text-emerald-400 font-normal">GPS FIX ACQUIRED</span>
                ) : (
                  <span className="text-[10px] text-amber-400 font-normal">UNLOCATED</span>
                )}
              </div>

              {hasCoords ? (
                <div className="grid grid-cols-2 gap-2 text-xs font-mono">
                  <div className="p-2 rounded bg-slate-950 border border-slate-800">
                    <span className="text-[10px] text-slate-500 block">LATITUDE</span>
                    <span className="text-slate-200 font-bold">{selectedIncident.latitude}</span>
                  </div>
                  <div className="p-2 rounded bg-slate-950 border border-slate-800">
                    <span className="text-[10px] text-slate-500 block">LONGITUDE</span>
                    <span className="text-slate-200 font-bold">{selectedIncident.longitude}</span>
                  </div>
                </div>
              ) : (
                <div className="p-2.5 rounded bg-amber-950/40 border border-amber-800/60 text-amber-200 text-xs flex items-center space-x-2">
                  <MapPinOff className="w-4 h-4 text-amber-400 flex-shrink-0" />
                  <div>
                    <p className="font-semibold text-xs">No Coordinates Available</p>
                    <p className="text-[11px] text-amber-300/80 mt-0.5">
                      The sender device had no GPS lock when broadcasting this offline message. Coordinates are never fabricated.
                    </p>
                  </div>
                </div>
              )}
            </div>

            {/* Mesh & Gateway Telemetry Grid */}
            <div className="bg-slate-900/90 border border-slate-800 rounded p-3 space-y-2.5 text-xs font-mono">
              <div className="flex items-center justify-between font-bold text-slate-200 border-b border-slate-800 pb-2">
                <div className="flex items-center space-x-1.5">
                  <Radio className="w-4 h-4 text-blue-400" />
                  <span>MESH HOP & GATEWAY AUDIT</span>
                </div>
                <span className="text-[10px] text-emerald-400 flex items-center space-x-1 font-semibold">
                  <CheckCircle2 className="w-3.5 h-3.5 text-emerald-400" />
                  <span>DELIVERED TO SUPABASE</span>
                </span>
              </div>

              <div className="grid grid-cols-2 gap-2">
                {/* Hop Count */}
                <div className="p-2 rounded bg-slate-950 border border-slate-800">
                  <span className="text-[10px] text-slate-500 block">MESH HOPS</span>
                  <span className="text-blue-300 font-bold text-sm">
                    {selectedIncident.hopCount}{' '}
                    <span className="text-[10px] text-slate-500 font-normal">/ max {selectedIncident.maxHops}</span>
                  </span>
                </div>

                {/* Gateway ID */}
                <div className="p-2 rounded bg-slate-950 border border-slate-800">
                  <span className="text-[10px] text-slate-500 block">UPLINK GATEWAY</span>
                  <span className="text-slate-200 font-bold text-xs truncate block" title={selectedIncident.gatewayId}>
                    {selectedIncident.gatewayId}
                  </span>
                </div>
              </div>

              {/* Senders & IDs */}
              <div className="space-y-1.5 pt-1">
                <div className="flex items-center justify-between p-1.5 rounded bg-slate-950 border border-slate-800">
                  <span className="text-slate-400 text-[11px]">MESSAGE ID:</span>
                  <div className="flex items-center space-x-1">
                    <span className="text-slate-200 text-[11px] font-bold">{selectedIncident.messageId}</span>
                    <button
                      onClick={handleCopyId}
                      className="p-1 text-slate-400 hover:text-white"
                      title="Copy UUID"
                    >
                      {copied ? <Check className="w-3 h-3 text-emerald-400" /> : <Copy className="w-3 h-3" />}
                    </button>
                  </div>
                </div>

                <div className="flex items-center justify-between p-1.5 rounded bg-slate-950 border border-slate-800">
                  <span className="text-slate-400 text-[11px]">VICTIM SENDER ID:</span>
                  <span className="text-slate-200 text-[11px] font-bold">{selectedIncident.senderId}</span>
                </div>
              </div>
            </div>

            {/* Timestamps Section */}
            <div className="bg-slate-900/90 border border-slate-800 rounded p-3 space-y-2 text-xs font-mono">
              <div className="flex items-center space-x-1.5 font-bold text-slate-200 border-b border-slate-800 pb-2">
                <Clock className="w-4 h-4 text-purple-400" />
                <span>TIMESTAMP LIFECYCLE (UTC)</span>
              </div>

              <div className="space-y-1.5 text-[11px]">
                <div className="flex justify-between py-1 border-b border-slate-800/60">
                  <span className="text-slate-400">ORIGINAL AUTHOR TIMESTAMP:</span>
                  <span className="text-slate-200 font-bold">{formatTimestamp(selectedIncident.originalTimestamp)}</span>
                </div>
                <div className="flex justify-between py-1 border-b border-slate-800/60">
                  <span className="text-slate-400">GATEWAY INGESTION TIME:</span>
                  <span className="text-slate-200">{formatTimestamp(selectedIncident.receivedAt)}</span>
                </div>
                <div className="flex justify-between py-1 border-b border-slate-800/60">
                  <span className="text-slate-400">CLOUD DATABASE INSERTED:</span>
                  <span className="text-slate-200">
                    {selectedIncident.createdAt ? new Date(selectedIncident.createdAt).toUTCString() : 'N/A'}
                  </span>
                </div>
                <div className="flex justify-between py-1">
                  <span className="text-slate-400">ALERT EXPIRATION:</span>
                  <span className="text-amber-400">{formatTimestamp(selectedIncident.expiresAt)}</span>
                </div>
              </div>
            </div>
          </>
        )}

        {/* ================= TAB 2: MESH JOURNEY ================= */}
        {activeTab === 'journey' && (
          <div className="space-y-3 font-mono text-xs">
            <div className="flex items-center justify-between bg-slate-900/90 border border-slate-800 rounded p-2.5">
              <div className="flex items-center space-x-2">
                <Route className="w-4 h-4 text-blue-400" />
                <span className="font-bold text-slate-200">VERIFIED OFFLINE PROPAGATION</span>
              </div>
              <span className="text-[10px] text-slate-400">
                {hops.length} CONFIRMED EVENT{hops.length === 1 ? '' : 'S'}
              </span>
            </div>

            {isHopsLoading ? (
              <div className="p-6 text-center text-slate-500">
                <div className="animate-spin w-5 h-5 border-2 border-blue-500 border-t-transparent rounded-full mx-auto mb-2" />
                <span>Loading real recorded hop events...</span>
              </div>
            ) : hops.length > 0 ? (
              <div className="space-y-2 relative pl-2">
                {hops.map((hop, index) => {
                  const isLast = index === hops.length - 1;

                  return (
                    <div key={hop.id || `${hop.messageId}_${index}`} className="flex flex-col">
                      <div className="flex items-start space-x-3 p-3 rounded bg-slate-900/80 border border-slate-800">
                        <div className="flex-shrink-0 mt-0.5">
                          {hop.eventType === 'CREATED' ? (
                            <div className="w-6 h-6 rounded-full bg-red-950 border border-red-500 flex items-center justify-center text-red-400">
                              <Smartphone className="w-3.5 h-3.5" />
                            </div>
                          ) : hop.eventType === 'GATEWAY_UPLOADED' ? (
                            <div className="w-6 h-6 rounded-full bg-emerald-950 border border-emerald-500 flex items-center justify-center text-emerald-400">
                              <Server className="w-3.5 h-3.5" />
                            </div>
                          ) : (
                            <div className="w-6 h-6 rounded-full bg-blue-950 border border-blue-500 flex items-center justify-center text-blue-400">
                              <Share2 className="w-3.5 h-3.5" />
                            </div>
                          )}
                        </div>

                        <div className="flex-1 min-w-0">
                          <div className="flex items-center justify-between gap-1">
                            <span className="font-bold text-slate-200 text-xs">
                              {hop.eventType === 'CREATED'
                                ? `ORIGIN: ${hop.senderDevice}`
                                : hop.eventType === 'GATEWAY_UPLOADED'
                                ? `GATEWAY UPLINK: ${hop.senderDevice} → CLOUD`
                                : `HOP #${hop.hopNumber}: ${hop.senderDevice} → ${hop.receivingDevice}`}
                            </span>
                            <span className="text-[10px] text-slate-400">
                              {formatTimestamp(hop.timestamp)}
                            </span>
                          </div>

                          <div className="mt-1 flex items-center justify-between text-[11px] text-slate-400">
                            <span>EVENT: {hop.eventType}</span>
                            {hop.latitude !== null && hop.longitude !== null && (
                              <span className="text-[10px] text-cyan-400">
                                {hop.latitude.toFixed(4)}, {hop.longitude.toFixed(4)}
                              </span>
                            )}
                          </div>
                        </div>
                      </div>

                      {!isLast && (
                        <div className="flex justify-center py-1">
                          <ArrowDown className="w-4 h-4 text-red-500" />
                        </div>
                      )}
                    </div>
                  );
                })}
              </div>
            ) : (
              <div className="p-4 rounded bg-slate-900/60 border border-slate-800 text-slate-400 text-xs space-y-2">
                <div className="flex items-center space-x-2 text-slate-300 font-bold">
                  <Smartphone className="w-4 h-4 text-blue-400" />
                  <span>ORIGINAL SENDER: {selectedIncident.senderId}</span>
                </div>
                <div className="flex justify-center py-1">
                  <ArrowDown className="w-4 h-4 text-slate-600" />
                </div>
                <div className="flex items-center space-x-2 text-slate-300 font-bold">
                  <Server className="w-4 h-4 text-emerald-400" />
                  <span>GATEWAY UPLINK: {selectedIncident.gatewayId}</span>
                </div>
                <p className="text-[11px] text-slate-500 pt-2 border-t border-slate-800">
                  Intermediate peer relay hops are recorded only when confirmed by physical transport callbacks. No fictional intermediate hops are displayed.
                </p>
              </div>
            )}
          </div>
        )}

        {/* ================= TAB 3: DEVICES ================= */}
        {activeTab === 'devices' && (
          <div className="space-y-3 font-mono text-xs">
            <div className="flex items-center justify-between bg-slate-900/90 border border-slate-800 rounded p-2.5">
              <div className="flex items-center space-x-2">
                <Smartphone className="w-4 h-4 text-blue-400" />
                <span className="font-bold text-slate-200">REAL PARTICIPATING NODES</span>
              </div>
              <span className="text-[10px] text-slate-400">
                {devices.length} REGISTERED
              </span>
            </div>

            <p className="text-[11px] text-slate-400 leading-relaxed">
              Real device presence is updated directly from actual mesh radio events and gateway syncs. Inactive devices are honestly marked with last-seen timestamps.
            </p>

            {devices.length > 0 ? (
              <div className="space-y-2">
                {devices.map((dev) => (
                  <div
                    key={dev.deviceId}
                    className="p-3 rounded bg-slate-900/80 border border-slate-800 space-y-1.5"
                  >
                    <div className="flex items-center justify-between">
                      <div className="flex items-center space-x-2 truncate">
                        <span className="font-bold text-slate-200 truncate">{dev.deviceName}</span>
                        <span className="text-[9px] px-1.5 py-0.5 rounded bg-slate-800 text-slate-400">
                          {dev.deviceType}
                        </span>
                      </div>
                      {dev.isOnline ? (
                        <span className="flex items-center space-x-1 text-emerald-400 text-[10px] font-bold">
                          <Wifi className="w-3 h-3 text-emerald-400" />
                          <span>ONLINE</span>
                        </span>
                      ) : (
                        <span className="flex items-center space-x-1 text-slate-500 text-[10px]">
                          <WifiOff className="w-3 h-3 text-slate-500" />
                          <span>OFFLINE</span>
                        </span>
                      )}
                    </div>

                    <div className="grid grid-cols-2 gap-2 text-[11px] text-slate-400 pt-1">
                      <div>
                        <span className="text-slate-500 block text-[10px]">LAST SEEN:</span>
                        <span className="text-slate-300">{formatTimeAgo(dev.lastSeen)}</span>
                      </div>
                      <div>
                        <span className="text-slate-500 block text-[10px]">HOPS RELAYED:</span>
                        <span className="text-blue-400 font-bold">{dev.totalHopsRelayed}</span>
                      </div>
                    </div>
                  </div>
                ))}
              </div>
            ) : (
              <div className="p-3 rounded bg-slate-900/80 border border-slate-800 space-y-2">
                <div className="flex items-center justify-between text-slate-300">
                  <span className="font-bold">Uplink Gateway: {selectedIncident.gatewayId}</span>
                  <span className="text-emerald-400 text-[10px]">ACTIVE</span>
                </div>
                <div className="flex items-center justify-between text-slate-300">
                  <span className="font-bold">Authoring Node: {selectedIncident.senderId}</span>
                  <span className="text-slate-400 text-[10px]">{formatTimeAgo(selectedIncident.originalTimestamp)}</span>
                </div>
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
};
