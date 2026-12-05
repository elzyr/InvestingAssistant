import React from 'react';
import { useTranslation } from 'react-i18next';
import { Modal } from './Modal.tsx';
import { Button } from './Button.tsx';

interface ConfirmModalProps {
  isOpen: boolean;
  message: string;
  onConfirm: () => void;
  onCancel: () => void;
}

export const ConfirmModal: React.FC<ConfirmModalProps> = ({
  isOpen,
  message,
  onConfirm,
  onCancel,
}) => {
  const { t } = useTranslation();

  return (
    <Modal
      isOpen={isOpen}
      onClose={onCancel}
      maxWidthClass="max-w-sm"
      title={<span className="text-sm font-semibold text-zinc-100">{t('common.confirm')}</span>}
    >
      <div className="p-5 space-y-4">
        <p className="text-xs text-zinc-300 leading-relaxed">{message}</p>
        <div className="flex items-center justify-end gap-2">
          <Button variant="secondary" data-autofocus onClick={onCancel}>
            {t('common.cancel')}
          </Button>
          <Button variant="danger" onClick={onConfirm}>
            {t('common.delete')}
          </Button>
        </div>
      </div>
    </Modal>
  );
};
