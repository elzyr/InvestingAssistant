import React, { useState, useId } from 'react';
import { useTranslation } from 'react-i18next';
import { Eye, EyeOff } from 'lucide-react';
import { useAppDispatch, useAppSelector } from '../store/store.ts';
import { registerThunk } from '../store/thunks/auth.thunk.ts';
import { SUPPORTED_CURRENCIES, type Currency } from '../types/auth.ts';
import { AuthCardLayout } from '../components/auth/AuthCardLayout.tsx';
import { FieldLabel, Input, Select } from '../components/common/FormFields.tsx';
import { Button } from '../components/common/Button.tsx';

export const RegisterPage = () => {
  const { t } = useTranslation();
  const formId = useId();
  const dispatch = useAppDispatch();

  const { loading, error } = useAppSelector((state) => state.auth);
  const [showPassword, setShowPassword] = useState(false);

  const [formData, setFormData] = useState({
    firstName: '',
    lastName: '',
    email: '',
    password: '',
    baseCurrency: 'PLN' as Currency,
    inviteCode: '',
  });

  const handleChange = (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>) => {
    setFormData((prev) => ({
      ...prev,
      [e.target.name]: e.target.value,
    }));
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    await dispatch(registerThunk(formData));
  };

  return (
    <AuthCardLayout
      title={t('auth.registerTitle')}
      subtitle={t('auth.registerSubtitle')}
      error={error}
      footerPrompt={t('auth.hasAccount')}
      footerLinkText={t('auth.loginLink')}
      footerLinkTo="/login"
    >
      <form onSubmit={handleSubmit} className="space-y-3.5">
        <div className="grid grid-cols-2 gap-3">
          <div>
            <FieldLabel htmlFor={`${formId}-1`} tone="strong">
              {t('auth.firstNameLabel')}
            </FieldLabel>
            <Input
              id={`${formId}-1`}
              type="text"
              required
              name="firstName"
              value={formData.firstName}
              onChange={handleChange}
              placeholder={t('auth.firstNamePlaceholder')}
            />
          </div>

          <div>
            <FieldLabel htmlFor={`${formId}-2`} tone="strong">
              {t('auth.lastNameLabel')}
            </FieldLabel>
            <Input
              id={`${formId}-2`}
              type="text"
              required
              name="lastName"
              value={formData.lastName}
              onChange={handleChange}
              placeholder={t('auth.lastNamePlaceholder')}
            />
          </div>
        </div>

        <div>
          <FieldLabel htmlFor={`${formId}-3`} tone="strong">
            {t('auth.emailLabel')}
          </FieldLabel>
          <Input
            id={`${formId}-3`}
            type="email"
            required
            name="email"
            value={formData.email}
            onChange={handleChange}
            placeholder={t('auth.emailPlaceholder')}
          />
        </div>

        <div>
          <FieldLabel htmlFor={`${formId}-4`} tone="strong">
            {t('auth.passwordLabel')}
          </FieldLabel>
          <div className="relative">
            <Input
              id={`${formId}-4`}
              type={showPassword ? 'text' : 'password'}
              required
              autoComplete="new-password"
              name="password"
              value={formData.password}
              onChange={handleChange}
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

        <div>
          <FieldLabel htmlFor={`${formId}-5`} tone="strong">
            {t('auth.baseCurrencyLabel')}
          </FieldLabel>
          <Select
            id={`${formId}-5`}
            name="baseCurrency"
            value={formData.baseCurrency}
            onChange={handleChange}
            className="cursor-pointer"
          >
            {SUPPORTED_CURRENCIES.map((cur) => (
              <option key={cur} value={cur}>
                {t(`common.currencies.${cur.toLowerCase()}`)}
              </option>
            ))}
          </Select>
        </div>

        <div>
          <FieldLabel htmlFor={`${formId}-6`} tone="strong">
            {t('auth.inviteCodeLabel')}
          </FieldLabel>
          <Input
            id={`${formId}-6`}
            type="text"
            required
            name="inviteCode"
            value={formData.inviteCode}
            onChange={handleChange}
            placeholder={t('auth.inviteCodePlaceholder')}
            autoComplete="off"
          />
        </div>

        <Button
          variant="light"
          type="submit"
          className="w-full mt-2"
          disabled={loading}
        >
          {loading ? t('common.loading') : t('auth.submitRegister')}
        </Button>
      </form>
    </AuthCardLayout>
  );
};
