import type { ComponentProps } from 'react';
import { twMerge } from 'tailwind-merge';

const VARIANTS = {
  primary:
    'inline-flex items-center justify-center gap-1.5 px-3.5 py-1.5 rounded-lg bg-emerald-400 hover:bg-emerald-300 text-zinc-950 text-xs font-semibold disabled:cursor-not-allowed',
  secondary:
    'inline-flex items-center justify-center gap-1.5 px-3.5 py-1.5 rounded-lg bg-zinc-900 hover:bg-zinc-800 border border-zinc-800 text-xs font-medium text-zinc-300',
  danger:
    'inline-flex items-center justify-center gap-1.5 px-3.5 py-1.5 rounded-lg border text-xs font-semibold bg-rose-950/40 hover:bg-rose-900/60 border-rose-800/60 text-rose-300',
  success:
    'inline-flex items-center justify-center gap-1.5 px-3.5 py-1.5 rounded-lg border text-xs font-semibold bg-emerald-600 hover:bg-emerald-500 border-emerald-500 text-white',
  light:
    'inline-flex items-center justify-center gap-1.5 py-2 px-4 rounded-lg bg-zinc-100 hover:bg-white text-zinc-950 text-sm font-semibold',
  icon: 'inline-flex items-center justify-center p-2 min-w-[34px] min-h-[34px] rounded-lg hover:bg-zinc-800 text-zinc-400 hover:text-white',
} as const;

interface ButtonProps extends ComponentProps<'button'> {
  variant: keyof typeof VARIANTS;
}

export const Button = ({ variant, className, type = 'button', ...props }: ButtonProps) => (
  <button
    type={type}
    className={twMerge(
      VARIANTS[variant],
      'transition cursor-pointer disabled:opacity-50 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80',
      className
    )}
    {...props}
  />
);
