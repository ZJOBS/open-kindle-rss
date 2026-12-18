import { ReloadOutlined } from '@ant-design/icons'
import { Alert, Button, Card, Descriptions, Space, Tag, Typography } from 'antd'
import { useCallback, useEffect, useState } from 'react'
import { fetchReadiness, type HealthStatus } from '../api/health'
import { useAuth } from '../auth/useAuth'

const statusColor: Record<HealthStatus, string> = {
  UP: 'green',
  DOWN: 'red',
  OUT_OF_SERVICE: 'orange',
  UNKNOWN: 'default',
}

export function SystemStatusPage() {
  const auth = useAuth()
  const [status, setStatus] = useState<HealthStatus | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(true)

  const fetchStatus = useCallback(async () => {
    try {
      const health = await fetchReadiness(AbortSignal.timeout(5000))
      setStatus(health.status)
      setError(null)
    } catch (cause) {
      setStatus(null)
      setError(cause instanceof Error ? cause.message : '无法连接后端')
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    // 该 effect 仅在异步请求结束后更新状态。lint 规则的
    // 同步更新启发式检查无法识别 await 调用之后的状态更新。
    // oxlint-disable-next-line react/set-state-in-effect
    void fetchStatus()
  }, [fetchStatus])

  const refresh = () => {
    setLoading(true)
    setError(null)
    void fetchStatus()
  }

  return (
    <Space direction="vertical" size="large" className="page-stack">
      <div>
        <Typography.Title level={2}>系统状态</Typography.Title>
        <Typography.Paragraph type="secondary">
          {auth.status === 'authenticated'
            ? `已使用 ${auth.user?.email} 登录。此页面读取后端 readiness 与当前会话配置。`
            : '此页面读取后端 readiness 与当前会话配置。'}
        </Typography.Paragraph>
      </div>

      {auth.status === 'authenticated' && auth.session ? (
        <Card title="当前会话">
          <Descriptions column={1} size="small">
            <Descriptions.Item label="邮箱">{auth.user?.email}</Descriptions.Item>
            <Descriptions.Item label="会话过期时间">
              {new Date(auth.session.expiresAt).toLocaleString('zh-CN')}
            </Descriptions.Item>
          </Descriptions>
        </Card>
      ) : null}

      <Card
        title="后端 readiness"
        extra={
          <Button icon={<ReloadOutlined />} loading={loading} onClick={refresh}>
            刷新
          </Button>
        }
      >
        {error ? (
          <Alert
            type="error"
            showIcon
            message="后端不可用"
            description={`${error}。请确认后端已在 8080 端口启动。`}
          />
        ) : (
          <Descriptions column={1} size="small">
            <Descriptions.Item label="状态">
              <Tag color={status ? statusColor[status] : 'default'}>{status ?? '检查中'}</Tag>
            </Descriptions.Item>
            <Descriptions.Item label="端点">/actuator/health/readiness</Descriptions.Item>
          </Descriptions>
        )}
      </Card>
    </Space>
  )
}
