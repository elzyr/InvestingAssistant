import { useState, type ComponentProps, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { ChevronDown, Eye, EyeOff } from 'lucide-react';
import { twMerge } from 'tailwind-merge';

const FIELD_VARIANTS = {
  auth: 'w-full h-9 bg-chrome border border-slate-700/60 rounded-lg px-3 text-sm text-slate-100 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/75 focus-visible:border-emerald-400 transition-colors duration-150 ease-[var(--ease-ui)]',
  compact:
    'w-full h-9 bg-chrome border border-slate-700/60 rounded-lg px-3 text-xs text-slate-100 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/75 focus-visible:border-emerald-400 transition-colors duration-150 ease-[var(--ease-ui)]',
} as const;

type FieldVariant = keyof typeof FIELD_VARIANTS;

const TONES = {
  muted: 'block text-xs text-slate-400 mb-1.5',
  strong: 'block text-xs font-medium text-slate-300 mb-1.5',
} as const;

interface FieldLabelProps extends ComponentProps<'label'> {
  tone?: keyof typeof TONES;
}

export const FieldLabel = ({ tone = 'muted', className, ...props }: FieldLabelProps) => (
  <label className={twMerge(TONES[tone], className)} {...props} />
);

interface InputProps extends ComponentProps<'input'> {
  variant?: FieldVariant;
  wrapperClassName?: string;
  leadingIcon?: ReactNode;
}

export const Input = ({
  variant = 'auth',
  className,
  wrapperClassName,
  leadingIcon,
  ...props
}: InputProps) => {
  const inputEl = (
    <input
      className={twMerge(
        FIELD_VARIANTS[variant],
        'placeholder:text-slate-400 placeholder:normal-case',
        leadingIcon ? 'pl-8' : undefined,
        className
      )}
      {...props}
    />
  );

  if (!leadingIcon) return inputEl;

  return (
    <div className={twMerge('relative', wrapperClassName)}>
      {leadingIcon}
      {inputEl}
    </div>
  );
};

export const PasswordInput = ({
  className,
  variant = 'auth',
  ...props
}: Omit<InputProps, 'type' | 'leadingIcon' | 'wrapperClassName'>) => {
  const { t } = useTranslation();
  const [showPassword, setShowPassword] = useState(false);

  return (
    <div className="relative">
      <Input
        variant={variant}
        type={showPassword ? 'text' : 'password'}
        className={twMerge('pr-10', className)}
        {...props}
      />
      <button
        type="button"
        onClick={() => setShowPassword((prev) => !prev)}
        aria-label={showPassword ? t('common.hidePassword') : t('common.showPassword')}
        aria-pressed={showPassword}
        className="absolute right-1.5 top-1/2 -translate-y-1/2 p-1.5 rounded-md text-slate-400 hover:text-slate-100 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 transition-colors duration-150 cursor-pointer"
      >
        {showPassword ? (
          <EyeOff className="w-4 h-4" strokeWidth={1.6} />
        ) : (
          <Eye className="w-4 h-4" strokeWidth={1.6} />
        )}
      </button>
    </div>
  );
};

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
      className="w-3.5 h-3.5 text-slate-400 absolute right-2.5 top-1/2 -translate-y-1/2 pointer-events-none"
      strokeWidth={1.6}
      aria-hidden="true"
    />
  </div>
);
