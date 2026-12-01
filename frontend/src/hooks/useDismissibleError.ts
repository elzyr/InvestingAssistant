import { useCallback, useState } from 'react';

// `occurrence` (e.g. the query error object) tells a recurring failure apart from the dismissed one.
export function useDismissibleError(
  message: string | null,
  occurrence?: unknown
): [string | null, () => void] {
  const [dismissed, setDismissed] = useState<{ message: string; occurrence: unknown } | null>(null);
  if (message === null && dismissed !== null) setDismissed(null);
  const dismiss = useCallback(
    () => setDismissed(message === null ? null : { message, occurrence }),
    [message, occurrence]
  );
  const hidden = dismissed?.message === message && dismissed?.occurrence === occurrence;
  return [message && !hidden ? message : null, dismiss];
}
