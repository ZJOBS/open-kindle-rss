import {
  DeleteOutlined,
  EditOutlined,
  EyeOutlined,
  FilterOutlined,
  PlusOutlined,
} from '@ant-design/icons'
import {
  Alert,
  Button,
  Drawer,
  Empty,
  Form,
  Input,
  Modal,
  Popconfirm,
  Select,
  Spin,
  Switch,
} from 'antd'
import { useEffect, useState } from 'react'
import {
  createFilterRule,
  deleteFilterRule,
  listFilterRules,
  previewFilterRules,
  updateFilterRule,
  type FilterField,
  type FilterOperator,
  type FilterPreviewView,
  type FilterRuleView,
} from '../api/filterRules'
import { listSubscriptions, type SubscriptionView } from '../api/subscriptions'
import { useAuth } from '../auth/useAuth'
import { PageHeader } from '../components/PageHeader'
import { StatusPill } from '../components/StatusPill'
import { describeError, formatDateTime, shortId } from '../utils/format'

interface RuleFormValues {
  name: string
  field: FilterField
  operator: FilterOperator
  value: string
  subscriptionId: string
  enabled: boolean
}

const FIELD_OPTIONS: { value: FilterField; label: string }[] = [
  { value: 'TITLE', label: '标题 TITLE' },
  { value: 'AUTHOR', label: '作者 AUTHOR' },
  { value: 'SUMMARY', label: '摘要 SUMMARY' },
  { value: 'BODY', label: '正文 BODY' },
]

const OPERATOR_OPTIONS: { value: FilterOperator; label: string }[] = [
  { value: 'CONTAINS', label: '包含 CONTAINS' },
  { value: 'NOT_CONTAINS', label: '不包含 NOT_CONTAINS' },
  { value: 'EQUALS', label: '等于 EQUALS' },
]

const PREVIEW_LIMIT = 30

function fieldLabel(field: string): string {
  switch (field) {
    case 'TITLE':
      return '标题'
    case 'AUTHOR':
      return '作者'
    case 'SUMMARY':
      return '摘要'
    case 'BODY':
      return '正文'
    default:
      return field
  }
}

function operatorLabel(operator: string): string {
  switch (operator) {
    case 'CONTAINS':
      return '包含'
    case 'NOT_CONTAINS':
      return '不包含'
    case 'EQUALS':
      return '等于'
    case 'REGEX':
      return '正则（未启用）'
    default:
      return operator
  }
}

export function RulesPage() {
  const auth = useAuth()
  const [form] = Form.useForm<RuleFormValues>()
  const [rules, setRules] = useState<FilterRuleView[]>([])
  const [subscriptions, setSubscriptions] = useState<SubscriptionView[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const [togglingIds, setTogglingIds] = useState<string[]>([])
  const [deletingIds, setDeletingIds] = useState<string[]>([])

  const [modalOpen, setModalOpen] = useState(false)
  const [editing, setEditing] = useState<FilterRuleView | null>(null)
  const [saving, setSaving] = useState(false)
  const [formError, setFormError] = useState<string | null>(null)

  const [previewOpen, setPreviewOpen] = useState(false)
  const [previewLoading, setPreviewLoading] = useState(false)
  const [previewError, setPreviewError] = useState<string | null>(null)
  const [preview, setPreview] = useState<FilterPreviewView | null>(null)

  useEffect(() => {
    let cancelled = false
    const run = async () => {
      setLoading(true)
      setError(null)
      try {
        const [rulesResult, subscriptionsResult] = await Promise.allSettled([
          listFilterRules(),
          listSubscriptions(),
        ])
        if (cancelled) {
          return
        }
        if (rulesResult.status === 'fulfilled') {
          setRules(rulesResult.value.items)
        } else {
          setError(describeError(rulesResult.reason, '加载过滤规则失败。'))
        }
        if (subscriptionsResult.status === 'fulfilled') {
          setSubscriptions(subscriptionsResult.value.items)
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
  }, [])

  const subscriptionName = (subscriptionId: string | null): string => {
    if (!subscriptionId) {
      return '用户全局'
    }
    const matched = subscriptions.find((item) => item.id === subscriptionId)
    if (!matched) {
      return `订阅 ${shortId(subscriptionId)}`
    }
    return matched.displayName || matched.title || `订阅 ${shortId(matched.id)}`
  }

  const openCreate = () => {
    setEditing(null)
    setFormError(null)
    form.setFieldsValue({
      name: '',
      field: 'TITLE',
      operator: 'CONTAINS',
      value: '',
      subscriptionId: '',
      enabled: true,
    })
    setModalOpen(true)
  }

  const openEdit = (rule: FilterRuleView) => {
    setEditing(rule)
    setFormError(null)
    form.setFieldsValue({
      name: rule.name,
      field: rule.field,
      operator: rule.operator,
      value: rule.value,
      subscriptionId: rule.subscriptionId ?? '',
      enabled: rule.enabled,
    })
    setModalOpen(true)
  }

  const closeModal = () => {
    if (saving) {
      return
    }
    setModalOpen(false)
    setEditing(null)
    setFormError(null)
  }

  const submitRule = async (values: RuleFormValues) => {
    if (!auth.csrfToken) {
      setFormError('缺少 CSRF 令牌，请刷新页面后重试。')
      return
    }
    setSaving(true)
    setFormError(null)
    const payload = {
      subscriptionId: values.subscriptionId || null,
      name: values.name.trim(),
      field: values.field,
      operator: values.operator,
      value: values.value.trim(),
      enabled: values.enabled,
    }
    try {
      if (editing) {
        const response = await updateFilterRule(editing.id, payload, auth.csrfToken)
        setRules((current) =>
          current.map((item) => (item.id === editing.id ? response.rule : item)),
        )
        setNotice('过滤规则已更新。')
      } else {
        const response = await createFilterRule(payload, auth.csrfToken)
        setRules((current) => [...current, response.rule])
        setNotice('过滤规则已创建。')
      }
      setModalOpen(false)
      setEditing(null)
      setError(null)
    } catch (cause) {
      setFormError(describeError(cause, '保存过滤规则失败。'))
    } finally {
      setSaving(false)
    }
  }

  const toggleRule = async (rule: FilterRuleView, enabled: boolean) => {
    if (!auth.csrfToken) {
      setError('缺少 CSRF 令牌，请刷新页面后重试。')
      return
    }
    setTogglingIds((ids) => [...ids, rule.id])
    setError(null)
    setNotice(null)
    try {
      const response = await updateFilterRule(rule.id, { enabled }, auth.csrfToken)
      setRules((current) => current.map((item) => (item.id === rule.id ? response.rule : item)))
      setNotice(enabled ? '规则已启用。' : '规则已停用。')
    } catch (cause) {
      setError(describeError(cause, '更新规则状态失败。'))
    } finally {
      setTogglingIds((ids) => ids.filter((id) => id !== rule.id))
    }
  }

  const removeRule = async (rule: FilterRuleView) => {
    if (!auth.csrfToken) {
      setError('缺少 CSRF 令牌，请刷新页面后重试。')
      return
    }
    setDeletingIds((ids) => [...ids, rule.id])
    setError(null)
    setNotice(null)
    try {
      await deleteFilterRule(rule.id, auth.csrfToken)
      setRules((current) => current.filter((item) => item.id !== rule.id))
      setNotice('过滤规则已删除。')
    } catch (cause) {
      setError(describeError(cause, '删除过滤规则失败。'))
    } finally {
      setDeletingIds((ids) => ids.filter((id) => id !== rule.id))
    }
  }

  const runPreview = async () => {
    if (!auth.csrfToken) {
      setError('缺少 CSRF 令牌，请刷新页面后重试。')
      return
    }
    setPreviewOpen(true)
    setPreviewLoading(true)
    setPreviewError(null)
    try {
      const response = await previewFilterRules(PREVIEW_LIMIT, auth.csrfToken)
      setPreview(response)
    } catch (cause) {
      setPreview(null)
      setPreviewError(describeError(cause, '生成规则预览失败。'))
    } finally {
      setPreviewLoading(false)
    }
  }

  const ruleNameById = new Map(rules.map((item) => [item.id, item.name]))
  const enabledCount = rules.filter((item) => item.enabled).length

  return (
    <div>
      <PageHeader
        eyebrow="Rules · 内容过滤"
        title="过滤规则"
        description="命中的文章不会进入投递批次。规则可限定到具体订阅源，也可作为用户全局规则。"
        actions={
          <>
            <Button
              icon={<EyeOutlined />}
              loading={previewLoading}
              onClick={() => void runPreview()}
            >
              规则预览
            </Button>
            <Button type="primary" icon={<PlusOutlined />} onClick={openCreate}>
              新建规则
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
        <div className="toolbar-count">
          共 {rules.length} 条规则 · {enabledCount} 条启用
        </div>
        <div className="filter-spacer" />
        <span className="toolbar-hint">仅支持包含 / 不包含 / 等于；正则规则暂未启用。</span>
      </div>

      {loading ? (
        <div className="panel-loading panel">
          <Spin />
          <span>正在加载过滤规则…</span>
        </div>
      ) : rules.length === 0 ? (
        <div className="panel panel-empty">
          <Empty description="还没有过滤规则。新建规则后，可通过“规则预览”检查近期文章是否会被排除。">
            <Button type="primary" icon={<PlusOutlined />} onClick={openCreate}>
              新建规则
            </Button>
          </Empty>
        </div>
      ) : (
        <div className="rule-list">
          {rules.map((rule) => (
            <div className={`rule-card${rule.enabled ? '' : ' disabled'}`} key={rule.id}>
              <div className="rule-icon">
                <FilterOutlined />
              </div>
              <div className="rule-main">
                <h4>{rule.name}</h4>
                <p>
                  {fieldLabel(rule.field)} {operatorLabel(rule.operator)} “{rule.value}” ·{' '}
                  {subscriptionName(rule.subscriptionId)} · {rule.enabled ? '启用中' : '已停用'} ·
                  排序 {rule.position}
                </p>
                <p className="rule-meta">更新于 {formatDateTime(rule.updatedAt)}</p>
              </div>
              <div className="rule-side">
                <span className="rule-tag">
                  {rule.field} · {rule.operator}
                </span>
                <div className="rule-actions">
                  <Switch
                    size="small"
                    checked={rule.enabled}
                    loading={togglingIds.includes(rule.id)}
                    onChange={(checked) => void toggleRule(rule, checked)}
                    aria-label={rule.enabled ? `停用 ${rule.name}` : `启用 ${rule.name}`}
                  />
                  <Button
                    size="small"
                    icon={<EditOutlined />}
                    onClick={() => openEdit(rule)}
                    aria-label={`编辑 ${rule.name}`}
                  />
                  <Popconfirm
                    title="删除该过滤规则？"
                    description="删除后，相关文章不再因该规则被排除。"
                    okText="删除"
                    cancelText="取消"
                    onConfirm={() => void removeRule(rule)}
                  >
                    <Button
                      size="small"
                      danger
                      icon={<DeleteOutlined />}
                      loading={deletingIds.includes(rule.id)}
                      aria-label={`删除 ${rule.name}`}
                    />
                  </Popconfirm>
                </div>
              </div>
            </div>
          ))}
        </div>
      )}

      <Modal
        title={editing ? '编辑过滤规则' : '新建过滤规则'}
        open={modalOpen}
        onCancel={closeModal}
        footer={null}
        destroyOnHidden
      >
        <p className="modal-description">
          规则值按服务端配置校验长度；命中任意一条启用规则的文章会被从投递候选中排除。
        </p>
        {formError ? (
          <Alert className="modal-alert" type="error" showIcon message={formError} />
        ) : null}
        <Form<RuleFormValues>
          form={form}
          layout="vertical"
          requiredMark={false}
          onFinish={(values) => void submitRule(values)}
        >
          <Form.Item
            label="规则名称"
            name="name"
            rules={[
              { required: true, whitespace: true, message: '请输入规则名称' },
              { max: 200, message: '规则名称最多 200 个字符' },
            ]}
          >
            <Input placeholder="例如：排除标题包含“周报”的文章" maxLength={200} />
          </Form.Item>
          <div className="form-row-2">
            <Form.Item
              label="匹配字段"
              name="field"
              rules={[{ required: true, message: '请选择匹配字段' }]}
            >
              <Select options={FIELD_OPTIONS} />
            </Form.Item>
            <Form.Item
              label="操作符"
              name="operator"
              rules={[{ required: true, message: '请选择操作符' }]}
            >
              <Select options={OPERATOR_OPTIONS} />
            </Form.Item>
          </div>
          <Form.Item
            label="匹配值"
            name="value"
            rules={[{ required: true, whitespace: true, message: '请输入匹配值' }]}
          >
            <Input placeholder="例如：周报" />
          </Form.Item>
          <Form.Item label="作用域" name="subscriptionId">
            <Select
              options={[
                { value: '', label: '用户全局（作用于所有订阅）' },
                ...subscriptions.map((item) => ({
                  value: item.id,
                  label: item.displayName || item.title || `订阅 ${shortId(item.id)}`,
                })),
              ]}
            />
          </Form.Item>
          <Form.Item label="启用规则" name="enabled" valuePropName="checked">
            <Switch />
          </Form.Item>
          <div className="modal-actions">
            <Button onClick={closeModal} disabled={saving}>
              取消
            </Button>
            <Button type="primary" htmlType="submit" loading={saving}>
              保存规则
            </Button>
          </div>
        </Form>
      </Modal>

      <Drawer
        title="规则预览"
        open={previewOpen}
        onClose={() => setPreviewOpen(false)}
        width="min(680px, 100vw)"
        className="article-drawer"
      >
        {previewLoading ? (
          <div className="panel-loading">
            <Spin />
            <span>正在评估近期文章…</span>
          </div>
        ) : previewError ? (
          <Alert type="error" showIcon message={previewError} />
        ) : preview ? (
          <div className="reader">
            <div className="detail-summary-grid">
              <div className="field-preview">
                <span>评估条目</span>
                <strong>{preview.summary.evaluated} 篇</strong>
              </div>
              <div className="field-preview">
                <span>被排除</span>
                <strong>{preview.summary.excluded} 篇</strong>
              </div>
              <div className="field-preview">
                <span>可纳入投递</span>
                <strong>{preview.summary.included} 篇</strong>
              </div>
              <div className="field-preview">
                <span>启用规则</span>
                <strong>{preview.enabledRuleCount} 条</strong>
              </div>
            </div>

            {preview.items.length === 0 ? (
              <Empty
                className="drawer-empty"
                description={
                  preview.enabledRuleCount === 0
                    ? '当前没有启用的过滤规则；预览不会排除任何文章。'
                    : '当前没有可评估的近期文章。'
                }
              />
            ) : (
              <div className="detail-list">
                {preview.items.map((item) => (
                  <div className="detail-list-row" key={item.entry.id}>
                    <div className="detail-order">{item.excluded ? '×' : '✓'}</div>
                    <div className="detail-list-main">
                      <strong>{item.entry.title || '无标题'}</strong>
                      <p>
                        {item.entry.sourceTitle || '未知来源'} ·{' '}
                        {formatDateTime(item.entry.publishedAt ?? item.entry.firstSeenAt)}
                      </p>
                      {item.matchedRuleIds.length > 0 ? (
                        <p className="rule-match">
                          命中：
                          {item.matchedRuleIds
                            .map((id) => ruleNameById.get(id) ?? shortId(id))
                            .join('、')}
                        </p>
                      ) : null}
                    </div>
                    <StatusPill tone={item.excluded ? 'red' : 'green'}>
                      {item.excluded ? '已排除' : '纳入'}
                    </StatusPill>
                  </div>
                ))}
              </div>
            )}
          </div>
        ) : (
          <Empty description="尚未生成预览" />
        )}
      </Drawer>
    </div>
  )
}
