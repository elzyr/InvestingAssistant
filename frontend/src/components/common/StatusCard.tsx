import React, { type ReactNode } from 'react';
import { Loader2 } from 'lucide-react';
import { twMerge } from 'tailwind-merge';

interface StatusCardProps {
  title: string;
  description?: string;
  icon?: ReactNode;
  action?: ReactNode;
  loading?: boolean;
  className?: string;
}

export const StatusCard: React.FC<StatusCardProps> = ({
  title,
  description,
  icon,
  action,
  loading = false,
  className,
}) => (
  <div
    role={loading ? 'status' : undefined}
    aria-live={loading ? 'polite' : undefined}
    className={twMerge(
      'rounded-xl bg-card border border-slate-700/50 p-12 text-center flex flex-col items-center justify-center gap-3',
      className
    )}
  >
    {loading ? (
      <Loader2 className="w-7 h-7 text-emerald-400 animate-spin" aria-hidden="true" />
    ) : (
      icon
    )}
    <p className="text-sm font-medium text-slate-200">{title}</p>
    {description && <p className="text-xs text-slate-400 max-w-md">{description}</p>}
    {action}
  </div>
);
