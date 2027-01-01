import type { CatalogFeedView, FeedSourceView } from '../api/catalog'
import type { DeliveryBatchDetail, DeliveryBatchView, DeliveryPlanView } from '../api/delivery'
import type { EntryDetail, EntrySummary } from '../api/entries'
import type { FilterPreviewView, FilterRuleView } from '../api/filterRules'
import type {
  CleanupRunReport,
  DeliveryBacklogStatus,
  OperationsDiagnostics,
  OperationsStatus,
  PrivacyDeletionPreview,
  PrivacyDeletionReport,
  RecoveryReport,
} from '../api/operations'
import type { SubscriptionView } from '../api/subscriptions'

export const entryId = '11111111-1111-4111-8111-111111111111'
export const subscriptionId = '22222222-2222-4222-8222-222222222222'
export const batchId = '959d25f0-de41-43e0-9d98-1c7013da3266'
export const ruleId = '44444444-4444-4444-8444-444444444444'
export const feedSourceId = '55555555-5555-4555-8555-555555555555'

export const entrySummary: EntrySummary = {
  id: entryId,
  feedSourceId,
  sourceTitle: '钛媒体',
  sourceSiteUrl: 'https://example.com',
  title: '测试文章标题',
  author: '作者甲',
  summary: '这是一段测试摘要。',
  canonicalUrl: 'https://example.com/articles/1',
  publishedAt: '2026-12-31T10:00:00Z',
  firstSeenAt: '2026-12-31T10:05:00Z',
  lastSeenAt: '2027-01-01T08:00:00Z',
  favorite: false,
}

export const entryDetail: EntryDetail = {
  ...entrySummary,
  content: {
    status: 'READY',
    sanitizedHtml: '<p>这是正文纯文本内容。</p>',
    plainText: '这是正文纯文本内容。',
    extractorName: 'readability',
    processorVersion: '1.0',
    fetchedAt: '2027-01-01T08:10:00Z',
    attemptCount: 1,
    nextAttemptAt: null,
    lastErrorCode: null,
    retryable: false,
  },
}

export const subscriptionView: SubscriptionView = {
  id: subscriptionId,
  feedSourceId,
  feedUrl: 'https://example.com/feed.xml',
  siteUrl: 'https://example.com',
  title: '钛媒体',
  description: '测试订阅源',
  enabled: true,
  displayName: null,
  groupId: null,
  feedStatus: 'ACTIVE',
  pollStatus: 'IDLE',
  lastPolledAt: '2027-01-01T08:00:00Z',
  nextPollAt: '2027-01-01T09:00:00Z',
  failureCount: 0,
  lastErrorCode: null,
  createdAt: '2026-12-01T00:00:00Z',
  updatedAt: '2027-01-01T08:00:00Z',
}

export const catalogFeedView: CatalogFeedView = {
  id: feedSourceId,
  feedUrl: 'https://example.org/feed.xml',
  siteUrl: 'https://example.org',
  title: '示例来源',
  description: '目录中的示例来源',
  language: 'zh-CN',
  status: 'ACTIVE',
  subscribed: false,
  subscriptionId: null,
  lastPolledAt: '2027-01-01T07:00:00Z',
  nextPollAt: null,
  failureCount: 0,
  lastErrorCode: null,
  createdAt: '2026-12-01T00:00:00Z',
  updatedAt: '2027-01-01T07:00:00Z',
}

export const discoveredSource: FeedSourceView = {
  id: feedSourceId,
  feedUrl: 'https://example.org/feed.xml',
  siteUrl: 'https://example.org',
  title: '示例来源',
  description: '目录中的示例来源',
  language: 'zh-CN',
  status: 'ACTIVE',
  createdAt: '2027-01-01T09:00:00Z',
  updatedAt: '2027-01-01T09:00:00Z',
}

export const deliveryPlanView: DeliveryPlanView = {
  id: '33333333-3333-4333-8333-333333333333',
  enabled: true,
  kindleEmailMasked: 'r***@kindle.com',
  timezone: 'Asia/Shanghai',
  localTime: '23:00:00',
  scheduleConfig: { windowPolicy: 'DAILY_V1' },
  ruleVersion: 1,
  planVersion: 2,
  updatedAt: '2027-01-01T07:30:00Z',
}

export const deliveryBatchSent: DeliveryBatchView = {
  id: batchId,
  triggerType: 'MANUAL',
  status: 'SENT',
  windowStart: '2026-12-31T15:00:00Z',
  windowEnd: '2027-01-01T15:00:00Z',
  timezone: 'Asia/Shanghai',
  planVersion: 2,
  createdAt: '2027-01-01T02:00:00Z',
  buildStartedAt: '2027-01-01T02:00:05Z',
  readyAt: '2027-01-01T02:00:15Z',
  sentAt: '2027-01-01T02:01:00Z',
  itemCount: 19,
  epubFilename: 'open-kindle-rss-2027-01-01.epub',
  epubSha256: 'abc123def456',
  epubSizeBytes: 5450000,
  epubGeneratorVersion: '1.0.0',
  epubTemplateVersion: 'v7',
  lastErrorCode: null,
  resentFromBatchId: null,
}

export const deliveryBatchDetail: DeliveryBatchDetail = {
  batch: deliveryBatchSent,
  items: [
    {
      feedEntryId: entryId,
      ordinal: 0,
      title: '测试文章标题',
      author: '作者甲',
      sourceTitle: '钛媒体',
      url: 'https://example.com/articles/1',
      publishedAt: '2026-12-31T10:00:00Z',
      contentSource: 'FULL_TEXT',
      contentChars: 1200,
    },
  ],
  attempts: [
    {
      id: '66666666-6666-4666-8666-666666666666',
      attemptNo: 1,
      status: 'ACCEPTED',
      startedAt: '2027-01-01T02:00:55Z',
      finishedAt: '2027-01-01T02:01:00Z',
      smtpMessageId: '<msg-1@example.com>',
      errorCode: null,
      sanitizedDetail: null,
    },
  ],
}

export const opsStatus: OperationsStatus = {
  observedAt: '2027-01-01T09:00:00Z',
  scheduler: {
    running: true,
    registeredJobCount: 5,
    registeredTriggerCount: 5,
    earliestNextFireAt: '2027-01-01T15:00:00Z',
  },
  automation: {
    pollingEnabled: true,
    contentFetchEnabled: true,
    deliveryAutomationEnabled: true,
    deliveryAutoSendEnabled: false,
    recoveryEnabled: true,
    cleanupEnabled: true,
  },
  feeds: {
    totalSources: 8,
    activeSources: 7,
    disabledSources: 1,
    invalidSources: 0,
    idleSources: 6,
    pollingSources: 1,
    retryWaitSources: 1,
    sourcesWithFailures: 1,
    stalePollingLeases: 0,
  },
  content: {
    totalContents: 20,
    pending: 1,
    fetching: 0,
    ready: 18,
    unavailable: 0,
    retryWait: 1,
    staleFetchingLeases: 0,
  },
  deliverySafety: {
    autoDeliveryPaused: false,
    pauseReason: null,
    pausedAt: null,
    updatedAt: '2027-01-01T08:00:00Z',
    lastResumedAt: '2026-12-30T08:00:00Z',
    batchCounts: {
      planned: 0,
      building: 0,
      ready: 1,
      sending: 0,
      sent: 3,
      partial: 0,
      failed: 0,
      uncertain: 0,
      cancelled: 0,
    },
  },
  mail: {
    smtpHostConfigured: true,
    fromAddressConfigured: true,
    configured: true,
  },
  storage: {
    artifactVolume: { available: true, usableBytes: 5_000_000_000, totalBytes: 10_000_000_000 },
    temporaryVolume: { available: true, usableBytes: 2_000_000_000, totalBytes: 4_000_000_000 },
  },
  backup: {
    available: true,
    lastBackupAt: '2027-01-01T03:00:00Z',
    ageSeconds: 21600,
    maxAgeSeconds: 86400,
    overdue: false,
  },
  latestCleanup: null,
}

export const opsDiagnostics: OperationsDiagnostics = {
  observedAt: '2027-01-01T09:00:00Z',
  application: { name: 'open-kindle-rss', version: '0.1.0-SNAPSHOT', javaVersion: '25' },
  database: { available: true, productName: 'PostgreSQL', productVersion: '17.12' },
  migrations: {
    available: true,
    currentVersion: '12',
    appliedCount: 12,
    pendingCount: 0,
    upToDate: true,
  },
  health: { livenessStatus: 'UP', readinessStatus: 'UP' },
  status: opsStatus,
}

export const backlogStatus: DeliveryBacklogStatus = {
  observedAt: '2027-01-01T09:00:00Z',
  planConfigured: true,
  planEnabled: true,
  nextWindowStart: '2027-01-01T15:00:00Z',
  nextWindowEnd: '2027-01-02T15:00:00Z',
  maxBacklogWindows: 3,
  pendingWindows: 0,
  backlogHeld: false,
  backlogHoldSince: null,
  backlogReleasedThrough: null,
  lastReleasedAt: null,
}

export const privacyPreview: PrivacyDeletionPreview = {
  observedAt: '2027-01-01T09:00:00Z',
  loginTokens: 1,
  sessions: 1,
  subscriptions: 1,
  feedGroups: 0,
  filterRules: 1,
  favorites: 0,
  deliveryPlans: 1,
  deliveryBatches: 1,
  deliveryBatchItems: 19,
  deliveryAttempts: 1,
  deliveryScheduleRuns: 0,
  deliveryBacklogReleases: 0,
  deliveryResendLinksToUnlink: 0,
  artifactFiles: 1,
}

export const privacyReport: PrivacyDeletionReport = {
  deletedAt: '2027-01-01T09:05:00Z',
  accountAnonymized: true,
  loginTokens: 1,
  sessions: 1,
  subscriptions: 1,
  feedGroups: 0,
  filterRules: 1,
  favorites: 0,
  deliveryPlans: 1,
  deliveryBatches: 1,
  deliveryBatchItems: 19,
  deliveryAttempts: 1,
  deliveryScheduleRuns: 0,
  deliveryBacklogReleases: 0,
  deliveryResendLinksUnlinked: 0,
  artifactFiles: 1,
}

export const cleanupDryRunReport: CleanupRunReport = {
  runId: '77777777-7777-4777-8777-777777777777',
  mode: 'DRY_RUN',
  triggerType: 'MANUAL',
  runAt: '2027-01-01T09:10:00Z',
  batchSize: 100,
  loginTokens: {
    candidateCount: 1,
    candidateIds: [],
    truncated: false,
    affectedCount: 0,
    failedCount: 0,
  },
  sessions: {
    candidateCount: 0,
    candidateIds: [],
    truncated: false,
    affectedCount: 0,
    failedCount: 0,
  },
  pollRuns: {
    candidateCount: 0,
    candidateIds: [],
    truncated: false,
    affectedCount: 0,
    failedCount: 0,
  },
  articleContents: {
    candidateCount: 2,
    candidateIds: [],
    truncated: false,
    affectedCount: 0,
    failedCount: 0,
  },
  feedEntries: {
    candidateCount: 0,
    candidateIds: [],
    truncated: false,
    affectedCount: 0,
    failedCount: 0,
  },
  artifacts: {
    candidateCount: 1,
    candidateIds: [],
    truncated: false,
    affectedCount: 0,
    failedCount: 0,
  },
  tempFiles: {
    candidateCount: 0,
    candidateIds: [],
    truncated: false,
    affectedCount: 0,
    failedCount: 0,
  },
  totalCandidates: 4,
  totalAffected: 0,
  failures: 0,
}

export const cleanupApplyReport: CleanupRunReport = {
  ...cleanupDryRunReport,
  runId: '88888888-8888-4888-8888-888888888888',
  mode: 'APPLY',
  runAt: '2027-01-01T09:12:00Z',
  loginTokens: { ...cleanupDryRunReport.loginTokens, affectedCount: 1 },
  articleContents: { ...cleanupDryRunReport.articleContents, affectedCount: 2 },
  artifacts: { ...cleanupDryRunReport.artifacts, affectedCount: 1 },
  totalAffected: 4,
}

export const recoveryReport: RecoveryReport = {
  runAt: '2027-01-01T09:15:00Z',
  stalePollLeases: 0,
  staleContentLeases: 1,
  staleBuildLeases: 0,
  staleSendingLeases: 0,
  reconciledSendingBatches: 0,
  failures: 0,
}

export const filterRuleView: FilterRuleView = {
  id: ruleId,
  subscriptionId: null,
  name: '周报过滤',
  field: 'TITLE',
  operator: 'CONTAINS',
  value: '周报',
  enabled: true,
  position: 0,
  createdAt: '2026-12-20T00:00:00Z',
  updatedAt: '2027-01-01T07:00:00Z',
}

export const filterPreviewView: FilterPreviewView = {
  enabledRuleCount: 1,
  items: [
    {
      entry: entrySummary,
      excluded: true,
      matchedRuleIds: [ruleId],
    },
  ],
  summary: { evaluated: 1, excluded: 1, included: 0 },
}
