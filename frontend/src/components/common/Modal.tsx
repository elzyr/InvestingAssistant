import React, { useEffect, useId, useRef, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { X } from 'lucide-react';
import { Button } from './Button.tsx';

interface ModalProps {
  isOpen: boolean;
  onClose: () => void;
  title: ReactNode;
  subtitle?: string;
  headerIcon?: ReactNode;
  footer?: ReactNode;
  maxWidthClass?: string;
  panelClassName?: string;
  headerClassName?: string;
  closeTitle?: string;
  closeOnBackdropClick?: boolean;
  children: ReactNode;
}

const DEFAULT_PANEL_CLASSES =
  'bg-panel border border-slate-700/60 rounded-2xl shadow-xl overflow-hidden max-h-[90vh] flex flex-col';
const DEFAULT_HEADER_CLASSES =
  'px-5 py-4 border-b border-slate-800/90 flex items-center justify-between gap-3 shrink-0';

export const Modal: React.FC<ModalProps> = ({
  isOpen,
  onClose,
  title,
  subtitle,
  headerIcon,
  footer,
  maxWidthClass = 'max-w-md',
  panelClassName,
  headerClassName,
  closeTitle,
  closeOnBackdropClick = true,
  children,
}) => {
  const { t } = useTranslation();
  const titleId = useId();
  const dialogRef = useRef<HTMLDialogElement | null>(null);

  useEffect(() => {
    const dialog = dialogRef.current;
    if (!isOpen || !dialog) return;

    const previousFocus =
      document.activeElement instanceof HTMLElement ? document.activeElement : null;
    dialog.showModal();
    (dialog.querySelector<HTMLElement>('[data-autofocus]') ?? dialog).focus();

    return () => {
      dialog.close();
      previousFocus?.focus?.();
    };
  }, [isOpen]);

  if (!isOpen) return null;

  return (
    <dialog
      ref={dialogRef}
      aria-labelledby={titleId}
      tabIndex={-1}
      onCancel={(e) => {
        e.preventDefault();
        e.stopPropagation();
        onClose();
      }}
      onClick={
        closeOnBackdropClick
          ? (e) => {
              if (e.target === e.currentTarget) onClose();
            }
          : undefined
      }
      className={`m-auto p-0 w-[calc(100%-2rem)] ${maxWidthClass} max-h-none overflow-visible bg-transparent text-inherit outline-none backdrop:bg-black/75 backdrop:backdrop-blur-xs`}
    >
      <div className={panelClassName || DEFAULT_PANEL_CLASSES}>
        <div className={headerClassName || DEFAULT_HEADER_CLASSES}>
          <div className="flex items-center gap-2.5 min-w-0">
            {headerIcon}
            <div className="min-w-0">
              <div id={titleId} className="truncate">
                {title}
              </div>
              {subtitle && <p className="text-xs text-slate-400 mt-0.5">{subtitle}</p>}
            </div>
          </div>
          <Button
            variant="icon"
            onClick={onClose}
            title={closeTitle}
            aria-label={closeTitle || t('common.close')}
            className="shrink-0"
          >
            <X className="w-4 h-4" strokeWidth={1.6} />
          </Button>
        </div>
        {children}
        {footer && (
          <div className="px-5 py-3.5 border-t border-slate-800/90 bg-chrome/60 shrink-0">
            {footer}
          </div>
        )}
      </div>
    </dialog>
  );
};
