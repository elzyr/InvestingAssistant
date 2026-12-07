import React, { useEffect } from 'react';
import { CheckCircle2, X } from 'lucide-react';
import { useTranslation } from 'react-i18next';
import { Button } from './Button.tsx';

interface ToastBannerProps {
  message: string | null;
  onDismiss: () => void;
  durationMs?: number;
}

export const ToastBanner: React.FC<ToastBannerProps> = ({
  message,
  onDismiss,
  durationMs = 3500,
}) => {
  const { t } = useTranslation();

  useEffect(() => {
    if (!message) return;
    const timer = window.setTimeout(onDismiss, durationMs);
    return () => window.clearTimeout(timer);
  }, [message, onDismiss, durationMs]);

  if (!message) return null;

  return (
    <div
      role="status"
      aria-live="polite"
      className="flex items-center justify-between gap-3 px-4 py-3 rounded-xl bg-emerald-950/60 border border-emerald-500/40 text-xs text-emerald-200"
    >
      <div className="flex items-center gap-2 min-w-0">
        <CheckCircle2 className="w-4 h-4 text-emerald-400 shrink-0" strokeWidth={1.6} aria-hidden="true" />
        <span className="break-words">{message}</span>
      </div>
      <Button
        variant="icon"
        onClick={onDismiss}
        aria-label={t('common.close')}
        className="hover:bg-emerald-900/50 text-emerald-300 shrink-0"
      >
        <X className="w-3.5 h-3.5" strokeWidth={1.6} />
      </Button>
    </div>
  );
};
