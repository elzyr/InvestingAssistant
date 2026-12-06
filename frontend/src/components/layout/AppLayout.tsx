import React, { useEffect, useState } from 'react';
import { NavLink, Outlet, useNavigate } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { useAppSelector, useAppDispatch } from '../../store/store.ts';
import { logoutThunk } from '../../store/thunks/auth.thunk.ts';
import {
  LayoutDashboard,
  CalendarDays,
  Users,
  LogOut,
  Menu,
  X,
  Globe,
} from 'lucide-react';
import { Button } from '../common/Button.tsx';
import pkg from '../../../package.json' with { type: 'json' };

const BrandLogo: React.FC<{ compact?: boolean }> = ({ compact }) => (
  <div className={`flex items-center ${compact ? 'gap-2' : 'gap-2.5'}`}>
    <div
      className={`${
        compact ? 'w-6 h-6' : 'w-7 h-7'
      } rounded bg-zinc-100 text-zinc-950 font-bold text-xs flex items-center justify-center`}
    >
      IA
    </div>
    <span className="font-semibold text-sm text-zinc-200 tracking-tight">
      InvestingAssistant
    </span>
  </div>
);

export const AppLayout: React.FC = () => {
  const { t, i18n } = useTranslation();
  const dispatch = useAppDispatch();
  const navigate = useNavigate();
  const user = useAppSelector((state) => state.auth.user);
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);

  useEffect(() => {
    if (!mobileMenuOpen) return;
    const handleKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setMobileMenuOpen(false);
    };
    window.addEventListener('keydown', handleKey);
    return () => window.removeEventListener('keydown', handleKey);
  }, [mobileMenuOpen]);

  const handleLogout = async () => {
    await dispatch(logoutThunk());
    navigate('/login');
  };

  const toggleLanguage = () => {
    const nextLang = i18n.language.startsWith('pl') ? 'en' : 'pl';
    i18n.changeLanguage(nextLang);
  };

  const navItems = [
    { to: '/', label: t('nav.overview'), icon: LayoutDashboard },
    { to: '/reports', label: t('nav.reports'), icon: CalendarDays },
    { to: '/friends', label: t('nav.friends'), icon: Users },
  ];

  const renderLanguageButton = () => (
    <button
      type="button"
      onClick={toggleLanguage}
      className="px-2 py-1.5 rounded-lg border border-zinc-800 bg-zinc-900/60 hover:bg-zinc-800 text-zinc-300 hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 transition text-[11px] font-mono flex items-center gap-1 shrink-0 cursor-pointer"
      title={t('common.language')}
      aria-label={t('common.language')}
    >
      <Globe className="w-3.5 h-3.5" aria-hidden="true" />
      <span className="uppercase font-semibold">{i18n.language.slice(0, 2)}</span>
    </button>
  );

  const renderNavLinks = (onItemClick?: () => void) => (
    <nav className="space-y-1">
      {navItems.map((item) => (
        <NavLink
          key={item.to}
          to={item.to}
          onClick={onItemClick}
          className={({ isActive }) =>
            `flex items-center gap-3 px-3 py-2.5 rounded-lg text-xs font-medium transition focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 ${
              isActive
                ? 'bg-zinc-800/80 text-white font-semibold'
                : 'text-zinc-400 hover:text-zinc-200 hover:bg-zinc-900/60'
            }`
          }
        >
          <item.icon className="w-4 h-4 shrink-0" aria-hidden="true" />
          {item.label}
        </NavLink>
      ))}
    </nav>
  );

  return (
    <div className="min-h-screen bg-canvas text-zinc-100 flex flex-col md:flex-row antialiased">
      <aside className="w-64 border-r border-zinc-800/80 bg-chrome p-4 flex flex-col justify-between hidden md:flex shrink-0">
        <div className="space-y-6">
          <div className="flex items-center justify-between gap-3 px-1.5">
            <BrandLogo />
            {renderLanguageButton()}
          </div>

          {renderNavLinks()}
        </div>

        <div className="border-t border-zinc-800/80 pt-4 px-2">
          <div className="flex items-center justify-between">
            <div className="overflow-hidden">
              <p className="text-xs font-semibold text-zinc-200 truncate">
                {user ? `${user.firstName} ${user.lastName}` : t('common.user')}
              </p>
              <p className="text-[11px] text-zinc-400 font-mono truncate">
                {t('nav.base')}: {user?.baseCurrency || 'PLN'} · v{pkg.version}
              </p>
            </div>
            <Button
              variant="icon"
              onClick={handleLogout}
              className="p-1.5 rounded-lg hover:text-rose-400 hover:bg-zinc-900/80"
              title={t('common.logout')}
            >
              <LogOut className="w-4 h-4" />
            </Button>
          </div>
        </div>
      </aside>

      <header className="md:hidden border-b border-zinc-800/80 bg-chrome p-4 flex items-center justify-between">
        <BrandLogo compact />
        <div className="flex items-center gap-2">
          {renderLanguageButton()}
          <Button
            variant="icon"
            onClick={() => setMobileMenuOpen(!mobileMenuOpen)}
            aria-label={t('common.menu')}
            aria-expanded={mobileMenuOpen}
            className="rounded-lg hover:text-zinc-200 hover:bg-zinc-900"
          >
            {mobileMenuOpen ? <X className="w-5 h-5" /> : <Menu className="w-5 h-5" />}
          </Button>
        </div>
      </header>

      {mobileMenuOpen && (
        <div className="md:hidden border-b border-zinc-800/80 bg-chrome p-4 space-y-3">
          {renderNavLinks(() => setMobileMenuOpen(false))}
          <div className="border-t border-zinc-800/80 pt-3 flex items-center justify-between">
            <span className="text-xs text-zinc-400">
              {user?.email} ({user?.baseCurrency}) · v{pkg.version}
            </span>
            <button
              onClick={handleLogout}
              className="flex items-center gap-1.5 text-xs text-zinc-400 hover:text-rose-400 transition"
            >
              <LogOut className="w-3.5 h-3.5" />
              {t('common.logout')}
            </button>
          </div>
        </div>
      )}

      <main className="flex-1 flex flex-col min-w-0 bg-canvas overflow-y-auto">
        <Outlet />
      </main>
    </div>
  );
};
