import React from 'react';

interface BrandMarkProps {
  showWordmark?: boolean;
  compact?: boolean;
}

export const BrandMark: React.FC<BrandMarkProps> = ({
  showWordmark = true,
  compact = false,
}) => {
  const boxSize = compact ? 'w-6 h-6' : 'w-7 h-7';
  const iconSize = compact ? 14 : 16;

  return (
    <div className={`inline-flex items-center ${compact ? 'gap-2' : 'gap-2.5'}`}>
      <div
        className={`${boxSize} rounded-lg bg-card border border-slate-700/60 flex items-center justify-center shrink-0`}
        aria-hidden="true"
      >
        <svg width={iconSize} height={iconSize} viewBox="0 0 16 16" fill="none">
          <rect x="2" y="9" width="2.5" height="5" rx="0.75" fill="#94a3b8" />
          <rect x="6.75" y="6" width="2.5" height="8" rx="0.75" fill="#f8fafc" />
          <rect x="11.5" y="2" width="2.5" height="12" rx="0.75" fill="#10b981" />
        </svg>
      </div>
      {showWordmark && (
        <span className="text-sm font-semibold text-slate-100 whitespace-nowrap">
          InvestingAssistant
        </span>
      )}
    </div>
  );
};
