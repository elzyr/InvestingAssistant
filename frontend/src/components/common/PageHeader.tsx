import React, { type ReactNode } from 'react';
import { twMerge } from 'tailwind-merge';

interface PageHeaderProps {
  title: string;
  subtitle?: string;
  meta?: ReactNode;
  actions?: ReactNode;
  className?: string;
}

export const PageHeader: React.FC<PageHeaderProps> = ({
  title,
  subtitle,
  meta,
  actions,
  className,
}) => (
  <header
    className={twMerge(
      'flex flex-col lg:flex-row lg:items-center justify-between gap-4 pb-4 border-b border-slate-800/90',
      className
    )}
  >
    <div className="min-w-0">
      <div className="flex flex-wrap items-baseline gap-3">
        <h1 className="text-xl sm:text-2xl font-semibold text-white">{title}</h1>
        {meta}
      </div>
      {subtitle && <p className="text-xs sm:text-sm text-slate-400 mt-1">{subtitle}</p>}
    </div>

    {actions && <div className="flex flex-wrap items-center gap-2 shrink-0">{actions}</div>}
  </header>
);
