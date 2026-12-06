import React, { useCallback, useId, useRef, useState } from 'react';
import { Info } from 'lucide-react';
import { twMerge } from 'tailwind-merge';
import { useDismissOnOutside } from '../../hooks/useDismissOnOutside.ts';

interface InfoTipProps {
  label: string;
  children: React.ReactNode;
  icon?: React.ReactNode;
  align?: 'left' | 'right';
  panelClassName?: string;
  buttonClassName?: string;
}

export const InfoTip: React.FC<InfoTipProps> = ({
  label,
  children,
  icon,
  align = 'left',
  panelClassName,
  buttonClassName,
}) => {
  const [open, setOpen] = useState(false);
  const containerRef = useRef<HTMLDivElement>(null);
  const panelId = useId();

  const close = useCallback(() => setOpen(false), []);
  useDismissOnOutside(containerRef, open, close);

  return (
    <div
      ref={containerRef}
      className="relative inline-flex items-center"
      onPointerEnter={(e) => {
        if (e.pointerType === 'mouse') setOpen(true);
      }}
      onPointerLeave={(e) => {
        if (e.pointerType === 'mouse') setOpen(false);
      }}
    >
      <button
        type="button"
        aria-label={label}
        aria-expanded={open}
        aria-controls={panelId}
        onClick={(e) => {
          e.stopPropagation();
          setOpen((prev) => !prev);
        }}
        className={twMerge(
          'inline-flex items-center justify-center p-1 rounded text-zinc-400 hover:text-zinc-200 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 transition cursor-pointer',
          buttonClassName
        )}
      >
        {icon ?? <Info className="w-3.5 h-3.5" aria-hidden="true" />}
      </button>

      {open && (
        <div
          id={panelId}
          role="tooltip"
          className={twMerge(
            'absolute top-full mt-1.5 z-50 w-64 rounded-lg border border-zinc-700/80 bg-zinc-900 p-2.5 shadow-2xl text-[11px] leading-relaxed text-zinc-200',
            align === 'right' ? 'right-0' : 'left-0',
            panelClassName
          )}
        >
          {children}
        </div>
      )}
    </div>
  );
};
