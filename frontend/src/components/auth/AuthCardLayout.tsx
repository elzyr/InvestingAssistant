import React, { useEffect } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { Globe } from 'lucide-react';
import { ErrorBanner } from '../common/ErrorBanner.tsx';
import { useAppDispatch, useAppSelector } from '../../store/store.ts';
import { clearAuthError } from '../../store/slices/auth.slice.ts';
import pkg from '../../../package.json' with { type: 'json' };

interface AuthCardLayoutProps {
  title: string;
  subtitle: string;
  error: string | null;
  footerPrompt: string;
  footerLinkText: string;
  footerLinkTo: string;
  redirectTo?: string;
  children: React.ReactNode;
}

export const AuthCardLayout: React.FC<AuthCardLayoutProps> = ({
  title,
  subtitle,
  error,
  footerPrompt,
  footerLinkText,
  footerLinkTo,
  redirectTo = '/',
  children,
}) => {
  const { t, i18n } = useTranslation();
  const dispatch = useAppDispatch();
  const navigate = useNavigate();
  const isAuthenticated = useAppSelector((state) => state.auth.isAuthenticated);

  useEffect(() => {
    if (isAuthenticated) {
      navigate(redirectTo, { replace: true });
    }
    return () => {
      dispatch(clearAuthError());
    };
  }, [isAuthenticated, navigate, redirectTo, dispatch]);

  return (
    <main className="min-h-screen bg-canvas flex flex-col items-center justify-center p-4 antialiased">
      <div className="w-full max-w-sm">
        <div className="mb-6 text-center">
          <div className="inline-flex items-center justify-center w-8 h-8 rounded bg-zinc-100 text-zinc-950 font-bold text-xs mb-3">
            IA
          </div>
          <h1 className="text-xl font-semibold text-zinc-100 tracking-tight">{title}</h1>
          <p className="text-xs text-zinc-400 mt-1">{subtitle}</p>
        </div>

        <div className="bg-panel border border-zinc-800 rounded-lg p-6 shadow-xl">
          <ErrorBanner
            error={error ? t(error, { defaultValue: error }) : null}
            className="mb-4 bg-rose-500/10 border-rose-500/20 text-rose-400"
          />

          {children}

          <div className="mt-5 pt-4 border-t border-zinc-800/80 text-center text-xs text-zinc-400">
            {footerPrompt}{' '}
            <Link to={footerLinkTo} className="text-zinc-200 hover:underline font-medium ml-1">
              {footerLinkText}
            </Link>
          </div>
        </div>

        <div className="mt-6 flex items-center justify-center gap-3 text-xs text-zinc-400">
          <Globe className="w-3.5 h-3.5 text-zinc-400" aria-hidden="true" />
          {[
            { code: 'pl', label: 'Polski' },
            { code: 'en', label: 'English' },
          ].map((lang, idx) => {
            const active = i18n.language.startsWith(lang.code);
            return (
              <React.Fragment key={lang.code}>
                {idx > 0 && <span aria-hidden="true">·</span>}
                <button
                  type="button"
                  aria-pressed={active}
                  onClick={() => i18n.changeLanguage(lang.code)}
                  className={`px-1.5 py-0.5 rounded transition cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 ${
                    active ? 'text-zinc-100 font-semibold' : 'text-zinc-400 hover:text-zinc-200'
                  }`}
                >
                  {lang.label}
                </button>
              </React.Fragment>
            );
          })}
        </div>

        <p className="mt-2 text-center text-[11px] font-mono text-zinc-400">
          v{pkg.version}
        </p>
      </div>
    </main>
  );
};
