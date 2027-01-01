import {
  DeleteOutlined,
  EyeOutlined,
  PlayCircleOutlined,
  ReloadOutlined,
  SafetyCertificateOutlined,
  ToolOutlined,
} from '@ant-design/icons'
import { Alert, Button, Empty, Modal, Popconfirm, Spin } from 'antd'
import { useCallback, useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { AUTH_EXPIRED_EVENT, ApiError } from '../api/client'
import { getDeliveryPlan, type DeliveryPlanView } from '../api/delivery'
import {
  applyCleanup,
  deleteMyPersonalData,
  getDeliveryBacklog,
  getOperationsDiagnostics,
  getOperationsStatus,
  getPrivacyDeletionPreview,
  pauseDeliverySafety,
  releaseDeliveryBacklog,
  resumeDeliverySafety,
  runCleanupDryRun,
  runRecoveryScan,
  type CleanupRunReport,
  type DeliveryBacklogStatus,
  type OperationsDiagnostics,
  type OperationsStatus,
  type PrivacyDeletionPreview,
  type PrivacyDeletionReport,
  type RecoveryReport,
} from '../api/operations'
import { useAuth } from '../auth/useAuth'
import { PageHeader } from '../components/PageHeader'
import { StatusPill } from '../components/StatusPill'
import type { PillTone } from '../utils/status'
import { describeError, formatBytes, formatDateTime, shortId } from '../utils/format'

type CleanupCategoryKey =
  | 'loginTokens'
  | 'sessions'
  | 'pollRuns'
  | 'articleContents'
  | 'feedEntries'
  | 'artifacts'
  | 'tempFiles'

const CLEANUP_CATEGORIES: { key: CleanupCategoryKey; label: string; description: string }[] = [
  { key: 'loginTokens', label: '过期登录令牌', description: '超过有效期的 magic link 令牌' },
  { key: 'sessions', label: '过期会话', description: '已过期或已撤销的浏览器会话' },
  { key: 'pollRuns', label: '轮询记录', description: '超过保留期的已完成轮询日志' },
  {
    key: 'articleContents',
    label: '正文载荷',
    description: '超过保留期且未被收藏或未完成批次引用',
  },
  {
    key: 'feedEntries',
    label: 'Feed 条目',
    description: '超过保留期且未被收藏、快照或正文引用',
  },
  { key: 'artifacts', label: 'EPUB 产物', description: '超过保留期的终态批次 artifact' },
  { key: 'tempFiles', label: '临时文件', description: '受控目录内超期遗留临时文件' },
]

const AUTOMATION_FLAGS: {
  key: keyof OperationsStatus['automation']
  label: string
  note: string
}[] = [
  { key: 'pollingEnabled', label: '自动轮询', note: '按计划抓取订阅源的新条目' },
  { key: 'contentFetchEnabled', label: '正文抓取', note: '抓取并净化文章正文与图片' },
  { key: 'deliveryAutomationEnabled', label: '自动投递调度', note: '按计划窗口登记并构建批次' },
  { key: 'deliveryAutoSendEnabled', label: '自动发送邮件', note: '构建就绪后自动通过 SMTP 发送' },
  { key: 'recoveryEnabled', label: '恢复扫描作业', note: '统计过期租约并核对 SENDING 批次' },
  { key: 'cleanupEnabled', label: '保留期清理作业', note: '周期执行只读 dry-run 审计' },
]

const PRIVACY_ITEMS: { key: keyof Omit<PrivacyDeletionPreview, 'observedAt'>; label: string }[] = [
  { key: 'loginTokens', label: '登录令牌' },
  { key: 'sessions', label: '浏览器会话（含当前会话）' },
  { key: 'subscriptions', label: '个人订阅' },
  { key: 'feedGroups', label: '订阅分组' },
  { key: 'filterRules', label: '过滤规则' },
  { key: 'favorites', label: '收藏关系' },
  { key: 'deliveryPlans', label: '投递计划' },
  { key: 'deliveryBatches', label: '投递批次' },
  { key: 'deliveryBatchItems', label: '批次条目快照' },
  { key: 'deliveryAttempts', label: '投递尝试' },
  { key: 'deliveryScheduleRuns', label: '调度窗口记录' },
  { key: 'deliveryBacklogReleases', label: '积压释放审计' },
  { key: 'deliveryResendLinksToUnlink', label: '解除重发关联' },
  { key: 'artifactFiles', label: 'EPUB artifact 文件' },
]

function pauseReasonLabel(reason: string | null): string {
  switch (reason) {
    case null:
      return '无'
    case 'INITIAL_SAFE_DEFAULT':
      return '初始安全默认暂停'
    case 'BACKUP_RESTORE_SUSPECTED':
      return '疑似备份恢复后暂停'
    case 'MANUAL_PAUSE':
      return '人工暂停'
    default:
      return reason
  }
}

function healthTone(status: string): PillTone {
  if (status === 'UP') {
    return 'green'
  }
  if (status === 'DOWN') {
    return 'red'
  }
  return 'amber'
}

function CleanupReportView({ report }: { report: CleanupRunReport }) {
  const isDryRun = report.mode === 'DRY_RUN'
  return (
    <div className="ops-result">
      <div className="ops-result-head">
        <div>
          <strong>
            {isDryRun ? '清理 dry-run 结果' : '清理执行结果'} · 运行 {shortId(report.runId, 12)}
          </strong>
          <p>
            {formatDateTime(report.runAt)} · 触发{' '}
            {report.triggerType === 'MANUAL' ? '手动' : '计划'} · 批量上限 {report.batchSize} ·
            候选合计 {report.totalCandidates} · 实际处理 {report.totalAffected} · 失败{' '}
            {report.failures}
          </p>
        </div>
        <StatusPill tone={isDryRun ? 'blue' : report.failures > 0 ? 'red' : 'green'}>
          {isDryRun ? '只读预览' : '已执行'}
        </StatusPill>
      </div>
      <div className="cleanup-grid">
        {CLEANUP_CATEGORIES.map((category) => {
          const value = report[category.key]
          return (
            <div className="cleanup-item" key={category.key}>
              <span title={category.description}>{category.label}</span>
              <strong>
                {isDryRun
                  ? `${value.candidateCount} 个候选`
                  : `处理 ${value.affectedCount} / 候选 ${value.candidateCount}`}
              </strong>
              <p>
                {value.truncated ? '仅列出批量上限内的候选' : '候选未截断'}
                {value.failedCount > 0 ? ` · 失败 ${value.failedCount}` : ''}
              </p>
            </div>
          )
        })}
      </div>
    </div>
  )
}

export function SettingsPage() {
  const auth = useAuth()
  const navigate = useNavigate()

  const [status, setStatus] = useState<OperationsStatus | null>(null)
  const [statusLoading, setStatusLoading] = useState(true)
  const [statusError, setStatusError] = useState<string | null>(null)
  const [diagnostics, setDiagnostics] = useState<OperationsDiagnostics | null>(null)
  const [diagnosticsLoading, setDiagnosticsLoading] = useState(true)
  const [diagnosticsError, setDiagnosticsError] = useState<string | null>(null)
  const [backlog, setBacklog] = useState<DeliveryBacklogStatus | null>(null)
  const [backlogLoading, setBacklogLoading] = useState(true)
  const [backlogError, setBacklogError] = useState<string | null>(null)
  const [privacy, setPrivacy] = useState<PrivacyDeletionPreview | null>(null)
  const [privacyLoading, setPrivacyLoading] = useState(true)
  const [privacyError, setPrivacyError] = useState<string | null>(null)
  const [plan, setPlan] = useState<DeliveryPlanView | null>(null)
  const [planLoading, setPlanLoading] = useState(true)
  const [planMissing, setPlanMissing] = useState(false)
  const [planError, setPlanError] = useState<string | null>(null)

  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const [actionBusy, setActionBusy] = useState<string | null>(null)

  const [recoveryReport, setRecoveryReport] = useState<RecoveryReport | null>(null)
  const [cleanupReport, setCleanupReport] = useState<CleanupRunReport | null>(null)

  const [resumeModalOpen, setResumeModalOpen] = useState(false)
  const [resumeChecked, setResumeChecked] = useState(false)
  const [backlogModalOpen, setBacklogModalOpen] = useState(false)
  const [backlogChecked, setBacklogChecked] = useState(false)
  const [cleanupModalOpen, setCleanupModalOpen] = useState(false)
  const [cleanupChecked, setCleanupChecked] = useState(false)
  const [privacyModalOpen, setPrivacyModalOpen] = useState(false)
  const [privacyChecked, setPrivacyChecked] = useState(false)
  const [privacyModalError, setPrivacyModalError] = useState<string | null>(null)
  const [privacyReport, setPrivacyReport] = useState<PrivacyDeletionReport | null>(null)

  const loadStatus = useCallback(async () => {
    setStatusLoading(true)
    try {
      const response = await getOperationsStatus()
      setStatus(response)
      setStatusError(null)
    } catch (cause) {
      setStatusError(describeError(cause, '读取运维状态失败。'))
    } finally {
      setStatusLoading(false)
    }
  }, [])

  const loadDiagnostics = useCallback(async () => {
    setDiagnosticsLoading(true)
    try {
      const response = await getOperationsDiagnostics()
      setDiagnostics(response)
      setDiagnosticsError(null)
    } catch (cause) {
      setDiagnosticsError(describeError(cause, '读取运维诊断失败。'))
    } finally {
      setDiagnosticsLoading(false)
    }
  }, [])

  const loadBacklog = useCallback(async () => {
    setBacklogLoading(true)
    try {
      const response = await getDeliveryBacklog()
      setBacklog(response)
      setBacklogError(null)
    } catch (cause) {
      setBacklogError(describeError(cause, '读取投递积压状态失败。'))
    } finally {
      setBacklogLoading(false)
    }
  }, [])

  const loadPrivacy = useCallback(async () => {
    setPrivacyLoading(true)
    try {
      const response = await getPrivacyDeletionPreview()
      setPrivacy(response)
      setPrivacyError(null)
    } catch (cause) {
      setPrivacyError(describeError(cause, '读取隐私删除预检失败。'))
    } finally {
      setPrivacyLoading(false)
    }
  }, [])

  const loadPlan = useCallback(async () => {
    setPlanLoading(true)
    try {
      const response = await getDeliveryPlan()
      setPlan(response.plan)
      setPlanMissing(false)
      setPlanError(null)
    } catch (cause) {
      setPlan(null)
      if (cause instanceof ApiError && cause.code === 'DELIVERY_PLAN_NOT_FOUND') {
        setPlanMissing(true)
        setPlanError(null)
      } else {
        setPlanMissing(false)
        setPlanError(describeError(cause, '读取投递计划失败。'))
      }
    } finally {
      setPlanLoading(false)
    }
  }, [])

  const reloadAll = useCallback(() => {
    void loadStatus()
    void loadDiagnostics()
    void loadBacklog()
    void loadPrivacy()
    void loadPlan()
  }, [loadBacklog, loadDiagnostics, loadPlan, loadPrivacy, loadStatus])

  useEffect(() => {
    // oxlint-disable-next-line react/set-state-in-effect
    void loadStatus()
    void loadDiagnostics()
    void loadBacklog()
    void loadPrivacy()
    void loadPlan()
  }, [loadBacklog, loadDiagnostics, loadPlan, loadPrivacy, loadStatus])

  const requireCsrf = (): string | null => {
    if (!auth.csrfToken) {
      setError('缺少 CSRF 令牌，请刷新页面后重试。')
      return null
    }
    return auth.csrfToken
  }

  const handlePause = async () => {
    const csrf = requireCsrf()
    if (!csrf) {
      return
    }
    setActionBusy('pause')
    setError(null)
    setNotice(null)
    try {
      await pauseDeliverySafety(csrf)
      setNotice('自动投递已暂停；手动批次与手动发送不受影响。')
      await Promise.all([loadStatus(), loadBacklog()])
    } catch (cause) {
      setError(describeError(cause, '暂停自动投递失败。'))
    } finally {
      setActionBusy(null)
    }
  }

  const openResumeModal = () => {
    setResumeChecked(false)
    setResumeModalOpen(true)
  }

  const handleResume = async () => {
    const csrf = requireCsrf()
    if (!csrf) {
      return
    }
    setActionBusy('resume')
    setError(null)
    setNotice(null)
    try {
      await resumeDeliverySafety(csrf)
      setResumeModalOpen(false)
      setResumeChecked(false)
      setNotice('自动投递安全门控已恢复；不会自动重发 UNCERTAIN 批次。')
      await Promise.all([loadStatus(), loadBacklog()])
    } catch (cause) {
      setError(describeError(cause, '恢复自动投递失败。'))
      setResumeModalOpen(false)
    } finally {
      setActionBusy(null)
    }
  }

  const openBacklogModal = () => {
    setBacklogChecked(false)
    setBacklogModalOpen(true)
  }

  const handleReleaseBacklog = async () => {
    const csrf = requireCsrf()
    if (!csrf) {
      return
    }
    setActionBusy('backlog')
    setError(null)
    setNotice(null)
    try {
      await releaseDeliveryBacklog(csrf)
      setBacklogModalOpen(false)
      setBacklogChecked(false)
      setNotice('积压挂起已释放；自动调度仍按原计划窗口逐轮补处理。')
      await Promise.all([loadBacklog(), loadStatus()])
    } catch (cause) {
      setError(describeError(cause, '释放积压挂起失败。'))
      setBacklogModalOpen(false)
    } finally {
      setActionBusy(null)
    }
  }

  const handleRecovery = async () => {
    const csrf = requireCsrf()
    if (!csrf) {
      return
    }
    setActionBusy('recovery')
    setError(null)
    setNotice(null)
    try {
      const report = await runRecoveryScan(csrf)
      setRecoveryReport(report)
      setNotice('恢复扫描已完成；不会自动重发任何邮件。')
      await Promise.all([loadStatus(), loadBacklog()])
    } catch (cause) {
      setError(describeError(cause, '执行恢复扫描失败。'))
    } finally {
      setActionBusy(null)
    }
  }

  const handleCleanupDryRun = async () => {
    const csrf = requireCsrf()
    if (!csrf) {
      return
    }
    setActionBusy('dry-run')
    setError(null)
    setNotice(null)
    try {
      const report = await runCleanupDryRun(csrf)
      setCleanupReport(report)
      setNotice('清理 dry-run 已完成；未删除或修改任何数据。')
      await loadStatus()
    } catch (cause) {
      setError(describeError(cause, '执行清理 dry-run 失败。'))
    } finally {
      setActionBusy(null)
    }
  }

  const openCleanupModal = () => {
    setCleanupChecked(false)
    setCleanupModalOpen(true)
  }

  const handleCleanupApply = async () => {
    const csrf = requireCsrf()
    if (!csrf) {
      return
    }
    setActionBusy('cleanup-apply')
    setError(null)
    setNotice(null)
    try {
      const report = await applyCleanup(csrf)
      setCleanupReport(report)
      setCleanupModalOpen(false)
      setCleanupChecked(false)
      setNotice('显式清理已完成；收藏、进行中与 UNCERTAIN 批次引用的内容受保护。')
      await Promise.all([loadStatus(), loadDiagnostics()])
    } catch (cause) {
      setError(describeError(cause, '执行清理失败。'))
      setCleanupModalOpen(false)
    } finally {
      setActionBusy(null)
    }
  }

  const openPrivacyModal = () => {
    setPrivacyChecked(false)
    setPrivacyModalError(null)
    setPrivacyModalOpen(true)
  }

  const handleDeletePrivacy = async () => {
    const csrf = requireCsrf()
    if (!csrf) {
      return
    }
    setActionBusy('privacy-delete')
    setPrivacyModalError(null)
    setError(null)
    setNotice(null)
    try {
      const report = await deleteMyPersonalData(csrf)
      setPrivacyModalOpen(false)
      setPrivacyChecked(false)
      setPrivacyReport(report)
    } catch (cause) {
      setPrivacyModalError(describeError(cause, '删除个人数据失败。'))
    } finally {
      setActionBusy(null)
    }
  }

  const closePrivacyReport = () => {
    setPrivacyReport(null)
    window.dispatchEvent(new Event(AUTH_EXPIRED_EVENT))
  }

  const deliverySafety = status?.deliverySafety ?? null
  const scheduler = status?.scheduler ?? null
  const feeds = status?.feeds ?? null
  const content = status?.content ?? null
  const storage = status?.storage ?? null
  const backup = status?.backup ?? null
  const mail = status?.mail ?? null
  const latestCleanup = status?.latestCleanup ?? null

  return (
    <div>
      <PageHeader
        eyebrow="Settings · 实例配置"
        title="系统设置"
        description="敏感配置只来自部署环境变量或挂载密钥文件；页面仅展示脱敏状态与运维摘要，所有授权仍在后端执行。"
        actions={
          <Button icon={<ReloadOutlined />} onClick={reloadAll}>
            重新检查
          </Button>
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
            <span className="stat-label">Feed 来源</span>
            <span className="stat-icon">RSS</span>
          </div>
          <div className="stat-value">
            {feeds ? feeds.totalSources : '—'}
            <small>个</small>
          </div>
          <div className="stat-foot">
            {feeds
              ? `正常 ${feeds.activeSources} · 无效 ${feeds.invalidSources} · 失败 ${feeds.sourcesWithFailures}`
              : statusError
                ? '运维状态不可用'
                : '读取中…'}
          </div>
        </div>
        <div className="stat-card">
          <div className="stat-top">
            <span className="stat-label">正文就绪</span>
            <span className="stat-icon">TXT</span>
          </div>
          <div className="stat-value">
            {content ? content.ready : '—'}
            <small>篇</small>
          </div>
          <div className="stat-foot">
            {content
              ? `等待 ${content.pending + content.retryWait} · 抓取中 ${content.fetching} · 不可用 ${content.unavailable}`
              : statusError
                ? '运维状态不可用'
                : '读取中…'}
          </div>
        </div>
        <div className="stat-card">
          <div className="stat-top">
            <span className="stat-label">EPUB 产物存储</span>
            <span className="stat-icon">EP</span>
          </div>
          <div className="stat-value">
            {storage?.artifactVolume.available
              ? formatBytes(storage.artifactVolume.usableBytes)
              : '—'}
          </div>
          <div className="stat-foot">
            {storage?.artifactVolume.available
              ? `可用 / 总容量 ${formatBytes(storage.artifactVolume.totalBytes)}`
              : statusError
                ? '容量状态不可用'
                : '读取中…'}
          </div>
        </div>
        <div
          className={`stat-card accent${deliverySafety?.autoDeliveryPaused ? ' warning-accent' : ''}`}
        >
          <div className="stat-top">
            <span className="stat-label">自动投递安全门控</span>
            <span className="stat-icon">SAFE</span>
          </div>
          <div className="stat-value">
            {deliverySafety ? (deliverySafety.autoDeliveryPaused ? '暂停中' : '已恢复') : '—'}
          </div>
          <div className="stat-foot">
            {deliverySafety
              ? deliverySafety.autoDeliveryPaused
                ? `原因：${pauseReasonLabel(deliverySafety.pauseReason)}`
                : `最近恢复 ${formatDateTime(deliverySafety.lastResumedAt)}`
              : statusError
                ? '门控状态不可用'
                : '读取中…'}
          </div>
        </div>
      </div>

      <div className="settings-grid">
        <div className="panel settings-card">
          <div className="settings-card-head">
            <h3>Kindle 与投递计划</h3>
            <Button size="small" onClick={() => navigate('/delivery')}>
              管理投递
            </Button>
          </div>
          <p>收件邮箱、时区与每日投递时间；接口只返回脱敏后的邮箱，不会把完整地址写入浏览器。</p>
          {planLoading ? (
            <div className="panel-loading compact-loading">
              <Spin />
              <span>读取投递计划…</span>
            </div>
          ) : plan ? (
            <>
              <div className="field-preview">
                <span>Kindle 收件邮箱</span>
                <strong>{plan.kindleEmailMasked}</strong>
              </div>
              <div className="field-preview">
                <span>投递时区 / 时间</span>
                <strong>
                  {plan.timezone} · 每日 {plan.localTime.slice(0, 5)}
                </strong>
              </div>
              <div className="field-preview">
                <span>计划状态 / 版本</span>
                <strong>
                  {plan.enabled ? '计划已启用' : '计划已停用'} · v{plan.planVersion} · 规则 v
                  {plan.ruleVersion}
                </strong>
              </div>
            </>
          ) : planMissing ? (
            <Empty
              className="compact-empty"
              description="尚未配置投递计划。前往“投递与批次”保存 Kindle 邮箱、时区与每日投递时间。"
            />
          ) : (
            <Alert type="error" showIcon message={planError ?? '无法读取投递计划。'} />
          )}
        </div>

        <div className="panel settings-card">
          <div className="settings-card-head">
            <h3>SMTP 与邮件配置</h3>
            <StatusPill tone={mail?.configured ? 'green' : 'amber'}>
              {mail ? (mail.configured ? '配置就绪' : '配置不完整') : '读取中'}
            </StatusPill>
          </div>
          <p>SMTP 凭据只从部署环境变量或挂载密钥文件读取，不会返回给浏览器，也不在本页面展示。</p>
          {mail ? (
            <>
              <div className="field-preview">
                <span>SMTP 主机</span>
                <strong>{mail.smtpHostConfigured ? '已配置' : '未配置'}</strong>
              </div>
              <div className="field-preview">
                <span>发件地址</span>
                <strong>{mail.fromAddressConfigured ? '已配置非默认发件地址' : '未配置'}</strong>
              </div>
              <div className="field-preview">
                <span>邮件发送状态</span>
                <strong>{mail.configured ? '可执行 SMTP 发送' : '需先补齐部署配置'}</strong>
              </div>
            </>
          ) : (
            <Alert
              type={statusError ? 'error' : 'info'}
              showIcon
              message={statusError ?? '正在读取 SMTP 配置存在性摘要…'}
            />
          )}
        </div>

        <div className="panel settings-card">
          <div className="settings-card-head">
            <h3>调度与自动作业</h3>
            <StatusPill tone={scheduler?.running ? 'green' : 'gray'}>
              {scheduler ? (scheduler.running ? '调度器运行中' : '调度器未运行') : '读取中'}
            </StatusPill>
          </div>
          <p>Quartz 调度器与自动作业配置开关；仅展示存在性与计数，不暴露内部作业参数。</p>
          {scheduler ? (
            <>
              <div className="field-preview">
                <span>已注册作业 / 触发器</span>
                <strong>
                  {scheduler.registeredJobCount} 个作业 · {scheduler.registeredTriggerCount}{' '}
                  个触发器
                </strong>
              </div>
              <div className="field-preview">
                <span>最早下一触发时间</span>
                <strong>{formatDateTime(scheduler.earliestNextFireAt)}</strong>
              </div>
            </>
          ) : null}
          {status ? (
            <div className="flag-grid">
              {AUTOMATION_FLAGS.map((flag) => {
                const enabled = status.automation[flag.key]
                return (
                  <div className={`flag-item${enabled ? ' on' : ''}`} key={flag.key}>
                    <div>
                      <strong>{flag.label}</strong>
                      <span>{flag.note}</span>
                    </div>
                    <StatusPill tone={enabled ? 'green' : 'gray'}>
                      {enabled ? '开启' : '关闭'}
                    </StatusPill>
                  </div>
                )
              })}
            </div>
          ) : null}
        </div>

        <div className="panel settings-card">
          <div className="settings-card-head">
            <h3>数据库与诊断</h3>
            <Button
              size="small"
              icon={<ReloadOutlined />}
              loading={diagnosticsLoading}
              onClick={() => void loadDiagnostics()}
            >
              刷新诊断
            </Button>
          </div>
          <p>
            应用版本、数据库可达性、Flyway 迁移状态与健康探针摘要；不暴露连接串、路径或环境变量。
          </p>
          {diagnosticsLoading && !diagnostics ? (
            <div className="panel-loading compact-loading">
              <Spin />
              <span>读取诊断摘要…</span>
            </div>
          ) : diagnostics ? (
            <>
              <div className="field-preview">
                <span>应用 / 构建版本 / Java</span>
                <strong>
                  {diagnostics.application.name} · {diagnostics.application.version} · Java{' '}
                  {diagnostics.application.javaVersion}
                </strong>
              </div>
              <div className="field-preview">
                <span>数据库</span>
                <strong>
                  {diagnostics.database.available
                    ? `${diagnostics.database.productName ?? '数据库'} ${
                        diagnostics.database.productVersion ?? ''
                      }`.trim()
                    : '不可用'}
                </strong>
              </div>
              <div className="field-preview">
                <span>Flyway 迁移</span>
                <strong>
                  {diagnostics.migrations.available
                    ? `${diagnostics.migrations.currentVersion ?? '无'} · 已应用 ${
                        diagnostics.migrations.appliedCount
                      } · 待应用 ${diagnostics.migrations.pendingCount} · ${
                        diagnostics.migrations.upToDate ? '已是最新' : '存在待应用迁移'
                      }`
                    : '迁移信息不可用'}
                </strong>
              </div>
              <div className="field-preview">
                <span>健康探针</span>
                <div className="inline-pills">
                  <StatusPill tone={healthTone(diagnostics.health.livenessStatus)}>
                    liveness {diagnostics.health.livenessStatus}
                  </StatusPill>
                  <StatusPill tone={healthTone(diagnostics.health.readinessStatus)}>
                    readiness {diagnostics.health.readinessStatus}
                  </StatusPill>
                  <span className="field-time">
                    观测于 {formatDateTime(diagnostics.observedAt)}
                  </span>
                </div>
              </div>
            </>
          ) : (
            <Alert type="error" showIcon message={diagnosticsError ?? '无法读取运维诊断。'} />
          )}
        </div>

        <div className="panel settings-card">
          <div className="settings-card-head">
            <h3>实例运行摘要</h3>
            <StatusPill tone={backup?.overdue ? 'red' : backup?.available ? 'green' : 'amber'}>
              {backup
                ? backup.overdue
                  ? '备份过期'
                  : backup.available
                    ? '备份正常'
                    : '无备份记录'
                : '读取中'}
            </StatusPill>
          </div>
          <p>来自只读运维状态接口的计数摘要；不包含文章正文、邮箱、令牌、密钥或存储路径。</p>
          {status ? (
            <>
              <div className="field-preview">
                <span>轮询状态源</span>
                <strong>
                  空闲 {feeds?.idleSources ?? 0} · 轮询中 {feeds?.pollingSources ?? 0} · 重试等待{' '}
                  {feeds?.retryWaitSources ?? 0} · 失败 {feeds?.sourcesWithFailures ?? 0}
                </strong>
              </div>
              <div className="field-preview">
                <span>正文抓取</span>
                <strong>
                  就绪 {content?.ready ?? 0} · 等待 {content?.pending ?? 0} · 抓取中{' '}
                  {content?.fetching ?? 0} · 重试等待 {content?.retryWait ?? 0} · 不可用{' '}
                  {content?.unavailable ?? 0}
                </strong>
              </div>
              <div className="field-preview">
                <span>最近备份 / 最大间隔</span>
                <strong>
                  {backup?.lastBackupAt ? formatDateTime(backup.lastBackupAt) : '无有效记录'} · 最大{' '}
                  {backup ? Math.round(backup.maxAgeSeconds / 3600) : '—'} 小时
                </strong>
              </div>
              <div className="field-preview">
                <span>临时目录存储</span>
                <strong>
                  {storage?.temporaryVolume.available
                    ? `${formatBytes(storage.temporaryVolume.usableBytes)} 可用 / ${formatBytes(
                        storage.temporaryVolume.totalBytes,
                      )} 总量`
                    : '容量不可用'}
                </strong>
              </div>
              {statusError ? <Alert type="warning" showIcon message={statusError} /> : null}
            </>
          ) : statusError ? (
            <Alert type="error" showIcon message={statusError} />
          ) : (
            <div className="panel-loading compact-loading">
              <Spin />
              <span>读取运维状态…</span>
            </div>
          )}
        </div>
      </div>

      <div className="settings-section-head">
        <div>
          <div className="eyebrow section-eyebrow">Operations · 运维与恢复</div>
          <h2>安全门控、积压、恢复与数据保留</h2>
        </div>
        <span className="toolbar-hint">写操作全部需要 CSRF 令牌；恢复与清理不会自动重发邮件。</span>
      </div>

      <div className="ops-grid">
        <div className="panel settings-card">
          <div className="settings-card-head">
            <h3>
              <SafetyCertificateOutlined /> 自动投递安全门控
            </h3>
            {deliverySafety ? (
              <StatusPill tone={deliverySafety.autoDeliveryPaused ? 'amber' : 'green'}>
                {deliverySafety.autoDeliveryPaused ? '暂停中' : '已恢复'}
              </StatusPill>
            ) : null}
          </div>
          <p>
            门控为实例级开关。暂停时自动计划扫描、自动构建与自动发送都会跳过；手动批次与手动发送不受影响。
          </p>
          {deliverySafety ? (
            <>
              <div className="field-preview">
                <span>暂停原因</span>
                <strong>{pauseReasonLabel(deliverySafety.pauseReason)}</strong>
              </div>
              <div className="field-preview">
                <span>暂停时间 / 最近恢复</span>
                <strong>
                  {formatDateTime(deliverySafety.pausedAt)} ·{' '}
                  {formatDateTime(deliverySafety.lastResumedAt)}
                </strong>
              </div>
              <div className="batch-counts">
                {(
                  [
                    ['planned', '已登记'],
                    ['building', '构建中'],
                    ['ready', '待发送'],
                    ['sending', '发送中'],
                    ['sent', '已发送'],
                    ['partial', '部分发送'],
                    ['failed', '失败'],
                    ['uncertain', '结果不确定'],
                    ['cancelled', '已取消'],
                  ] as const
                ).map(([key, label]) => (
                  <div key={key}>
                    <span>{label}</span>
                    <strong>{deliverySafety.batchCounts[key]}</strong>
                  </div>
                ))}
              </div>
              <div className="ops-actions">
                {deliverySafety.autoDeliveryPaused ? (
                  <Button
                    type="primary"
                    icon={<PlayCircleOutlined />}
                    loading={actionBusy === 'resume'}
                    onClick={openResumeModal}
                  >
                    确认核查后恢复
                  </Button>
                ) : (
                  <Popconfirm
                    title="暂停自动投递？"
                    description="将持久暂停自动计划扫描、自动构建与自动发送；可在核查后恢复。"
                    okText="暂停"
                    cancelText="取消"
                    onConfirm={() => void handlePause()}
                  >
                    <Button danger loading={actionBusy === 'pause'}>
                      暂停自动投递
                    </Button>
                  </Popconfirm>
                )}
                <Button
                  icon={<ReloadOutlined />}
                  loading={statusLoading}
                  onClick={() => void loadStatus()}
                >
                  刷新状态
                </Button>
              </div>
            </>
          ) : statusError ? (
            <Alert type="error" showIcon message={statusError} />
          ) : (
            <div className="panel-loading compact-loading">
              <Spin />
              <span>读取安全门控…</span>
            </div>
          )}
        </div>

        <div className="panel settings-card">
          <div className="settings-card-head">
            <h3>跨窗口积压</h3>
            {backlog ? (
              <StatusPill tone={backlog.backlogHeld ? 'amber' : 'green'}>
                {backlog.backlogHeld ? '挂起等待核查' : '未挂起'}
              </StatusPill>
            ) : null}
          </div>
          <p>
            当到期未处理的计划窗口超过阈值时，自动窗口推进会挂起；人工核查后才能释放，不解除实例级安全门控。
          </p>
          {backlogLoading && !backlog ? (
            <div className="panel-loading compact-loading">
              <Spin />
              <span>读取积压状态…</span>
            </div>
          ) : backlog ? (
            <>
              <div className="field-preview">
                <span>计划配置 / 启用</span>
                <strong>
                  {backlog.planConfigured ? '已配置' : '未配置'} ·{' '}
                  {backlog.planEnabled ? '已启用' : '未启用'}
                </strong>
              </div>
              <div className="field-preview">
                <span>待处理原计划窗口</span>
                <strong>
                  {backlog.planConfigured
                    ? `${formatDateTime(backlog.nextWindowStart)} 至 ${formatDateTime(
                        backlog.nextWindowEnd,
                      )}`
                    : '—'}
                </strong>
              </div>
              <div className="field-preview">
                <span>到期未处理 / 允许追赶上限</span>
                <strong>
                  {backlog.pendingWindows} 个 / 最多 {backlog.maxBacklogWindows} 个
                </strong>
              </div>
              <div className="field-preview">
                <span>挂起起始 / 最近释放</span>
                <strong>
                  {formatDateTime(backlog.backlogHoldSince)} ·{' '}
                  {formatDateTime(backlog.lastReleasedAt)}
                </strong>
              </div>
              <div className="field-preview">
                <span>人工释放水位</span>
                <strong>{formatDateTime(backlog.backlogReleasedThrough)}</strong>
              </div>
              {backlogError ? <Alert type="warning" showIcon message={backlogError} /> : null}
              <div className="ops-actions">
                <Button
                  type="primary"
                  disabled={!backlog.backlogHeld}
                  loading={actionBusy === 'backlog'}
                  onClick={openBacklogModal}
                >
                  确认核查并释放
                </Button>
                <Button
                  icon={<ReloadOutlined />}
                  loading={backlogLoading}
                  onClick={() => void loadBacklog()}
                >
                  刷新积压
                </Button>
              </div>
              {!backlog.backlogHeld ? (
                <p className="ops-hint">当前未处于积压挂起状态，无需释放。</p>
              ) : null}
            </>
          ) : (
            <Alert type="error" showIcon message={backlogError ?? '无法读取投递积压状态。'} />
          )}
        </div>

        <div className="panel settings-card">
          <div className="settings-card-head">
            <h3>
              <ToolOutlined /> 恢复扫描
            </h3>
          </div>
          <p>
            立即执行一次恢复扫描：统计过期或缺失租约的轮询/正文/构建任务，并将过期 SENDING
            批次保守核对为 UNCERTAIN；不会发送邮件或自动重发。
          </p>
          <div className="ops-actions">
            <Popconfirm
              title="立即执行恢复扫描？"
              description="该操作会把过期或缺失租约的 SENDING 批次核对为 UNCERTAIN，不会自动重发任何邮件。"
              okText="执行扫描"
              cancelText="取消"
              onConfirm={() => void handleRecovery()}
            >
              <Button
                type="primary"
                icon={<PlayCircleOutlined />}
                loading={actionBusy === 'recovery'}
              >
                执行恢复扫描
              </Button>
            </Popconfirm>
          </div>
          {recoveryReport ? (
            <div className="ops-result">
              <div className="ops-result-head">
                <div>
                  <strong>最近一次扫描结果</strong>
                  <p>执行时间 {formatDateTime(recoveryReport.runAt)}</p>
                </div>
                <StatusPill tone={recoveryReport.failures > 0 ? 'amber' : 'green'}>
                  失败 {recoveryReport.failures}
                </StatusPill>
              </div>
              <div className="mini-metrics">
                <div>
                  <span>过期轮询租约</span>
                  <strong>{recoveryReport.stalePollLeases}</strong>
                </div>
                <div>
                  <span>过期正文租约</span>
                  <strong>{recoveryReport.staleContentLeases}</strong>
                </div>
                <div>
                  <span>过期构建租约</span>
                  <strong>{recoveryReport.staleBuildLeases}</strong>
                </div>
                <div>
                  <span>过期发送租约</span>
                  <strong>{recoveryReport.staleSendingLeases}</strong>
                </div>
                <div>
                  <span>核对为 UNCERTAIN</span>
                  <strong>{recoveryReport.reconciledSendingBatches}</strong>
                </div>
                <div>
                  <span>隔离异常</span>
                  <strong>{recoveryReport.failures}</strong>
                </div>
              </div>
            </div>
          ) : (
            <p className="ops-hint">本页尚未触发恢复扫描；可刷新运维状态查看当前租约摘要。</p>
          )}
        </div>

        <div className="panel settings-card">
          <div className="settings-card-head">
            <h3>数据保留期清理</h3>
            {latestCleanup ? (
              <StatusPill tone={latestCleanup.failures > 0 ? 'amber' : 'green'}>
                最近 {latestCleanup.mode === 'DRY_RUN' ? 'dry-run' : 'apply'}
              </StatusPill>
            ) : (
              <StatusPill tone="gray">尚无审计记录</StatusPill>
            )}
          </div>
          <p>
            清理会按保留期删除过期令牌、会话、轮询记录、未被保护的正文/条目、终态 EPUB
            产物与受控临时文件。 收藏、未完成/UNCERTAIN 批次引用的内容不会被清理。
          </p>
          {latestCleanup ? (
            <div className="field-preview">
              <span>最近一次清理审计</span>
              <strong>
                {latestCleanup.mode === 'DRY_RUN' ? 'dry-run' : 'apply'} · 候选{' '}
                {latestCleanup.totalCandidates} · 实际处理 {latestCleanup.totalAffected} · 失败{' '}
                {latestCleanup.failures} · {formatDateTime(latestCleanup.startedAt)}
              </strong>
            </div>
          ) : null}
          <div className="ops-actions">
            <Button
              icon={<EyeOutlined />}
              loading={actionBusy === 'dry-run'}
              onClick={() => void handleCleanupDryRun()}
            >
              执行清理 dry-run
            </Button>
            <Button
              danger
              icon={<DeleteOutlined />}
              disabled={!cleanupReport || cleanupReport.mode !== 'DRY_RUN'}
              title={
                cleanupReport?.mode === 'DRY_RUN' ? undefined : '请先执行一次清理 dry-run 查看候选'
              }
              loading={actionBusy === 'cleanup-apply'}
              onClick={openCleanupModal}
            >
              确认执行清理
            </Button>
          </div>
          {cleanupReport ? <CleanupReportView report={cleanupReport} /> : null}
          {!cleanupReport ? (
            <p className="ops-hint">先执行 dry-run 查看候选数量；确认后才会允许执行清理。</p>
          ) : null}
        </div>

        <div className="panel settings-card ops-wide">
          <div className="settings-card-head">
            <h3>个人数据与隐私删除</h3>
            <Button
              size="small"
              icon={<ReloadOutlined />}
              loading={privacyLoading}
              onClick={() => void loadPrivacy()}
            >
              刷新预检
            </Button>
          </div>
          <p>
            预检仅统计当前账户将被删除的个人数据数量，不包含共享来源、条目正文或其他用户数据。删除不可逆，成功后当前会话立即失效。
          </p>
          {privacyLoading && !privacy ? (
            <div className="panel-loading compact-loading">
              <Spin />
              <span>读取隐私删除预检…</span>
            </div>
          ) : privacy ? (
            <>
              <div className="privacy-grid">
                {PRIVACY_ITEMS.map((item) => (
                  <div className="privacy-item" key={item.key}>
                    <span>{item.label}</span>
                    <strong>{privacy[item.key]}</strong>
                  </div>
                ))}
              </div>
              <p className="ops-hint">
                预检观测于 {formatDateTime(privacy.observedAt)}；以下操作不可撤销。
              </p>
              <div className="ops-actions">
                <Button
                  danger
                  icon={<DeleteOutlined />}
                  loading={actionBusy === 'privacy-delete'}
                  onClick={openPrivacyModal}
                >
                  删除我的个人数据
                </Button>
              </div>
            </>
          ) : (
            <Alert type="error" showIcon message={privacyError ?? '无法读取隐私删除预检。'} />
          )}
        </div>
      </div>

      <Modal
        title="确认恢复自动投递？"
        open={resumeModalOpen}
        onCancel={() => {
          if (actionBusy !== 'resume') {
            setResumeModalOpen(false)
          }
        }}
        footer={null}
        destroyOnHidden
      >
        <Alert
          className="modal-alert"
          type="warning"
          showIcon
          message="恢复前请人工核查积压批次与 UNCERTAIN 批次"
          description="恢复不会自动重发 UNCERTAIN 批次，也不会补发历史邮件；自动调度会重新按原计划窗口运行。"
        />
        <label className="confirm-check">
          <input
            type="checkbox"
            checked={resumeChecked}
            onChange={(event) => setResumeChecked(event.target.checked)}
          />
          <span>我已人工核查积压批次与所有 UNCERTAIN 批次，确认恢复自动投递。</span>
        </label>
        <div className="modal-actions">
          <Button onClick={() => setResumeModalOpen(false)} disabled={actionBusy === 'resume'}>
            取消
          </Button>
          <Button
            type="primary"
            disabled={!resumeChecked}
            loading={actionBusy === 'resume'}
            onClick={() => void handleResume()}
          >
            确认恢复
          </Button>
        </div>
      </Modal>

      <Modal
        title="确认释放跨窗口积压挂起？"
        open={backlogModalOpen}
        onCancel={() => {
          if (actionBusy !== 'backlog') {
            setBacklogModalOpen(false)
          }
        }}
        footer={null}
        destroyOnHidden
      >
        <Alert
          className="modal-alert"
          type="warning"
          showIcon
          message="释放后自动调度将逐轮补处理积压窗口"
          description="该操作不会解除实例级自动投递安全门控，也不会发送或重发任何批次；请确认已核查积压窗口与待处理批次。"
        />
        {backlog ? (
          <div className="modal-current-hint">
            当前到期未处理窗口 <strong>{backlog.pendingWindows}</strong> 个，允许追赶上限{' '}
            <strong>{backlog.maxBacklogWindows}</strong> 个。
          </div>
        ) : null}
        <label className="confirm-check">
          <input
            type="checkbox"
            checked={backlogChecked}
            onChange={(event) => setBacklogChecked(event.target.checked)}
          />
          <span>我已人工核查积压窗口与待处理批次，确认释放挂起。</span>
        </label>
        <div className="modal-actions">
          <Button onClick={() => setBacklogModalOpen(false)} disabled={actionBusy === 'backlog'}>
            取消
          </Button>
          <Button
            type="primary"
            disabled={!backlogChecked}
            loading={actionBusy === 'backlog'}
            onClick={() => void handleReleaseBacklog()}
          >
            确认释放
          </Button>
        </div>
      </Modal>

      <Modal
        title="确认执行保留期清理？"
        open={cleanupModalOpen}
        onCancel={() => {
          if (actionBusy !== 'cleanup-apply') {
            setCleanupModalOpen(false)
          }
        }}
        footer={null}
        destroyOnHidden
      >
        <Alert
          className="modal-alert"
          type="error"
          showIcon
          message="清理会删除超过保留期的数据与文件，且不可恢复"
          description="收藏内容、未完成或 UNCERTAIN 批次引用的内容不会清理；如需备份请先核查。"
        />
        {cleanupReport?.mode === 'DRY_RUN' ? (
          <div className="modal-current-hint">
            最近 dry-run 候选合计 <strong>{cleanupReport.totalCandidates}</strong> 个，涉及{' '}
            {
              CLEANUP_CATEGORIES.filter(
                (category) => cleanupReport[category.key].candidateCount > 0,
              ).length
            }{' '}
            个类别。
          </div>
        ) : null}
        <label className="confirm-check">
          <input
            type="checkbox"
            checked={cleanupChecked}
            onChange={(event) => setCleanupChecked(event.target.checked)}
          />
          <span>我已核对 dry-run 候选范围，确认执行清理。</span>
        </label>
        <div className="modal-actions">
          <Button
            onClick={() => setCleanupModalOpen(false)}
            disabled={actionBusy === 'cleanup-apply'}
          >
            取消
          </Button>
          <Button
            danger
            type="primary"
            disabled={!cleanupChecked}
            loading={actionBusy === 'cleanup-apply'}
            onClick={() => void handleCleanupApply()}
          >
            确认执行清理
          </Button>
        </div>
      </Modal>

      <Modal
        title="确认删除我的个人数据？"
        open={privacyModalOpen}
        onCancel={() => {
          if (actionBusy !== 'privacy-delete') {
            setPrivacyModalOpen(false)
          }
        }}
        footer={null}
        destroyOnHidden
      >
        <Alert
          className="modal-alert"
          type="error"
          showIcon
          message="该操作不可逆，并将立即停用当前账户与会话"
          description="将删除个人订阅、分组、过滤规则、收藏关系、投递计划/批次/快照/尝试审计与受控 EPUB 文件；共享来源、条目正文与其他用户数据保持不变。"
        />
        {privacyModalError ? (
          <Alert className="modal-alert" type="error" showIcon message={privacyModalError} />
        ) : null}
        {privacy ? (
          <div className="modal-current-hint">
            预计删除：订阅 <strong>{privacy.subscriptions}</strong> · 规则{' '}
            <strong>{privacy.filterRules}</strong> · 收藏 <strong>{privacy.favorites}</strong> ·
            批次 <strong>{privacy.deliveryBatches}</strong> · artifact 文件{' '}
            <strong>{privacy.artifactFiles}</strong>
          </div>
        ) : null}
        <label className="confirm-check">
          <input
            type="checkbox"
            checked={privacyChecked}
            onChange={(event) => setPrivacyChecked(event.target.checked)}
          />
          <span>我理解删除不可撤销，确认删除我的全部个人数据并停用账户。</span>
        </label>
        <div className="modal-actions">
          <Button
            onClick={() => setPrivacyModalOpen(false)}
            disabled={actionBusy === 'privacy-delete'}
          >
            取消
          </Button>
          <Button
            danger
            type="primary"
            disabled={!privacyChecked}
            loading={actionBusy === 'privacy-delete'}
            onClick={() => void handleDeletePrivacy()}
          >
            确认永久删除
          </Button>
        </div>
      </Modal>

      <Modal
        title="个人数据已删除"
        open={privacyReport !== null}
        onCancel={closePrivacyReport}
        footer={
          <div className="modal-actions">
            <Button type="primary" onClick={closePrivacyReport}>
              返回登录
            </Button>
          </div>
        }
        maskClosable={false}
        destroyOnHidden
      >
        {privacyReport ? (
          <>
            <Alert
              className="modal-alert"
              type="success"
              showIcon
              message="个人数据已删除，账户已匿名停用，当前会话已失效"
              description={`删除完成于 ${formatDateTime(privacyReport.deletedAt)}；后续需要重新登录时请使用允许的邮箱。`}
            />
            <div className="privacy-grid">
              {PRIVACY_ITEMS.map((item) => {
                const reportCounts: Record<string, number> = {
                  loginTokens: privacyReport.loginTokens,
                  sessions: privacyReport.sessions,
                  subscriptions: privacyReport.subscriptions,
                  feedGroups: privacyReport.feedGroups,
                  filterRules: privacyReport.filterRules,
                  favorites: privacyReport.favorites,
                  deliveryPlans: privacyReport.deliveryPlans,
                  deliveryBatches: privacyReport.deliveryBatches,
                  deliveryBatchItems: privacyReport.deliveryBatchItems,
                  deliveryAttempts: privacyReport.deliveryAttempts,
                  deliveryScheduleRuns: privacyReport.deliveryScheduleRuns,
                  deliveryBacklogReleases: privacyReport.deliveryBacklogReleases,
                  deliveryResendLinksToUnlink: privacyReport.deliveryResendLinksUnlinked,
                  artifactFiles: privacyReport.artifactFiles,
                }
                return (
                  <div className="privacy-item" key={item.key}>
                    <span>{item.label}</span>
                    <strong>{reportCounts[item.key] ?? 0}</strong>
                  </div>
                )
              })}
            </div>
          </>
        ) : null}
      </Modal>
    </div>
  )
}
