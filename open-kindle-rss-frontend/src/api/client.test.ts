import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError, AUTH_EXPIRED_EVENT, apiRequest } from './client'

function jsonResponse(body: unknown, status: number, headers?: Record<string, string>): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json', ...headers },
  })
}

describe('apiRequest', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('发送 JSON 与 CSRF 请求头并解析成功响应', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse({ ok: true }, 200))
    vi.stubGlobal('fetch', fetchMock)

    const result = await apiRequest<{ ok: boolean }>('/api/v1/demo', {
      method: 'POST',
      body: { value: 'hello' },
      csrfToken: 'csrf-token',
    })

    expect(result).toEqual({ ok: true })
    expect(fetchMock).toHaveBeenCalledTimes(1)
    const [path, init] = fetchMock.mock.calls[0] as [string, RequestInit]
    expect(path).toBe('/api/v1/demo')
    expect(init.method).toBe('POST')
    expect(init.credentials).toBe('same-origin')
    expect(init.headers).toMatchObject({
      Accept: 'application/json',
      'Content-Type': 'application/json',
      'X-CSRF-Token': 'csrf-token',
    })
    expect(init.body).toBe(JSON.stringify({ value: 'hello' }))
  })

  it('将 429 错误包络和 Retry-After 转为 ApiError', async () => {
    const fetchMock = vi.fn().mockResolvedValue(
      jsonResponse(
        {
          error: {
            code: 'RATE_LIMITED',
            message: 'Too many requests',
            requestId: 'req-1',
            retryable: true,
          },
        },
        429,
        { 'Retry-After': '42' },
      ),
    )
    vi.stubGlobal('fetch', fetchMock)

    await expect(apiRequest('/api/v1/auth/magic-link', { method: 'POST' })).rejects.toMatchObject({
      status: 429,
      code: 'RATE_LIMITED',
      requestId: 'req-1',
      retryable: true,
      retryAfterSeconds: 42,
    })
  })

  it('204 响应返回 undefined', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(null, { status: 204 })))

    await expect(apiRequest('/api/v1/auth/logout', { method: 'POST' })).resolves.toBeUndefined()
  })

  it('401 UNAUTHENTICATED 触发会话过期事件', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        jsonResponse(
          {
            error: {
              code: 'UNAUTHENTICATED',
              message: 'Authentication is required.',
              requestId: 'req-2',
              retryable: false,
            },
          },
          401,
        ),
      ),
    )
    const listener = vi.fn()
    window.addEventListener(AUTH_EXPIRED_EVENT, listener)

    try {
      await expect(apiRequest('/api/v1/auth/me')).rejects.toBeInstanceOf(ApiError)
      expect(listener).toHaveBeenCalledTimes(1)
    } finally {
      window.removeEventListener(AUTH_EXPIRED_EVENT, listener)
    }
  })

  it('网络失败转为可重试的 NETWORK_ERROR', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')))

    await expect(apiRequest('/api/v1/auth/me')).rejects.toMatchObject({
      status: 0,
      code: 'NETWORK_ERROR',
      retryable: true,
    })
  })
})
