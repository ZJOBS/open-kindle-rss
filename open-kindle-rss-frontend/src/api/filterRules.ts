import { apiRequest } from './client'
import type { EntrySummary } from './entries'

export type FilterField = 'TITLE' | 'AUTHOR' | 'SUMMARY' | 'BODY'
export type FilterOperator = 'CONTAINS' | 'NOT_CONTAINS' | 'EQUALS'

export interface FilterRuleView {
  id: string
  subscriptionId: string | null
  name: string
  field: FilterField
  operator: FilterOperator
  value: string
  enabled: boolean
  position: number
  createdAt: string
  updatedAt: string
}

export interface FilterRuleListResponse {
  items: FilterRuleView[]
}

export interface FilterRuleResponse {
  rule: FilterRuleView
}

export interface FilterRuleInput {
  subscriptionId?: string | null
  name: string
  field: FilterField
  operator: FilterOperator
  value: string
  enabled?: boolean
  position?: number
}

export interface FilterPreviewItem {
  entry: EntrySummary
  excluded: boolean
  matchedRuleIds: string[]
}

export interface FilterPreviewView {
  enabledRuleCount: number
  items: FilterPreviewItem[]
  summary: {
    evaluated: number
    excluded: number
    included: number
  }
}

export function listFilterRules(): Promise<FilterRuleListResponse> {
  return apiRequest<FilterRuleListResponse>('/api/v1/filter-rules')
}

export function createFilterRule(
  input: FilterRuleInput,
  csrfToken: string,
): Promise<FilterRuleResponse> {
  return apiRequest<FilterRuleResponse>('/api/v1/filter-rules', {
    method: 'POST',
    body: input,
    csrfToken,
  })
}

export function updateFilterRule(
  id: string,
  changes: Partial<FilterRuleInput>,
  csrfToken: string,
): Promise<FilterRuleResponse> {
  return apiRequest<FilterRuleResponse>(`/api/v1/filter-rules/${id}`, {
    method: 'PATCH',
    body: changes,
    csrfToken,
  })
}

export function deleteFilterRule(id: string, csrfToken: string): Promise<void> {
  return apiRequest<void>(`/api/v1/filter-rules/${id}`, {
    method: 'DELETE',
    csrfToken,
  })
}

export function previewFilterRules(limit: number, csrfToken: string): Promise<FilterPreviewView> {
  return apiRequest<FilterPreviewView>('/api/v1/filter-rules/preview', {
    method: 'POST',
    body: { limit },
    csrfToken,
  })
}
