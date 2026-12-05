import { useCallback, useEffect } from 'react';
import { useTranslation } from 'react-i18next';
import { useAppDispatch, useAppSelector } from '../store/store.ts';
import { setActivePortfolioId } from '../store/slices/portfolio.slice.ts';
import { useCreatePortfolioMutation, useGetPortfoliosQuery } from '../api/portfolioApi.ts';
import type { PortfolioResponse } from '../types/portfolio.ts';

const EMPTY_PORTFOLIOS: PortfolioResponse[] = [];

export function useActivePortfolio() {
  const { t } = useTranslation();
  const dispatch = useAppDispatch();
  const selectedPortfolioId = useAppSelector((state) => state.portfolio.activePortfolioId);
  const user = useAppSelector((state) => state.auth.user);

  const portfoliosQuery = useGetPortfoliosQuery();
  const portfolios = portfoliosQuery.data ?? EMPTY_PORTFOLIOS;
  const activePortfolio =
    portfolios.find((p) => p.id === selectedPortfolioId) ?? portfolios[0] ?? null;
  const activePortfolioId = activePortfolio?.id ?? null;
  const baseCurrency = activePortfolio?.baseCurrency ?? user?.baseCurrency ?? 'PLN';

  const [createPortfolio, createDefault] = useCreatePortfolioMutation({
    fixedCacheKey: 'create-default-portfolio',
  });
  const userBaseCurrency = user?.baseCurrency ?? 'PLN';
  const defaultPortfolioName = t('common.defaultPortfolioName');
  const canCreateDefault = createDefault.isUninitialized;
  useEffect(() => {
    if (!portfoliosQuery.isSuccess || portfoliosQuery.isFetching || portfolios.length > 0 || !canCreateDefault) {
      return;
    }
    void createPortfolio({ name: defaultPortfolioName, baseCurrency: userBaseCurrency });
  }, [
    portfoliosQuery.isSuccess,
    portfoliosQuery.isFetching,
    portfolios.length,
    canCreateDefault,
    createPortfolio,
    defaultPortfolioName,
    userBaseCurrency,
  ]);

  const selectPortfolio = useCallback(
    (id: string) => {
      dispatch(setActivePortfolioId(id));
    },
    [dispatch]
  );

  const resetCreateDefault = createDefault.reset;
  const refetchPortfolios = useCallback(() => {
    resetCreateDefault();
    return portfoliosQuery.refetch();
  }, [resetCreateDefault, portfoliosQuery]);

  return {
    portfolios,
    activePortfolio,
    activePortfolioId,
    baseCurrency,
    selectPortfolio,
    refetchPortfolios,
    portfoliosFetching: portfoliosQuery.isFetching || createDefault.isLoading,
    portfolioError: portfoliosQuery.isError
      ? portfoliosQuery.error
      : createDefault.isError
      ? createDefault.error
      : undefined,
  };
}
