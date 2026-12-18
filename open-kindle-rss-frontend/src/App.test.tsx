import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { StrictMode } from 'react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import App from './App'
import { AuthProvider } from './auth/AuthProvider'
import { VerifyPage } from './pages/VerifyPage'

function jsonResponse(body: unknown, status: number, headers?: Record<string, string>): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json', ...headers },
  })
}

const unauthenticated = () =>
  jsonResponse(
    {
      error: {
        code: 'UNAUTHENTICATED',
        message: 'Authentication is required.',
        requestId: 'req-me',
        retryable: false,
      },
    },
    401,
  )

function mockFetch(handler: (url: string, init?: RequestInit) => Response | Promise<Response>) {
  const fetchMock = vi.fn((input: RequestInfo | URL, init?: RequestInit) =>
    handler(String(input), init),
  )
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

describe('SPA 认证流程', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('未登录访问首页时重定向到登录页', async () => {
    mockFetch(() => unauthenticated())

    render(
      <MemoryRouter initialEntries={['/']}>
        <AuthProvider>
          <App />
        </AuthProvider>
      </MemoryRouter>,
    )

    expect(await screen.findByText('登录 Open Kindle RSS')).toBeTruthy()
    expect(await screen.findByRole('button', { name: '发送登录链接' })).toBeTruthy()
  })

  it('登录请求 429 时显示 Retry-After 等待提示', async () => {
    const user = userEvent.setup()
    mockFetch((url) => {
      if (url === '/api/v1/auth/me') {
        return unauthenticated()
      }
      if (url === '/api/v1/auth/magic-link') {
        return jsonResponse(
          {
            error: {
              code: 'RATE_LIMITED',
              message: 'Too many requests',
              requestId: 'req-rate',
              retryable: true,
            },
          },
          429,
          { 'Retry-After': '42' },
        )
      }
      return jsonResponse({}, 404)
    })

    render(
      <MemoryRouter initialEntries={['/login']}>
        <AuthProvider>
          <App />
        </AuthProvider>
      </MemoryRouter>,
    )

    const emailInput = await screen.findByLabelText('邮箱')
    await user.type(emailInput, 'reader@example.com')
    await user.click(screen.getByRole('button', { name: '发送登录链接' }))

    expect(await screen.findByText('请求过于频繁，请在约 42 秒后重试。')).toBeTruthy()
  })

  it('登录请求成功后展示防枚举确认文案', async () => {
    const user = userEvent.setup()
    mockFetch((url) => {
      if (url === '/api/v1/auth/me') {
        return unauthenticated()
      }
      if (url === '/api/v1/auth/magic-link') {
        return jsonResponse(
          { message: 'If the address is allowed, a sign-in link has been sent.' },
          202,
        )
      }
      return jsonResponse({}, 404)
    })

    render(
      <MemoryRouter initialEntries={['/login']}>
        <AuthProvider>
          <App />
        </AuthProvider>
      </MemoryRouter>,
    )

    const emailInput = await screen.findByLabelText('邮箱')
    await user.type(emailInput, 'reader@example.com')
    await user.click(screen.getByRole('button', { name: '发送登录链接' }))

    expect(await screen.findByText('登录邮件已发送')).toBeTruthy()
  })

  it('验证页只提交一次 token 并立即从地址栏清除', async () => {
    window.history.replaceState({}, '', '/auth/verify?token=secret-one-time-token')
    const fetchMock = mockFetch((url) => {
      if (url === '/api/v1/auth/me') {
        return unauthenticated()
      }
      if (url === '/api/v1/auth/verify') {
        return jsonResponse(
          {
            user: { id: 'user-1', email: 'reader@example.com' },
            session: { expiresAt: '2027-01-01T00:00:00Z' },
            csrfToken: 'csrf-token',
          },
          200,
        )
      }
      return jsonResponse({}, 404)
    })

    render(
      <StrictMode>
        <MemoryRouter initialEntries={['/auth/verify?token=secret-one-time-token']}>
          <AuthProvider>
            <Routes>
              <Route path="/auth/verify" element={<VerifyPage />} />
              <Route path="/" element={<div>受保护首页</div>} />
            </Routes>
          </AuthProvider>
        </MemoryRouter>
      </StrictMode>,
    )

    await waitFor(() => {
      expect(screen.getByText('受保护首页')).toBeTruthy()
    })
    expect(window.location.search).toBe('')
    const verifyCalls = fetchMock.mock.calls.filter(
      ([url]) => String(url) === '/api/v1/auth/verify',
    )
    expect(verifyCalls).toHaveLength(1)
    expect(verifyCalls[0]?.[1]?.body).toBe(JSON.stringify({ token: 'secret-one-time-token' }))
  })
})
