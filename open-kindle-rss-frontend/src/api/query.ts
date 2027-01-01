export type QueryValue = string | number | boolean | null | undefined

export function buildQuery(params: Record<string, QueryValue>): string {
  const search = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value === null || value === undefined || value === '') {
      continue
    }
    search.set(key, String(value))
  }
  const query = search.toString()
  return query ? `?${query}` : ''
}

export function requireCsrf(csrfToken: string | null): string {
  if (!csrfToken) {
    throw new Error('缺少 CSRF 令牌，请刷新页面后重试。')
  }
  return csrfToken
}
