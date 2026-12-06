import type { Currency } from './auth.ts';

export type LeaderboardTimeframe = '1M' | '3M' | '6M' | 'YTD' | '1Y' | 'MAX';
export type LeaderboardStatus = 'RANKED' | 'EMPTY' | 'DEGRADED';
export type FriendshipStatus = 'PENDING' | 'ACCEPTED';

export interface LeaderboardEntry {
  rank: number | null;
  userId: string;
  displayName: string;
  self: boolean;
  twrPct: number | null;
  portfolioStartDate: string | null;
  partialPeriod: boolean;
  status: LeaderboardStatus;
}

export interface LeaderboardResponse {
  timeframe: LeaderboardTimeframe;
  targetCurrency: Currency | string;
  snapshotDate: string;
  mySelectedPortfolioId: string | null;
  entries: LeaderboardEntry[];
}

export interface FriendDto {
  friendshipId: string;
  userId: string;
  displayName: string;
  sharingPortfolio: boolean;
}

export interface FriendRequestDto {
  friendshipId: string;
  userId: string;
  displayName: string;
  createdAt: string;
}

export interface FriendsOverviewResponse {
  myFriendCode: string;
  myLeaderboardPortfolioId: string | null;
  friends: FriendDto[];
  incomingRequests: FriendRequestDto[];
  outgoingRequests: FriendRequestDto[];
}

export interface FriendRequestActionResponse {
  friendshipId: string;
  status: FriendshipStatus;
}

export interface FriendCodeResponse {
  friendCode: string;
}

export interface LeaderboardPortfolioResponse {
  portfolioId: string | null;
}
