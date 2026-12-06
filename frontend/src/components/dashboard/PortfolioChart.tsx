import React, { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { Info } from 'lucide-react';
import type {
  ChartPoint,
  ChartMetricMode,
  ProjectionConfig,
  TaxMode,
  TimeframeOption,
} from '../../types/dashboard.ts';
import { PortfolioChartAttribution } from './PortfolioChartAttribution.tsx';
import { PortfolioChartControls } from './PortfolioChartControls.tsx';
import { PortfolioChartHeader } from './PortfolioChartHeader.tsx';
import { PortfolioChartLegend } from './PortfolioChartLegend.tsx';
import { PortfolioChartTooltip } from './PortfolioChartTooltip.tsx';
import { usePortfolioChart } from './usePortfolioChart.ts';

interface PortfolioChartProps {
  data: ChartPoint[];
  baseCurrency: string;
  taxMode: TaxMode;
  timeframe: TimeframeOption;
  onTimeframeChange: (tf: TimeframeOption) => void;
  metricMode: ChartMetricMode;
  onMetricModeChange: (m: ChartMetricMode) => void;
  projection: ProjectionConfig;
}

export const PortfolioChart: React.FC<PortfolioChartProps> = ({
  data,
  baseCurrency,
  taxMode,
  timeframe,
  onTimeframeChange,
  metricMode,
  onMetricModeChange,
  projection,
}) => {
  const { t, i18n } = useTranslation();
  const { horizon, targetGoal, proxyWarnings } = projection;
  const [showAttribution, setShowAttribution] = useState(false);
  const [isCollapsed, setIsCollapsed] = useState(false);

  const chart = usePortfolioChart({
    data,
    baseCurrency,
    metricMode,
    projectionHorizon: horizon,
    targetGoal,
    showAttribution,
    isCollapsed,
    t,
    locale: i18n.language,
  });
  const { chartRef, chartContainerRef, hoveredPoint, todayXCoord, isProjectionActive } = chart;

  if (!data || data.length === 0) return null;

  return (
    <div className="bg-card border border-zinc-800 rounded-xl overflow-hidden shadow-sm transition-all">
      <PortfolioChartHeader
        baseCurrency={baseCurrency}
        taxMode={taxMode}
        metricMode={metricMode}
        onMetricModeChange={onMetricModeChange}
        timeframe={timeframe}
        onTimeframeChange={onTimeframeChange}
        projection={projection}
        chart={chart}
        showAttribution={showAttribution}
        onToggleAttribution={() => setShowAttribution(!showAttribution)}
        onFitContent={() => chartRef.current?.timeScale().fitContent()}
        isCollapsed={isCollapsed}
        onToggleCollapsed={() => setIsCollapsed(!isCollapsed)}
      />

      {!isCollapsed && (
        <>
          {showAttribution && chart.activeAttributionPoint && (
            <PortfolioChartAttribution
              activePoint={chart.activeAttributionPoint}
              baseCurrency={baseCurrency}
              metricMode={metricMode}
            />
          )}

          {isProjectionActive && (
            <PortfolioChartControls
              baseCurrency={baseCurrency}
              monthlyDca={projection.monthlyDca}
              onMonthlyDcaChange={projection.onMonthlyDcaChange}
              dcaBondShare={projection.dcaBondShare}
              onDcaBondShareChange={projection.onDcaBondShareChange}
              targetGoal={targetGoal}
              onTargetGoalChange={projection.onTargetGoalChange}
              etfReturnOverride={projection.etfReturnOverride}
              onExpectedEtfReturnChange={projection.onExpectedEtfReturnChange}
              bondRollover={projection.bondRollover}
              onBondRolloverChange={projection.onBondRolloverChange}
              empiricalStats={projection.empiricalStats}
            />
          )}

          {isProjectionActive && proxyWarnings && proxyWarnings.length > 0 && (
            <div
              role="status"
              className="px-4 py-1.5 bg-amber-500/10 border-b border-amber-500/30 text-[11px] font-mono text-amber-200 flex items-center gap-2"
            >
              <Info className="w-3.5 h-3.5 shrink-0 text-amber-400" />
              <span>{proxyWarnings.join(' • ')}</span>
            </div>
          )}

          <div className="p-4 pt-2 pb-3 bg-panel relative">
            {hoveredPoint && (
              <PortfolioChartTooltip
                point={hoveredPoint}
                baseCurrency={baseCurrency}
                metricMode={metricMode}
                showAttribution={showAttribution}
              />
            )}

            <div className="relative w-full">
              <div ref={chartContainerRef} className="w-full" />

              {isProjectionActive && todayXCoord !== null && (
                <div className="pointer-events-none absolute inset-0">
                  <div
                    className="absolute top-0 bottom-[26px] w-[1px] border-l border-sky-400/80 border-dashed"
                    style={{ left: `${todayXCoord}px` }}
                  />
                  <div className="absolute bottom-1 -translate-x-1/2 z-10" style={{ left: `${todayXCoord}px` }}>
                    <span className="text-[9px] font-mono font-bold text-sky-300 bg-[#0c1e30] px-1 py-0.5 rounded border border-sky-500/70 shadow-xs">
                      {t('chart.today')}
                    </span>
                  </div>
                </div>
              )}

              <PortfolioChartLegend
                baseCurrency={baseCurrency}
                metricMode={metricMode}
                showAttribution={showAttribution}
                isProjectionActive={isProjectionActive}
                targetGoal={targetGoal}
                contributors={chart.latestHistoricalPoint?.contributors}
              />
            </div>
          </div>
        </>
      )}
    </div>
  );
};
