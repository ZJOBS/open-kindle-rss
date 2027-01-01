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
  headers?: Record<string, string>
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
  if (options.headers) {
    Object.assign(headers, options.headers)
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
    const error = buildHttpError(response, payload)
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

export interface ApiDownload {
  blob: Blob
  fileName: string | null
}

function parseDownloadFileName(header: string | null): string | null {
  if (!header) {
    return null
  }
  const utf8 = /filename\*=UTF-8''([^;]+)/i.exec(header)?.[1]
  if (utf8) {
    try {
      return decodeURIComponent(utf8)
    } catch {
      return utf8
    }
  }
  const ascii = /filename="([^"]+)"/i.exec(header)?.[1]
  return ascii ?? null
}

function buildHttpError(response: Response, payload: unknown): ApiError {
  const envelope = isApiErrorEnvelope(payload) ? payload.error : null
  return new ApiError(
    response.status,
    envelope?.code ?? 'HTTP_ERROR',
    envelope?.message ?? `请求失败（HTTP ${response.status}）`,
    envelope?.requestId ?? null,
    envelope?.retryable ?? false,
    parseRetryAfter(response.headers.get('Retry-After')),
  )
}

/** 受保护文件下载：沿用会话 Cookie 与统一错误包络，失败时抛出 ApiError。 */
export async function apiDownload(path: string, signal?: AbortSignal): Promise<ApiDownload> {
  let response: Response
  try {
    response = await fetch(path, {
      headers: { Accept: 'application/epub+zip, application/json' },
      credentials: 'same-origin',
      signal,
    })
  } catch (cause) {
    if (cause instanceof DOMException && cause.name === 'AbortError') {
      throw cause
    }
    throw new ApiError(0, 'NETWORK_ERROR', '无法连接服务器，请稍后重试。', null, true, null)
  }

  if (!response.ok) {
    const rawBody = await response.text()
    let payload: unknown = null
    if (rawBody) {
      try {
        payload = JSON.parse(rawBody)
      } catch {
        payload = null
      }
    }
    const error = buildHttpError(response, payload)
    if (error.status === 401 && error.code === 'UNAUTHENTICATED' && typeof window !== 'undefined') {
      window.dispatchEvent(new Event(AUTH_EXPIRED_EVENT))
    }
    throw error
  }

  return {
    blob: await response.blob(),
    fileName: parseDownloadFileName(response.headers.get('Content-Disposition')),
  }
}
