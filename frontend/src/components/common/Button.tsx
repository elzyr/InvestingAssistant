import type { ComponentProps } from 'react';
import { twMerge } from 'tailwind-merge';

const VARIANTS = {
  primary:
    'inline-flex items-center justify-center gap-1.5 h-9 px-3.5 rounded-lg bg-emerald-500 hover:bg-emerald-400 text-slate-950 text-xs font-semibold shadow-[inset_0_1px_0_rgba(255,255,255,0.2)] disabled:cursor-not-allowed',
  secondary:
    'inline-flex items-center justify-center gap-1.5 h-9 px-3.5 rounded-lg bg-elevated/80 hover:bg-elevated border border-slate-700/60 text-xs font-medium text-slate-200',
  danger:
    'inline-flex items-center justify-center gap-1.5 h-9 px-3.5 rounded-lg border text-xs font-semibold bg-rose-950/50 hover:bg-rose-900/60 border-rose-800/60 text-rose-200',
  success:
    'inline-flex items-center justify-center gap-1.5 h-9 px-3.5 rounded-lg bg-emerald-500 hover:bg-emerald-400 text-slate-950 text-xs font-semibold shadow-[inset_0_1px_0_rgba(255,255,255,0.2)]',
  light:
    'inline-flex items-center justify-center gap-1.5 h-9 px-4 rounded-lg bg-emerald-500 hover:bg-emerald-400 text-slate-950 text-sm font-semibold shadow-[inset_0_1px_0_rgba(255,255,255,0.2)]',
  icon: 'inline-flex items-center justify-center p-2 min-w-8 min-h-8 rounded-lg hover:bg-elevated text-slate-400 hover:text-white',
} as const;

interface ButtonProps extends ComponentProps<'button'> {
  variant: keyof typeof VARIANTS;
}

export const Button = ({ variant, className, type = 'button', ...props }: ButtonProps) => (
  <button
    type={type}
    className={twMerge(
      VARIANTS[variant],
      'transition-colors duration-150 ease-[var(--ease-ui)] cursor-pointer disabled:opacity-50 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80',
      className
    )}
    {...props}
  />
);
