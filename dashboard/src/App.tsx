import React, { useState } from 'react';
import { AuthProvider } from './context/AuthContext';
import { IncidentProvider } from './context/IncidentContext';
import { Header } from './components/common/Header';
import { StatsOverview } from './components/overview/StatsOverview';
import { DemoControls } from './components/demo/DemoControls';
import { IncidentQueue } from './components/queue/IncidentQueue';
import { IncidentMap } from './components/map/IncidentMap';
import { IncidentDetailPanel } from './components/detail/IncidentDetailPanel';
import { LoginModal } from './components/auth/LoginModal';

const DashboardContent: React.FC = () => {
  const [isLoginOpen, setIsLoginOpen] = useState(false);

  return (
    <div className="flex flex-col h-screen w-screen overflow-hidden bg-eoc-dark text-slate-100">
      {/* 1. EOC Header Bar */}
      <Header onOpenLogin={() => setIsLoginOpen(true)} />

      {/* 2. Demo Controls (active in demo mode) */}
      <DemoControls />

      {/* 3. Stats Overview KPIs */}
      <StatsOverview />

      {/* 4. Main Tactical Operations View: 3-column Layout */}
      <div className="flex-1 grid grid-cols-1 lg:grid-cols-12 overflow-hidden">
        {/* Left: Incident Queue & Filters (3.5 / 12 columns) */}
        <div className="lg:col-span-4 xl:col-span-4 h-full border-r border-eoc-border overflow-hidden">
          <IncidentQueue />
        </div>

        {/* Center: Live Incident Map (4.5 / 12 columns) */}
        <div className="lg:col-span-4 xl:col-span-5 h-full relative border-r border-eoc-border overflow-hidden">
          <IncidentMap />
        </div>

        {/* Right: Selected Incident Detail & Dispatcher Actions (4 / 12 columns) */}
        <div className="lg:col-span-4 xl:col-span-3 h-full overflow-hidden">
          <IncidentDetailPanel />
        </div>
      </div>

      {/* Authentication Modal */}
      <LoginModal isOpen={isLoginOpen} onClose={() => setIsLoginOpen(false)} />
    </div>
  );
};

export const App: React.FC = () => {
  return (
    <AuthProvider>
      <IncidentProvider>
        <DashboardContent />
      </IncidentProvider>
    </AuthProvider>
  );
};

export default App;
