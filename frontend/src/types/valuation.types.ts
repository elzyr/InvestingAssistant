import type { TaxMode, TimeframeOption } from './dashboard.ts';

export type AssetCategoryCode =
  | 'TREASURY_BONDS'
  | 'SP500'
  | 'ETF_ALL_WORLD'
  | 'ETF_WORLD'
  | 'EMERGING_MARKETS'
  | 'PL_STOCKS'
  | 'US_STOCKS'
  | 'OTHER';

export interface ValuationSummaryDto {
  totalValue: number;
  totalInvested: number;
  netProfit: number;
  netProfitPct: number;
  grossProfit: number;
  taxPaid: number;
  dailyChange: number;
  dailyChangePct: number;
  xirrPct: number | null;
  realProfitAmount: number | null;
  realReturnPct: number | null;
  realXirrPct: number | null;
  positionsCount: number;
}

export interface FxDecompositionDto {
  quoteCurrency: string;
  baseCurrency: string;
  marketReturnPct: number;
  fxReturnPct: number;
}

export interface ValuationSubPositionDto {
  id: string;
  transactionId: string | null;
  label: string;
  date: string | null;
  quantity: number;
  txPrice: number;
  txCurrency: string;
  sharePercent: number;
  investedBase: number;
  valueBase: number;
  profitBase: number;
  profitPct: number;
  xirrPct: number | null;
  currentPriceNative: number;
  bondRate: number | null;
  bondMargin: number | null;
  fxDecomposition: FxDecompositionDto | null;
}

export interface ValuationPositionDto {
  id: string;
  instrumentId: string | null;
  symbol: string;
  name: string;
  category: 'ETF' | 'BOND' | 'STOCK';
  categoryCode: AssetCategoryCode | string;
  quoteCurrency: string;
  quantity: number;
  currentPriceNative: number;
  valueBase: number;
  investedBase: number;
  profitBase: number;
  profitPct: number;
  dailyChangePct: number;
  allocationPct: number;
  xirrPct: number | null;
  bondFamily: string | null;
  bondRate: number | null;
  bondRateMin: number | null;
  bondRateMax: number | null;
  bondMargin: number | null;
  isPriceUnavailable: boolean;
  isPriceStale?: boolean;
  isCpiUnavailable: boolean;
  subPositionsType: 'PURCHASES' | 'BONDS_YEARLY';
  fxDecomposition: FxDecompositionDto | null;
  subPositions: ValuationSubPositionDto[];
}

export interface PortfolioValuationResponse {
  portfolioId: string;
  baseCurrency: string;
  taxMode: TaxMode;
  summary: ValuationSummaryDto;
  positions: ValuationPositionDto[];
}

export interface TimelineContributorDto {
  id: string;
  name: string;
  symbol: string;
  category: 'ETF' | 'BOND' | 'STOCK' | 'OTHER';
  valuationBase: number;
  costBase: number;
  gainBase: number;
  returnContributionPct: number;
  sharePct: number;
  isOther: boolean;
}

export interface TimelinePointDto {
  date: string;
  value: number;
  invested: number;
  netProfit: number;
  returnPct: number;
  contributors: TimelineContributorDto[];
}

export interface PortfolioTimelineResponse {
  portfolioId: string;
  baseCurrency: string;
  timeframe: TimeframeOption | string;
  taxMode: TaxMode;
  points: TimelinePointDto[];
  contributors: TimelineContributorDto[];
}

export interface MonthlyCategoryDto {
  categoryCode: AssetCategoryCode | string;
  invested: number;
  currentValue: number;
  profitGross: number;
  profitNet: number;
  returnGrossPct: number;
  returnNetPct: number;
  sharePct: number;
}

export interface MonthlyPositionDto {
  key: string;
  symbol: string;
  name: string;
  categoryCode: AssetCategoryCode | string;
  invested: number;
  currentValue: number;
  profitGross: number;
  profitNet: number;
  profitNetMom: number;
  returnGrossPct: number;
  returnNetPct: number;
  sharePct: number;
}

export interface MonthlyReportDto {
  monthIndex: number;
  status: 'RECORDED' | 'BEFORE_PORTFOLIO' | 'FUTURE';
  portfolioValue: number;
  investedTotal: number;
  profitGross: number;
  returnGrossPct: number;
  profitNet: number;
  returnNetPct: number;
  profitNetMom: number;
  returnNetMomPct: number;
  cpiInflation: number | null;
  realProfitPct: number | null;
  breakdown: MonthlyCategoryDto[];
  positions?: MonthlyPositionDto[];
}

export interface AnnualReportResponse {
  portfolioId: string;
  baseCurrency: string;
  year: number;
  taxMode: TaxMode;
  availableYears: number[];
  ytdPortfolioValue: number;
  ytdInvested: number;
  ytdProfitGross: number;
  ytdReturnGrossPct: number;
  ytdProfitNet: number;
  ytdReturnNetPct: number;
  ytdTwrPct: number;
  ytdRealReturnPct: number | null;
  avgCpi: number | null;
  months: MonthlyReportDto[];
}

export interface ProjectionRequestPayload {
  horizonYears: number;
  monthlyDca: number | null;
  dcaEquityShare: number | null;
  taxMode: TaxMode;
  realMode: boolean;
  bondRollover: boolean;
  targetGoal: number | null;
  etfReturnOverridePct: number | null;
}

export interface ProjectionPointResponse {
  monthOffset: number;
  date: string;
  p10: number;
  p50: number;
  p90: number;
  invested: number;
}

export interface ProjectionSummaryResponse {
  terminalP10: number;
  terminalP50: number;
  terminalP90: number;
  totalInvested: number;
  goalProbability: number | null;
}

export interface ProjectionInputsDto {
  monthlyDca: number;
  dcaEquityShare: number;
  etfReturnPct: number | null;
}

export interface EtfStatsDto {
  returnPct: number | null;
  terPct: number | null;
  volatilityPct: number | null;
}

export interface ProjectionResponse {
  points: ProjectionPointResponse[];
  proxyWarnings: string[];
  summary: ProjectionSummaryResponse;
  inputs: ProjectionInputsDto | null;
  etfStats: EtfStatsDto | null;
}
