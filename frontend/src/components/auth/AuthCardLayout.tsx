import React, { useEffect } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { Globe } from 'lucide-react';
import { ErrorBanner } from '../common/ErrorBanner.tsx';
import { BrandMark } from '../common/BrandMark.tsx';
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
        <div className="mb-6 text-center space-y-2">
          <div className="flex justify-center">
            <BrandMark showWordmark={false} />
          </div>
          <h1 className="text-xl font-semibold text-white">{title}</h1>
          <p className="text-xs text-slate-400">{subtitle}</p>
        </div>

        <div className="bg-panel border border-slate-700/55 rounded-2xl p-6 shadow-xl">
          <ErrorBanner
            error={error ? t(error, { defaultValue: error }) : null}
            className="mb-4"
          />

          {children}

          <div className="mt-5 pt-4 border-t border-slate-800/90 text-center text-xs text-slate-400">
            {footerPrompt}{' '}
            <Link to={footerLinkTo} className="text-slate-100 hover:text-emerald-400 hover:underline font-medium ml-1 transition-colors duration-150">
              {footerLinkText}
            </Link>
          </div>
        </div>

        <div className="mt-6 flex items-center justify-center gap-3 text-xs text-slate-400">
          <Globe className="w-3.5 h-3.5 text-slate-400" strokeWidth={1.6} aria-hidden="true" />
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
                  className={`px-1.5 py-0.5 rounded-md transition-colors duration-150 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 ${
                    active ? 'text-white font-medium' : 'text-slate-400 hover:text-slate-200'
                  }`}
                >
                  {lang.label}
                </button>
              </React.Fragment>
            );
          })}
        </div>

        <p className="mt-2 text-center text-xs font-mono text-slate-500">
          v{pkg.version}
        </p>
      </div>
    </main>
  );
};
