import React from 'react';
import { useTranslation } from 'react-i18next';
import { AlertTriangle, X } from 'lucide-react';
import { twMerge } from 'tailwind-merge';
import { Button } from './Button.tsx';

const I18N_ERROR_KEY = /^(?:[a-z]+\.)?errors\.\w+$/;

interface ErrorBannerProps {
  error: string | null;
  onDismiss?: () => void;
  className?: string;
}

export const ErrorBanner: React.FC<ErrorBannerProps> = ({
  error,
  onDismiss,
  className,
}) => {
  const { t } = useTranslation();
  if (!error) return null;

  const displayError = I18N_ERROR_KEY.test(error) ? t(error) : error;

  if (!onDismiss) {
    return (
      <div
        role="alert"
        className={twMerge('p-3 rounded-lg bg-rose-950/40 border border-rose-800/60 text-xs text-rose-200', className)}
      >
        {displayError}
      </div>
    );
  }

  return (
    <div
      role="alert"
      className={twMerge('flex items-start justify-between gap-3 px-4 py-3 rounded-xl bg-rose-950/50 border border-rose-800/60 text-xs text-rose-200', className)}
    >
      <div className="flex items-start gap-2 min-w-0">
        <AlertTriangle className="w-4 h-4 text-rose-400 shrink-0 mt-0.5" strokeWidth={1.6} />
        <span className="break-words leading-relaxed">{displayError}</span>
      </div>
      <Button
        variant="icon"
        onClick={onDismiss}
        aria-label={t('common.close')}
        className="hover:bg-rose-900/50 text-rose-300 shrink-0"
      >
        <X className="w-3.5 h-3.5" strokeWidth={1.6} />
      </Button>
    </div>
  );
};
