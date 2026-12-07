import React, { type ReactNode } from 'react';
import { twMerge } from 'tailwind-merge';

interface CardProps {
  children: ReactNode;
  overflowHidden?: boolean;
  className?: string;
  as?: 'div' | 'section' | 'aside';
}

export const Card: React.FC<CardProps> = ({
  children,
  overflowHidden = false,
  className,
  as: Tag = 'div',
}) => (
  <Tag
    className={twMerge(
      'rounded-xl border border-slate-700/50 bg-card',
      overflowHidden && 'overflow-hidden',
      className
    )}
  >
    {children}
  </Tag>
);

interface CardHeaderProps {
  title: ReactNode;
  subtitle?: string;
  right?: ReactNode;
  className?: string;
}

export const CardHeader: React.FC<CardHeaderProps> = ({
  title,
  subtitle,
  right,
  className,
}) => (
  <div
    className={twMerge(
      'px-4 py-3.5 sm:px-5 border-b border-slate-800/90 flex flex-col sm:flex-row sm:items-center justify-between gap-2',
      className
    )}
  >
    <div className="min-w-0">
      <div className="text-sm font-semibold text-white flex items-center gap-2">{title}</div>
      {subtitle && <p className="text-xs text-slate-400 mt-0.5">{subtitle}</p>}
    </div>
    {right && <div className="flex flex-wrap items-center gap-3 shrink-0">{right}</div>}
  </div>
);
