import React, { useState, useId } from 'react';
import { useLocation } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { Eye, EyeOff } from 'lucide-react';
import { useAppDispatch, useAppSelector } from '../store/store.ts';
import { loginThunk } from '../store/thunks/auth.thunk.ts';
import { AuthCardLayout } from '../components/auth/AuthCardLayout.tsx';
import { FieldLabel, Input } from '../components/common/FormFields.tsx';
import { Button } from '../components/common/Button.tsx';

export const LoginPage = () => {
  const { t } = useTranslation();
  const formId = useId();
  const dispatch = useAppDispatch();
  const location = useLocation();

  const { loading, error } = useAppSelector((state) => state.auth);

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);

  const from = (location.state as { from?: { pathname: string } })?.from?.pathname || '/';

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!email || !password) return;
    await dispatch(loginThunk({ email, password }));
  };

  return (
    <AuthCardLayout
      title={t('auth.loginTitle')}
      subtitle={t('auth.loginSubtitle')}
      error={error}
      footerPrompt={t('auth.noAccount')}
      footerLinkText={t('auth.registerLink')}
      footerLinkTo="/register"
      redirectTo={from}
    >
      <form onSubmit={handleSubmit} className="space-y-4">
        <div>
          <FieldLabel htmlFor={`${formId}-1`} tone="strong">
            {t('auth.emailLabel')}
          </FieldLabel>
          <Input
            id={`${formId}-1`}
            type="email"
            required
            autoComplete="email"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            placeholder={t('auth.emailPlaceholder')}
          />
        </div>

        <div>
          <FieldLabel htmlFor={`${formId}-2`} tone="strong">
            {t('auth.passwordLabel')}
          </FieldLabel>
          <div className="relative">
            <Input
              id={`${formId}-2`}
              type={showPassword ? 'text' : 'password'}
              required
              autoComplete="current-password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder={t('auth.passwordPlaceholder')}
              className="pr-10"
            />
            <button
              type="button"
              onClick={() => setShowPassword((prev) => !prev)}
              aria-label={showPassword ? t('common.hidePassword') : t('common.showPassword')}
              aria-pressed={showPassword}
              className="absolute right-1.5 top-1/2 -translate-y-1/2 p-1.5 rounded text-zinc-400 hover:text-zinc-200 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 transition cursor-pointer"
            >
              {showPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
            </button>
          </div>
        </div>

        <Button
          variant="light"
          type="submit"
          className="w-full mt-2"
          disabled={loading}
        >
          {loading ? t('common.loading') : t('auth.submitLogin')}
        </Button>
      </form>
    </AuthCardLayout>
  );
};
