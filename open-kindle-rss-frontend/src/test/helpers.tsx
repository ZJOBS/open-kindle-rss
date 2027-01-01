import { render } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { vi } from 'vitest'
import App from '../App'
import { AuthProvider } from '../auth/AuthProvider'

export function jsonResponse(
  body: unknown,
  status = 200,
  headers?: Record<string, string>,
): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json', ...headers },
  })
}

export interface MockRequest {
  url: URL
  pathname: string
  method: string
  headers: Record<string, string>
  body: unknown
}

type Handler = (request: MockRequest) => Response | Promise<Response> | undefined

function normalizeHeaders(init?: RequestInit): Record<string, string> {
  const headers: Record<string, string> = {}
  const source = init?.headers
  if (!source) {
    return headers
  }
  if (source instanceof Headers) {
    source.forEach((value, key) => {
      headers[key] = value
    })
    return headers
  }
  if (Array.isArray(source)) {
    for (const [key, value] of source) {
      headers[key] = value
    }
    return headers
  }
  for (const [key, value] of Object.entries(source)) {
    if (typeof value === 'string') {
      headers[key] = value
    }
  }
  return headers
}

export function mockFetch(handler: Handler, authenticated = true) {
  const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(String(input), 'http://localhost')
    let body: unknown = undefined
    if (typeof init?.body === 'string') {
      try {
        body = JSON.parse(init.body)
      } catch {
        body = init.body
      }
    }
    const request: MockRequest = {
      url,
      pathname: url.pathname,
      method: (init?.method ?? 'GET').toUpperCase(),
      headers: normalizeHeaders(init),
      body,
    }
    const handled = await handler(request)
    if (handled) {
      return handled
    }
    if (request.pathname === '/api/v1/auth/me') {
      if (!authenticated) {
        return jsonResponse(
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
      }
      return jsonResponse({
        user: { id: 'user-1', email: 'reader@example.com' },
        session: { expiresAt: '2099-01-01T00:00:00Z' },
        csrfToken: 'csrf-token',
      })
    }
    return jsonResponse(
      {
        error: {
          code: 'NOT_MOCKED',
          message: `Unmocked ${request.method} ${request.pathname}`,
          requestId: 'test',
          retryable: false,
        },
      },
      404,
    )
  })
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

export function renderApp(initialEntry: string, handler: Handler) {
  const fetchMock = mockFetch(handler)
  const view = render(
    <MemoryRouter initialEntries={[initialEntry]}>
      <AuthProvider>
        <App />
      </AuthProvider>
    </MemoryRouter>,
  )
  return { fetchMock, ...view }
}
