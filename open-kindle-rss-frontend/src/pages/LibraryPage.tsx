import {
  BookOutlined,
  EyeOutlined,
  ReloadOutlined,
  StarFilled,
  StarOutlined,
} from '@ant-design/icons'
import { Alert, Button, Drawer, Empty, Select, Spin } from 'antd'
import { useCallback, useEffect, useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import {
  getEntry,
  listEntries,
  listFavorites,
  retryEntryContent,
  setEntryFavorite,
  type EntryDetail,
  type EntrySummary,
} from '../api/entries'
import { getDeliveryPlan, type DeliveryPlanView } from '../api/delivery'
import { getOperationsStatus } from '../api/operations'
import { listSubscriptions, type SubscriptionView } from '../api/subscriptions'
import { useAuth } from '../auth/useAuth'
import { PageHeader } from '../components/PageHeader'
import { StatusPill } from '../components/StatusPill'
import { contentStatusLabel, contentStatusTone } from '../utils/status'
import {
  describeError,
  formatDateTime,
  formatRelative,
  safeHttpUrl,
  sourceInitial,
} from '../utils/format'

const PAGE_SIZE = 20
const SOURCE_CHIP_CLASSES = ['', 'warm', 'blue', 'green']

function chipClass(feedSourceId: string): string {
  let sum = 0
  for (let i = 0; i < feedSourceId.length; i += 1) {
    sum = (sum + feedSourceId.charCodeAt(i)) % 997
  }
  return SOURCE_CHIP_CLASSES[sum % SOURCE_CHIP_CLASSES.length] ?? ''
}

function hostOf(url: string | null): string {
  if (!url) {
    return ''
  }
  try {
    return new URL(url).hostname
  } catch {
    return ''
  }
}

export function LibraryPage() {
  const auth = useAuth()
  const navigate = useNavigate()
  const [searchParams, setSearchParams] = useSearchParams()
  const query = searchParams.get('q') ?? ''
  const [tab, setTab] = useState<'all' | 'favorites'>('all')
  const [sourceId, setSourceId] = useState('')
  const [entries, setEntries] = useState<EntrySummary[]>([])
  const [nextCursor, setNextCursor] = useState<string | null>(null)
  const [loading, setLoading] = useState(true)
  const [loadingMore, setLoadingMore] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const [subscriptions, setSubscriptions] = useState<SubscriptionView[]>([])
  const [favoriteCount, setFavoriteCount] = useState<number | null>(null)
  const [plan, setPlan] = useState<DeliveryPlanView | null>(null)
  const [planMissing, setPlanMissing] = useState(false)
  const [paused, setPaused] = useState<boolean | null>(null)
  const [busyFavoriteIds, setBusyFavoriteIds] = useState<string[]>([])
  const [detailId, setDetailId] = useState<string | null>(null)
  const [detail, setDetail] = useState<EntryDetail | null>(null)
  const [detailLoading, setDetailLoading] = useState(false)
  const [detailError, setDetailError] = useState<string | null>(null)
  const [retrying, setRetrying] = useState(false)

  const loadPage = useCallback(
    async (mode: 'replace' | 'append', targetTab: 'all' | 'favorites', cursor: string | null) => {
      const page =
        targetTab === 'favorites'
          ? await listFavorites({ limit: PAGE_SIZE, cursor })
          : await listEntries({
              query,
              feedSourceId: sourceId || undefined,
              limit: PAGE_SIZE,
              cursor,
            })
      setEntries((current) => (mode === 'append' ? [...current, ...page.items] : page.items))
      setNextCursor(page.nextCursor)
    },
    [query, sourceId],
  )

  useEffect(() => {
    let cancelled = false
    const run = async () => {
      setLoading(true)
      setError(null)
      try {
        const page =
          tab === 'favorites'
            ? await listFavorites({ limit: PAGE_SIZE })
            : await listEntries({
                query,
                feedSourceId: sourceId || undefined,
                limit: PAGE_SIZE,
              })
        if (!cancelled) {
          setEntries(page.items)
          setNextCursor(page.nextCursor)
        }
      } catch (cause) {
        if (!cancelled) {
          setEntries([])
          setNextCursor(null)
          setError(describeError(cause, '加载文章列表失败。'))
        }
      } finally {
        if (!cancelled) {
          setLoading(false)
        }
      }
    }
    void run()
    return () => {
      cancelled = true
    }
  }, [tab, query, sourceId])

  useEffect(() => {
    let cancelled = false
    const run = async () => {
      try {
        const [subs, favs, planResult, statusResult] = await Promise.allSettled([
          listSubscriptions(),
          listFavorites({ limit: 100 }),
          getDeliveryPlan(),
          getOperationsStatus(),
        ])
        if (cancelled) {
          return
        }
        if (subs.status === 'fulfilled') {
          setSubscriptions(subs.value.items)
        }
        if (favs.status === 'fulfilled') {
          setFavoriteCount(favs.value.items.length)
        }
        if (planResult.status === 'fulfilled') {
          setPlan(planResult.value.plan)
          setPlanMissing(false)
        } else {
          setPlan(null)
          setPlanMissing(true)
        }
        if (statusResult.status === 'fulfilled') {
          setPaused(statusResult.value.deliverySafety.autoDeliveryPaused)
        }
      } catch {
        // 统计信息为最佳努力加载，不影响文章主列表。
      }
    }
    void run()
    return () => {
      cancelled = true
    }
  }, [])

  const handleLoadMore = async () => {
    if (!nextCursor) {
      return
    }
    setLoadingMore(true)
    setError(null)
    try {
      await loadPage('append', tab, nextCursor)
    } catch (cause) {
      setError(describeError(cause, '加载更多文章失败。'))
    } finally {
      setLoadingMore(false)
    }
  }

  const refreshList = async () => {
    setLoading(true)
    setError(null)
    setNotice(null)
    try {
      await loadPage('replace', tab, null)
    } catch (cause) {
      setError(describeError(cause, '刷新文章列表失败。'))
    } finally {
      setLoading(false)
    }
  }

  const toggleFavorite = async (entry: EntrySummary) => {
    if (!auth.csrfToken) {
      setError('缺少 CSRF 令牌，请刷新页面后重试。')
      return
    }
    const nextFavorite = !entry.favorite
    setBusyFavoriteIds((ids) => [...ids, entry.id])
    setError(null)
    setNotice(null)
    try {
      await setEntryFavorite(entry.id, nextFavorite, auth.csrfToken)
      setEntries((current) => {
        if (tab === 'favorites' && !nextFavorite) {
          return current.filter((item) => item.id !== entry.id)
        }
        return current.map((item) =>
          item.id === entry.id ? { ...item, favorite: nextFavorite } : item,
        )
      })
      setFavoriteCount((count) => {
        if (count === null) {
          return count
        }
        return Math.max(0, count + (nextFavorite ? 1 : -1))
      })
      setDetail((current) =>
        current && current.id === entry.id ? { ...current, favorite: nextFavorite } : current,
      )
      setNotice(nextFavorite ? '已加入收藏。' : '已取消收藏。')
    } catch (cause) {
      setError(describeError(cause, '更新收藏失败。'))
    } finally {
      setBusyFavoriteIds((ids) => ids.filter((id) => id !== entry.id))
    }
  }

  const openDetail = async (entryId: string) => {
    setDetailId(entryId)
    setDetail(null)
    setDetailError(null)
    setDetailLoading(true)
    try {
      const response = await getEntry(entryId)
      setDetail(response.entry)
    } catch (cause) {
      setDetailError(describeError(cause, '加载文章详情失败。'))
    } finally {
      setDetailLoading(false)
    }
  }

  const closeDetail = () => {
    setDetailId(null)
    setDetail(null)
    setDetailError(null)
  }

  const retryContent = async () => {
    if (!detail || !auth.csrfToken) {
      return
    }
    setRetrying(true)
    setDetailError(null)
    try {
      const response = await retryEntryContent(detail.id, auth.csrfToken)
      setDetail({ ...detail, content: response.content })
      setNotice('已重置为等待抓取，后台任务会重新提取正文。')
    } catch (cause) {
      setDetailError(describeError(cause, '重试正文抓取失败。'))
    } finally {
      setRetrying(false)
    }
  }

  const updateSource = (value: string) => {
    setSourceId(value)
    setNotice(null)
  }

  const clearQuery = () => {
    const next = new URLSearchParams(searchParams)
    next.delete('q')
    setSearchParams(next)
  }

  const enabledSubscriptions = subscriptions.filter((item) => item.enabled).length
  const hasActiveFilter = Boolean(query || sourceId)

  return (
    <div>
      <PageHeader
        eyebrow="Library · 今日阅读"
        title="文章库"
        description={
          query
            ? `搜索“${query}”的结果，可按来源筛选并收藏文章。`
            : '从订阅源收集内容，支持标题、作者、摘要与正文搜索；正文由后台抓取与净化。'
        }
        actions={
          <>
            <Button icon={<ReloadOutlined />} onClick={() => void refreshList()} loading={loading}>
              刷新列表
            </Button>
            <Button type="primary" icon={<EyeOutlined />} onClick={() => navigate('/delivery')}>
              投递预览
            </Button>
          </>
        }
      />

      {error ? (
        <Alert
          className="page-alert"
          type="error"
          showIcon
          message={error}
          closable
          onClose={() => setError(null)}
        />
      ) : null}
      {notice ? (
        <Alert
          className="page-alert"
          type="success"
          showIcon
          message={notice}
          closable
          onClose={() => setNotice(null)}
        />
      ) : null}

      <div className="stats">
        <div className="stat-card">
          <div className="stat-top">
            <span className="stat-label">订阅源</span>
            <span className="stat-icon">
              <BookOutlined />
            </span>
          </div>
          <div className="stat-value">
            {subscriptions.length}
            <small>个</small>
          </div>
          <div className="stat-foot">启用中 {enabledSubscriptions} 个</div>
        </div>
        <div className="stat-card">
          <div className="stat-top">
            <span className="stat-label">当前列表</span>
            <span className="stat-icon">
              <BookOutlined />
            </span>
          </div>
          <div className="stat-value">
            {entries.length}
            <small>篇</small>
          </div>
          <div className="stat-foot">{nextCursor ? '还有更多，可继续加载' : '已加载到末尾'}</div>
        </div>
        <div className="stat-card">
          <div className="stat-top">
            <span className="stat-label">已收藏</span>
            <span className="stat-icon">
              <StarOutlined />
            </span>
          </div>
          <div className="stat-value">
            {favoriteCount ?? '—'}
            <small>篇</small>
          </div>
          <div className="stat-foot">收藏不会被自动清理</div>
        </div>
        <div className="stat-card accent">
          <div className="stat-top">
            <span className="stat-label">投递计划</span>
            <span className="stat-icon">
              <EyeOutlined />
            </span>
          </div>
          <div className="stat-value">
            {plan ? plan.localTime.slice(0, 5) : planMissing ? '未配置' : '—'}
            <small>{plan ? '每日' : ''}</small>
          </div>
          <div className="stat-foot">
            {plan
              ? `${plan.timezone} · ${plan.enabled ? '自动计划已启用' : '自动计划已暂停'}${
                  paused ? ' · 实例门控暂停中' : ''
                }`
              : '前往投递与批次页配置'}
          </div>
        </div>
      </div>

      <div className="panel">
        <div className="filter-bar">
          <div className="tabs" role="tablist" aria-label="文章筛选">
            <button
              type="button"
              role="tab"
              aria-selected={tab === 'all'}
              className={`tab${tab === 'all' ? ' active' : ''}`}
              onClick={() => setTab('all')}
            >
              全部
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={tab === 'favorites'}
              className={`tab${tab === 'favorites' ? ' active' : ''}`}
              onClick={() => setTab('favorites')}
            >
              收藏
            </button>
          </div>

          {tab === 'all' ? (
            <Select
              className="filter-select"
              value={sourceId}
              onChange={updateSource}
              aria-label="来源筛选"
              options={[
                { value: '', label: '全部来源' },
                ...subscriptions.map((item) => ({
                  value: item.feedSourceId,
                  label: item.displayName || item.title,
                })),
              ]}
            />
          ) : null}

          {query ? (
            <Button size="small" type="link" onClick={clearQuery}>
              清除搜索“{query}”
            </Button>
          ) : null}

          <div className="filter-spacer" />
          <span className="toolbar-count">
            {tab === 'favorites' ? '收藏列表' : hasActiveFilter ? '筛选结果' : '全部订阅条目'}
          </span>
        </div>

        {loading ? (
          <div className="panel-loading">
            <Spin />
            <span>正在加载文章…</span>
          </div>
        ) : entries.length === 0 ? (
          <Empty
            className="panel-empty"
            description={
              tab === 'favorites'
                ? '还没有收藏文章。'
                : hasActiveFilter
                  ? '没有找到匹配的文章。'
                  : '还没有文章。请先在订阅管理中刷新订阅源。'
            }
          />
        ) : (
          <div className="article-list">
            {entries.map((entry) => {
              const href = safeHttpUrl(entry.canonicalUrl)
              const busy = busyFavoriteIds.includes(entry.id)
              return (
                <article className="article" key={entry.id}>
                  <button
                    type="button"
                    className="article-open"
                    onClick={() => void openDetail(entry.id)}
                  >
                    <div className="article-body">
                      <div className="article-meta">
                        <span className={`source-chip ${chipClass(entry.feedSourceId)}`}>
                          {entry.sourceTitle || '未知来源'}
                        </span>
                        <span>{formatDateTime(entry.publishedAt ?? entry.firstSeenAt)}</span>
                        {entry.author ? (
                          <>
                            <span className="dot-sep">·</span>
                            <span>{entry.author}</span>
                          </>
                        ) : null}
                      </div>
                      <h3>{entry.title || '无标题'}</h3>
                      <p>{entry.summary || '该条目没有摘要，打开详情查看正文状态。'}</p>
                      <div className="article-foot">
                        {entry.favorite ? <StatusPill tone="amber">已收藏</StatusPill> : null}
                        {entry.canonicalUrl ? <span>{hostOf(entry.canonicalUrl)}</span> : null}
                        <span>首次发现 {formatRelative(entry.firstSeenAt)}</span>
                      </div>
                    </div>
                    <div className="thumb" aria-hidden="true">
                      <span className="thumb-initial">{sourceInitial(entry.sourceTitle)}</span>
                      <span className="thumb-label">{entry.sourceTitle || 'RSS'}</span>
                    </div>
                  </button>
                  <button
                    type="button"
                    className={`bookmark-btn${entry.favorite ? ' active' : ''}`}
                    aria-label={entry.favorite ? `取消收藏 ${entry.title}` : `收藏 ${entry.title}`}
                    title={entry.favorite ? '取消收藏' : '收藏'}
                    disabled={busy}
                    onClick={() => void toggleFavorite(entry)}
                  >
                    {entry.favorite ? <StarFilled /> : <StarOutlined />}
                  </button>
                  {href ? (
                    <a
                      className="article-external"
                      href={href}
                      target="_blank"
                      rel="noopener noreferrer"
                      onClick={(event) => event.stopPropagation()}
                    >
                      原文
                    </a>
                  ) : null}
                </article>
              )
            })}
          </div>
        )}

        <div className="list-footer">
          <span>
            已加载 {entries.length} 篇{nextCursor ? '，还有更多' : ''}
          </span>
          <Button
            size="small"
            onClick={() => void handleLoadMore()}
            loading={loadingMore}
            disabled={!nextCursor}
          >
            加载更多
          </Button>
        </div>
      </div>

      <Drawer
        title="文章详情"
        open={detailId !== null}
        onClose={closeDetail}
        width="min(680px, 100vw)"
        className="article-drawer"
      >
        {detailLoading ? (
          <div className="panel-loading">
            <Spin />
            <span>正在加载文章详情…</span>
          </div>
        ) : detailError ? (
          <Alert type="error" showIcon message={detailError} />
        ) : detail ? (
          <div className="reader">
            <div className="reader-meta">
              <span className={`source-chip ${chipClass(detail.feedSourceId)}`}>
                {detail.sourceTitle || '未知来源'}
              </span>
              <span>{formatDateTime(detail.publishedAt ?? detail.firstSeenAt)}</span>
              {detail.author ? <span>· {detail.author}</span> : null}
            </div>
            <h2>{detail.title || '无标题'}</h2>
            <div className="reader-actions">
              <Button
                icon={detail.favorite ? <StarFilled /> : <StarOutlined />}
                loading={busyFavoriteIds.includes(detail.id)}
                onClick={() => void toggleFavorite(detail)}
              >
                {detail.favorite ? '取消收藏' : '收藏'}
              </Button>
              {safeHttpUrl(detail.canonicalUrl) ? (
                <Button
                  href={safeHttpUrl(detail.canonicalUrl) ?? undefined}
                  target="_blank"
                  rel="noopener noreferrer"
                >
                  查看原文
                </Button>
              ) : null}
              {detail.content.retryable && detail.content.status !== 'FETCHING' ? (
                <Button type="primary" loading={retrying} onClick={() => void retryContent()}>
                  重试正文抓取
                </Button>
              ) : null}
            </div>

            <div className="reader-status">
              <StatusPill tone={contentStatusTone(detail.content.status)}>
                {contentStatusLabel(detail.content.status)}
              </StatusPill>
              {detail.content.fetchedAt ? (
                <span>抓取于 {formatDateTime(detail.content.fetchedAt)}</span>
              ) : null}
              {detail.content.attemptCount > 0 ? (
                <span>尝试 {detail.content.attemptCount} 次</span>
              ) : null}
              {detail.content.lastErrorCode ? (
                <span>错误码 {detail.content.lastErrorCode}</span>
              ) : null}
            </div>

            {detail.content.status === 'READY' && detail.content.plainText ? (
              <div className="reader-content" aria-label="正文纯文本">
                {detail.content.plainText}
              </div>
            ) : (
              <div className="reader-fallback">
                <p className="reader-summary">{detail.summary || '暂无摘要。'}</p>
                <p className="reader-hint">
                  {detail.content.status === 'READY'
                    ? '正文为空，可能源站未提供可提取的正文。'
                    : '正文尚未就绪；可点击“重试正文抓取”将其重置为等待抓取。'}
                </p>
              </div>
            )}

            <p className="reader-source-link">
              原文链接：{safeHttpUrl(detail.canonicalUrl) ?? '无'}
            </p>
          </div>
        ) : (
          <Empty description="选择文章查看详情" />
        )}
      </Drawer>
    </div>
  )
}
