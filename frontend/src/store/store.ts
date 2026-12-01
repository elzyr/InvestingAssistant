import { configureStore } from '@reduxjs/toolkit';
import { useDispatch, useSelector } from 'react-redux';
import authReducer, { forceLogout } from './slices/auth.slice.ts';
import portfolioReducer, { resetPortfolio } from './slices/portfolio.slice.ts';
import { baseApi } from '../api/baseApi.ts';
import { setOnAuthExpired } from '../api/client.ts';

export const store = configureStore({
    reducer: {
        auth: authReducer,
        portfolio: portfolioReducer,
        [baseApi.reducerPath]: baseApi.reducer,
    },
    middleware: (getDefaultMiddleware) => getDefaultMiddleware().concat(baseApi.middleware),
    devTools: Boolean(import.meta.env?.DEV),
});

setOnAuthExpired(() => {
    store.dispatch(forceLogout());
    store.dispatch(resetPortfolio());
    store.dispatch(baseApi.util.resetApiState());
});

export type RootState = ReturnType<typeof store.getState>;
export type AppDispatch = typeof store.dispatch;
export const useAppDispatch = useDispatch.withTypes<AppDispatch>();
export const useAppSelector = useSelector.withTypes<RootState>();
