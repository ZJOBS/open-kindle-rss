import {
  DownloadOutlined,
  EditOutlined,
  EyeOutlined,
  PlusOutlined,
  ReloadOutlined,
  SendOutlined,
} from '@ant-design/icons'
import { Alert, Button, Drawer, Empty, Form, Input, Modal, Popconfirm, Spin, Switch } from 'antd'
import { useCallback, useEffect, useState } from 'react'
import {
  cancelDeliveryBatch,
  createDeliveryBatch,
  downloadDeliveryBatch,
  getDeliveryBatch,
  getDeliveryPlan,
  listDeliveryBatches,
  previewDelivery,
  saveDeliveryPlan,
  sendDeliveryBatch,
  type DeliveryBatchDetail,
  type DeliveryBatchView,
  type DeliveryPlanView,
  type DeliveryPreviewView,
} from '../api/delivery'
import { ApiError } from '../api/client'
import { getOperationsStatus, type OperationsStatus } from '../api/operations'
import { useAuth } from '../auth/useAuth'
import { PageHeader } from '../components/PageHeader'
import { StatusPill } from '../components/StatusPill'
import { batchStatusLabel, batchStatusTone, type PillTone } from '../utils/status'
import {
  describeError,
  formatBytes,
  formatDateTime,
  formatDateTimeInZone,
  shortId,
} from '../utils/format'

interface PlanFormValues {
  enabled: boolean
  kindleEmail: string
  timezone: string
  localTime: string
}

const BATCH_PAGE_SIZE = 10

function isCancellable(status: string): boolean {
  return ['PLANNED', 'BUILDING', 'READY', 'PARTIAL', 'FAILED'].includes(status)
}

function isResendable(status: string): boolean {
  return ['SENT', 'FAILED', 'UNCERTAIN'].includes(status)
}

function canDownload(batch: DeliveryBatchView): boolean {
  return (
    Boolean(batch.epubFilename) &&
    batch.epubSizeBytes !== null &&
    batch.status !== 'PLANNED' &&
    batch.status !== 'BUILDING'
  )
}

function attemptTone(status: string): PillTone {
  if (['SUCCESS', 'ACCEPTED', 'SENT'].includes(status)) {
    return 'green'
  }
  if (['FAILED', 'REJECTED', 'UNCERTAIN'].includes(status)) {
    return 'red'
  }
  return 'amber'
}

function newIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (char) => {
    const value = Math.floor(Math.random() * 16)
    const nibble = char === 'x' ? value : (value & 0x3) | 0x8
    return nibble.toString(16)
  })
}

function triggerDownload(blob: Blob, fileName: string): void {
  const url = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = fileName.replace(/[/\\]/g, '_')
  document.body.appendChild(anchor)
  anchor.click()
  anchor.remove()
  URL.revokeObjectURL(url)
}

function triggerTypeLabel(triggerType: string): string {
  switch (triggerType) {
    case 'SCHEDULED':
      return '自动计划'
    case 'MANUAL':
      return '手动创建'
    default:
      return triggerType
  }
}

export function DeliveryPage() {
  const auth = useAuth()
  const [planForm] = Form.useForm<PlanFormValues>()
  const [plan, setPlan] = useState<DeliveryPlanView | null>(null)
  const [planLoading, setPlanLoading] = useState(true)
  const [planMissing, setPlanMissing] = useState(false)
  const [planError, setPlanError] = useState<string | null>(null)
  const [planModalOpen, setPlanModalOpen] = useState(false)
  const [planSaving, setPlanSaving] = useState(false)
  const [planFormError, setPlanFormError] = useState<string | null>(null)

  const [batches, setBatches] = useState<DeliveryBatchView[]>([])
  const [nextCursor, setNextCursor] = useState<string | null>(null)
  const [batchesLoading, setBatchesLoading] = useState(true)
  const [batchesLoadingMore, setBatchesLoadingMore] = useState(false)

  const [opsStatus, setOpsStatus] = useState<OperationsStatus | null>(null)
  const [opsStatusError, setOpsStatusError] = useState<string | null>(null)

  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)

  const [creatingBatch, setCreatingBatch] = useState(false)
  const [previewOpen, setPreviewOpen] = useState(false)
  const [previewLoading, setPreviewLoading] = useState(false)
  const [previewError, setPreviewError] = useState<string | null>(null)
  const [preview, setPreview] = useState<DeliveryPreviewView | null>(null)

  const [detailOpen, setDetailOpen] = useState(false)
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const [detail, setDetail] = useState<DeliveryBatchDetail | null>(null)
  const [detailLoading, setDetailLoading] = useState(false)
  const [detailError, setDetailError] = useState<string | null>(null)
  const [actionBusy, setActionBusy] = useState<string | null>(null)
  const [downloadingId, setDownloadingId] = useState<string | null>(null)

  const [resendTarget, setResendTarget] = useState<DeliveryBatchView | null>(null)
  const [resendConfirmed, setResendConfirmed] = useState(false)

  const loadOpsStatus = useCallback(async () => {
    try {
      const status = await getOperationsStatus()
      setOpsStatus(status)
      setOpsStatusError(null)
    } catch (cause) {
      setOpsStatus(null)
      setOpsStatusError(describeError(cause, '读取运维配置检查失败。'))
    }
  }, [])

  const loadBatches = useCallback(async () => {
    setBatchesLoading(true)
    setError(null)
    try {
      const page = await listDeliveryBatches({ limit: BATCH_PAGE_SIZE })
      setBatches(page.items)
      setNextCursor(page.nextCursor)
    } catch (cause) {
      setError(describeError(cause, '加载投递批次失败。'))
    } finally {
      setBatchesLoading(false)
    }
  }, [])

  useEffect(() => {
    let cancelled = false
    const run = async () => {
      setPlanLoading(true)
      setPlanError(null)
      try {
        const response = await getDeliveryPlan()
        if (!cancelled) {
          setPlan(response.plan)
          setPlanMissing(false)
        }
      } catch (cause) {
        if (cancelled) {
          return
        }
        setPlan(null)
        if (cause instanceof ApiError && cause.code === 'DELIVERY_PLAN_NOT_FOUND') {
          setPlanMissing(true)
        } else {
          setPlanMissing(false)
          setPlanError(describeError(cause, '读取投递计划失败。'))
        }
      } finally {
        if (!cancelled) {
          setPlanLoading(false)
        }
      }
    }
    void run()
    return () => {
      cancelled = true
    }
  }, [])

  useEffect(() => {
    let cancelled = false
    const run = async () => {
      setBatchesLoading(true)
      try {
        const page = await listDeliveryBatches({ limit: BATCH_PAGE_SIZE })
        if (!cancelled) {
          setBatches(page.items)
          setNextCursor(page.nextCursor)
        }
      } catch (cause) {
        if (!cancelled) {
          setError(describeError(cause, '加载投递批次失败。'))
        }
      } finally {
        if (!cancelled) {
          setBatchesLoading(false)
        }
      }
    }
    void run()
    // oxlint-disable-next-line react/set-state-in-effect
    void loadOpsStatus()
    return () => {
      cancelled = true
    }
  }, [loadOpsStatus])

  const loadMoreBatches = async () => {
    if (!nextCursor) {
      return
    }
    setBatchesLoadingMore(true)
    setError(null)
    try {
      const page = await listDeliveryBatches({ limit: BATCH_PAGE_SIZE, cursor: nextCursor })
      setBatches((current) => [...current, ...page.items])
      setNextCursor(page.nextCursor)
    } catch (cause) {
      setError(describeError(cause, '加载更多投递批次失败。'))
    } finally {
      setBatchesLoadingMore(false)
    }
  }

  const openPlanModal = () => {
    setPlanFormError(null)
    planForm.setFieldsValue({
      enabled: plan?.enabled ?? true,
      kindleEmail: '',
      timezone: plan?.timezone ?? 'Asia/Shanghai',
      localTime: plan ? plan.localTime.slice(0, 5) : '08:00',
    })
    setPlanModalOpen(true)
  }

  const closePlanModal = () => {
    if (planSaving) {
      return
    }
    setPlanModalOpen(false)
    setPlanFormError(null)
  }

  const submitPlan = async (values: PlanFormValues) => {
    if (!auth.csrfToken) {
      setPlanFormError('缺少 CSRF 令牌，请刷新页面后重试。')
      return
    }
    setPlanSaving(true)
    setPlanFormError(null)
    try {
      const localTime = /^\d{2}:\d{2}$/.test(values.localTime)
        ? `${values.localTime}:00`
        : values.localTime
      const response = await saveDeliveryPlan(
        {
          enabled: values.enabled,
          kindleEmail: values.kindleEmail.trim(),
          timezone: values.timezone.trim(),
          localTime,
          scheduleConfig: {
            windowPolicy: plan?.scheduleConfig.windowPolicy ?? 'DAILY_V1',
          },
        },
        auth.csrfToken,
      )
      setPlan(response.plan)
      setPlanMissing(false)
      setPlanModalOpen(false)
      setError(null)
      setNotice('投递计划已保存；完整收件邮箱不会在响应中回显。')
      void loadOpsStatus()
    } catch (cause) {
      setPlanFormError(describeError(cause, '保存投递计划失败。'))
    } finally {
      setPlanSaving(false)
    }
  }

  const openPreview = async () => {
    if (!auth.csrfToken) {
      setError('缺少 CSRF 令牌，请刷新页面后重试。')
      return
    }
    setPreviewOpen(true)
    setPreviewLoading(true)
    setPreviewError(null)
    try {
      const response = await previewDelivery(auth.csrfToken)
      setPreview(response)
    } catch (cause) {
      setPreview(null)
      setPreviewError(describeError(cause, '生成候选预览失败。'))
    } finally {
      setPreviewLoading(false)
    }
  }

  const createBatch = async () => {
    if (!auth.csrfToken) {
      setError('缺少 CSRF 令牌，请刷新页面后重试。')
      return
    }
    setCreatingBatch(true)
    setError(null)
    setNotice(null)
    try {
      const result = await createDeliveryBatch(newIdempotencyKey(), auth.csrfToken)
      setBatches((current) => [
        result.batch,
        ...current.filter((item) => item.id !== result.batch.id),
      ])
      setDetail(result)
      setSelectedId(result.batch.id)
      setDetailOpen(true)
      setDetailError(null)
      setNotice(
        `已登记手动批次 ${shortId(result.batch.id)}，当前状态：${batchStatusLabel(result.batch.status)}。`,
      )
      void loadOpsStatus()
    } catch (cause) {
      setError(describeError(cause, '创建手动批次失败。'))
    } finally {
      setCreatingBatch(false)
    }
  }

  const openBatch = async (batchId: string) => {
    setDetailOpen(true)
    setSelectedId(batchId)
    setDetail(null)
    setDetailError(null)
    setDetailLoading(true)
    try {
      const response = await getDeliveryBatch(batchId)
      setDetail(response)
      setSelectedId(response.batch.id)
    } catch (cause) {
      setDetailError(describeError(cause, '加载批次详情失败。'))
    } finally {
      setDetailLoading(false)
    }
  }

  const closeDetail = () => {
    setDetailOpen(false)
    setSelectedId(null)
    setDetail(null)
    setDetailError(null)
  }

  const applyDetail = (next: DeliveryBatchDetail) => {
    setDetail(next)
    setSelectedId(next.batch.id)
    setBatches((current) => {
      const exists = current.some((item) => item.id === next.batch.id)
      if (exists) {
        return current.map((item) => (item.id === next.batch.id ? next.batch : item))
      }
      return [next.batch, ...current]
    })
  }

  const refreshDetail = async (batchId: string) => {
    try {
      const response = await getDeliveryBatch(batchId)
      applyDetail(response)
    } catch (cause) {
      setDetailError(describeError(cause, '刷新批次详情失败。'))
    }
  }

  const handleSendReady = async (batch: DeliveryBatchView) => {
    if (!auth.csrfToken) {
      setDetailError('缺少 CSRF 令牌，请刷新页面后重试。')
      return
    }
    setActionBusy('send')
    setDetailError(null)
    try {
      const result = await sendDeliveryBatch(batch.id, auth.csrfToken, false)
      applyDetail(result)
      setNotice(`发送请求已处理，当前状态：${batchStatusLabel(result.batch.status)}。`)
      void loadOpsStatus()
    } catch (cause) {
      setDetailError(describeError(cause, '发送批次失败。'))
      await refreshDetail(batch.id)
    } finally {
      setActionBusy(null)
    }
  }

  const handleCancel = async (batch: DeliveryBatchView) => {
    if (!auth.csrfToken) {
      setDetailError('缺少 CSRF 令牌，请刷新页面后重试。')
      return
    }
    setActionBusy('cancel')
    setDetailError(null)
    try {
      const result = await cancelDeliveryBatch(batch.id, auth.csrfToken)
      applyDetail(result)
      setNotice('批次已取消；这不会撤回已经发送的邮件。')
      void loadOpsStatus()
    } catch (cause) {
      setDetailError(describeError(cause, '取消批次失败。'))
      await refreshDetail(batch.id)
    } finally {
      setActionBusy(null)
    }
  }

  const openResend = (batch: DeliveryBatchView) => {
    setResendTarget(batch)
    setResendConfirmed(false)
  }

  const closeResend = () => {
    if (actionBusy === 'resend') {
      return
    }
    setResendTarget(null)
    setResendConfirmed(false)
  }

  const confirmResend = async () => {
    if (!resendTarget || !auth.csrfToken) {
      return
    }
    setActionBusy('resend')
    setDetailError(null)
    setError(null)
    try {
      const result = await sendDeliveryBatch(resendTarget.id, auth.csrfToken, true)
      applyDetail(result)
      setResendTarget(null)
      setResendConfirmed(false)
      setDetailOpen(true)
      setNotice(
        result.batch.id === resendTarget.id
          ? `重发请求已处理，当前状态：${batchStatusLabel(result.batch.status)}。`
          : `已创建重发批次 ${shortId(result.batch.id)}，当前状态：${batchStatusLabel(result.batch.status)}。`,
      )
      void loadOpsStatus()
    } catch (cause) {
      setError(describeError(cause, '重发批次失败。'))
      setResendTarget(null)
      setResendConfirmed(false)
    } finally {
      setActionBusy(null)
    }
  }

  const handleDownload = async (batch: DeliveryBatchView) => {
    setDownloadingId(batch.id)
    setDetailError(null)
    try {
      const file = await downloadDeliveryBatch(batch.id)
      triggerDownload(file.blob, file.fileName ?? batch.epubFilename ?? 'open-kindle-rss.epub')
    } catch (cause) {
      setDetailError(describeError(cause, '下载 EPUB 失败。'))
    } finally {
      setDownloadingId(null)
    }
  }

  const planTitle = plan
    ? `每日 ${plan.localTime.slice(0, 5)} 投递`
    : planMissing
      ? '尚未配置投递计划'
      : '投递计划'

  const safety = opsStatus?.deliverySafety ?? null

  return (
    <div>
      <PageHeader
        eyebrow="Delivery · Kindle 投递"
        title="投递与批次"
        description="按每日窗口生成 EPUB 并通过 SMTP 发送到 Kindle 邮箱；所有发送与重发均由后端显式校验并留痕。"
        actions={
          <>
            <Button icon={<ReloadOutlined />} onClick={() => void loadBatches()}>
              刷新批次
            </Button>
            <Button
              icon={<EyeOutlined />}
              loading={previewLoading}
              onClick={() => void openPreview()}
            >
              候选预览
            </Button>
            <Button
              type="primary"
              icon={<PlusOutlined />}
              loading={creatingBatch}
              disabled={planMissing}
              title={planMissing ? '请先配置投递计划' : undefined}
              onClick={() => void createBatch()}
            >
              创建手动批次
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
      {planError ? (
        <Alert className="page-alert" type="error" showIcon message={planError} />
      ) : null}

      <div className="delivery-layout">
        <div>
          <div className="panel plan-card">
            <div className="plan-title-row">
              <div>
                <div className="eyebrow section-eyebrow">Delivery Plan</div>
                <div className="plan-title">{planTitle}</div>
              </div>
              <div className="plan-actions">
                {plan ? (
                  <StatusPill tone={plan.enabled ? 'green' : 'gray'}>
                    {plan.enabled ? '计划已启用' : '计划已停用'}
                  </StatusPill>
                ) : null}
                <Button icon={<EditOutlined />} onClick={openPlanModal} loading={planLoading}>
                  {plan ? '编辑计划' : '配置计划'}
                </Button>
              </div>
            </div>

            {planLoading ? (
              <div className="panel-loading">
                <Spin />
                <span>正在读取投递计划…</span>
              </div>
            ) : plan ? (
              <div className="plan-grid">
                <div className="plan-field">
                  <span>Kindle 收件邮箱</span>
                  <strong>{plan.kindleEmailMasked}</strong>
                </div>
                <div className="plan-field">
                  <span>时区</span>
                  <strong>{plan.timezone}</strong>
                </div>
                <div className="plan-field">
                  <span>本地投递时间</span>
                  <strong>每日 {plan.localTime.slice(0, 5)}</strong>
                </div>
                <div className="plan-field">
                  <span>窗口策略</span>
                  <strong>{plan.scheduleConfig.windowPolicy}</strong>
                </div>
                <div className="plan-field">
                  <span>计划 / 规则版本</span>
                  <strong>
                    v{plan.planVersion} / v{plan.ruleVersion}
                  </strong>
                </div>
                <div className="plan-field">
                  <span>最近更新</span>
                  <strong>{formatDateTime(plan.updatedAt)}</strong>
                </div>
              </div>
            ) : (
              <Empty
                className="panel-empty compact-empty"
                description={
                  planMissing
                    ? '尚未配置投递计划。保存 Kindle 邮箱、IANA 时区与每日投递时间后，才能生成候选预览和批次。'
                    : '无法读取投递计划，请稍后刷新。'
                }
              />
            )}
          </div>

          <div className="panel batch-panel">
            <div className="filter-bar">
              <div className="panel-heading">投递批次</div>
              <div className="filter-spacer" />
              <span className="toolbar-count">
                已加载 {batches.length} 个{nextCursor ? '，还有更多' : ''}
              </span>
            </div>
            {batchesLoading ? (
              <div className="panel-loading">
                <Spin />
                <span>正在加载投递批次…</span>
              </div>
            ) : batches.length === 0 ? (
              <Empty
                className="panel-empty"
                description="还没有投递批次。请在配置投递计划后创建手动批次。"
              />
            ) : (
              <>
                <div className="batch-table-head">
                  <div>批次</div>
                  <div>条目</div>
                  <div>大小</div>
                  <div>状态</div>
                  <div>发送时间</div>
                </div>
                <div className="batch-list">
                  {batches.map((batch) => (
                    <button
                      type="button"
                      className={`batch-row batch-row-button${
                        selectedId === batch.id && detailOpen ? ' active' : ''
                      }`}
                      key={batch.id}
                      onClick={() => void openBatch(batch.id)}
                    >
                      <div className="batch-main">
                        <strong>
                          {batch.triggerType === 'SCHEDULED' ? '计划投递' : '手动批次'} ·{' '}
                          {formatDateTimeInZone(batch.windowStart, batch.timezone)}
                        </strong>
                        <span>
                          {shortId(batch.id)} · 模板 {batch.epubTemplateVersion ?? '—'} · 计划 v
                          {batch.planVersion}
                        </span>
                      </div>
                      <div>{batch.itemCount} 篇</div>
                      <div>{formatBytes(batch.epubSizeBytes)}</div>
                      <div>
                        <StatusPill tone={batchStatusTone(batch.status)}>
                          {batchStatusLabel(batch.status)}
                        </StatusPill>
                      </div>
                      <div>{formatDateTime(batch.sentAt)}</div>
                    </button>
                  ))}
                </div>
                <div className="list-footer">
                  <span>
                    已加载 {batches.length} 个批次{nextCursor ? '，还有更多' : ''}
                  </span>
                  <Button
                    size="small"
                    disabled={!nextCursor}
                    loading={batchesLoadingMore}
                    onClick={() => void loadMoreBatches()}
                  >
                    加载更多
                  </Button>
                </div>
              </>
            )}
          </div>
        </div>

        <aside className="rail">
          <div className="panel rail-card">
            <div className="rail-head">
              <span className="rail-title">投递配置检查</span>
            </div>
            {opsStatusError ? (
              <Alert type="warning" showIcon message={opsStatusError} />
            ) : opsStatus ? (
              <>
                <div className="status-row">
                  <span className={`status-dot${opsStatus.mail.configured ? '' : ' amber'}`} />
                  <div>
                    <div className="status-title">
                      {opsStatus.mail.configured ? 'SMTP 配置已就绪' : 'SMTP 配置不完整'}
                    </div>
                    <div className="status-desc">
                      主机 {opsStatus.mail.smtpHostConfigured ? '已配置' : '未配置'} · 发件地址{' '}
                      {opsStatus.mail.fromAddressConfigured ? '已配置' : '未配置'}
                    </div>
                  </div>
                </div>
                <div className="status-row">
                  <span className={`status-dot${safety?.autoDeliveryPaused ? ' amber' : ''}`} />
                  <div>
                    <div className="status-title">
                      {safety?.autoDeliveryPaused
                        ? '自动投递安全门控暂停中'
                        : '自动投递安全门控已恢复'}
                    </div>
                    <div className="status-desc">
                      {safety?.autoDeliveryPaused
                        ? `原因：${safety.pauseReason ?? '未说明'} · 可在系统设置中核查后恢复`
                        : '自动计划扫描、自动构建与自动发送受实例开关控制'}
                    </div>
                  </div>
                </div>
                <div className="status-row">
                  <span className={`status-dot${plan?.enabled ? '' : ' gray'}`} />
                  <div>
                    <div className="status-title">
                      {plan
                        ? plan.enabled
                          ? '每日投递计划已启用'
                          : '每日投递计划已停用'
                        : '尚未配置投递计划'}
                    </div>
                    <div className="status-desc">
                      {plan
                        ? `${plan.timezone} · 每日 ${plan.localTime.slice(0, 5)} · 手动发送不依赖自动计划`
                        : '请先保存 Kindle 邮箱、时区与投递时间'}
                    </div>
                  </div>
                </div>
              </>
            ) : (
              <div className="panel-loading compact-loading">
                <Spin />
                <span>正在读取配置检查…</span>
              </div>
            )}
          </div>

          <div className="panel rail-card">
            <div className="rail-head">
              <span className="rail-title">本次候选预览</span>
              {preview ? (
                <button
                  type="button"
                  className="rail-link link-button"
                  onClick={() => setPreviewOpen(true)}
                >
                  查看 →
                </button>
              ) : null}
            </div>
            {preview && !previewError ? (
              <>
                <div className="delivery-time">
                  <strong>{preview.summary.included}</strong>
                  <span>篇纳入候选</span>
                </div>
                <div className="delivery-date">
                  窗口 {formatDateTimeInZone(preview.windowStart, preview.timezone)} 至{' '}
                  {formatDateTimeInZone(preview.windowEnd, preview.timezone)}
                </div>
                <div className="delivery-progress">
                  <i
                    style={{
                      width: `${Math.min(
                        100,
                        preview.maxItems > 0
                          ? (preview.summary.included / preview.maxItems) * 100
                          : 0,
                      )}%`,
                    }}
                  />
                </div>
                <div className="delivery-meta">
                  <span>
                    预计 <strong>{formatBytes(preview.summary.estimatedEpubBytes)}</strong>
                  </span>
                  <span>
                    上限 <strong>{formatBytes(preview.maxEpubBytes)}</strong>
                  </span>
                </div>
                {preview.summary.exceedsMaxEpubBytes ? (
                  <p className="rail-warning">
                    估算体积超过单批上限，实际创建批次前需调整筛选或配置。
                  </p>
                ) : null}
              </>
            ) : (
              <div className="rail-empty">
                <p>预览只读计算窗口候选与体积，不会创建批次或发送邮件。</p>
                <Button
                  className="rail-full-btn"
                  icon={<EyeOutlined />}
                  loading={previewLoading}
                  onClick={() => void openPreview()}
                >
                  生成候选预览
                </Button>
              </div>
            )}
          </div>
        </aside>
      </div>

      <Modal
        title={plan ? '编辑投递计划' : '配置投递计划'}
        open={planModalOpen}
        onCancel={closePlanModal}
        footer={null}
        destroyOnHidden
      >
        <p className="modal-description">
          服务端不会回传完整 Kindle 邮箱，因此每次保存都需要重新输入。时区使用 IANA 标识（例如
          Asia/Shanghai）。
        </p>
        {plan ? (
          <div className="modal-current-hint">
            当前收件邮箱：<strong>{plan.kindleEmailMasked}</strong>
          </div>
        ) : null}
        {planFormError ? (
          <Alert className="modal-alert" type="error" showIcon message={planFormError} />
        ) : null}
        <Form<PlanFormValues>
          form={planForm}
          layout="vertical"
          requiredMark={false}
          onFinish={(values) => void submitPlan(values)}
        >
          <Form.Item label="启用自动投递计划" name="enabled" valuePropName="checked">
            <Switch />
          </Form.Item>
          <Form.Item
            label="Kindle 收件邮箱"
            name="kindleEmail"
            rules={[
              { required: true, message: '请输入完整的 Kindle 收件邮箱' },
              { type: 'email', message: '请输入有效的邮箱地址' },
              { max: 320, message: '邮箱地址过长' },
            ]}
          >
            <Input
              placeholder={plan?.kindleEmailMasked ?? 'your-name@kindle.com'}
              autoComplete="off"
            />
          </Form.Item>
          <Form.Item
            label="IANA 时区"
            name="timezone"
            rules={[
              { required: true, message: '请输入 IANA 时区标识' },
              { max: 64, message: '时区标识过长' },
            ]}
          >
            <Input placeholder="Asia/Shanghai" />
          </Form.Item>
          <Form.Item
            label="每日投递时间"
            name="localTime"
            rules={[{ required: true, message: '请选择每日投递时间' }]}
          >
            <Input type="time" />
          </Form.Item>
          <div className="modal-actions">
            <Button onClick={closePlanModal} disabled={planSaving}>
              取消
            </Button>
            <Button type="primary" htmlType="submit" loading={planSaving}>
              保存计划
            </Button>
          </div>
        </Form>
      </Modal>

      <Drawer
        title="候选预览"
        open={previewOpen}
        onClose={() => setPreviewOpen(false)}
        width="min(680px, 100vw)"
        className="article-drawer"
      >
        {previewLoading ? (
          <div className="panel-loading">
            <Spin />
            <span>正在计算候选与体积…</span>
          </div>
        ) : previewError ? (
          <Alert type="error" showIcon message={previewError} />
        ) : preview ? (
          <div className="reader">
            <div className="detail-summary-grid">
              <div className="field-preview">
                <span>纳入候选</span>
                <strong>{preview.summary.included} 篇</strong>
              </div>
              <div className="field-preview">
                <span>窗口内条目</span>
                <strong>{preview.summary.windowEntries} 篇</strong>
              </div>
              <div className="field-preview">
                <span>规则排除</span>
                <strong>{preview.summary.excludedByRules} 篇</strong>
              </div>
              <div className="field-preview">
                <span>估算体积</span>
                <strong>{formatBytes(preview.summary.estimatedEpubBytes)}</strong>
              </div>
              <div className="field-preview">
                <span>执行规则</span>
                <strong>{preview.enabledRuleCount} 条</strong>
              </div>
              <div className="field-preview">
                <span>版本</span>
                <strong>
                  计划 v{preview.planVersion} / 规则 v{preview.ruleVersion}
                </strong>
              </div>
            </div>

            <div className="detail-note">
              <div>
                <span>窗口</span>
                <strong>
                  {formatDateTimeInZone(preview.windowStart, preview.timezone)} 至{' '}
                  {formatDateTimeInZone(preview.windowEnd, preview.timezone)}
                </strong>
              </div>
              <div>
                <span>时区 / 策略</span>
                <strong>
                  {preview.timezone} · {preview.windowPolicy}
                </strong>
              </div>
              <div>
                <span>上限</span>
                <strong>
                  {preview.maxItems} 篇 / {formatBytes(preview.maxEpubBytes)}
                </strong>
              </div>
            </div>

            {preview.summary.truncated ? (
              <Alert
                className="drawer-alert"
                type="warning"
                showIcon
                message="候选超过单批上限，部分通过规则的文章未纳入本次预览。"
              />
            ) : null}
            {preview.summary.scanTruncated ? (
              <Alert
                className="drawer-alert"
                type="warning"
                showIcon
                message="窗口内条目数超过扫描上限，本次仅统计已扫描部分。"
              />
            ) : null}
            {preview.summary.exceedsMaxEpubBytes ? (
              <Alert
                className="drawer-alert"
                type="error"
                showIcon
                message="估算 EPUB 体积超过单批上限。"
              />
            ) : null}

            {preview.items.length === 0 ? (
              <Empty description="当前窗口内没有符合条件的文章。" />
            ) : (
              <div className="detail-list">
                {preview.items.map((item, index) => (
                  <div className="detail-list-row" key={item.entry.id}>
                    <div className="detail-order">{index + 1}</div>
                    <div className="detail-list-main">
                      <strong>{item.entry.title || '无标题'}</strong>
                      <p>
                        {item.entry.sourceTitle || '未知来源'} ·{' '}
                        {formatDateTime(item.entry.publishedAt ?? item.entry.firstSeenAt)} ·{' '}
                        {item.contentSource === 'FULL_TEXT' ? '正文全文' : '摘要回退'} ·{' '}
                        {item.contentChars} 字符
                      </p>
                    </div>
                    <span className="rule-tag">{formatBytes(item.estimatedBytes)}</span>
                  </div>
                ))}
              </div>
            )}
          </div>
        ) : (
          <Empty description="尚未生成预览" />
        )}
      </Drawer>

      <Drawer
        title={detail ? `批次 ${shortId(detail.batch.id, 12)}` : '批次详情'}
        open={detailOpen}
        onClose={closeDetail}
        width="min(700px, 100vw)"
        className="article-drawer"
        extra={
          detail ? (
            <div className="drawer-extra-actions">
              {canDownload(detail.batch) ? (
                <Button
                  icon={<DownloadOutlined />}
                  loading={downloadingId === detail.batch.id}
                  onClick={() => void handleDownload(detail.batch)}
                >
                  下载 EPUB
                </Button>
              ) : null}
            </div>
          ) : null
        }
      >
        {detailLoading ? (
          <div className="panel-loading">
            <Spin />
            <span>正在加载批次详情…</span>
          </div>
        ) : detailError && !detail ? (
          <Alert type="error" showIcon message={detailError} />
        ) : detail ? (
          <div className="batch-detail">
            {detailError ? (
              <Alert
                className="drawer-alert"
                type="error"
                showIcon
                message={detailError}
                closable
                onClose={() => setDetailError(null)}
              />
            ) : null}

            <div className="detail-head-row">
              <div>
                <div className="eyebrow section-eyebrow">Batch Status</div>
                <h3>{batchStatusLabel(detail.batch.status)}</h3>
              </div>
              <StatusPill tone={batchStatusTone(detail.batch.status)}>
                {batchStatusLabel(detail.batch.status)}
              </StatusPill>
            </div>

            <div className="batch-action-bar">
              {detail.batch.status === 'READY' ? (
                <Popconfirm
                  title="立即发送该批次？"
                  description="将通过 SMTP 发送到已配置的 Kindle 邮箱；SMTP 接受不代表设备一定已收到。"
                  okText="发送"
                  cancelText="取消"
                  onConfirm={() => void handleSendReady(detail.batch)}
                >
                  <Button type="primary" icon={<SendOutlined />} loading={actionBusy === 'send'}>
                    发送批次
                  </Button>
                </Popconfirm>
              ) : null}
              {isResendable(detail.batch.status) ? (
                <Button
                  type="primary"
                  icon={<SendOutlined />}
                  loading={actionBusy === 'resend'}
                  onClick={() => openResend(detail.batch)}
                >
                  确认重发
                </Button>
              ) : null}
              {isCancellable(detail.batch.status) ? (
                <Popconfirm
                  title="取消该批次？"
                  description="取消不会撤回已经发送的邮件，且仅适用于后端允许取消的状态。"
                  okText="取消批次"
                  cancelText="保留"
                  onConfirm={() => void handleCancel(detail.batch)}
                >
                  <Button danger loading={actionBusy === 'cancel'}>
                    取消批次
                  </Button>
                </Popconfirm>
              ) : null}
              <Button onClick={() => void refreshDetail(detail.batch.id)}>刷新详情</Button>
              {detail.batch.status === 'UNCERTAIN' ? (
                <span className="action-hint">
                  结果不确定：请在确认 Kindle 端与邮箱后，再决定是否显式重发。
                </span>
              ) : null}
            </div>

            <div className="detail-summary-grid">
              <div className="field-preview">
                <span>触发方式</span>
                <strong>{triggerTypeLabel(detail.batch.triggerType)}</strong>
              </div>
              <div className="field-preview">
                <span>条目数</span>
                <strong>{detail.batch.itemCount} 篇</strong>
              </div>
              <div className="field-preview">
                <span>EPUB 大小</span>
                <strong>{formatBytes(detail.batch.epubSizeBytes)}</strong>
              </div>
              <div className="field-preview">
                <span>生成器 / 模板</span>
                <strong>
                  {detail.batch.epubGeneratorVersion ?? '—'} /{' '}
                  {detail.batch.epubTemplateVersion ?? '—'}
                </strong>
              </div>
              <div className="field-preview">
                <span>时区 / 计划版本</span>
                <strong>
                  {detail.batch.timezone} / v{detail.batch.planVersion}
                </strong>
              </div>
              <div className="field-preview">
                <span>创建时间</span>
                <strong>{formatDateTime(detail.batch.createdAt)}</strong>
              </div>
              <div className="field-preview">
                <span>就绪时间</span>
                <strong>{formatDateTime(detail.batch.readyAt)}</strong>
              </div>
              <div className="field-preview">
                <span>发送时间</span>
                <strong>{formatDateTime(detail.batch.sentAt)}</strong>
              </div>
            </div>

            <div className="detail-note">
              <div>
                <span>投递窗口</span>
                <strong>
                  {formatDateTimeInZone(detail.batch.windowStart, detail.batch.timezone)} 至{' '}
                  {formatDateTimeInZone(detail.batch.windowEnd, detail.batch.timezone)}
                </strong>
              </div>
              <div>
                <span>EPUB 文件名</span>
                <strong>{detail.batch.epubFilename ?? '—'}</strong>
              </div>
              <div>
                <span>SHA-256</span>
                <strong className="mono-break">{detail.batch.epubSha256 ?? '—'}</strong>
              </div>
              {detail.batch.lastErrorCode ? (
                <div>
                  <span>最近错误码</span>
                  <strong>{detail.batch.lastErrorCode}</strong>
                </div>
              ) : null}
              {detail.batch.resentFromBatchId ? (
                <div>
                  <span>重发来源批次</span>
                  <strong>{detail.batch.resentFromBatchId}</strong>
                </div>
              ) : null}
            </div>

            <h4 className="detail-section-title">不可变条目快照</h4>
            {detail.items.length === 0 ? (
              <Empty description="该批次没有条目快照。" />
            ) : (
              <div className="detail-list">
                {detail.items.map((item) => (
                  <div className="detail-list-row" key={item.feedEntryId}>
                    <div className="detail-order">{item.ordinal + 1}</div>
                    <div className="detail-list-main">
                      <strong>{item.title || '无标题'}</strong>
                      <p>
                        {item.sourceTitle || '未知来源'}
                        {item.author ? ` · ${item.author}` : ''} ·{' '}
                        {item.contentSource === 'FULL_TEXT' ? '正文全文' : '摘要回退'} ·{' '}
                        {item.contentChars} 字符
                      </p>
                    </div>
                  </div>
                ))}
              </div>
            )}

            <h4 className="detail-section-title">投递尝试</h4>
            {detail.attempts.length === 0 ? (
              <Empty description="还没有投递尝试记录。" />
            ) : (
              <div className="detail-list">
                {detail.attempts.map((attempt) => (
                  <div className="detail-attempt" key={attempt.id}>
                    <div className="detail-attempt-head">
                      <strong>第 {attempt.attemptNo} 次尝试</strong>
                      <StatusPill tone={attemptTone(attempt.status)}>{attempt.status}</StatusPill>
                    </div>
                    <p>
                      开始 {formatDateTime(attempt.startedAt)} · 结束{' '}
                      {formatDateTime(attempt.finishedAt)}
                    </p>
                    {attempt.errorCode ? <p>错误码：{attempt.errorCode}</p> : null}
                    {attempt.sanitizedDetail ? <p>{attempt.sanitizedDetail}</p> : null}
                    {attempt.smtpMessageId ? (
                      <p className="mono-break">SMTP 消息 ID：{attempt.smtpMessageId}</p>
                    ) : null}
                  </div>
                ))}
              </div>
            )}
          </div>
        ) : (
          <Empty description="选择批次查看详情" />
        )}
      </Drawer>

      <Modal
        title="确认重发已结束批次？"
        open={resendTarget !== null}
        onCancel={closeResend}
        footer={null}
        destroyOnHidden
      >
        <Alert
          className="modal-alert"
          type="warning"
          showIcon
          message="重发会创建新的批次并再次发送 EPUB"
          description="这可能在你的 Kindle 中产生重复书籍。若原批次状态为“结果不确定”，请先核对 Kindle 和收件邮箱，确认未收到后再重发。"
        />
        {resendTarget ? (
          <div className="modal-current-hint">
            来源批次：<strong>{shortId(resendTarget.id, 12)}</strong> · 当前状态：
            <strong>{batchStatusLabel(resendTarget.status)}</strong> · {resendTarget.itemCount} 篇
          </div>
        ) : null}
        <label className="confirm-check">
          <input
            type="checkbox"
            checked={resendConfirmed}
            onChange={(event) => setResendConfirmed(event.target.checked)}
          />
          <span>我已核查原批次与 Kindle 邮箱，确认仍要重发并承担重复投递风险。</span>
        </label>
        <div className="modal-actions">
          <Button onClick={closeResend} disabled={actionBusy === 'resend'}>
            取消
          </Button>
          <Button
            type="primary"
            danger
            icon={<SendOutlined />}
            disabled={!resendConfirmed}
            loading={actionBusy === 'resend'}
            onClick={() => void confirmResend()}
          >
            确认重发
          </Button>
        </div>
      </Modal>
    </div>
  )
}
