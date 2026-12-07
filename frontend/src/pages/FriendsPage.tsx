import React, { useEffect, useId, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { Check, Copy, RefreshCw, Trophy, UserPlus } from 'lucide-react';
import { getApiErrorMessage } from '../api/baseApi.ts';
import { useGetPortfoliosQuery } from '../api/portfolioApi.ts';
import {
  useAcceptFriendRequestMutation,
  useCancelFriendRequestMutation,
  useGetFriendsOverviewQuery,
  useGetLeaderboardQuery,
  useRegenerateFriendCodeMutation,
  useRejectFriendRequestMutation,
  useRemoveFriendMutation,
  useSendFriendRequestMutation,
  useUpdateLeaderboardPortfolioMutation,
} from '../api/friendsApi.ts';
import type { LeaderboardEntry, LeaderboardTimeframe } from '../types/friends.ts';
import { formatPercent, getValueColorClass, toLocale } from '../utils/format.ts';
import { formatDisplayDate, formatShortDisplayDate, formatTimeframeLabel } from '../utils/domain/dates.ts';
import { Button } from '../components/common/Button.tsx';
import { Card, CardHeader } from '../components/common/Card.tsx';
import { ConfirmModal } from '../components/common/ConfirmModal.tsx';
import { ErrorBanner } from '../components/common/ErrorBanner.tsx';
import { FieldLabel, Input, Select } from '../components/common/FormFields.tsx';
import { InfoTip } from '../components/common/InfoTip.tsx';
import { PageHeader } from '../components/common/PageHeader.tsx';
import { SegmentedControl } from '../components/common/SegmentedControl.tsx';
import { Thead, Th } from '../components/common/Table.tsx';
import { ToastBanner } from '../components/common/ToastBanner.tsx';

const TIMEFRAMES: readonly LeaderboardTimeframe[] = ['1M', '3M', '6M', 'YTD', '1Y', 'MAX'];

export const FriendsPage: React.FC = () => {
  const { t, i18n } = useTranslation();
  const locale = toLocale(i18n.language);
  const [timeframe, setTimeframe] = useState<LeaderboardTimeframe>('YTD');
  const [friendCodeInput, setFriendCodeInput] = useState('');
  const [actionError, setActionError] = useState<string | null>(null);
  const [friendCodeError, setFriendCodeError] = useState<string | null>(null);
  const [dismissedQueryError, setDismissedQueryError] = useState<unknown>(null);
  const [copied, setCopied] = useState(false);
  const [toastMessage, setToastMessage] = useState<string | null>(null);
  const [confirmRegenerateOpen, setConfirmRegenerateOpen] = useState(false);
  const [pendingRemoveFriend, setPendingRemoveFriend] = useState<{ id: string; name: string } | null>(null);

  const codeInputRef = useRef<HTMLInputElement>(null);
  const copyTimerRef = useRef<number | null>(null);
  const portfolioSelectId = useId();
  const friendCodeInputId = useId();
  const addFriendHeadingId = useId();

  useEffect(() => {
    return () => {
      if (copyTimerRef.current !== null) {
        window.clearTimeout(copyTimerRef.current);
      }
    };
  }, []);

  const leaderboardQuery = useGetLeaderboardQuery(timeframe);
  const overviewQuery = useGetFriendsOverviewQuery();
  const portfoliosQuery = useGetPortfoliosQuery();

  const [sendFriendRequest, { isLoading: sendingRequest }] = useSendFriendRequestMutation();
  const [acceptFriendRequest, { isLoading: accepting }] = useAcceptFriendRequestMutation();
  const [rejectFriendRequest, { isLoading: rejecting }] = useRejectFriendRequestMutation();
  const [cancelFriendRequest, { isLoading: cancelling }] = useCancelFriendRequestMutation();
  const [removeFriend, { isLoading: removing }] = useRemoveFriendMutation();
  const [regenerateCode, { isLoading: regenerating }] = useRegenerateFriendCodeMutation();
  const [updatePortfolio, { isLoading: updatingPortfolio }] =
    useUpdateLeaderboardPortfolioMutation();

  const leaderboard = leaderboardQuery.currentData ?? null;
  const overview = overviewQuery.data ?? null;
  const portfolios = portfoliosQuery.data ?? [];

  const queryError =
    leaderboardQuery.error ?? overviewQuery.error ?? portfoliosQuery.error ?? null;
  const activeQueryError =
    queryError && queryError !== dismissedQueryError ? queryError : null;
  const visibleError =
    friendCodeError ??
    actionError ??
    (activeQueryError ? getApiErrorMessage(activeQueryError, t('errors.generalError')) : null);

  const selectedPortfolioId = overview
    ? (overview.myLeaderboardPortfolioId ?? '')
    : (leaderboard?.mySelectedPortfolioId ?? '');

  const runAction = async (fn: () => Promise<unknown>, successMessage?: string) => {
    setFriendCodeError(null);
    setActionError(null);
    try {
      await fn();
      if (successMessage) setToastMessage(successMessage);
    } catch (err) {
      setActionError(getApiErrorMessage(err, t('errors.generalError')));
    }
  };

  const handlePortfolioChange = (rawValue: string) => {
    const portfolioId = rawValue === '' ? null : rawValue;
    void runAction(
      () => updatePortfolio({ portfolioId }).unwrap(),
      t('friends.toastPortfolioUpdated')
    );
  };

  const handleAddFriend = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const normalized = friendCodeInput.trim().toUpperCase();
    if (!normalized) {
      setFriendCodeError(t('friends.friendCodeRequired'));
      codeInputRef.current?.focus();
      return;
    }
    setFriendCodeError(null);
    setActionError(null);
    try {
      await sendFriendRequest({ friendCode: normalized }).unwrap();
      setFriendCodeInput('');
      setToastMessage(t('friends.toastRequestSent'));
    } catch (err) {
      setFriendCodeError(getApiErrorMessage(err, t('errors.generalError')));
    }
  };

  const handleCopyCode = async () => {
    if (!overview?.myFriendCode || !navigator.clipboard?.writeText) return;
    try {
      await navigator.clipboard.writeText(overview.myFriendCode);
      setCopied(true);
      setToastMessage(t('friends.toastCodeCopied'));
      if (copyTimerRef.current !== null) {
        window.clearTimeout(copyTimerRef.current);
      }
      copyTimerRef.current = window.setTimeout(() => setCopied(false), 2000);
    } catch {
      setCopied(false);
    }
  };

  const renderTwrCell = (entry: LeaderboardEntry) => {
    if (entry.status === 'RANKED' && entry.twrPct !== null) {
      return (
        <span className={`font-mono font-semibold ${getValueColorClass(entry.twrPct)}`}>
          {formatPercent(entry.twrPct, true, 2, locale)}
        </span>
      );
    }
    if (entry.status === 'EMPTY') {
      return <span className="text-slate-400">{t('friends.statusEmpty')}</span>;
    }
    return <span className="text-amber-400">{t('friends.statusDegraded')}</span>;
  };

  return (
    <div className="w-full max-w-[1480px] mx-auto px-4 sm:px-6 lg:px-8 py-6 space-y-6">
      <PageHeader
        title={t('friends.title')}
        subtitle={t('friends.subtitle')}
        actions={
          <>
            {leaderboard?.snapshotDate && (
              <span className="text-xs font-mono text-slate-400 mr-1">
                {t('friends.snapshotAsOf', { date: formatDisplayDate(leaderboard.snapshotDate, locale) })}
              </span>
            )}
            <SegmentedControl
              ariaLabel={t('friends.leaderboardTitle')}
              value={timeframe}
              onChange={setTimeframe}
              tone="emerald"
              size="sm"
              className="font-mono h-9 items-center"
              options={TIMEFRAMES.map((tf) => ({
                value: tf,
                label: formatTimeframeLabel(tf, i18n.language),
              }))}
            />
          </>
        }
      />

      <ErrorBanner
        error={visibleError}
        onDismiss={() => {
          setFriendCodeError(null);
          setActionError(null);
          if (queryError) {
            setDismissedQueryError(queryError);
          }
        }}
      />

      <ToastBanner message={toastMessage} onDismiss={() => setToastMessage(null)} />

      {leaderboard && leaderboard.mySelectedPortfolioId === null && (
        <div
          role="status"
          className="flex items-center gap-2.5 px-4 py-3 rounded-xl bg-amber-950/30 border border-amber-700/40 text-xs text-amber-200"
        >
          <Trophy className="w-4 h-4 text-amber-400 shrink-0" strokeWidth={1.6} />
          <span>{t('friends.optInBanner')}</span>
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-3 gap-6 items-start">
        <Card as="section" className="lg:col-span-2">
          <CardHeader
            title={
              <>
                <span>{t('friends.leaderboardTitle')}</span>
                <InfoTip label={t('friends.leaderboardTitle')}>
                  {t('friends.twrHelp')}
                </InfoTip>
              </>
            }
            right={
              leaderboard?.targetCurrency && (
                <span className="text-xs font-mono text-slate-400">
                  {t('friends.targetCurrencyLabel', { currency: leaderboard.targetCurrency })}
                </span>
              )
            }
          />

          {leaderboard ? (
            <div
              tabIndex={0}
              role="region"
              aria-label={t('friends.leaderboardTitle')}
              className="overflow-x-auto rounded-b-xl"
            >
              <table className="w-full text-left border-collapse">
                <Thead>
                  <tr>
                    <Th scope="col" className="w-16">
                      #
                    </Th>
                    <Th scope="col">{t('friends.investorColumn')}</Th>
                    <Th scope="col" align="right" nowrap>
                      {t('friends.twrColumn')}
                    </Th>
                  </tr>
                </Thead>
                <tbody className="divide-y divide-slate-800/70 text-xs">
                  {leaderboard.entries.length === 0 ? (
                    <tr>
                      <td colSpan={3} className="py-8 px-4 text-center text-slate-400">
                        {t('friends.noLeaderboardEntries')}
                      </td>
                    </tr>
                  ) : (
                    leaderboard.entries.map((entry) => (
                      <tr
                        key={entry.userId}
                        className={entry.self ? 'bg-elevated/60' : 'hover:bg-elevated/35 transition-colors duration-150'}
                      >
                        <td className="py-3 px-3 font-mono text-slate-300 font-semibold">
                          {entry.rank ?? '—'}
                        </td>
                        <td className="py-3 px-3">
                          <div className="flex flex-wrap items-center gap-2">
                            <span className="font-medium text-white">{entry.displayName}</span>
                            {entry.self && (
                              <span className="text-xs font-medium text-emerald-400">
                                · {t('friends.youBadge')}
                              </span>
                            )}
                            {entry.partialPeriod && entry.portfolioStartDate && (
                              <span className="text-xs font-mono text-slate-400">
                                ({t('friends.sinceBadge', {
                                  date: formatShortDisplayDate(entry.portfolioStartDate, locale),
                                })})
                              </span>
                            )}
                          </div>
                        </td>
                        <td className="py-3 px-3 text-right whitespace-nowrap">
                          {renderTwrCell(entry)}
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          ) : (
            <div className="p-8 text-center text-xs text-slate-400">{t('common.loading')}</div>
          )}
        </Card>

        <aside className="space-y-4">
          <Card as="section" className="p-4 space-y-4">
            <h2 className="text-sm font-semibold text-white">{t('friends.settingsTitle')}</h2>

            <div>
              <FieldLabel htmlFor={portfolioSelectId} tone="strong">
                {t('friends.sharedPortfolioLabel')}
              </FieldLabel>
              <Select
                id={portfolioSelectId}
                variant="compact"
                value={selectedPortfolioId}
                disabled={updatingPortfolio}
                onChange={(e) => handlePortfolioChange(e.target.value)}
              >
                <option value="" className="bg-panel">{t('friends.hiddenPortfolio')}</option>
                {portfolios.map((portfolio) => (
                  <option key={portfolio.id} value={portfolio.id} className="bg-panel">
                    {portfolio.name} ({portfolio.baseCurrency})
                  </option>
                ))}
              </Select>
            </div>

            <div className="pt-3 border-t border-slate-800/90 space-y-2">
              <span className="block text-xs font-medium text-slate-300">
                {t('friends.yourFriendCode')}
              </span>
              <div className="flex flex-wrap items-center justify-between gap-2">
                <code className="px-2.5 py-1.5 rounded-lg bg-chrome border border-slate-700/60 font-mono text-sm text-emerald-400 tracking-wider shrink-0">
                  {overview?.myFriendCode ?? '—'}
                </code>
                <div className="flex flex-wrap items-center gap-1.5">
                  <Button
                    variant="secondary"
                    onClick={() => void handleCopyCode()}
                    disabled={!overview?.myFriendCode}
                    aria-label={t('friends.copyCode')}
                    className="h-8 px-2.5 whitespace-nowrap shrink-0"
                  >
                    {copied ? (
                      <Check className="w-3.5 h-3.5 text-emerald-400 shrink-0" strokeWidth={1.6} />
                    ) : (
                      <Copy className="w-3.5 h-3.5 shrink-0" strokeWidth={1.6} />
                    )}
                    <span>{copied ? t('friends.copied') : t('friends.copyCode')}</span>
                  </Button>
                  <Button
                    variant="secondary"
                    onClick={() => setConfirmRegenerateOpen(true)}
                    disabled={regenerating}
                    className="h-8 px-2.5 whitespace-nowrap shrink-0"
                  >
                    <RefreshCw
                      className={`w-3.5 h-3.5 shrink-0 ${regenerating ? 'animate-spin' : ''}`}
                      strokeWidth={1.6}
                    />
                    <span>{t('friends.regenerateCode')}</span>
                  </Button>
                </div>
              </div>
            </div>
          </Card>

          <Card as="section" className="p-4 space-y-3">
            <h2 id={addFriendHeadingId} className="text-sm font-semibold text-white">
              {t('friends.addFriendTitle')}
            </h2>
            <form
              aria-labelledby={addFriendHeadingId}
              onSubmit={handleAddFriend}
              className="space-y-2.5"
            >
              <div>
                <FieldLabel htmlFor={friendCodeInputId} tone="strong">
                  {t('friends.friendCodeLabel')}
                </FieldLabel>
                <div className="flex flex-wrap gap-2">
                  <Input
                    ref={codeInputRef}
                    id={friendCodeInputId}
                    name="friendCode"
                    type="text"
                    variant="compact"
                    className="flex-1 min-w-[140px]"
                    value={friendCodeInput}
                    onChange={(e) => {
                      setFriendCodeInput(e.target.value);
                      if (friendCodeError) setFriendCodeError(null);
                    }}
                    placeholder={t('friends.friendCodePlaceholder')}
                    autoCorrect="off"
                    autoCapitalize="none"
                    spellCheck={false}
                    enterKeyHint="send"
                    maxLength={16}
                    aria-invalid={friendCodeError ? true : undefined}
                  />
                  <Button
                    type="submit"
                    variant="primary"
                    disabled={sendingRequest}
                    className="shrink-0"
                  >
                    <UserPlus className="w-3.5 h-3.5" strokeWidth={1.6} />
                    <span>{t('friends.addFriend')}</span>
                  </Button>
                </div>
              </div>
            </form>
          </Card>

          {overview && overview.incomingRequests.length > 0 && (
            <Card as="section" className="p-4 space-y-2.5">
              <h2 className="text-sm font-semibold text-white">
                {t('friends.incomingRequests')}
              </h2>
              <ul className="divide-y divide-slate-800/70">
                {overview.incomingRequests.map((req) => (
                  <li
                    key={req.friendshipId}
                    className="py-2 first:pt-0 last:pb-0 flex items-center justify-between gap-2"
                  >
                    <span className="text-xs font-medium text-slate-100 truncate">
                      {req.displayName}
                    </span>
                    <div className="flex items-center gap-1.5 shrink-0">
                      <Button
                        variant="primary"
                        className="h-8 px-2.5"
                        disabled={accepting || rejecting}
                        onClick={() =>
                          void runAction(
                            () => acceptFriendRequest(req.friendshipId).unwrap(),
                            t('friends.toastRequestAccepted')
                          )
                        }
                      >
                        {t('friends.accept')}
                      </Button>
                      <Button
                        variant="secondary"
                        className="h-8 px-2.5"
                        disabled={accepting || rejecting}
                        onClick={() =>
                          void runAction(() => rejectFriendRequest(req.friendshipId).unwrap())
                        }
                      >
                        {t('friends.reject')}
                      </Button>
                    </div>
                  </li>
                ))}
              </ul>
            </Card>
          )}

          {overview && overview.outgoingRequests.length > 0 && (
            <Card as="section" className="p-4 space-y-2.5">
              <h2 className="text-sm font-semibold text-white">
                {t('friends.outgoingRequests')}
              </h2>
              <ul className="divide-y divide-slate-800/70">
                {overview.outgoingRequests.map((req) => (
                  <li
                    key={req.friendshipId}
                    className="py-2 first:pt-0 last:pb-0 flex items-center justify-between gap-2"
                  >
                    <span className="text-xs font-medium text-slate-100 truncate">
                      {req.displayName}
                    </span>
                    <Button
                      variant="secondary"
                      className="h-8 px-2.5"
                      disabled={cancelling}
                      onClick={() =>
                        void runAction(() => cancelFriendRequest(req.friendshipId).unwrap())
                      }
                    >
                      {t('friends.cancelRequest')}
                    </Button>
                  </li>
                ))}
              </ul>
            </Card>
          )}

          <Card as="section" className="p-4 space-y-2.5">
            <h2 className="text-sm font-semibold text-white">{t('friends.friendsListTitle')}</h2>
            {!overview || overview.friends.length === 0 ? (
              <p className="text-xs text-slate-400">{t('friends.noFriends')}</p>
            ) : (
              <ul className="divide-y divide-slate-800/70">
                {overview.friends.map((friend) => (
                  <li
                    key={friend.friendshipId}
                    className="py-2 first:pt-0 last:pb-0 flex items-center justify-between gap-2"
                  >
                    <div className="min-w-0 flex items-center gap-2">
                      <span className="text-xs font-medium text-slate-100 truncate">
                        {friend.displayName}
                      </span>
                      <span
                        className={`text-xs shrink-0 ${
                          friend.sharingPortfolio ? 'text-emerald-400' : 'text-slate-500'
                        }`}
                      >
                        {friend.sharingPortfolio
                          ? t('friends.sharingBadge')
                          : t('friends.hiddenBadge')}
                      </span>
                    </div>
                    <Button
                      variant="danger"
                      className="h-8 px-2.5"
                      disabled={removing}
                      onClick={() =>
                        setPendingRemoveFriend({
                          id: friend.friendshipId,
                          name: friend.displayName,
                        })
                      }
                    >
                      {t('friends.removeFriend')}
                    </Button>
                  </li>
                ))}
              </ul>
            )}
          </Card>
        </aside>
      </div>

      <ConfirmModal
        isOpen={confirmRegenerateOpen}
        message={t('friends.confirmRegenerate')}
        confirmLabel={t('friends.confirmRegenerateAction')}
        confirmVariant="primary"
        onConfirm={() => {
          setConfirmRegenerateOpen(false);
          void runAction(
            () => regenerateCode().unwrap(),
            t('friends.toastCodeRegenerated')
          );
        }}
        onCancel={() => setConfirmRegenerateOpen(false)}
      />

      <ConfirmModal
        isOpen={pendingRemoveFriend !== null}
        message={
          pendingRemoveFriend
            ? t('friends.confirmRemove', { name: pendingRemoveFriend.name })
            : ''
        }
        onConfirm={() => {
          const target = pendingRemoveFriend;
          setPendingRemoveFriend(null);
          if (target) {
            void runAction(() => removeFriend(target.id).unwrap());
          }
        }}
        onCancel={() => setPendingRemoveFriend(null)}
      />
    </div>
  );
};
