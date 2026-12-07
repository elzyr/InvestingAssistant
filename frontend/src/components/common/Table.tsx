import type { ComponentProps } from 'react';
import { twMerge } from 'tailwind-merge';

const ALIGN = { left: 'text-left', right: 'text-right', center: 'text-center' } as const;

interface ThProps extends ComponentProps<'th'> {
  align?: keyof typeof ALIGN;
  nowrap?: boolean;
}

export const Thead = ({ className, ...props }: ComponentProps<'thead'>) => (
  <thead
    className={twMerge('bg-chrome/70 text-slate-400 font-medium text-xs border-b border-slate-800/90', className)}
    {...props}
  />
);

export const Tfoot = ({ className, ...props }: ComponentProps<'tfoot'>) => (
  <tfoot
    className={twMerge('bg-chrome/70 border-t border-slate-700/70 font-mono text-xs', className)}
    {...props}
  />
);

export const Th = ({ align, nowrap, className, ...props }: ThProps) => (
  <th
    className={twMerge('py-2.5 px-3 font-medium', align && ALIGN[align], nowrap && 'whitespace-nowrap', className)}
    {...props}
  />
);
