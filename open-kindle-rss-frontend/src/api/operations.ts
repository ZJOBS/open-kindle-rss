import { apiRequest } from './client'

export interface SchedulerStatus {
  running: boolean
  registeredJobCount: number
  registeredTriggerCount: number
  earliestNextFireAt: string | null
}

export interface AutomationFlags {
  pollingEnabled: boolean
  contentFetchEnabled: boolean
  deliveryAutomationEnabled: boolean
  deliveryAutoSendEnabled: boolean
  recoveryEnabled: boolean
  cleanupEnabled: boolean
}

export interface FeedSourceStatusSummary {
  totalSources: number
  activeSources: number
  disabledSources: number
  invalidSources: number
  idleSources: number
  pollingSources: number
  retryWaitSources: number
  sourcesWithFailures: number
  stalePollingLeases: number
}

export interface ContentStatusSummary {
  totalContents: number
  pending: number
  fetching: number
  ready: number
  unavailable: number
  retryWait: number
  staleFetchingLeases: number
}

export interface DeliveryBatchCounts {
  planned: number
  building: number
  ready: number
  sending: number
  sent: number
  partial: number
  failed: number
  uncertain: number
  cancelled: number
}

export interface DeliverySafetyStatus {
  autoDeliveryPaused: boolean
  pauseReason: string | null
  pausedAt: string | null
  updatedAt: string
  lastResumedAt: string | null
  batchCounts: DeliveryBatchCounts
}

export interface MailConfigurationStatus {
  smtpHostConfigured: boolean
  fromAddressConfigured: boolean
  configured: boolean
}

export interface StorageVolumeStatus {
  available: boolean
  usableBytes: number
  totalBytes: number
}

export interface StorageStatusSummary {
  artifactVolume: StorageVolumeStatus
  temporaryVolume: StorageVolumeStatus
}

export interface BackupStatusSummary {
  available: boolean
  lastBackupAt: string | null
  ageSeconds: number | null
  maxAgeSeconds: number
  overdue: boolean
}

export interface CleanupRunSummary {
  runId: string
  mode: string
  triggerType: string
  startedAt: string
  finishedAt: string | null
  totalCandidates: number
  totalAffected: number
  failures: number
}

export interface OperationsStatus {
  observedAt: string
  scheduler: SchedulerStatus
  automation: AutomationFlags
  feeds: FeedSourceStatusSummary
  content: ContentStatusSummary
  deliverySafety: DeliverySafetyStatus
  mail: MailConfigurationStatus
  storage: StorageStatusSummary
  backup: BackupStatusSummary
  latestCleanup: CleanupRunSummary | null
}

export interface OperationsDiagnostics {
  observedAt: string
  application: {
    name: string
    version: string
    javaVersion: string
  }
  database: {
    available: boolean
    productName: string | null
    productVersion: string | null
  }
  migrations: {
    available: boolean
    currentVersion: string | null
    appliedCount: number
    pendingCount: number
    upToDate: boolean
  }
  health: {
    livenessStatus: string
    readinessStatus: string
  }
  status: OperationsStatus | null
}

export interface CleanupCategoryResult {
  candidateCount: number
  candidateIds: string[]
  truncated: boolean
  affectedCount: number
  failedCount: number
}

export interface CleanupRunReport {
  runId: string
  mode: string
  triggerType: string
  runAt: string
  batchSize: number
  loginTokens: CleanupCategoryResult
  sessions: CleanupCategoryResult
  pollRuns: CleanupCategoryResult
  articleContents: CleanupCategoryResult
  feedEntries: CleanupCategoryResult
  artifacts: CleanupCategoryResult
  tempFiles: CleanupCategoryResult
  totalCandidates: number
  totalAffected: number
  failures: number
}

export interface DeliveryBacklogStatus {
  observedAt: string
  planConfigured: boolean
  planEnabled: boolean
  nextWindowStart: string | null
  nextWindowEnd: string | null
  maxBacklogWindows: number
  pendingWindows: number
  backlogHeld: boolean
  backlogHoldSince: string | null
  backlogReleasedThrough: string | null
  lastReleasedAt: string | null
}

export interface PrivacyDeletionPreview {
  observedAt: string
  loginTokens: number
  sessions: number
  subscriptions: number
  feedGroups: number
  filterRules: number
  favorites: number
  deliveryPlans: number
  deliveryBatches: number
  deliveryBatchItems: number
  deliveryAttempts: number
  deliveryScheduleRuns: number
  deliveryBacklogReleases: number
  deliveryResendLinksToUnlink: number
  artifactFiles: number
}

export interface PrivacyDeletionReport {
  deletedAt: string
  accountAnonymized: boolean
  loginTokens: number
  sessions: number
  subscriptions: number
  feedGroups: number
  filterRules: number
  favorites: number
  deliveryPlans: number
  deliveryBatches: number
  deliveryBatchItems: number
  deliveryAttempts: number
  deliveryScheduleRuns: number
  deliveryBacklogReleases: number
  deliveryResendLinksUnlinked: number
  artifactFiles: number
}

export interface RecoveryReport {
  runAt: string
  stalePollLeases: number
  staleContentLeases: number
  staleBuildLeases: number
  staleSendingLeases: number
  reconciledSendingBatches: number
  failures: number
}

export function getOperationsStatus(): Promise<OperationsStatus> {
  return apiRequest<OperationsStatus>('/api/v1/operations/status')
}

export function getOperationsDiagnostics(): Promise<OperationsDiagnostics> {
  return apiRequest<OperationsDiagnostics>('/api/v1/operations/diagnostics')
}

export function getDeliverySafetyStatus(): Promise<DeliverySafetyStatus> {
  return apiRequest<DeliverySafetyStatus>('/api/v1/operations/delivery-safety')
}

export function pauseDeliverySafety(csrfToken: string): Promise<DeliverySafetyStatus> {
  return apiRequest<DeliverySafetyStatus>('/api/v1/operations/delivery-safety/pause', {
    method: 'POST',
    csrfToken,
  })
}

export function resumeDeliverySafety(csrfToken: string): Promise<DeliverySafetyStatus> {
  return apiRequest<DeliverySafetyStatus>('/api/v1/operations/delivery-safety/resume', {
    method: 'POST',
    body: { confirmBacklogReviewed: true },
    csrfToken,
  })
}

export function runRecoveryScan(csrfToken: string): Promise<RecoveryReport> {
  return apiRequest<RecoveryReport>('/api/v1/operations/recovery/run', {
    method: 'POST',
    csrfToken,
  })
}

export function runCleanupDryRun(csrfToken: string): Promise<CleanupRunReport> {
  return apiRequest<CleanupRunReport>('/api/v1/operations/cleanup/dry-run', {
    method: 'POST',
    csrfToken,
  })
}

export function applyCleanup(csrfToken: string): Promise<CleanupRunReport> {
  return apiRequest<CleanupRunReport>('/api/v1/operations/cleanup/apply', {
    method: 'POST',
    body: { confirmApply: true },
    csrfToken,
  })
}

export function getDeliveryBacklog(): Promise<DeliveryBacklogStatus> {
  return apiRequest<DeliveryBacklogStatus>('/api/v1/operations/delivery-backlog')
}

export function releaseDeliveryBacklog(csrfToken: string): Promise<DeliveryBacklogStatus> {
  return apiRequest<DeliveryBacklogStatus>('/api/v1/operations/delivery-backlog/release', {
    method: 'POST',
    body: { confirmBacklogReviewed: true },
    csrfToken,
  })
}

export function getPrivacyDeletionPreview(): Promise<PrivacyDeletionPreview> {
  return apiRequest<PrivacyDeletionPreview>('/api/v1/operations/privacy/deletion-preview')
}

export function deleteMyPersonalData(csrfToken: string): Promise<PrivacyDeletionReport> {
  return apiRequest<PrivacyDeletionReport>('/api/v1/operations/privacy/delete', {
    method: 'POST',
    body: { confirmDelete: true },
    csrfToken,
  })
}
