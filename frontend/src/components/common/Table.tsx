import type { ComponentProps } from 'react';
import { twMerge } from 'tailwind-merge';

const ALIGN = { left: 'text-left', right: 'text-right', center: 'text-center' } as const;

interface ThProps extends ComponentProps<'th'> {
  align?: keyof typeof ALIGN;
  nowrap?: boolean;
}

export const Thead = ({ className, ...props }: ComponentProps<'thead'>) => (
  <thead
    className={twMerge('bg-chrome text-zinc-400 font-semibold uppercase tracking-wider text-[11px] border-b border-zinc-800/80', className)}
    {...props}
  />
);

export const Tfoot = ({ className, ...props }: ComponentProps<'tfoot'>) => (
  <tfoot
    className={twMerge('bg-canvas border-t-2 border-zinc-700/80 font-mono text-xs', className)}
    {...props}
  />
);

export const Th = ({ align, nowrap, className, ...props }: ThProps) => (
  <th
    className={twMerge('py-2.5 px-3', align && ALIGN[align], nowrap && 'whitespace-nowrap', className)}
    {...props}
  />
);
