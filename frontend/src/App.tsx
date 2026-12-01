import i18n from './i18n/config.ts';
import { lazy, Suspense, useEffect } from 'react';
import { BrowserRouter, Routes, Route, Navigate } from 'react-router-dom';
import { useAppDispatch } from './store/store.ts';
import { checkAuthThunk } from './store/thunks/auth.thunk.ts';

import { ProtectedRoute } from './routes/ProtectedRoute.tsx';
import { AppLayout } from './components/layout/AppLayout.tsx';
import { ErrorBoundary } from './components/common/ErrorBoundary.tsx';

const LoginPage = lazy(() => import('./pages/LoginPage.tsx').then((m) => ({ default: m.LoginPage })));
const RegisterPage = lazy(() => import('./pages/RegisterPage.tsx').then((m) => ({ default: m.RegisterPage })));
const DashboardPage = lazy(() => import('./pages/DashboardPage.tsx').then((m) => ({ default: m.DashboardPage })));
const MonthlyReportsPage = lazy(() => import('./pages/MonthlyReportsPage.tsx').then((m) => ({ default: m.MonthlyReportsPage })));
const ExpensesPage = lazy(() => import('./pages/ExpensesPage.tsx').then((m) => ({ default: m.ExpensesPage })));

function App() {
  const dispatch = useAppDispatch();

  useEffect(() => {
    dispatch(checkAuthThunk());
  }, [dispatch]);

  return (
    <BrowserRouter>
      <ErrorBoundary>
        <Suspense fallback={<div className="min-h-screen bg-slate-950 flex items-center justify-center text-slate-400">{i18n.t('common.loading')}</div>}>
          <Routes>
            <Route path="/login" element={<LoginPage />} />
            <Route path="/register" element={<RegisterPage />} />

            <Route element={<ProtectedRoute />}>
              <Route element={<AppLayout />}>
                <Route path="/" element={<DashboardPage />} />
                <Route path="/reports" element={<MonthlyReportsPage />} />
                <Route path="/expenses" element={<ExpensesPage />} />
              </Route>
            </Route>

            <Route path="*" element={<Navigate to="/" replace />} />
          </Routes>
        </Suspense>
      </ErrorBoundary>
    </BrowserRouter>
  );
}

export default App;
