import { apiDownload, apiRequest, type ApiDownload } from './client'
import { buildQuery } from './query'
import type { EntrySummary } from './entries'

export interface DeliveryPlanView {
  id: string
  enabled: boolean
  kindleEmailMasked: string
  timezone: string
  localTime: string
  scheduleConfig: {
    windowPolicy: string
  }
  ruleVersion: number
  planVersion: number
  updatedAt: string
}

export interface DeliveryPlanResponse {
  plan: DeliveryPlanView
}

export interface SaveDeliveryPlanInput {
  enabled: boolean
  kindleEmail: string
  timezone: string
  localTime: string
  scheduleConfig?: { windowPolicy: string }
}

export interface DeliveryPreviewItem {
  entry: EntrySummary
  contentSource: string
  contentChars: number
  estimatedBytes: number
}

export interface DeliveryPreviewView {
  planVersion: number
  ruleVersion: number
  windowPolicy: string
  timezone: string
  windowStart: string
  windowEnd: string
  enabledRuleCount: number
  maxItems: number
  maxEpubBytes: number
  items: DeliveryPreviewItem[]
  summary: {
    windowEntries: number
    excludedByRules: number
    included: number
    truncated: boolean
    scanTruncated: boolean
    estimatedEpubBytes: number
    exceedsMaxEpubBytes: boolean
  }
}

export interface DeliveryBatchView {
  id: string
  triggerType: string
  status: string
  windowStart: string
  windowEnd: string
  timezone: string
  planVersion: number
  createdAt: string
  buildStartedAt: string | null
  readyAt: string | null
  sentAt: string | null
  itemCount: number
  epubFilename: string | null
  epubSha256: string | null
  epubSizeBytes: number | null
  epubGeneratorVersion: string | null
  epubTemplateVersion: string | null
  lastErrorCode: string | null
  resentFromBatchId: string | null
}

export interface DeliveryBatchItemView {
  feedEntryId: string
  ordinal: number
  title: string
  author: string | null
  sourceTitle: string | null
  url: string | null
  publishedAt: string | null
  contentSource: string
  contentChars: number
}

export interface DeliveryAttemptView {
  id: string
  attemptNo: number
  status: string
  startedAt: string | null
  finishedAt: string | null
  smtpMessageId: string | null
  errorCode: string | null
  sanitizedDetail: string | null
}

export interface DeliveryBatchDetail {
  batch: DeliveryBatchView
  items: DeliveryBatchItemView[]
  attempts: DeliveryAttemptView[]
}

export interface DeliveryBatchPage {
  items: DeliveryBatchView[]
  nextCursor: string | null
}

export function getDeliveryPlan(): Promise<DeliveryPlanResponse> {
  return apiRequest<DeliveryPlanResponse>('/api/v1/delivery-plan')
}

export function saveDeliveryPlan(
  input: SaveDeliveryPlanInput,
  csrfToken: string,
): Promise<DeliveryPlanResponse> {
  return apiRequest<DeliveryPlanResponse>('/api/v1/delivery-plan', {
    method: 'PUT',
    body: input,
    csrfToken,
  })
}

export function previewDelivery(csrfToken: string): Promise<DeliveryPreviewView> {
  return apiRequest<DeliveryPreviewView>('/api/v1/delivery/preview', {
    method: 'POST',
    body: {},
    csrfToken,
  })
}

export function listDeliveryBatches(params: {
  limit?: number
  cursor?: string | null
}): Promise<DeliveryBatchPage> {
  return apiRequest<DeliveryBatchPage>(
    `/api/v1/delivery/batches${buildQuery({ limit: params.limit, cursor: params.cursor })}`,
  )
}

export function createDeliveryBatch(
  idempotencyKey: string,
  csrfToken: string,
): Promise<DeliveryBatchDetail> {
  return apiRequest<DeliveryBatchDetail>('/api/v1/delivery/batches', {
    method: 'POST',
    body: {},
    csrfToken,
    headers: { 'Idempotency-Key': idempotencyKey },
  })
}

export function getDeliveryBatch(id: string): Promise<DeliveryBatchDetail> {
  return apiRequest<DeliveryBatchDetail>(`/api/v1/delivery/batches/${id}`)
}

export function cancelDeliveryBatch(id: string, csrfToken: string): Promise<DeliveryBatchDetail> {
  return apiRequest<DeliveryBatchDetail>(`/api/v1/delivery/batches/${id}/cancel`, {
    method: 'POST',
    csrfToken,
  })
}

export function sendDeliveryBatch(
  id: string,
  csrfToken: string,
  confirmResend = false,
): Promise<DeliveryBatchDetail> {
  return apiRequest<DeliveryBatchDetail>(`/api/v1/delivery/batches/${id}/send`, {
    method: 'POST',
    body: confirmResend ? { confirmResend: true } : {},
    csrfToken,
  })
}

export function downloadDeliveryBatch(id: string): Promise<ApiDownload> {
  return apiDownload(`/api/v1/delivery/batches/${id}/download`)
}
