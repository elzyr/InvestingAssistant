import { useEffect, useRef, type RefObject } from 'react';
import {
  ColorType,
  CrosshairMode,
  createChart,
  type DeepPartial,
  type ChartOptions,
  type IChartApi,
} from 'lightweight-charts';

interface DarkChartOptionsConfig {
  height: number;
  backgroundColor?: string;
  gridColor?: string;
  crosshair?: DeepPartial<ChartOptions['crosshair']>;
  timeScale?: DeepPartial<ChartOptions['timeScale']>;
  rightPriceScale?: DeepPartial<ChartOptions['rightPriceScale']>;
  priceFormatter?: (val: number) => string;
  locale?: string;
}

export function createDarkChartOptions({
  height,
  backgroundColor = '#121826',
  gridColor = 'rgba(148, 163, 184, 0.08)',
  crosshair,
  timeScale,
  rightPriceScale,
  priceFormatter,
  locale,
}: DarkChartOptionsConfig): DeepPartial<ChartOptions> {
  return {
    autoSize: true,
    height,
    layout: {
      background: { type: ColorType.Solid, color: backgroundColor },
      textColor: '#94a3b8',
      fontFamily: '"IBM Plex Mono", ui-monospace, SFMono-Regular, monospace',
      fontSize: 11,
    },
    grid: {
      vertLines: { color: gridColor },
      horzLines: { color: gridColor },
    },
    handleScroll: {
      vertTouchDrag: false,
      horzTouchDrag: true,
      mouseWheel: true,
      pressedMouseMove: true,
    },
    crosshair: {
      mode: CrosshairMode.Normal,
      ...crosshair,
    },
    timeScale: {
      borderColor: '#1e293b',
      timeVisible: false,
      secondsVisible: false,
      ...timeScale,
    },
    rightPriceScale: {
      borderColor: '#1e293b',
      autoScale: true,
      ...rightPriceScale,
    },
    ...(priceFormatter || locale
      ? {
          localization: {
            ...(locale ? { locale } : {}),
            ...(priceFormatter ? { priceFormatter } : {}),
          },
        }
      : {}),
  };
}

interface UseLightweightChartOptions {
  containerRef: RefObject<HTMLDivElement | null>;
  options: DeepPartial<ChartOptions>;
  enabled?: boolean;
  onChartCreated?: (chart: IChartApi) => (() => void) | void;
  onResize?: (chart: IChartApi, width: number) => void;
}

export function useLightweightChart({
  containerRef,
  options,
  enabled = true,
  onChartCreated,
  onResize,
}: UseLightweightChartOptions): RefObject<IChartApi | null> {
  const chartRef = useRef<IChartApi | null>(null);
  const optionsRef = useRef(options);
  const appliedOptionsRef = useRef<DeepPartial<ChartOptions> | null>(null);
  const onCreatedRef = useRef(onChartCreated);
  const onResizeRef = useRef(onResize);

  useEffect(() => {
    optionsRef.current = options;
    onCreatedRef.current = onChartCreated;
    onResizeRef.current = onResize;
  });

  useEffect(() => {
    const container = containerRef.current;
    if (!enabled || !container) return;

    const initialOptions = optionsRef.current;
    const chart = createChart(container, initialOptions);
    chartRef.current = chart;
    appliedOptionsRef.current = initialOptions;

    const extraCleanup = onCreatedRef.current?.(chart);
    let lastWidth = container.clientWidth;

    const handleResize = () => {
      if (!containerRef.current || !chartRef.current) return;
      const width = containerRef.current.clientWidth;
      if (width > 0 && Math.abs(width - lastWidth) > 1) {
        lastWidth = width;
        onResizeRef.current?.(chartRef.current, width);
      }
    };

    const observer =
      typeof ResizeObserver !== 'undefined' ? new ResizeObserver(handleResize) : null;
    if (observer) {
      observer.observe(container);
    } else {
      window.addEventListener('resize', handleResize);
    }

    return () => {
      if (observer) {
        observer.disconnect();
      } else {
        window.removeEventListener('resize', handleResize);
      }
      if (typeof extraCleanup === 'function') {
        extraCleanup();
      }
      chart.remove();
      chartRef.current = null;
      appliedOptionsRef.current = null;
    };
  }, [containerRef, enabled]);

  useEffect(() => {
    if (!chartRef.current || appliedOptionsRef.current === options) return;
    appliedOptionsRef.current = options;
    chartRef.current.applyOptions(options);
  }, [options]);

  return chartRef;
}
