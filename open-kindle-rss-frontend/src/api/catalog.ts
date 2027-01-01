import { apiRequest } from './client'
import { buildQuery } from './query'

export interface CatalogFeedView {
  id: string
  feedUrl: string
  siteUrl: string | null
  title: string | null
  description: string | null
  language: string | null
  status: string
  subscribed: boolean
  subscriptionId: string | null
  lastPolledAt: string | null
  nextPollAt: string | null
  failureCount: number
  lastErrorCode: string | null
  createdAt: string
  updatedAt: string
}

export interface CatalogPageResponse {
  items: CatalogFeedView[]
  nextCursor: string | null
}

export interface FeedSourceView {
  id: string
  feedUrl: string
  siteUrl: string | null
  title: string | null
  description: string | null
  language: string | null
  status: string
  createdAt: string
  updatedAt: string
}

export interface DiscoverResponse {
  source: FeedSourceView
  created: boolean
}

export function listCatalogFeeds(params: {
  query?: string
  limit?: number
  cursor?: string | null
}): Promise<CatalogPageResponse> {
  return apiRequest<CatalogPageResponse>(
    `/api/v1/catalog/feeds${buildQuery({
      query: params.query?.trim(),
      limit: params.limit,
      cursor: params.cursor,
    })}`,
  )
}

export function discoverFeed(url: string, csrfToken: string): Promise<DiscoverResponse> {
  return apiRequest<DiscoverResponse>('/api/v1/catalog/discover', {
    method: 'POST',
    body: { url },
    csrfToken,
  })
}
