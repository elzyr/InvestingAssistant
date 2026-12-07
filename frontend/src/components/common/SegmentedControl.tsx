import type { ReactNode } from 'react';
import { twMerge } from 'tailwind-merge';

export interface SegmentOption<T extends string> {
  value: T;
  label: ReactNode;
  title?: string;
  activeClassName?: string;
  inactiveClassName?: string;
}

const TONE_CLASSES = {
  neutral: 'bg-elevated text-white shadow-[inset_0_1px_0_rgba(255,255,255,0.08)]',
  emerald: 'bg-emerald-500 text-slate-950 font-semibold',
  sky: 'bg-sky-500 text-slate-950 font-semibold',
} as const;

const SIZE_CLASSES = {
  sm: 'px-2 py-1 text-xs',
  md: 'px-3 py-1.5 text-xs',
} as const;

interface SegmentedControlProps<T extends string> {
  options: readonly SegmentOption<T>[];
  value: T;
  onChange: (value: T) => void;
  ariaLabel?: string;
  size?: keyof typeof SIZE_CLASSES;
  tone?: keyof typeof TONE_CLASSES;
  className?: string;
}

export function SegmentedControl<T extends string>({
  options,
  value,
  onChange,
  ariaLabel,
  size = 'sm',
  tone = 'neutral',
  className,
}: SegmentedControlProps<T>) {
  return (
    <div
      role="group"
      aria-label={ariaLabel}
      className={twMerge(
        'inline-flex flex-wrap items-center rounded-lg bg-chrome border border-slate-700/60 p-1 gap-0.5',
        className
      )}
    >
      {options.map((opt) => {
        const active = opt.value === value;
        return (
          <button
            key={opt.value}
            type="button"
            aria-pressed={active}
            title={opt.title}
            onClick={() => onChange(opt.value)}
            className={twMerge(
              'rounded-md font-medium whitespace-nowrap cursor-pointer transition-colors duration-150 ease-[var(--ease-ui)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80',
              SIZE_CLASSES[size],
              active
                ? (opt.activeClassName ?? TONE_CLASSES[tone])
                : (opt.inactiveClassName ?? 'text-slate-400 hover:text-slate-100')
            )}
          >
            {opt.label}
          </button>
        );
      })}
    </div>
  );
}
