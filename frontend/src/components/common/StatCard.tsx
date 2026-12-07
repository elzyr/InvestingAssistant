import React, { type ReactNode } from 'react';
import { twMerge } from 'tailwind-merge';

interface StatCardProps {
  label: string;
  value: string;
  valueClassName?: string;
  subValue?: ReactNode;
  tip?: ReactNode;
  className?: string;
}

export const StatCard: React.FC<StatCardProps> = ({
  label,
  value,
  valueClassName = 'text-white',
  subValue,
  tip,
  className,
}) => (
  <div
    className={twMerge(
      'rounded-xl bg-card border border-slate-700/50 hover:border-slate-600/70 transition-colors duration-150 ease-[var(--ease-ui)] p-4 flex flex-col justify-between min-h-[104px] gap-3',
      className
    )}
  >
    <div className="flex items-start gap-1.5 min-h-5">
      <span className="text-xs font-medium text-slate-400 leading-snug">{label}</span>
      {tip && <span className="shrink-0 -mt-0.5">{tip}</span>}
    </div>

    <div>
      <div className={twMerge('text-xl sm:text-2xl font-mono font-semibold leading-none', valueClassName)}>
        {value}
      </div>
      {subValue && (
        <div className="text-xs font-mono text-slate-400 mt-2 leading-snug break-words">
          {subValue}
        </div>
      )}
    </div>
  </div>
);
