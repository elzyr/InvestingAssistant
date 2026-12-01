import { useState } from 'react';

// Keeps the last defined value while a new request for the same key is loading.
export function useLastValueFor<T>(key: string | null, value: T | undefined): T | undefined {
  const [last, setLast] = useState<{ key: string | null; value: T } | null>(null);
  if (value !== undefined && (last?.value !== value || last.key !== key)) {
    setLast({ key, value });
  }
  return value ?? (last && last.key === key ? last.value : undefined);
}
