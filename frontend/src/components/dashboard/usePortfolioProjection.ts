import { useMemo, useState } from 'react';
import { skipToken } from '@reduxjs/toolkit/query';
import { getApiErrorMessage } from '../../api/baseApi.ts';
import { useGetProjectionQuery } from '../../api/portfolioApi.ts';
import { useDebouncedValue } from '../../hooks/useDebouncedValue.ts';
import { useDismissibleError } from '../../hooks/useDismissibleError.ts';
import { useLastValueFor } from '../../hooks/useLastValueFor.ts';
import type {
  ChartPoint,
  InflationAdjustMode,
  ProjectionConfig,
  ProjectionHorizonOption,
  TaxMode,
} from '../../types/dashboard.ts';
import {
  horizonToYears,
  mapProjectionResponseToChartPoints,
} from '../../utils/projectionChartMapper.ts';

interface ProjectionOverrides {
  monthlyDca?: number;
  dcaBondShare?: number;
  etfReturn?: number | null;
  targetGoal?: number | null;
}

const NO_OVERRIDES: ProjectionOverrides = {};

export function usePortfolioProjection(
  activePortfolioId: string | null,
  taxMode: TaxMode,
  historicalPoints: ChartPoint[],
  locale: string
) {
  const [horizon, setHorizon] = useState<ProjectionHorizonOption>('OFF');
  const [overridesByPortfolio, setOverridesByPortfolio] = useState<
    Record<string, ProjectionOverrides>
  >({});
  const [bondRollover, setBondRollover] = useState<boolean>(true);
  const [inflationAdjustMode, setInflationAdjustMode] = useState<InflationAdjustMode>('NOMINAL');

  const overrideKey = activePortfolioId ?? '';
  const overrides = overridesByPortfolio[overrideKey] ?? NO_OVERRIDES;
  const monthlyDcaOverride = overrides.monthlyDca ?? null;
  const dcaBondShareOverride = overrides.dcaBondShare ?? null;
  const etfReturnOverride = overrides.etfReturn ?? null;
  const targetGoal = overrides.targetGoal ?? null;

  const setOverride = (patch: ProjectionOverrides) =>
    setOverridesByPortfolio((prev) => ({
      ...prev,
      [overrideKey]: { ...prev[overrideKey], ...patch },
    }));

  const projectionRequest = useMemo(() => {
    const horizonYears = horizonToYears(horizon);
    if (!activePortfolioId || horizonYears <= 0) return null;
    return {
      portfolioId: activePortfolioId,
      request: {
        horizonYears,
        monthlyDca: monthlyDcaOverride,
        dcaEquityShare:
          dcaBondShareOverride != null ? Number((1 - dcaBondShareOverride).toFixed(4)) : null,
        taxMode,
        realMode: inflationAdjustMode === 'REAL',
        bondRollover,
        targetGoal,
        etfReturnOverridePct: etfReturnOverride,
      },
    };
  }, [
    activePortfolioId,
    horizon,
    monthlyDcaOverride,
    dcaBondShareOverride,
    taxMode,
    inflationAdjustMode,
    bondRollover,
    targetGoal,
    etfReturnOverride,
  ]);

  const debouncedProjectionRequest = useDebouncedValue(projectionRequest, 180);
  const projectionQuery = useGetProjectionQuery(
    projectionRequest && debouncedProjectionRequest?.portfolioId === projectionRequest.portfolioId
      ? debouncedProjectionRequest
      : (projectionRequest ?? skipToken)
  );
  const lastProjection = useLastValueFor(activePortfolioId, projectionQuery.currentData);
  const projectionInputs = lastProjection?.inputs ?? null;
  const empiricalStats = lastProjection?.etfStats ?? null;
  const monthlyDca = monthlyDcaOverride ?? projectionInputs?.monthlyDca ?? 0;
  const dcaBondShare =
    dcaBondShareOverride ??
    (projectionInputs ? Number((1 - projectionInputs.dcaEquityShare).toFixed(2)) : 0.5);

  const [projectionError, dismissProjectionError] = useDismissibleError(
    projectionQuery.isError ? getApiErrorMessage(projectionQuery.error, 'errors.generalError') : null,
    projectionQuery.error
  );

  const activeProjection =
    horizon === 'OFF' || projectionQuery.isError ? null : (lastProjection ?? null);

  const chartData = useMemo(() => {
    if (historicalPoints.length === 0 || !activeProjection) {
      return historicalPoints;
    }
    return [
      ...historicalPoints,
      ...mapProjectionResponseToChartPoints(activeProjection, { locale }),
    ];
  }, [historicalPoints, activeProjection, locale]);

  const projection: ProjectionConfig = {
    horizon,
    onHorizonChange: setHorizon,
    monthlyDca,
    onMonthlyDcaChange: (val) => setOverride({ monthlyDca: val }),
    dcaBondShare,
    onDcaBondShareChange: (val) => setOverride({ dcaBondShare: val }),
    etfReturnOverride,
    onExpectedEtfReturnChange: (val) => setOverride({ etfReturn: val }),
    bondRollover,
    onBondRolloverChange: setBondRollover,
    inflationAdjustMode,
    onInflationAdjustModeChange: setInflationAdjustMode,
    targetGoal,
    onTargetGoalChange: (val) => setOverride({ targetGoal: val }),
    empiricalStats,
    proxyWarnings: activeProjection?.proxyWarnings,
  };

  const refetchProjection = () => {
    if (!projectionQuery.isUninitialized) void projectionQuery.refetch();
  };

  return {
    chartData,
    projection,
    projectionError,
    dismissProjectionError,
    refetchProjection,
  };
}
