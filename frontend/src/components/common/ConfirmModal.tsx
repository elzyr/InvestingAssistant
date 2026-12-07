import React from 'react';
import { useTranslation } from 'react-i18next';
import { Modal } from './Modal.tsx';
import { Button } from './Button.tsx';

interface ConfirmModalProps {
  isOpen: boolean;
  title?: string;
  message: string;
  confirmLabel?: string;
  confirmVariant?: 'danger' | 'primary';
  onConfirm: () => void;
  onCancel: () => void;
}

export const ConfirmModal: React.FC<ConfirmModalProps> = ({
  isOpen,
  title,
  message,
  confirmLabel,
  confirmVariant = 'danger',
  onConfirm,
  onCancel,
}) => {
  const { t } = useTranslation();

  return (
    <Modal
      isOpen={isOpen}
      onClose={onCancel}
      maxWidthClass="max-w-sm"
      title={<span className="text-sm font-semibold text-white">{title ?? t('common.confirm')}</span>}
      footer={
        <div className="flex items-center justify-end gap-2">
          <Button variant="secondary" data-autofocus onClick={onCancel}>
            {t('common.cancel')}
          </Button>
          <Button variant={confirmVariant} onClick={onConfirm}>
            {confirmLabel ?? t('common.delete')}
          </Button>
        </div>
      }
    >
      <div className="p-5">
        <p className="text-xs text-slate-300 leading-relaxed">{message}</p>
      </div>
    </Modal>
  );
};
