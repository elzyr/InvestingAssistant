import React from 'react';
import { FieldLabel, Input } from '../common/FormFields.tsx';

interface NumberFieldProps {
  label: React.ReactNode;
  value: string;
  onChange: (val: string) => void;
  step: string;
  min: string;
  max?: string;
  placeholder: string;
  required?: boolean;
  hint?: string;
}

export const NumberField: React.FC<NumberFieldProps> = ({
  label,
  value,
  onChange,
  step,
  min,
  max,
  placeholder,
  required = true,
  hint,
}) => (
  <div>
    <FieldLabel>{label}</FieldLabel>
    <Input
      variant="compact"
      type="number"
      step={step}
      min={min}
      max={max}
      required={required}
      value={value}
      onChange={(e) => onChange(e.target.value)}
      className="font-mono"
      placeholder={placeholder}
    />
    {hint && <span className="text-[11px] text-slate-400 font-mono block mt-1">{hint}</span>}
  </div>
);
