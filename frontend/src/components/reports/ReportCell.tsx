import React from 'react';
import { getValueColorClass } from '../../utils/format.ts';

interface ReportCellProps {
  tone?: number | null;
  foot?: boolean;
  className?: string;
  children: React.ReactNode;
}

export const ReportCell: React.FC<ReportCellProps> = ({ tone, foot, className = '', children }) => {
  const color =
    tone === null ? 'text-slate-500' : tone !== undefined ? getValueColorClass(tone) : '';
  return (
    <td className={`px-3 text-right tabular-nums whitespace-nowrap ${foot ? 'py-3' : 'py-2.5'} ${className} ${color}`}>
      {children}
    </td>
  );
};
