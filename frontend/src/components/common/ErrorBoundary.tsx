import { Component, type ReactNode } from 'react';
import i18n from '../../i18n/config.ts';
import { Button } from './Button.tsx';

interface ErrorBoundaryState {
  hasError: boolean;
}

export class ErrorBoundary extends Component<{ children: ReactNode }, ErrorBoundaryState> {
  state: ErrorBoundaryState = { hasError: false };

  static getDerivedStateFromError(): ErrorBoundaryState {
    return { hasError: true };
  }

  render() {
    if (!this.state.hasError) {
      return this.props.children;
    }
    return (
      <div role="alert" className="min-h-screen bg-canvas flex flex-col items-center justify-center gap-4 text-slate-400">
        <p>{i18n.t('common.unexpectedError')}</p>
        <Button variant="secondary" onClick={() => window.location.reload()}>
          {i18n.t('common.reload')}
        </Button>
      </div>
    );
  }
}
