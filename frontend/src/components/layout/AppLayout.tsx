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
import { BrandMark } from '../common/BrandMark.tsx';
import pkg from '../../../package.json' with { type: 'json' };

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
      className="h-8 px-2 rounded-lg border border-slate-700/60 bg-card/70 hover:bg-elevated text-slate-300 hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 transition-colors duration-150 ease-[var(--ease-ui)] text-xs font-mono flex items-center gap-1.5 shrink-0 cursor-pointer"
      title={t('common.language')}
      aria-label={t('common.language')}
    >
      <Globe className="w-3.5 h-3.5 text-slate-400" strokeWidth={1.6} aria-hidden="true" />
      <span className="uppercase font-medium">{i18n.language.slice(0, 2)}</span>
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
            `flex items-center gap-2.5 h-9 px-3 rounded-lg text-[13px] font-medium transition-colors duration-150 ease-[var(--ease-ui)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 ${
              isActive
                ? 'bg-elevated text-white border border-slate-700/60 shadow-[inset_0_1px_0_rgba(255,255,255,0.06)]'
                : 'text-slate-400 hover:text-slate-100 hover:bg-card/60 border border-transparent'
            }`
          }
        >
          <item.icon className="w-4 h-4 shrink-0" strokeWidth={1.6} aria-hidden="true" />
          <span>{item.label}</span>
        </NavLink>
      ))}
    </nav>
  );

  return (
    <div className="min-h-screen bg-canvas text-slate-100 flex flex-col md:flex-row antialiased">
      <aside className="w-60 border-r border-slate-800/90 bg-chrome p-4 hidden md:flex md:sticky md:top-0 md:h-screen flex-col justify-between shrink-0">
        <div className="space-y-6">
          <div className="flex items-center justify-between gap-2 px-1">
            <BrandMark compact />
            {renderLanguageButton()}
          </div>

          {renderNavLinks()}
        </div>

        <div className="border-t border-slate-800/90 pt-3 px-1">
          <div className="flex items-center justify-between gap-2">
            <div className="min-w-0">
              <p className="text-xs font-medium text-slate-100 truncate">
                {user ? `${user.firstName} ${user.lastName}` : t('common.user')}
              </p>
              <p className="text-xs text-slate-400 font-mono truncate mt-0.5">
                {`${t('nav.base')}: ${user?.baseCurrency || 'PLN'} · v${pkg.version}`}
              </p>
            </div>
            <Button
              variant="icon"
              onClick={handleLogout}
              className="hover:text-rose-400 hover:bg-card shrink-0"
              title={t('common.logout')}
              aria-label={t('common.logout')}
            >
              <LogOut className="w-4 h-4" strokeWidth={1.6} />
            </Button>
          </div>
        </div>
      </aside>

      <header className="md:hidden sticky top-0 z-30 border-b border-slate-800/90 bg-chrome/95 backdrop-blur-xs px-4 py-3 flex items-center justify-between">
        <BrandMark compact />
        <div className="flex items-center gap-2">
          {renderLanguageButton()}
          <Button
            variant="icon"
            onClick={() => setMobileMenuOpen(!mobileMenuOpen)}
            aria-label={t('common.menu')}
            aria-expanded={mobileMenuOpen}
            className="hover:text-white hover:bg-card"
          >
            {mobileMenuOpen ? (
              <X className="w-5 h-5" strokeWidth={1.6} />
            ) : (
              <Menu className="w-5 h-5" strokeWidth={1.6} />
            )}
          </Button>
        </div>
      </header>

      {mobileMenuOpen && (
        <div className="md:hidden sticky top-[57px] z-20 border-b border-slate-800/90 bg-chrome p-4 space-y-3">
          {renderNavLinks(() => setMobileMenuOpen(false))}
          <div className="border-t border-slate-800/90 pt-3 flex items-center justify-between gap-2">
            <span className="text-xs text-slate-400 truncate">
              {user?.email} ({user?.baseCurrency}) · v{pkg.version}
            </span>
            <button
              type="button"
              onClick={handleLogout}
              className="flex items-center gap-1.5 text-xs text-slate-300 hover:text-rose-400 transition-colors duration-150 shrink-0 cursor-pointer"
            >
              <LogOut className="w-3.5 h-3.5" strokeWidth={1.6} />
              <span>{t('common.logout')}</span>
            </button>
          </div>
        </div>
      )}

      <main className="flex-1 flex flex-col min-w-0 bg-canvas">
        <Outlet />
      </main>
    </div>
  );
};
