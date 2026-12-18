import { MailOutlined } from '@ant-design/icons'
import { Alert, Button, Card, Form, Input, Space, Spin, Typography } from 'antd'
import { useState } from 'react'
import { Navigate } from 'react-router-dom'
import { requestMagicLink } from '../api/auth'
import { ApiError } from '../api/client'
import { useAuth } from '../auth/useAuth'

interface LoginFormValues {
  email: string
}

function describeLoginError(cause: unknown): string {
  if (cause instanceof ApiError) {
    if (cause.status === 429) {
      const wait = cause.retryAfterSeconds
        ? `，请在约 ${cause.retryAfterSeconds} 秒后重试`
        : '，请稍后再试'
      return `请求过于频繁${wait}。`
    }
    if (cause.status === 400) {
      return '请输入有效的邮箱地址。'
    }
    return '请求失败，请稍后重试。'
  }
  return '请求失败，请稍后重试。'
}

export function LoginPage() {
  const auth = useAuth()
  const [submitting, setSubmitting] = useState(false)
  const [sent, setSent] = useState(false)
  const [error, setError] = useState<string | null>(null)

  if (auth.status === 'loading') {
    return (
      <div className="auth-page">
        <Spin size="large" />
      </div>
    )
  }

  if (auth.status === 'authenticated') {
    return <Navigate to="/" replace />
  }

  const handleFinish = async (values: LoginFormValues) => {
    setSubmitting(true)
    setError(null)
    setSent(false)
    try {
      await requestMagicLink(values.email.trim())
      setSent(true)
    } catch (cause) {
      setError(describeLoginError(cause))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="auth-page">
      <Card className="auth-card">
        <Space direction="vertical" size="middle" className="page-stack">
          <div>
            <Typography.Title level={2} className="auth-title">
              登录 Open Kindle RSS
            </Typography.Title>
            <Typography.Paragraph type="secondary">
              输入部署方允许登录的邮箱，我们会发送一封包含一次性登录链接的邮件。首次登录会自动创建账户。
            </Typography.Paragraph>
          </div>

          {sent ? (
            <Alert
              type="success"
              showIcon
              message="登录邮件已发送"
              description="如果该邮箱被允许登录，登录链接已发送。请查收邮件并在有效期内打开链接。"
            />
          ) : null}

          {error ? <Alert type="error" showIcon message={error} /> : null}

          <Form<LoginFormValues> layout="vertical" onFinish={handleFinish} requiredMark={false}>
            <Form.Item
              label="邮箱"
              name="email"
              rules={[
                { required: true, message: '请输入邮箱地址' },
                { type: 'email', message: '请输入有效的邮箱地址' },
                { max: 320, message: '邮箱地址过长' },
              ]}
            >
              <Input
                prefix={<MailOutlined />}
                placeholder="you@example.com"
                autoComplete="email"
                size="large"
              />
            </Form.Item>
            <Button type="primary" htmlType="submit" block size="large" loading={submitting}>
              发送登录链接
            </Button>
          </Form>

          <Typography.Text type="secondary">
            未开放匿名注册；如需调整允许登录的邮箱，请联系部署管理员。
          </Typography.Text>
        </Space>
      </Card>
    </div>
  )
}
