import type { ComponentProps } from 'react';
import { twMerge } from 'tailwind-merge';

const FIELD_VARIANTS = {
  auth: 'w-full bg-zinc-900 border border-zinc-800 rounded px-3 py-2 text-sm text-zinc-100 focus:outline-none focus:border-zinc-500 transition',
  compact:
    'w-full bg-zinc-900 border border-zinc-800 rounded px-3 py-2 text-xs text-zinc-100 focus:outline-none focus:border-zinc-600',
} as const;

type FieldVariant = keyof typeof FIELD_VARIANTS;

const TONES = {
  muted: 'block text-xs text-zinc-400 mb-1.5',
  strong: 'block text-xs font-medium text-zinc-300 mb-1.5',
} as const;

interface FieldLabelProps extends ComponentProps<'label'> {
  tone?: keyof typeof TONES;
}

export const FieldLabel = ({ tone = 'muted', className, ...props }: FieldLabelProps) => (
  <label className={twMerge(TONES[tone], className)} {...props} />
);

interface InputProps extends ComponentProps<'input'> {
  variant?: FieldVariant;
}

export const Input = ({ variant = 'auth', className, ...props }: InputProps) => (
  <input
    className={twMerge(FIELD_VARIANTS[variant], variant === 'auth' && 'placeholder-zinc-500', className)}
    {...props}
  />
);

interface SelectProps extends ComponentProps<'select'> {
  variant?: FieldVariant;
}

export const Select = ({ variant = 'auth', className, ...props }: SelectProps) => (
  <select className={twMerge(FIELD_VARIANTS[variant], className)} {...props} />
);
