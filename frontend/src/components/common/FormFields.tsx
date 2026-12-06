import type { ComponentProps, ReactNode } from 'react';
import { ChevronDown } from 'lucide-react';
import { twMerge } from 'tailwind-merge';

const FIELD_VARIANTS = {
  auth: 'w-full bg-zinc-900 border border-zinc-800 rounded-lg px-3 py-2 text-sm text-zinc-100 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/75 focus-visible:border-emerald-400 transition',
  compact:
    'w-full bg-zinc-900 border border-zinc-800 rounded-lg px-3 py-2 text-xs text-zinc-100 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/75 focus-visible:border-emerald-400 transition',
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
    className={twMerge(FIELD_VARIANTS[variant], 'placeholder:text-zinc-400', className)}
    {...props}
  />
);

interface SelectProps extends ComponentProps<'select'> {
  variant?: FieldVariant;
  wrapperClassName?: string;
  leadingIcon?: ReactNode;
}

export const Select = ({
  variant = 'auth',
  className,
  wrapperClassName,
  leadingIcon,
  children,
  ...props
}: SelectProps) => (
  <div className={twMerge('relative', wrapperClassName)}>
    {leadingIcon}
    <select
      className={twMerge(
        FIELD_VARIANTS[variant],
        'select-reset cursor-pointer pr-8',
        leadingIcon ? 'pl-8' : undefined,
        className
      )}
      {...props}
    >
      {children}
    </select>
    <ChevronDown
      className="w-3.5 h-3.5 text-zinc-400 absolute right-2.5 top-1/2 -translate-y-1/2 pointer-events-none"
      aria-hidden="true"
    />
  </div>
);
