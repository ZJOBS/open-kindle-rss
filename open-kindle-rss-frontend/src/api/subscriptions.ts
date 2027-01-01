import { apiRequest } from './client'

export interface SubscriptionView {
  id: string
  feedSourceId: string
  feedUrl: string
  siteUrl: string | null
  title: string | null
  description: string | null
  enabled: boolean
  displayName: string | null
  groupId: string | null
  feedStatus: string
  pollStatus: string
  lastPolledAt: string | null
  nextPollAt: string | null
  failureCount: number
  lastErrorCode: string | null
  createdAt: string
  updatedAt: string
}

export interface SubscriptionListResponse {
  items: SubscriptionView[]
}

export interface SubscriptionResponse {
  subscription: SubscriptionView
}

export interface SubscriptionCreateResponse {
  subscription: SubscriptionView
  created: boolean
}

export interface SubscriptionStatusResponse {
  subscription: SubscriptionView
  entryCount: number
}

export interface PollOutcome {
  pollRunId: string
  feedSourceId: string
  status: string
  httpStatus: number | null
  entriesSeen: number | null
  entriesInserted: number | null
  errorCode: string | null
  polledAt: string
  etag: string | null
  lastModified: string | null
}

export interface RefreshResponse {
  poll: PollOutcome
}

export function listSubscriptions(): Promise<SubscriptionListResponse> {
  return apiRequest<SubscriptionListResponse>('/api/v1/subscriptions')
}

export function createSubscription(
  feedSourceId: string,
  csrfToken: string,
  displayName?: string,
): Promise<SubscriptionCreateResponse> {
  return apiRequest<SubscriptionCreateResponse>('/api/v1/subscriptions', {
    method: 'POST',
    body: { feedSourceId, displayName: displayName?.trim() || null },
    csrfToken,
  })
}

export function updateSubscription(
  id: string,
  changes: { enabled?: boolean; displayName?: string | null },
  csrfToken: string,
): Promise<SubscriptionResponse> {
  return apiRequest<SubscriptionResponse>(`/api/v1/subscriptions/${id}`, {
    method: 'PATCH',
    body: changes,
    csrfToken,
  })
}

export function deleteSubscription(id: string, csrfToken: string): Promise<void> {
  return apiRequest<void>(`/api/v1/subscriptions/${id}`, {
    method: 'DELETE',
    csrfToken,
  })
}

export function refreshSubscription(id: string, csrfToken: string): Promise<RefreshResponse> {
  return apiRequest<RefreshResponse>(`/api/v1/subscriptions/${id}/refresh`, {
    method: 'POST',
    csrfToken,
  })
}

export function getSubscriptionStatus(id: string): Promise<SubscriptionStatusResponse> {
  return apiRequest<SubscriptionStatusResponse>(`/api/v1/subscriptions/${id}/status`)
}
