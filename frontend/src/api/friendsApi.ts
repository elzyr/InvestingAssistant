import { baseApi } from './baseApi.ts';
import type {
  FriendCodeResponse,
  FriendDto,
  FriendRequestActionResponse,
  FriendsOverviewResponse,
  LeaderboardPortfolioResponse,
  LeaderboardResponse,
  LeaderboardTimeframe,
} from '../types/friends.ts';

export const friendsApi = baseApi.injectEndpoints({
  endpoints: (build) => ({
    getLeaderboard: build.query<LeaderboardResponse, LeaderboardTimeframe>({
      query: (timeframe) => ({
        url: '/api/friends/leaderboard',
        params: { timeframe },
        errorKey: 'errors.generalError',
      }),
      providesTags: ['Leaderboard'],
    }),
    getFriendsOverview: build.query<FriendsOverviewResponse, void>({
      query: () => ({
        url: '/api/friends',
        errorKey: 'errors.generalError',
      }),
      providesTags: ['Friends'],
    }),
    sendFriendRequest: build.mutation<FriendRequestActionResponse, { friendCode: string }>({
      query: (data) => ({
        url: '/api/friends/requests',
        method: 'POST',
        data,
        errorKey: 'errors.generalError',
      }),
      invalidatesTags: ['Friends', 'Leaderboard'],
    }),
    acceptFriendRequest: build.mutation<FriendDto, string>({
      query: (friendshipId) => ({
        url: `/api/friends/requests/${friendshipId}/accept`,
        method: 'POST',
        errorKey: 'errors.generalError',
      }),
      invalidatesTags: ['Friends', 'Leaderboard'],
    }),
    rejectFriendRequest: build.mutation<void, string>({
      query: (friendshipId) => ({
        url: `/api/friends/requests/${friendshipId}/reject`,
        method: 'POST',
        errorKey: 'errors.generalError',
      }),
      invalidatesTags: ['Friends'],
    }),
    cancelFriendRequest: build.mutation<void, string>({
      query: (friendshipId) => ({
        url: `/api/friends/requests/${friendshipId}`,
        method: 'DELETE',
        errorKey: 'errors.generalError',
      }),
      invalidatesTags: ['Friends'],
    }),
    removeFriend: build.mutation<void, string>({
      query: (friendshipId) => ({
        url: `/api/friends/${friendshipId}`,
        method: 'DELETE',
        errorKey: 'errors.generalError',
      }),
      invalidatesTags: ['Friends', 'Leaderboard'],
    }),
    regenerateFriendCode: build.mutation<FriendCodeResponse, void>({
      query: () => ({
        url: '/api/friends/code/regenerate',
        method: 'POST',
        errorKey: 'errors.generalError',
      }),
      invalidatesTags: ['Friends'],
    }),
    updateLeaderboardPortfolio: build.mutation<
      LeaderboardPortfolioResponse,
      { portfolioId: string | null }
    >({
      query: (data) => ({
        url: '/api/friends/settings/portfolio',
        method: 'PUT',
        data,
        errorKey: 'errors.generalError',
      }),
      invalidatesTags: ['Friends', 'Leaderboard'],
    }),
  }),
});

export const {
  useGetLeaderboardQuery,
  useGetFriendsOverviewQuery,
  useSendFriendRequestMutation,
  useAcceptFriendRequestMutation,
  useRejectFriendRequestMutation,
  useCancelFriendRequestMutation,
  useRemoveFriendMutation,
  useRegenerateFriendCodeMutation,
  useUpdateLeaderboardPortfolioMutation,
} = friendsApi;
