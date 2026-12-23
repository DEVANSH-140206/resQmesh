# ResQMesh — Web Emergency Command Center

Professional disaster-response emergency operations center (EOC) web application built with **React, TypeScript, Vite, Tailwind CSS, Leaflet**, and **Supabase**.

---

## 1. Quick Start (Local Development)

### Prerequisites
- Node.js v18+ (tested on v24.21.0)
- npm v9+

### Install Dependencies
```bash
cd dashboard
npm install
```

### Start Development Server
```bash
npm run dev
```
Open [http://localhost:3000](http://localhost:3000) in your browser. The dashboard starts automatically in **Demo Mode with realistic sample incidents**.

---

## 2. Available Scripts

| Script | Purpose |
|---|---|
| `npm run dev` | Launches local Vite development server at `http://localhost:3000` |
| `npm run build` | Compiles TypeScript and builds optimized production bundle to `dist/` |
| `npm test` | Runs the automated Vitest test suite (26 unit tests) |
| `npm run typecheck` | Validates strict TypeScript compilation (`tsc --noEmit`) |
| `npm run preview` | Previews the production build locally |

---

## 3. Operational Modes: Mock vs. Supabase

### Mode A: Demo Mode (Default, Zero Config Required)
- **Status Badge**: `DEMO MODE — SAMPLE DATA` (amber warning)
- **Data Source**: In-memory `MockIncidentRepository` populated with realistic disaster events (Fire, Flood, Medical, Trapped Person, Blackout, and unlocated alerts).
- **Interactive Simulator**:
  - **+ INJECT SIMULATED SOS**: Simulates newly arrived mesh broadcasts appearing live in the queue and plotting on the map.
  - **TEST ERROR ROLLBACK**: Primes a simulated 503 backend outage to demonstrate that failed dispatcher actions display an error banner and automatically roll back UI state.
  - **RESET DEMO**: Restores seed disaster incidents.
- **Authentication**: Pre-authenticated with "Lead Dispatcher Vance (EOC-ALPHA-9)" with persona switching.

### Mode B: Supabase Live Cloud Backend
To connect the Command Center to a deployed Supabase PostgreSQL database:

1. Create a `.env.local` file in `dashboard/`:
   ```properties
   VITE_APP_MODE=supabase
   VITE_SUPABASE_URL=https://your-project-id.supabase.co
   VITE_SUPABASE_ANON_KEY=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...
   ```
2. Apply migrations:
   - Run `backend/supabase/migrations/001_create_incidents.sql`
   - Run `backend/supabase/migrations/002_add_dispatcher_controls.sql`
3. Sign in using registered Supabase Dispatcher credentials (`role = 'dispatcher'`).

---

## 4. Security Guarantees & Constraints

1. **Least Privilege**: The frontend uses only the public `anon` key. The `service_role` key is **never** bundled or referenced in client-side code.
2. **Strict RLS Enforcement**: Row Level Security policies require an authenticated dispatcher session (`auth.jwt()->>'role' = 'dispatcher'`). An unauthenticated visitor holding the `anon` key is rejected with `401 Unauthorized` / `403 Forbidden`.
3. **No Credential Sharing**: Dispatcher credentials and Gateway tokens remain completely separate.
4. **Coordinate Integrity**: Missing coordinates are rendered with clear `NO GPS FIX` alerts; locations are **never fabricated**.

---

## 5. Automated Test Coverage

The test suite in `src/test/` covers 26 specifications:
- `parsing.test.ts`: Raw database mapping, coordinate safety, and extended dispatcher fields.
- `filteringAndSorting.test.ts`: Filtering by priority, status, emergency type, text search, and multi-criteria sorting.
- `mockOperations.test.ts`: Acknowledge, assign, resolve, and notes persistence, plus simulated backend outage rollback.
- `authAndRepository.test.ts`: Repository factory selection, configuration validation, session verification, and lack of `service_role` keys.
- `incidentDetail.test.tsx`: Component rendering, status badges, and GPS fix warnings.
