import { ApiError } from '../api/client'

const dateTimeFormatter = new Intl.DateTimeFormat('zh-CN', {
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
  hour12: false,
})

export function formatDateTime(value: string | null | undefined): string {
  if (!value) {
    return '—'
  }
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) {
    return value
  }
  return dateTimeFormatter.format(date).replaceAll('/', '-')
}

export function formatDateShort(value: string | null | undefined): string {
  if (!value) {
    return '—'
  }
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) {
    return value
  }
  return new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric' }).format(date)
}

export function formatDateTimeInZone(
  value: string | null | undefined,
  timeZone: string | null | undefined,
): string {
  if (!value) {
    return '—'
  }
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) {
    return value
  }
  try {
    return new Intl.DateTimeFormat('zh-CN', {
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
      second: '2-digit',
      hour12: false,
      timeZone: timeZone || undefined,
    }).format(date)
  } catch {
    return formatDateTime(value)
  }
}

export function formatRelative(value: string | null | undefined): string {
  if (!value) {
    return '—'
  }
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) {
    return value
  }
  const diffMs = Date.now() - date.getTime()
  const future = diffMs < 0
  const seconds = Math.abs(diffMs) / 1000
  let text: string
  if (seconds < 60) {
    text = '不到 1 分钟'
  } else if (seconds < 3600) {
    text = `${Math.floor(seconds / 60)} 分钟`
  } else if (seconds < 86400) {
    text = `${Math.floor(seconds / 3600)} 小时`
  } else {
    text = `${Math.floor(seconds / 86400)} 天`
  }
  return future ? `${text}后` : `${text}前`
}

export function formatBytes(bytes: number | null | undefined): string {
  if (bytes === null || bytes === undefined || Number.isNaN(bytes)) {
    return '—'
  }
  if (bytes < 1024) {
    return `${bytes} B`
  }
  if (bytes < 1024 * 1024) {
    return `${(bytes / 1024).toFixed(1)} KB`
  }
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

export function shortId(value: string | null | undefined, length = 8): string {
  if (!value) {
    return '—'
  }
  return value.length > length ? value.slice(0, length) : value
}

export function safeHttpUrl(value: string | null | undefined): string | null {
  if (!value) {
    return null
  }
  try {
    const url = new URL(value)
    if (url.protocol === 'http:' || url.protocol === 'https:') {
      return url.toString()
    }
  } catch {
    return null
  }
  return null
}

export function sourceInitial(title: string | null | undefined): string {
  const trimmed = (title ?? '').trim()
  return trimmed ? trimmed.slice(0, 1).toUpperCase() : 'R'
}

export function describeError(cause: unknown, fallback = '操作失败，请稍后重试。'): string {
  if (cause instanceof ApiError) {
    if (cause.code === 'NETWORK_ERROR') {
      return '无法连接服务器，请检查网络或后端是否已启动。'
    }
    if (cause.status === 401) {
      return '登录状态已失效，请重新登录。'
    }
    if (cause.code === 'CSRF_FAILED') {
      return '安全令牌已失效，请刷新页面后重试。'
    }
    if (cause.status === 429) {
      return cause.retryAfterSeconds
        ? `请求过于频繁，请在约 ${cause.retryAfterSeconds} 秒后重试。`
        : '请求过于频繁，请稍后重试。'
    }
    const known: Record<string, string> = {
      FEED_URL_BLOCKED: '该地址被安全策略拦截（仅允许公网 HTTP/HTTPS 地址）。',
      INVALID_FEED_URL: '请输入有效的 HTTP/HTTPS Feed 地址。',
      FEED_NOT_FOUND: '未在该页面找到可用的 RSS/Atom 来源。',
      FEED_PARSE_FAILED: '内容不是有效的 RSS/Atom Feed。',
      FEED_TIMEOUT: '抓取超时，请稍后重试。',
      FEED_POLL_IN_PROGRESS: '该来源正在轮询中，请稍后再试。',
      DELIVERY_PLAN_NOT_FOUND: '尚未配置投递计划，请先保存 Kindle 邮箱、时区与投递时间。',
      DELIVERY_BATCH_EMPTY: '当前投递窗口内没有符合条件的条目。',
      DELIVERY_BATCH_NOT_CANCELLABLE: '当前状态的批次不可取消。',
      DELIVERY_BATCH_NOT_SENDABLE: '只有 READY 状态的批次可直接发送。',
      DELIVERY_BATCH_RESEND_CONFIRMATION_REQUIRED: '重发需要显式确认。',
      DELIVERY_BATCH_SEND_IN_PROGRESS: '批次正在发送中，请稍后刷新。',
      DELIVERY_BATCH_SEND_UNCERTAIN: '上次发送结果不确定，请先核对邮箱后再显式重发。',
      DELIVERY_BATCH_SENDING: '批次正在发送中，请稍后刷新。',
      DELIVERY_SAFETY_CONFIRMATION_REQUIRED: '恢复自动投递需要确认已核查积压。',
      DELIVERY_SAFETY_SENDING_IN_PROGRESS: '仍有批次处于 SENDING，需等待完成或先执行恢复扫描。',
      DELIVERY_BACKLOG_CONFIRMATION_REQUIRED: '释放积压挂起需要确认已核查积压。',
      CLEANUP_CONFIRMATION_REQUIRED: '执行清理需要显式确认。',
      PRIVACY_DELETION_CONFIRMATION_REQUIRED: '删除个人数据需要显式确认。',
      PRIVACY_DELETION_IN_PROGRESS: '存在构建中或发送中的批次，暂时无法删除个人数据。',
      PRIVACY_DELETION_ARTIFACT_FAILED: '受控 EPUB 文件无法安全删除，已中止。',
      INVALID_KINDLE_EMAIL: 'Kindle 邮箱格式不正确。',
      INVALID_TIMEZONE: '时区必须是有效的 IANA 时区 ID（例如 Asia/Shanghai）。',
      INVALID_LOCAL_TIME: '投递时间格式不正确（使用 HH:mm）。',
      INVALID_FILTER_FIELD: '规则字段无效。',
      INVALID_FILTER_OPERATOR: '规则操作符无效。',
      UNSUPPORTED_FILTER_OPERATOR: '当前不支持正则表达式规则。',
      INVALID_FILTER_VALUE: '规则匹配值不能为空或过长。',
      INVALID_FILTER_RULE_NAME: '规则名称不能为空或过长。',
      INVALID_QUERY: '搜索关键词过长（最多 200 字符）。',
      INVALID_PAGE_SIZE: '分页数量不合法。',
      ENTRY_NOT_FOUND: '条目不存在或当前账户无权查看。',
      SUBSCRIPTION_NOT_FOUND: '订阅不存在或已失效。',
      FEED_SOURCE_NOT_FOUND: '来源不存在。',
      FEED_SOURCE_UNAVAILABLE: '来源当前不可订阅。',
    }
    return known[cause.code] ?? fallback
  }
  if (cause instanceof Error && cause.message) {
    return cause.message
  }
  return fallback
}

export function errorCodeOf(cause: unknown): string | null {
  return cause instanceof ApiError ? cause.code : null
}
