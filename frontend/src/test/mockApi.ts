import { afterEach } from 'vitest'
import type { AxiosRequestConfig } from 'axios'
import apiClient from '../api/client.ts'

export type Handler = (config: AxiosRequestConfig) => unknown

const originalAdapter = apiClient.defaults.adapter

afterEach(() => {
  apiClient.defaults.adapter = originalAdapter
})

// Routes are keyed "METHOD /url"; a handler returning an Error rejects the request.
export function mockApi(routes: Record<string, Handler>) {
  const calls: AxiosRequestConfig[] = []
  apiClient.defaults.adapter = async (config) => {
    const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data
    const call = { ...config, data: body }
    calls.push(call)
    const key = `${(config.method ?? 'get').toUpperCase()} ${config.url}`
    const handler = routes[key]
    if (!handler) throw new Error(`Unexpected request: ${key}`)
    const data = handler(call)
    if (data instanceof Error) throw data
    return { data, status: 200, statusText: 'OK', headers: {}, config }
  }
  return calls
}
