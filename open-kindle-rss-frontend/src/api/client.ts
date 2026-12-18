export const AUTH_EXPIRED_EVENT = 'okr:auth-expired'

interface ApiErrorEnvelope {
  error: {
    code: string
    message: string
    requestId?: string
    retryable?: boolean
  }
}

export class ApiError extends Error {
  readonly status: number
  readonly code: string
  readonly requestId: string | null
  readonly retryable: boolean
  readonly retryAfterSeconds: number | null

  constructor(
    status: number,
    code: string,
    message: string,
    requestId: string | null,
    retryable: boolean,
    retryAfterSeconds: number | null,
  ) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.requestId = requestId
    this.retryable = retryable
    this.retryAfterSeconds = retryAfterSeconds
  }
}

interface ApiRequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'
  body?: unknown
  csrfToken?: string
  signal?: AbortSignal
}

function isApiErrorEnvelope(value: unknown): value is ApiErrorEnvelope {
  if (typeof value !== 'object' || value === null || !('error' in value)) {
    return false
  }
  const error = (value as { error: unknown }).error
  return (
    typeof error === 'object' &&
    error !== null &&
    typeof (error as { code?: unknown }).code === 'string' &&
    typeof (error as { message?: unknown }).message === 'string'
  )
}

function parseRetryAfter(value: string | null): number | null {
  if (value === null || !/^\d+$/.test(value)) {
    return null
  }
  const seconds = Number(value)
  return seconds > 0 ? seconds : null
}

export async function apiRequest<T>(path: string, options: ApiRequestOptions = {}): Promise<T> {
  const method = options.method ?? 'GET'
  const headers: Record<string, string> = { Accept: 'application/json' }
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json'
  }
  if (options.csrfToken) {
    headers['X-CSRF-Token'] = options.csrfToken
  }

  let response: Response
  try {
    response = await fetch(path, {
      method,
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
      credentials: 'same-origin',
      signal: options.signal,
    })
  } catch (cause) {
    if (cause instanceof DOMException && cause.name === 'AbortError') {
      throw cause
    }
    throw new ApiError(0, 'NETWORK_ERROR', '无法连接服务器，请稍后重试。', null, true, null)
  }

  if (response.status === 204) {
    return undefined as T
  }

  const rawBody = await response.text()
  let payload: unknown = null
  if (rawBody) {
    try {
      payload = JSON.parse(rawBody)
    } catch {
      payload = null
    }
  }

  if (!response.ok) {
    const envelope = isApiErrorEnvelope(payload) ? payload.error : null
    const error = new ApiError(
      response.status,
      envelope?.code ?? 'HTTP_ERROR',
      envelope?.message ?? `请求失败（HTTP ${response.status}）`,
      envelope?.requestId ?? null,
      envelope?.retryable ?? false,
      parseRetryAfter(response.headers.get('Retry-After')),
    )
    if (error.status === 401 && error.code === 'UNAUTHENTICATED' && typeof window !== 'undefined') {
      window.dispatchEvent(new Event(AUTH_EXPIRED_EVENT))
    }
    throw error
  }

  if (payload === null && rawBody) {
    throw new ApiError(500, 'INVALID_RESPONSE', '服务器返回了无法解析的响应。', null, false, null)
  }
  return payload as T
}
