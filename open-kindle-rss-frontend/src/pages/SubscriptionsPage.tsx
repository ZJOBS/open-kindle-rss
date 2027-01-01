import { PlusOutlined, ReloadOutlined, SearchOutlined } from '@ant-design/icons'
import { Alert, Button, Empty, Input, Modal, Popconfirm, Spin, Switch } from 'antd'
import { useCallback, useEffect, useState } from 'react'
import {
  discoverFeed,
  listCatalogFeeds,
  type CatalogFeedView,
  type FeedSourceView,
} from '../api/catalog'
import {
  createSubscription,
  deleteSubscription,
  getSubscriptionStatus,
  listSubscriptions,
  refreshSubscription,
  updateSubscription,
  type PollOutcome,
  type SubscriptionView,
} from '../api/subscriptions'
import { useAuth } from '../auth/useAuth'
import { PageHeader } from '../components/PageHeader'
import { StatusPill } from '../components/StatusPill'
import { feedStatusTone } from '../utils/status'
import { describeError, formatDateTime, formatRelative, sourceInitial } from '../utils/format'

const AVATAR_CLASSES = ['', 'warm', 'blue']

function avatarClass(id: string): string {
  let sum = 0
  for (let i = 0; i < id.length; i += 1) {
    sum = (sum + id.charCodeAt(i)) % 997
  }
  return AVATAR_CLASSES[sum % AVATAR_CLASSES.length] ?? ''
}

function pollStatusLabel(status: string): string {
  switch (status) {
    case 'SUCCESS':
      return '轮询成功'
    case 'FAILED':
      return '轮询失败'
    case 'POLLING':
      return '轮询中'
    case 'RETRY_WAIT':
      return '等待重试'
    case 'NOT_MODIFIED':
      return '未变更'
    default:
      return status || '未知状态'
  }
}

function feedStatusLabel(status: string): string {
  switch (status) {
    case 'ACTIVE':
      return '正常'
    case 'INVALID':
      return '永久错误'
    case 'DISABLED':
      return '已停用'
    default:
      return status
  }
}

export function SubscriptionsPage() {
  const auth = useAuth()
  const [tab, setTab] = useState<'mine' | 'discover'>('mine')
  const [subscriptions, setSubscriptions] = useState<SubscriptionView[]>([])
  const [subsLoading, setSubsLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const [entryCounts, setEntryCounts] = useState<Record<string, number>>({})
  const [togglingIds, setTogglingIds] = useState<string[]>([])
  const [refreshingIds, setRefreshingIds] = useState<string[]>([])
  const [deletingIds, setDeletingIds] = useState<string[]>([])

  const [catalogItems, setCatalogItems] = useState<CatalogFeedView[]>([])
  const [catalogNextCursor, setCatalogNextCursor] = useState<string | null>(null)
  const [catalogLoading, setCatalogLoading] = useState(false)
  const [catalogLoadingMore, setCatalogLoadingMore] = useState(false)
  const [catalogQueryInput, setCatalogQueryInput] = useState('')
  const [catalogQuery, setCatalogQuery] = useState('')
  const [subscribingSourceId, setSubscribingSourceId] = useState<string | null>(null)

  const [discoverOpen, setDiscoverOpen] = useState(false)
  const [discoverUrl, setDiscoverUrl] = useState('')
  const [discovering, setDiscovering] = useState(false)
  const [discoverError, setDiscoverError] = useState<string | null>(null)
  const [discovered, setDiscovered] = useState<FeedSourceView | null>(null)
  const [discoveredSubscribed, setDiscoveredSubscribed] = useState(false)

  const [renameTarget, setRenameTarget] = useState<SubscriptionView | null>(null)
  const [renameValue, setRenameValue] = useState('')
  const [renaming, setRenaming] = useState(false)

  const loadSubscriptions = useCallback(async () => {
    const response = await listSubscriptions()
    setSubscriptions(response.items)
    const statuses = await Promise.allSettled(
      response.items.map((item) => getSubscriptionStatus(item.id)),
    )
    const counts: Record<string, number> = {}
    statuses.forEach((result, index) => {
      const item = response.items[index]
      if (result.status === 'fulfilled' && item) {
        counts[item.id] = result.value.entryCount
      }
    })
    setEntryCounts((current) => ({ ...current, ...counts }))
  }, [])

  useEffect(() => {
    let cancelled = false
    const run = async () => {
      setSubsLoading(true)
      setError(null)
      try {
        const response = await listSubscriptions()
        if (cancelled) {
          return
        }
        setSubscriptions(response.items)
        const statuses = await Promise.allSettled(
          response.items.map((item) => getSubscriptionStatus(item.id)),
        )
        if (cancelled) {
          return
        }
        const counts: Record<string, number> = {}
        statuses.forEach((result, index) => {
          const item = response.items[index]
          if (result.status === 'fulfilled' && item) {
            counts[item.id] = result.value.entryCount
          }
        })
        setEntryCounts(counts)
      } catch (cause) {
        if (!cancelled) {
          setError(describeError(cause, '加载订阅列表失败。'))
        }
      } finally {
        if (!cancelled) {
          setSubsLoading(false)
        }
      }
    }
    void run()
    return () => {
      cancelled = true
    }
  }, [])

  useEffect(() => {
    if (tab !== 'discover') {
      return
    }
    let cancelled = false
    const run = async () => {
      setCatalogLoading(true)
      setError(null)
      try {
        const response = await listCatalogFeeds({ query: catalogQuery, limit: 12 })
        if (!cancelled) {
          setCatalogItems(response.items)
          setCatalogNextCursor(response.nextCursor)
        }
      } catch (cause) {
        if (!cancelled) {
          setError(describeError(cause, '加载来源目录失败。'))
        }
      } finally {
        if (!cancelled) {
          setCatalogLoading(false)
        }
      }
    }
    void run()
    return () => {
      cancelled = true
    }
  }, [tab, catalogQuery])

  const reloadSubscriptions = async () => {
    setError(null)
    try {
      await loadSubscriptions()
    } catch (cause) {
      setError(describeError(cause, '刷新订阅列表失败。'))
    }
  }

  const handleToggle = async (subscription: SubscriptionView, enabled: boolean) => {
    if (!auth.csrfToken) {
      setError('缺少 CSRF 令牌，请刷新页面后重试。')
      return
    }
    setTogglingIds((ids) => [...ids, subscription.id])
    setError(null)
    setNotice(null)
    try {
      const response = await updateSubscription(subscription.id, { enabled }, auth.csrfToken)
      setSubscriptions((items) =>
        items.map((item) => (item.id === subscription.id ? response.subscription : item)),
      )
      setNotice(enabled ? '已启用该订阅源。' : '已停用该订阅源。')
    } catch (cause) {
      setError(describeError(cause, '更新订阅状态失败。'))
    } finally {
      setTogglingIds((ids) => ids.filter((id) => id !== subscription.id))
    }
  }

  const handleRefresh = async (subscription: SubscriptionView) => {
    if (!auth.csrfToken) {
      setError('缺少 CSRF 令牌，请刷新页面后重试。')
      return
    }
    setRefreshingIds((ids) => [...ids, subscription.id])
    setError(null)
    setNotice(null)
    try {
      const response = await refreshSubscription(subscription.id, auth.csrfToken)
      const poll: PollOutcome = response.poll
      if (poll.status === 'FAILED') {
        setNotice(
          `刷新失败：${poll.errorCode ?? '未知错误'}（HTTP ${poll.httpStatus ?? '—'}），失败记录已写入轮询诊断。`,
        )
      } else {
        setNotice(
          `${poll.status === 'NOT_MODIFIED' ? '源内容未变更' : '刷新成功'}：读取 ${
            poll.entriesSeen ?? 0
          } 条，新增 ${poll.entriesInserted ?? 0} 条。`,
        )
      }
      await reloadSubscriptions()
    } catch (cause) {
      setError(describeError(cause, '刷新订阅源失败。'))
    } finally {
      setRefreshingIds((ids) => ids.filter((id) => id !== subscription.id))
    }
  }

  const handleDelete = async (subscription: SubscriptionView) => {
    if (!auth.csrfToken) {
      setError('缺少 CSRF 令牌，请刷新页面后重试。')
      return
    }
    setDeletingIds((ids) => [...ids, subscription.id])
    setError(null)
    setNotice(null)
    try {
      await deleteSubscription(subscription.id, auth.csrfToken)
      setSubscriptions((items) => items.filter((item) => item.id !== subscription.id))
      setNotice('已取消订阅；共享来源仍保留在目录中。')
    } catch (cause) {
      setError(describeError(cause, '取消订阅失败。'))
    } finally {
      setDeletingIds((ids) => ids.filter((id) => id !== subscription.id))
    }
  }

  const openRename = (subscription: SubscriptionView) => {
    setRenameTarget(subscription)
    setRenameValue(subscription.displayName ?? '')
  }

  const submitRename = async () => {
    if (!renameTarget || !auth.csrfToken) {
      return
    }
    setRenaming(true)
    setError(null)
    setNotice(null)
    try {
      const response = await updateSubscription(
        renameTarget.id,
        { displayName: renameValue.trim() },
        auth.csrfToken,
      )
      setSubscriptions((items) =>
        items.map((item) => (item.id === renameTarget.id ? response.subscription : item)),
      )
      setRenameTarget(null)
      setNotice('订阅名称已更新。')
    } catch (cause) {
      setError(describeError(cause, '更新订阅名称失败。'))
    } finally {
      setRenaming(false)
    }
  }

  const subscribeToSource = async (feedSourceId: string, title: string) => {
    if (!auth.csrfToken) {
      setError('缺少 CSRF 令牌，请刷新页面后重试。')
      return
    }
    setSubscribingSourceId(feedSourceId)
    setError(null)
    setNotice(null)
    try {
      const response = await createSubscription(feedSourceId, auth.csrfToken)
      setCatalogItems((items) =>
        items.map((item) =>
          item.id === feedSourceId
            ? { ...item, subscribed: true, subscriptionId: response.subscription.id }
            : item,
        ),
      )
      if (discovered && discovered.id === feedSourceId) {
        setDiscoveredSubscribed(true)
      }
      await reloadSubscriptions()
      setNotice(response.created ? `已订阅：${title}` : `已存在订阅：${title}`)
    } catch (cause) {
      setError(describeError(cause, '订阅来源失败。'))
    } finally {
      setSubscribingSourceId(null)
    }
  }

  const loadMoreCatalog = async () => {
    if (!catalogNextCursor) {
      return
    }
    setCatalogLoadingMore(true)
    setError(null)
    try {
      const response = await listCatalogFeeds({
        query: catalogQuery,
        limit: 12,
        cursor: catalogNextCursor,
      })
      setCatalogItems((items) => [...items, ...response.items])
      setCatalogNextCursor(response.nextCursor)
    } catch (cause) {
      setError(describeError(cause, '加载更多来源失败。'))
    } finally {
      setCatalogLoadingMore(false)
    }
  }

  const runDiscover = async () => {
    const url = discoverUrl.trim()
    if (!url || !auth.csrfToken) {
      setDiscoverError('请输入有效的 HTTP/HTTPS 地址。')
      return
    }
    setDiscovering(true)
    setDiscoverError(null)
    setDiscovered(null)
    setDiscoveredSubscribed(false)
    try {
      const response = await discoverFeed(url, auth.csrfToken)
      setDiscovered(response.source)
      const existing = subscriptions.find((item) => item.feedSourceId === response.source.id)
      setDiscoveredSubscribed(Boolean(existing))
      setNotice(response.created ? '来源发现成功并已加入目录。' : '来源已存在，已刷新其元数据。')
    } catch (cause) {
      setDiscoverError(describeError(cause, '发现 Feed 失败。'))
    } finally {
      setDiscovering(false)
    }
  }

  const closeDiscover = () => {
    setDiscoverOpen(false)
    setDiscoverUrl('')
    setDiscoverError(null)
    setDiscovered(null)
    setDiscoveredSubscribed(false)
  }

  return (
    <div>
      <PageHeader
        eyebrow="Sources · 订阅管理"
        title="订阅管理"
        description="管理 RSS / Atom 来源，查看最近同步与抓取状态；支持发现新来源与启停、重命名、手动刷新。"
        actions={
          <>
            <Button icon={<ReloadOutlined />} onClick={() => void reloadSubscriptions()}>
              刷新列表
            </Button>
            <Button type="primary" icon={<PlusOutlined />} onClick={() => setDiscoverOpen(true)}>
              发现 Feed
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

      <div className="toolbar-row">
        <div className="tabs" role="tablist" aria-label="订阅视图">
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'mine'}
            className={`tab${tab === 'mine' ? ' active' : ''}`}
            onClick={() => setTab('mine')}
          >
            我的订阅 <span>{subscriptions.length}</span>
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'discover'}
            className={`tab${tab === 'discover' ? ' active' : ''}`}
            onClick={() => setTab('discover')}
          >
            发现来源
          </button>
        </div>
        <div className="filter-spacer" />
        {tab === 'mine' ? (
          <span className="toolbar-count">
            共 {subscriptions.length} 个订阅 · {subscriptions.filter((item) => item.enabled).length}{' '}
            个启用
          </span>
        ) : (
          <span className="toolbar-count">目录仅包含已发现或已手动核验的来源</span>
        )}
      </div>

      {tab === 'mine' ? (
        subsLoading ? (
          <div className="panel-loading panel">
            <Spin />
            <span>正在加载订阅…</span>
          </div>
        ) : subscriptions.length === 0 ? (
          <div className="panel panel-empty">
            <Empty description="还没有订阅。前往“发现来源”添加 RSS / Atom 来源。" />
          </div>
        ) : (
          <div className="source-grid">
            {subscriptions.map((sub) => {
              const title = sub.displayName || sub.title || '未命名来源'
              return (
                <div className="source-card" key={sub.id}>
                  <div className="source-top">
                    <div className={`source-avatar ${avatarClass(sub.feedSourceId)}`}>
                      {sourceInitial(title)}
                    </div>
                    <div className="source-title-wrap">
                      <div className="source-title">{title}</div>
                      <div className="source-url" title={sub.feedUrl}>
                        {sub.feedUrl}
                      </div>
                    </div>
                    <Switch
                      checked={sub.enabled}
                      loading={togglingIds.includes(sub.id)}
                      onChange={(checked) => void handleToggle(sub, checked)}
                      aria-label={sub.enabled ? `停用 ${title}` : `启用 ${title}`}
                    />
                  </div>

                  <div className="source-stats">
                    <div>
                      最近同步
                      <strong
                        title={sub.lastPolledAt ? formatDateTime(sub.lastPolledAt) : undefined}
                      >
                        {formatRelative(sub.lastPolledAt)}
                      </strong>
                    </div>
                    <div>
                      已入库条目
                      <strong>{entryCounts[sub.id] ?? '—'} 篇</strong>
                    </div>
                    <div>
                      状态
                      <strong>
                        <StatusPill tone={feedStatusTone(sub.feedStatus)}>
                          {feedStatusLabel(sub.feedStatus)}
                        </StatusPill>
                      </strong>
                    </div>
                  </div>

                  <div className="source-meta">
                    <span>轮询：{pollStatusLabel(sub.pollStatus)}</span>
                    {sub.failureCount > 0 ? <span>失败 {sub.failureCount} 次</span> : null}
                    {sub.lastErrorCode ? <span>错误码 {sub.lastErrorCode}</span> : null}
                  </div>

                  <div className="source-actions">
                    <Button
                      size="small"
                      loading={refreshingIds.includes(sub.id)}
                      onClick={() => void handleRefresh(sub)}
                    >
                      手动刷新
                    </Button>
                    <Button size="small" onClick={() => openRename(sub)}>
                      重命名
                    </Button>
                    <Popconfirm
                      title="取消订阅？"
                      description="限定到该订阅的过滤规则也会一并删除；共享来源不会删除。"
                      okText="取消订阅"
                      cancelText="保留"
                      onConfirm={() => void handleDelete(sub)}
                    >
                      <Button size="small" danger loading={deletingIds.includes(sub.id)}>
                        取消订阅
                      </Button>
                    </Popconfirm>
                  </div>
                </div>
              )
            })}
            <button
              type="button"
              className="source-card source-card-add"
              onClick={() => setDiscoverOpen(true)}
            >
              <PlusOutlined /> 发现并添加新的 RSS 来源
            </button>
          </div>
        )
      ) : (
        <div>
          <div className="toolbar-row">
            <Input.Search
              className="toolbar-search-input"
              placeholder="搜索来源标题、描述或 Feed 地址…"
              aria-label="搜索来源目录"
              allowClear
              value={catalogQueryInput}
              onChange={(event) => setCatalogQueryInput(event.target.value)}
              onSearch={(value) => setCatalogQuery(value.trim())}
              enterButton={<SearchOutlined />}
            />
          </div>

          {catalogLoading ? (
            <div className="panel-loading panel">
              <Spin />
              <span>正在加载来源目录…</span>
            </div>
          ) : catalogItems.length === 0 ? (
            <div className="panel panel-empty">
              <Empty description="目录中还没有匹配的来源，可点击右上角“发现 Feed”手动发现。" />
            </div>
          ) : (
            <>
              <div className="source-grid">
                {catalogItems.map((feed) => (
                  <div className="source-card" key={feed.id}>
                    <div className="source-top">
                      <div className={`source-avatar ${avatarClass(feed.id)}`}>
                        {sourceInitial(feed.title)}
                      </div>
                      <div className="source-title-wrap">
                        <div className="source-title">{feed.title || '未命名来源'}</div>
                        <div className="source-url" title={feed.feedUrl}>
                          {feed.feedUrl}
                        </div>
                      </div>
                      {feed.subscribed ? <StatusPill tone="green">已订阅</StatusPill> : null}
                    </div>
                    {feed.description ? <p className="source-desc">{feed.description}</p> : null}
                    <div className="source-meta">
                      <span>语言：{feed.language || '未声明'}</span>
                      <span>最近轮询：{formatRelative(feed.lastPolledAt)}</span>
                      {feed.lastErrorCode ? <span>错误码 {feed.lastErrorCode}</span> : null}
                    </div>
                    <div className="source-actions">
                      {feed.subscribed ? (
                        <Button size="small" disabled>
                          已订阅
                        </Button>
                      ) : (
                        <Button
                          size="small"
                          type="primary"
                          loading={subscribingSourceId === feed.id}
                          onClick={() =>
                            void subscribeToSource(feed.id, feed.title || feed.feedUrl)
                          }
                        >
                          订阅
                        </Button>
                      )}
                      {feed.siteUrl ? (
                        <Button
                          size="small"
                          href={feed.siteUrl}
                          target="_blank"
                          rel="noopener noreferrer"
                        >
                          访问站点
                        </Button>
                      ) : null}
                    </div>
                  </div>
                ))}
              </div>
              <div className="list-footer panel-list-footer">
                <span>已加载 {catalogItems.length} 个来源</span>
                <Button
                  size="small"
                  disabled={!catalogNextCursor}
                  loading={catalogLoadingMore}
                  onClick={() => void loadMoreCatalog()}
                >
                  加载更多
                </Button>
              </div>
            </>
          )}
        </div>
      )}

      <Modal
        title="发现 Feed"
        open={discoverOpen}
        onCancel={closeDiscover}
        footer={null}
        destroyOnHidden
      >
        <p className="modal-description">
          输入公网 HTTP/HTTPS 地址（RSS/Atom 或包含 Feed
          链接的网页），后端会执行安全校验与受限抓取。
        </p>
        <div className="discover-form">
          <Input
            placeholder="https://example.com/feed.xml"
            aria-label="Feed 地址"
            value={discoverUrl}
            onChange={(event) => setDiscoverUrl(event.target.value)}
            onPressEnter={() => void runDiscover()}
          />
          <Button type="primary" loading={discovering} onClick={() => void runDiscover()}>
            开始发现
          </Button>
        </div>
        {discoverError ? (
          <Alert className="modal-alert" type="error" showIcon message={discoverError} />
        ) : null}
        {discovered ? (
          <div className="discovered-card">
            <div className="discovered-head">
              <div className={`source-avatar ${avatarClass(discovered.id)}`}>
                {sourceInitial(discovered.title)}
              </div>
              <div className="source-title-wrap">
                <div className="source-title">{discovered.title || '未命名来源'}</div>
                <div className="source-url">{discovered.feedUrl}</div>
              </div>
            </div>
            {discovered.description ? (
              <p className="source-desc">{discovered.description}</p>
            ) : null}
            <div className="source-meta">
              <span>状态：{feedStatusLabel(discovered.status)}</span>
              <span>语言：{discovered.language || '未声明'}</span>
            </div>
            <div className="source-actions">
              {discoveredSubscribed ? (
                <Button size="small" disabled>
                  已订阅
                </Button>
              ) : (
                <Button
                  size="small"
                  type="primary"
                  loading={subscribingSourceId === discovered.id}
                  onClick={() =>
                    void subscribeToSource(discovered.id, discovered.title || discovered.feedUrl)
                  }
                >
                  订阅该来源
                </Button>
              )}
              <Button size="small" onClick={() => setTab('discover')}>
                前往来源目录
              </Button>
            </div>
          </div>
        ) : null}
      </Modal>

      <Modal
        title="重命名订阅"
        open={renameTarget !== null}
        onCancel={() => setRenameTarget(null)}
        onOk={() => void submitRename()}
        okText="保存"
        cancelText="取消"
        confirmLoading={renaming}
      >
        <p className="modal-description">展示名称仅影响当前订阅；留空并保存可恢复使用来源标题。</p>
        <Input
          aria-label="订阅展示名称"
          placeholder={renameTarget?.title ?? undefined}
          maxLength={200}
          value={renameValue}
          onChange={(event) => setRenameValue(event.target.value)}
          onPressEnter={() => void submitRename()}
        />
      </Modal>
    </div>
  )
}
