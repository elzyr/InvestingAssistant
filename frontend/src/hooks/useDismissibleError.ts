import { useCallback, useState } from 'react';

export function useDismissibleError(message: string | null): [string | null, () => void] {
  const [dismissed, setDismissed] = useState<string | null>(null);
  const dismiss = useCallback(() => setDismissed(message), [message]);
  return [message && message !== dismissed ? message : null, dismiss];
}
