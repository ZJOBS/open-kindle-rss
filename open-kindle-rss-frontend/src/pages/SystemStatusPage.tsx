import { ReloadOutlined } from '@ant-design/icons'
import { Alert, Button, Card, Descriptions, Space, Tag, Typography } from 'antd'
import { useCallback, useEffect, useState } from 'react'
import { fetchReadiness, type HealthStatus } from '../api/health'

const statusColor: Record<HealthStatus, string> = {
  UP: 'green',
  DOWN: 'red',
  OUT_OF_SERVICE: 'orange',
  UNKNOWN: 'default',
}

export function SystemStatusPage() {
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
    // The effect only updates state after the async request settles. The lint rule's
    // synchronous-update heuristic cannot see through the awaited call.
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
          此页面直接读取后端 readiness 健康端点，用于确认前端代理与后端服务已接通。
        </Typography.Paragraph>
      </div>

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
