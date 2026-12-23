import React, { useEffect, useRef, useMemo } from 'react';
import L from 'leaflet';
import { useIncidents } from '../../context/IncidentContext';
import { CommandCenterIncident } from '../../types/incident';
import { formatTimeAgo, formatCoordinates } from '../../utils/formatters';
import { MapPinOff, Layers } from 'lucide-react';

export const IncidentMap: React.FC = () => {
  const mapContainerRef = useRef<HTMLDivElement | null>(null);
  const mapInstanceRef = useRef<L.Map | null>(null);
  const markersGroupRef = useRef<L.LayerGroup | null>(null);

  const { filteredIncidents, selectedIncident, selectIncident } = useIncidents();

  // Separate incidents with and without valid coordinates
  const { geocodedIncidents, unlocatedCount } = useMemo(() => {
    const geocoded: CommandCenterIncident[] = [];
    let unlocated = 0;

    filteredIncidents.forEach((item) => {
      if (
        item.latitude !== null &&
        item.longitude !== null &&
        !isNaN(item.latitude) &&
        !isNaN(item.longitude) &&
        item.latitude >= -90 &&
        item.latitude <= 90 &&
        item.longitude >= -180 &&
        item.longitude <= 180
      ) {
        geocoded.push(item);
      } else {
        unlocated++;
      }
    });

    return { geocodedIncidents: geocoded, unlocatedCount: unlocated };
  }, [filteredIncidents]);

  // 1. Initialize Map instance once
  useEffect(() => {
    if (!mapContainerRef.current || mapInstanceRef.current) return;

    // Default center on Bhopal, Madhya Pradesh, India
    const defaultCenter: L.LatLngExpression = [23.2599, 77.4126];
    const map = L.map(mapContainerRef.current, {
      center: defaultCenter,
      zoom: 12,
      zoomControl: false,
    });

    // Standard OpenStreetMap raster tiles (free, public, zero API key required)
    const tileLayer = L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 19,
      attribution:
        '&copy; <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener noreferrer">OpenStreetMap</a> contributors',
    });

    tileLayer.on('tileerror', (error) => {
      console.warn('OpenStreetMap tile failed to load:', error);
    });

    tileLayer.addTo(map);

    L.control.zoom({ position: 'bottomright' }).addTo(map);

    const markersGroup = L.layerGroup().addTo(map);
    markersGroupRef.current = markersGroup;
    mapInstanceRef.current = map;

    return () => {
      map.remove();
      mapInstanceRef.current = null;
    };
  }, []);

  // 2. Render Markers & fit bounds whenever geocoded incidents change
  useEffect(() => {
    const map = mapInstanceRef.current;
    const group = markersGroupRef.current;
    if (!map || !group) return;

    group.clearLayers();

    if (geocodedIncidents.length === 0) {
      map.setView([23.2599, 77.4126], 12);
      return;
    }

    const bounds = L.latLngBounds([]);

    geocodedIncidents.forEach((incident) => {
      const lat = incident.latitude!;
      const lng = incident.longitude!;
      bounds.extend([lat, lng]);

      const isSelected = selectedIncident?.messageId === incident.messageId;

      // Color mapping by priority
      const colorMap = {
        CRITICAL: '#EF4444',
        HIGH: '#F59E0B',
        MEDIUM: '#06B6D4',
        LOW: '#10B981',
      };
      const markerColor = colorMap[incident.priority] || '#3B82F6';

      // Pulse animation for critical
      const pulseHtml =
        incident.priority === 'CRITICAL'
          ? `<span class="absolute -inset-1 rounded-full animate-ping opacity-75" style="background-color: ${markerColor};"></span>`
          : '';

      const borderClass = isSelected ? 'ring-4 ring-white' : 'ring-2 ring-slate-900';

      const customIcon = L.divIcon({
        className: 'custom-incident-marker',
        html: `
          <div class="relative flex items-center justify-center w-7 h-7 cursor-pointer">
            ${pulseHtml}
            <div class="w-6 h-6 rounded-full flex items-center justify-center font-bold text-[10px] text-white shadow-lg ${borderClass}" style="background-color: ${markerColor};">
              ${incident.hopCount}
            </div>
          </div>
        `,
        iconSize: [28, 28],
        iconAnchor: [14, 14],
      });

      const marker = L.marker([lat, lng], { icon: customIcon });

      // Popup
      const popupContent = document.createElement('div');
      popupContent.className = 'text-xs font-sans text-slate-100 min-w-[200px] p-1';
      popupContent.innerHTML = `
        <div class="flex items-center justify-between border-b border-slate-700 pb-1 mb-1.5">
          <span class="font-bold text-slate-100 tracking-wide">${incident.emergencyType}</span>
          <span class="px-1.5 py-0.5 rounded text-[10px] font-bold text-white shadow-sm" style="background-color: ${markerColor};">${incident.priority}</span>
        </div>
        <p class="text-slate-300 text-xs mb-1.5 line-clamp-2 leading-relaxed">${incident.emergencyMessage}</p>
        <div class="flex justify-between text-[10px] text-slate-400 font-mono pt-1 border-t border-slate-800">
          <span>HOPS: ${incident.hopCount}</span>
          <span>${formatTimeAgo(incident.originalTimestamp)}</span>
        </div>
      `;

      marker.bindPopup(popupContent);

      marker.on('click', () => {
        selectIncident(incident.messageId);
      });

      group.addLayer(marker);
    });

    // Auto-fit bounds on initial population
    if (bounds.isValid() && !selectedIncident) {
      map.fitBounds(bounds, { padding: [50, 50], maxZoom: 15 });
    }
  }, [geocodedIncidents, selectedIncident, selectIncident]);

  // 3. Pan to selected incident when selection changes
  useEffect(() => {
    const map = mapInstanceRef.current;
    if (!map || !selectedIncident) return;

    if (
      selectedIncident.latitude !== null &&
      selectedIncident.longitude !== null &&
      !isNaN(selectedIncident.latitude) &&
      !isNaN(selectedIncident.longitude)
    ) {
      map.flyTo([selectedIncident.latitude, selectedIncident.longitude], 14, {
        duration: 1.2,
      });
    }
  }, [selectedIncident]);

  return (
    <div className="relative w-full h-full min-h-[340px] bg-slate-950 flex flex-col overflow-hidden">
      {/* Map Header / Overlays */}
      <div className="absolute top-2 left-2 z-[400] flex items-center space-x-2">
        <div className="bg-slate-900/90 backdrop-blur border border-slate-700/80 rounded px-2.5 py-1 text-xs text-slate-200 flex items-center space-x-1.5 shadow-md">
          <Layers className="w-3.5 h-3.5 text-blue-400" />
          <span className="font-mono font-semibold">INCIDENT TELEMETRY MAP</span>
          <span className="text-slate-500">|</span>
          <span className="text-[11px] text-slate-400">{geocodedIncidents.length} PLOTTED</span>
        </div>
      </div>

      {/* Warning indicator for unlocated incidents without coordinates */}
      {unlocatedCount > 0 && (
        <div className="absolute top-2 right-2 z-[400]">
          <div className="bg-amber-950/90 backdrop-blur border border-amber-600/80 rounded px-2.5 py-1 text-xs text-amber-300 flex items-center space-x-1.5 shadow-md">
            <MapPinOff className="w-3.5 h-3.5 text-amber-400" />
            <span className="font-mono">{unlocatedCount} AWAITING GPS FIX</span>
          </div>
        </div>
      )}

      {/* Selected location coordinates strip */}
      {selectedIncident && (
        <div className="absolute bottom-2 left-2 z-[400] bg-slate-900/90 backdrop-blur border border-slate-700 rounded px-2.5 py-1 text-[11px] font-mono text-slate-300">
          SELECTED COORDS:{' '}
          <span className="text-blue-400">
            {formatCoordinates(selectedIncident.latitude, selectedIncident.longitude)}
          </span>
        </div>
      )}

      {/* Leaflet container */}
      <div ref={mapContainerRef} className="w-full h-full" />
    </div>
  );
};
