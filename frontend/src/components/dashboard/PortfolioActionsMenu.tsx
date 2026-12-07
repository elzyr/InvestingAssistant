import React, { useCallback, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { Download, FolderPlus, MoreHorizontal, Upload } from 'lucide-react';
import { useDismissOnOutside } from '../../hooks/useDismissOnOutside.ts';
import { Button } from '../common/Button.tsx';

interface PortfolioActionsMenuProps {
  hasPortfolios: boolean;
  canExport: boolean;
  transferring: boolean;
  onCreatePortfolio: () => void;
  onExportPortfolio: () => void;
  onImportPortfolio: (file: File) => void;
}

export const PortfolioActionsMenu: React.FC<PortfolioActionsMenuProps> = ({
  hasPortfolios,
  canExport,
  transferring,
  onCreatePortfolio,
  onExportPortfolio,
  onImportPortfolio,
}) => {
  const { t } = useTranslation();
  const [open, setOpen] = useState(false);
  const containerRef = useRef<HTMLDivElement>(null);
  const fileInputRef = useRef<HTMLInputElement>(null);

  const close = useCallback(() => setOpen(false), []);
  useDismissOnOutside(containerRef, open, close);

  return (
    <div ref={containerRef} className="relative">
      <Button
        variant="icon"
        onClick={() => setOpen((prev) => !prev)}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-label={t('dashboard.portfolioActions')}
        title={t('dashboard.portfolioActions')}
        className="h-9 w-9 bg-card border border-slate-700/60 text-slate-300 hover:text-white"
      >
        <MoreHorizontal className="w-4 h-4" strokeWidth={1.6} aria-hidden="true" />
      </Button>

      <input
        ref={fileInputRef}
        type="file"
        accept="application/json,.json"
        tabIndex={-1}
        aria-label={t('dashboard.importPortfolio')}
        className="sr-only"
        onChange={(e) => {
          const file = e.target.files?.[0];
          e.target.value = '';
          if (file) onImportPortfolio(file);
        }}
      />

      {open && (
        <div
          role="menu"
          className="absolute left-0 top-full mt-1.5 z-40 w-52 rounded-xl bg-panel border border-slate-700/70 p-1 shadow-xl text-xs"
        >
          <button
            type="button"
            role="menuitem"
            onClick={() => {
              close();
              onCreatePortfolio();
            }}
            className="w-full flex items-center gap-2.5 px-3 py-2 rounded-lg text-slate-200 hover:bg-elevated hover:text-white transition-colors duration-150 cursor-pointer text-left"
          >
            <FolderPlus className="w-4 h-4 text-slate-400 shrink-0" strokeWidth={1.6} />
            <span>{t('dashboard.createPortfolio')}</span>
          </button>

          {hasPortfolios && (
            <button
              type="button"
              role="menuitem"
              disabled={!canExport || transferring}
              onClick={() => {
                close();
                onExportPortfolio();
              }}
              className="w-full flex items-center gap-2.5 px-3 py-2 rounded-lg text-slate-200 hover:bg-elevated hover:text-white disabled:opacity-50 transition-colors duration-150 cursor-pointer text-left"
            >
              <Download className="w-4 h-4 text-slate-400 shrink-0" strokeWidth={1.6} />
              <span>{t('dashboard.exportPortfolio')}</span>
            </button>
          )}

          <button
            type="button"
            role="menuitem"
            disabled={transferring}
            onClick={() => {
              close();
              fileInputRef.current?.click();
            }}
            className="w-full flex items-center gap-2.5 px-3 py-2 rounded-lg text-slate-200 hover:bg-elevated hover:text-white disabled:opacity-50 transition-colors duration-150 cursor-pointer text-left"
          >
            <Upload className="w-4 h-4 text-slate-400 shrink-0" strokeWidth={1.6} />
            <span>{t('dashboard.importPortfolio')}</span>
          </button>
        </div>
      )}
    </div>
  );
};
