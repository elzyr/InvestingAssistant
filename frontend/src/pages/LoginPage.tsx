import React, { useState, useId } from 'react';
import { useLocation } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { useAppDispatch, useAppSelector } from '../store/store.ts';
import { loginThunk } from '../store/thunks/auth.thunk.ts';
import { AuthCardLayout } from '../components/auth/AuthCardLayout.tsx';
import { FieldLabel, Input, PasswordInput } from '../components/common/FormFields.tsx';
import { Button } from '../components/common/Button.tsx';

export const LoginPage = () => {
  const { t } = useTranslation();
  const formId = useId();
  const dispatch = useAppDispatch();
  const location = useLocation();

  const { loading, error } = useAppSelector((state) => state.auth);

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');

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
          <PasswordInput
            id={`${formId}-2`}
            required
            autoComplete="current-password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            placeholder={t('auth.passwordPlaceholder')}
          />
        </div>

        <Button
          variant="primary"
          type="submit"
          className="w-full mt-2 text-sm"
          disabled={loading}
        >
          {loading ? t('common.loading') : t('auth.submitLogin')}
        </Button>
      </form>
    </AuthCardLayout>
  );
};
