import React, { useState } from 'react';
import { CommandCenterIncident } from '../../types/incident';
import { useIncidents } from '../../context/IncidentContext';
import {
  Check,
  UserPlus,
  CheckCircle2,
  AlertCircle,
  FileText,
  Shield,
  Loader2,
} from 'lucide-react';

interface DispatcherControlsProps {
  incident: CommandCenterIncident;
}

const PRESET_UNITS = [
  'SAR Team Alpha',
  'SAR Team Bravo (Mountain Rescue)',
  'Engine Co. 17 (Fire/Rescue)',
  'HazMat Unit 2',
  'ALS Paramedic Squad 4',
  'Evac Boat Unit 3 (Flood Response)',
  'Utility Repair Crew 9',
  'Helicopter Medevac 1',
];

export const DispatcherControls: React.FC<DispatcherControlsProps> = ({ incident }) => {
  const { acknowledge, assign, resolve, updateNotes, actionLoading, error, clearError } = useIncidents();

  const [assignedUnit, setAssignedUnit] = useState<string>(incident.assignedTo || '');
  const [isAssigning, setIsAssigning] = useState<boolean>(false);

  const [notesText, setNotesText] = useState<string>(incident.dispatcherNotes || '');
  const [isEditingNotes, setIsEditingNotes] = useState<boolean>(false);

  const [isResolving, setIsResolving] = useState<boolean>(false);
  const [resolutionNotes, setResolutionNotes] = useState<string>('');

  const handleAcknowledge = async () => {
    clearError();
    await acknowledge(incident.messageId);
  };

  const handleAssign = async () => {
    if (!assignedUnit.trim()) return;
    clearError();
    const ok = await assign(incident.messageId, assignedUnit.trim());
    if (ok) {
      setIsAssigning(false);
    }
  };

  const handleResolve = async () => {
    clearError();
    const ok = await resolve(incident.messageId, resolutionNotes.trim() || undefined);
    if (ok) {
      setIsResolving(false);
      setResolutionNotes('');
    }
  };

  const handleSaveNotes = async () => {
    clearError();
    const ok = await updateNotes(incident.messageId, notesText.trim());
    if (ok) {
      setIsEditingNotes(false);
    }
  };

  const isPending = incident.status === 'PENDING';
  const isResolved = incident.status === 'RESOLVED';

  return (
    <div className="space-y-4 bg-slate-900/80 border border-slate-800 rounded p-3">
      <div className="flex items-center justify-between border-b border-slate-800 pb-2">
        <div className="flex items-center space-x-1.5 text-xs font-mono font-bold text-slate-200">
          <Shield className="w-4 h-4 text-blue-400" />
          <span>DISPATCHER OPERATIONS</span>
        </div>
        <span className="text-[10px] font-mono text-slate-400">
          CURRENT STATE: <strong className="text-slate-200">{incident.status}</strong>
        </span>
      </div>

      {/* Error notification with rollback notification */}
      {error && (
        <div className="p-2.5 rounded bg-red-950/80 border border-red-700 text-red-200 text-xs flex items-start space-x-2 animate-shake">
          <AlertCircle className="w-4 h-4 text-red-400 flex-shrink-0 mt-0.5" />
          <div className="flex-1">
            <p className="font-semibold">Operation Failed</p>
            <p className="text-[11px] text-red-300 mt-0.5">{error}</p>
            <p className="text-[10px] text-red-400/80 mt-1 italic">
              UI state has been automatically rolled back to preserve database consistency.
            </p>
          </div>
          <button
            onClick={clearError}
            className="text-xs text-red-300 hover:text-white underline font-mono ml-2"
          >
            DISMISS
          </button>
        </div>
      )}

      {/* Primary Action Buttons */}
      <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
        {/* 1. Acknowledge button */}
        <button
          onClick={handleAcknowledge}
          disabled={actionLoading || !isPending}
          className={`flex items-center justify-center space-x-1.5 px-3 py-2 rounded text-xs font-bold tracking-wider transition-all border ${
            isPending
              ? 'bg-amber-600 hover:bg-amber-500 text-slate-950 border-amber-400 shadow-md animate-pulse'
              : 'bg-slate-800/50 text-slate-500 border-slate-800 cursor-not-allowed'
          }`}
        >
          {actionLoading ? (
            <Loader2 className="w-3.5 h-3.5 animate-spin" />
          ) : (
            <Check className="w-3.5 h-3.5" />
          )}
          <span>{isPending ? 'ACKNOWLEDGE' : 'ACKNOWLEDGED'}</span>
        </button>

        {/* 2. Assign Unit button */}
        <button
          onClick={() => setIsAssigning(!isAssigning)}
          disabled={actionLoading || isResolved}
          className={`flex items-center justify-center space-x-1.5 px-3 py-2 rounded text-xs font-bold tracking-wider transition-all border ${
            !isResolved
              ? 'bg-blue-600 hover:bg-blue-500 text-white border-blue-400 shadow-md'
              : 'bg-slate-800/50 text-slate-500 border-slate-800 cursor-not-allowed'
          }`}
        >
          <UserPlus className="w-3.5 h-3.5" />
          <span>{incident.assignedTo ? 'REASSIGN UNIT' : 'ASSIGN UNIT'}</span>
        </button>

        {/* 3. Resolve button */}
        <button
          onClick={() => setIsResolving(!isResolving)}
          disabled={actionLoading || isResolved}
          className={`flex items-center justify-center space-x-1.5 px-3 py-2 rounded text-xs font-bold tracking-wider transition-all border ${
            !isResolved
              ? 'bg-emerald-600 hover:bg-emerald-500 text-white border-emerald-400 shadow-md'
              : 'bg-slate-800/50 text-slate-500 border-slate-800 cursor-not-allowed'
          }`}
        >
          <CheckCircle2 className="w-3.5 h-3.5" />
          <span>{isResolved ? 'RESOLVED' : 'RESOLVE'}</span>
        </button>
      </div>

      {/* Assignment Flyout */}
      {isAssigning && !isResolved && (
        <div className="bg-slate-950 border border-blue-600/50 rounded p-3 space-y-2.5">
          <label className="block text-xs font-mono text-slate-300">
            SELECT DISPATCH RESPONSE UNIT:
          </label>
          <select
            value={assignedUnit}
            onChange={(e) => setAssignedUnit(e.target.value)}
            className="w-full bg-slate-900 border border-slate-700 rounded px-2.5 py-1.5 text-xs text-slate-200 focus:outline-none focus:border-blue-500 font-mono"
          >
            <option value="">-- Choose Emergency Responder Unit --</option>
            {PRESET_UNITS.map((u) => (
              <option key={u} value={u}>
                {u}
              </option>
            ))}
          </select>

          <input
            type="text"
            placeholder="Or enter custom team callsign..."
            value={assignedUnit}
            onChange={(e) => setAssignedUnit(e.target.value)}
            className="w-full bg-slate-900 border border-slate-700 rounded px-2.5 py-1.5 text-xs text-slate-200 placeholder-slate-500 focus:outline-none focus:border-blue-500 font-mono"
          />

          <div className="flex justify-end space-x-2 pt-1">
            <button
              onClick={() => setIsAssigning(false)}
              className="px-2.5 py-1 rounded bg-slate-800 hover:bg-slate-700 text-xs text-slate-300"
            >
              Cancel
            </button>
            <button
              onClick={handleAssign}
              disabled={actionLoading || !assignedUnit.trim()}
              className="px-3 py-1 rounded bg-blue-600 hover:bg-blue-500 text-xs font-bold text-white disabled:opacity-50"
            >
              Confirm Assignment
            </button>
          </div>
        </div>
      )}

      {/* Resolve Flyout */}
      {isResolving && !isResolved && (
        <div className="bg-slate-950 border border-emerald-600/50 rounded p-3 space-y-2.5">
          <label className="block text-xs font-mono text-emerald-400 font-bold">
            CONFIRM INCIDENT RESOLUTION:
          </label>
          <p className="text-[11px] text-slate-400">
            This will mark the emergency incident as safely closed.
          </p>
          <textarea
            placeholder="Add final resolution summary / outcome notes..."
            value={resolutionNotes}
            onChange={(e) => setResolutionNotes(e.target.value)}
            rows={2}
            className="w-full bg-slate-900 border border-slate-700 rounded p-2 text-xs text-slate-200 placeholder-slate-500 focus:outline-none focus:border-emerald-500 font-sans"
          />
          <div className="flex justify-end space-x-2 pt-1">
            <button
              onClick={() => setIsResolving(false)}
              className="px-2.5 py-1 rounded bg-slate-800 hover:bg-slate-700 text-xs text-slate-300"
            >
              Cancel
            </button>
            <button
              onClick={handleResolve}
              disabled={actionLoading}
              className="px-3 py-1 rounded bg-emerald-600 hover:bg-emerald-500 text-xs font-bold text-white disabled:opacity-50"
            >
              Mark As Resolved
            </button>
          </div>
        </div>
      )}

      {/* Dispatcher Notes Section */}
      <div className="border-t border-slate-800/80 pt-2.5">
        <div className="flex items-center justify-between mb-1.5">
          <div className="flex items-center space-x-1 text-xs font-mono text-slate-300">
            <FileText className="w-3.5 h-3.5 text-slate-400" />
            <span>DISPATCH LOG & NOTES</span>
          </div>
          {!isEditingNotes && (
            <button
              onClick={() => {
                setNotesText(incident.dispatcherNotes || '');
                setIsEditingNotes(true);
              }}
              className="text-[11px] font-mono text-blue-400 hover:text-blue-300 underline"
            >
              {incident.dispatcherNotes ? 'Edit Notes' : 'Add Note'}
            </button>
          )}
        </div>

        {isEditingNotes ? (
          <div className="space-y-2">
            <textarea
              value={notesText}
              onChange={(e) => setNotesText(e.target.value)}
              rows={3}
              placeholder="Enter dispatcher triage notes, medical supplies requested, perimeter details..."
              className="w-full bg-slate-950 border border-slate-700 rounded p-2 text-xs text-slate-200 focus:outline-none focus:border-blue-500 font-mono"
            />
            <div className="flex justify-end space-x-2">
              <button
                onClick={() => setIsEditingNotes(false)}
                className="px-2.5 py-1 rounded bg-slate-800 hover:bg-slate-700 text-xs text-slate-300"
              >
                Cancel
              </button>
              <button
                onClick={handleSaveNotes}
                disabled={actionLoading}
                className="px-3 py-1 rounded bg-blue-600 hover:bg-blue-500 text-xs font-bold text-white disabled:opacity-50"
              >
                Save Log
              </button>
            </div>
          </div>
        ) : incident.dispatcherNotes ? (
          <div className="bg-slate-950/70 border border-slate-800/80 rounded p-2 text-xs text-slate-300 font-mono whitespace-pre-wrap leading-relaxed">
            {incident.dispatcherNotes}
          </div>
        ) : (
          <div className="text-[11px] text-slate-500 font-mono italic">
            No dispatcher notes logged for this incident yet.
          </div>
        )}
      </div>
    </div>
  );
};
