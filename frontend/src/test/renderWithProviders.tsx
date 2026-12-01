import type { ReactElement, ReactNode } from 'react'
import { render } from '@testing-library/react'
import { combineReducers, configureStore } from '@reduxjs/toolkit'
import { Provider } from 'react-redux'
import { MemoryRouter } from 'react-router-dom'
import { baseApi } from '../api/baseApi.ts'
import authReducer from '../store/slices/auth.slice.ts'
import portfolioReducer from '../store/slices/portfolio.slice.ts'

const rootReducer = combineReducers({
  auth: authReducer,
  portfolio: portfolioReducer,
  [baseApi.reducerPath]: baseApi.reducer,
})

type PreloadedState = Partial<ReturnType<typeof rootReducer>>

export function makeStore(preloadedState?: PreloadedState) {
  return configureStore({
    reducer: rootReducer,
    preloadedState,
    middleware: (getDefaultMiddleware) => getDefaultMiddleware().concat(baseApi.middleware),
  })
}

export type TestStore = ReturnType<typeof makeStore>

export function storeWrapper(store: TestStore) {
  return function Wrapper({ children }: { children: ReactNode }) {
    return <Provider store={store}>{children}</Provider>
  }
}

export function renderWithProviders(
  ui: ReactElement,
  { preloadedState, route = '/' }: { preloadedState?: PreloadedState; route?: string } = {},
) {
  const store = makeStore(preloadedState)
  return {
    store,
    ...render(
      <Provider store={store}>
        <MemoryRouter initialEntries={[route]}>{ui}</MemoryRouter>
      </Provider>,
    ),
  }
}
