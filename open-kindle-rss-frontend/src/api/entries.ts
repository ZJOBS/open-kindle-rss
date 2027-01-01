import { apiRequest } from './client'
import { buildQuery } from './query'

export interface EntrySummary {
  id: string
  feedSourceId: string
  sourceTitle: string | null
  sourceSiteUrl: string | null
  title: string
  author: string | null
  summary: string | null
  canonicalUrl: string | null
  publishedAt: string | null
  firstSeenAt: string
  lastSeenAt: string
  favorite: boolean
}

export interface EntryPageResponse {
  items: EntrySummary[]
  nextCursor: string | null
}

export interface ArticleContentView {
  status: string
  sanitizedHtml: string | null
  plainText: string | null
  extractorName: string | null
  processorVersion: string | null
  fetchedAt: string | null
  attemptCount: number
  nextAttemptAt: string | null
  lastErrorCode: string | null
  retryable: boolean
}

export interface EntryDetail extends EntrySummary {
  content: ArticleContentView
}

export interface EntryResponse {
  entry: EntryDetail
}

export interface RetryResponse {
  content: ArticleContentView
}

export interface FavoriteResponse {
  entryId: string
  favorite: boolean
}

export function listEntries(params: {
  query?: string
  feedSourceId?: string
  from?: string
  to?: string
  favorite?: boolean
  limit?: number
  cursor?: string | null
}): Promise<EntryPageResponse> {
  return apiRequest<EntryPageResponse>(
    `/api/v1/entries${buildQuery({
      query: params.query?.trim(),
      feedSourceId: params.feedSourceId,
      from: params.from,
      to: params.to,
      favorite: params.favorite,
      limit: params.limit,
      cursor: params.cursor,
    })}`,
  )
}

export function listFavorites(params: {
  limit?: number
  cursor?: string | null
}): Promise<EntryPageResponse> {
  return apiRequest<EntryPageResponse>(
    `/api/v1/favorites${buildQuery({ limit: params.limit, cursor: params.cursor })}`,
  )
}

export function getEntry(id: string): Promise<EntryResponse> {
  return apiRequest<EntryResponse>(`/api/v1/entries/${id}`)
}

export function setEntryFavorite(
  id: string,
  favorite: boolean,
  csrfToken: string,
): Promise<FavoriteResponse | void> {
  if (favorite) {
    return apiRequest<FavoriteResponse>(`/api/v1/entries/${id}/favorite`, {
      method: 'PUT',
      csrfToken,
    })
  }
  return apiRequest<void>(`/api/v1/entries/${id}/favorite`, {
    method: 'DELETE',
    csrfToken,
  })
}

export function retryEntryContent(id: string, csrfToken: string): Promise<RetryResponse> {
  return apiRequest<RetryResponse>(`/api/v1/entries/${id}/content/retry`, {
    method: 'POST',
    csrfToken,
  })
}
