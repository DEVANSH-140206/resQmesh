import { describe, it, expect } from 'vitest';
import { INITIAL_MOCK_INCIDENTS, createSimulatedIncident } from '../utils/mockData';

// Geographic bounds for the Greater Bhopal Municipal & Urban Region (Madhya Pradesh, India)
const BHOPAL_BOUNDS = {
  minLat: 23.0,
  maxLat: 23.5,
  minLng: 77.2,
  maxLng: 77.6,
};

describe('Bhopal Map Demo & Geographic Coordinates', () => {
  it('contains exactly 6 seed mock disaster incidents', () => {
    expect(INITIAL_MOCK_INCIDENTS).toHaveLength(6);
  });

  it('all non-null geocoded seed incidents lie within Bhopal metropolitan bounds', () => {
    const geocoded = INITIAL_MOCK_INCIDENTS.filter(
      (item) => item.latitude !== null && item.longitude !== null
    );

    expect(geocoded.length).toBe(5);

    geocoded.forEach((incident) => {
      expect(incident.latitude).toBeGreaterThanOrEqual(BHOPAL_BOUNDS.minLat);
      expect(incident.latitude).toBeLessThanOrEqual(BHOPAL_BOUNDS.maxLat);
      expect(incident.longitude).toBeGreaterThanOrEqual(BHOPAL_BOUNDS.minLng);
      expect(incident.longitude).toBeLessThanOrEqual(BHOPAL_BOUNDS.maxLng);
    });
  });

  it('includes deliberate unlocated incident with null coordinates (Upper Lake GPS fix pending)', () => {
    const unlocated = INITIAL_MOCK_INCIDENTS.filter(
      (item) => item.latitude === null || item.longitude === null
    );

    expect(unlocated).toHaveLength(1);
    expect(unlocated[0].messageId).toBe('resq-bhopal-06-upperlake');
    expect(unlocated[0].emergencyMessage).toContain('Upper Lake');
    expect(unlocated[0].latitude).toBeNull();
    expect(unlocated[0].longitude).toBeNull();
  });

  it('generates simulated incidents dynamically within Bhopal bounding box', () => {
    for (let i = 0; i < 20; i++) {
      const simulated = createSimulatedIncident();
      expect(simulated.latitude).not.toBeNull();
      expect(simulated.longitude).not.toBeNull();

      expect(simulated.latitude!).toBeGreaterThanOrEqual(BHOPAL_BOUNDS.minLat);
      expect(simulated.latitude!).toBeLessThanOrEqual(BHOPAL_BOUNDS.maxLat);
      expect(simulated.longitude!).toBeGreaterThanOrEqual(BHOPAL_BOUNDS.minLng);
      expect(simulated.longitude!).toBeLessThanOrEqual(BHOPAL_BOUNDS.maxLng);

      expect(simulated.gatewayId).toBe('GW-BHOPAL-SIMULATOR');
      expect(simulated.emergencyMessage).toContain('Fictional Simulation:');
    }
  });

  it('all seed incidents are labeled as fictional exercises to prevent confusion', () => {
    INITIAL_MOCK_INCIDENTS.forEach((incident) => {
      expect(incident.emergencyMessage).toContain('Fictional Exercise:');
    });
  });

  it('seed incidents represent distinct Bhopal landmarks', () => {
    const messages = INITIAL_MOCK_INCIDENTS.map((i) => i.emergencyMessage).join(' ');
    expect(messages).toContain('TT Nagar');
    expect(messages).toContain('MP Nagar');
    expect(messages).toContain('BHEL');
    expect(messages).toContain('Kolar Road');
    expect(messages).toContain('Rani Kamlapati');
    expect(messages).toContain('Upper Lake');
  });
});
