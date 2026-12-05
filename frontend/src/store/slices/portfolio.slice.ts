import { createSlice, type PayloadAction } from '@reduxjs/toolkit';
import { logoutThunk } from '../thunks/auth.thunk.ts';

interface PortfolioState {
  activePortfolioId: string | null;
}

const initialState: PortfolioState = { activePortfolioId: null };

const portfolioSlice = createSlice({
  name: 'portfolio',
  initialState,
  reducers: {
    setActivePortfolioId: (state, action: PayloadAction<string | null>) => {
      state.activePortfolioId = action.payload;
    },
    resetPortfolio: () => initialState,
  },
  extraReducers: (builder) => {
    builder
      .addCase(logoutThunk.fulfilled, () => initialState)
      .addCase(logoutThunk.rejected, () => initialState);
  },
});

export const { setActivePortfolioId, resetPortfolio } = portfolioSlice.actions;

export default portfolioSlice.reducer;
