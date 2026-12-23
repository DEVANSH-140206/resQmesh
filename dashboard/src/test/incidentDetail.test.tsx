import { describe, it, expect } from 'vitest';
import { render, screen } from '@testing-library/react';
import { PriorityBadge } from '../components/common/PriorityBadge';
import { StatusBadge } from '../components/common/StatusBadge';
import { EmergencyTypeIcon } from '../components/common/EmergencyTypeIcon';
import { formatCoordinates, formatTimeAgo } from '../utils/formatters';

describe('UI Telemetry & Badge Components', () => {
  it('renders PriorityBadge with pulse styling for CRITICAL', () => {
    const { container } = render(<PriorityBadge priority="CRITICAL" />);
    expect(screen.getByText('CRITICAL')).toBeInTheDocument();
    expect(container.firstChild).toHaveClass('animate-pulse');
  });

  it('renders StatusBadge with appropriate text and ping indicator', () => {
    render(<StatusBadge status="PENDING" />);
    expect(screen.getByText('PENDING ACTION')).toBeInTheDocument();
  });

  it('formats coordinates safely and alerts on missing coordinates', () => {
    const withCoords = formatCoordinates(23.2599, 77.4126);
    expect(withCoords).toContain('23.2599° N');
    expect(withCoords).toContain('77.4126° E');

    const missing = formatCoordinates(null, null);
    expect(missing).toBe('NO FIX (OFFLINE SENSOR PENDING)');
  });

  it('formats relative elapsed time accurately', () => {
    const now = Date.now();
    expect(formatTimeAgo(now - 15 * 1000)).toBe('15s ago');
    expect(formatTimeAgo(now - 4 * 60 * 1000)).toBe('4m ago');
    expect(formatTimeAgo(now - 2 * 60 * 60 * 1000)).toBe('2h ago');
    expect(formatTimeAgo(0)).toBe('N/A');
  });

  it('renders EmergencyTypeIcon without crashing for all emergency types', () => {
    const { container } = render(
      <div>
        <EmergencyTypeIcon type="FIRE" />
        <EmergencyTypeIcon type="FLOOD" />
        <EmergencyTypeIcon type="MEDICAL" />
        <EmergencyTypeIcon type="TRAPPED_PERSON" />
        <EmergencyTypeIcon type="SOS" />
      </div>
    );
    expect(container.querySelectorAll('svg')).toHaveLength(5);
  });
});
