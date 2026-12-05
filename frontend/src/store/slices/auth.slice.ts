import type {AuthState} from "../../types/auth.ts";
import { createSlice, isAnyOf } from '@reduxjs/toolkit';
import {checkAuthThunk, loginThunk, logoutThunk, registerThunk} from "../thunks/auth.thunk.ts";

const initialState: AuthState = {
    user: null,
    isAuthenticated: false,
    isInitialized: false,
    loading: false,
    error: null,
};

function clearAuthSession(state: AuthState): void {
    state.user = null;
    state.isAuthenticated = false;
    state.loading = false;
    state.error = null;
}

const authSlice = createSlice({
    name: 'auth',
    initialState,
    reducers: {
        clearAuthError: (state) => {
            state.error = null;
        },
        forceLogout: (state) => {
            clearAuthSession(state);
        }
    },
    extraReducers: (builder) => {
        for (const authThunk of [loginThunk, registerThunk]) {
            builder
                .addCase(authThunk.pending, (state) => {
                    state.loading = true;
                    state.error = null;
                })
                .addCase(authThunk.fulfilled, (state, action) => {
                    state.loading = false;
                    state.isInitialized = true;
                    state.isAuthenticated = true;
                    state.user = action.payload;
                    state.error = null;
                })
                .addCase(authThunk.rejected, (state, action) => {
                    state.loading = false;
                    state.error = action.payload || null;
                });
        }
        builder
            .addCase(checkAuthThunk.fulfilled, (state, action) => {
                state.loading = false;
                state.isInitialized = true;
                state.isAuthenticated = true;
                state.user = action.payload;
            })
            .addCase(checkAuthThunk.rejected, (state) => {
                state.loading = false;
                state.isInitialized = true;
                if (!state.isAuthenticated) {
                    state.user = null;
                }
            })
            .addMatcher(
                isAnyOf(logoutThunk.pending, logoutThunk.fulfilled, logoutThunk.rejected),
                clearAuthSession
            );
    }
});

export const { clearAuthError, forceLogout } = authSlice.actions;
export default authSlice.reducer;
