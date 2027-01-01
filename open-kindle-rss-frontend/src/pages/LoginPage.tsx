import { MailOutlined } from '@ant-design/icons'
import { Alert, Button, Form, Input, Spin } from 'antd'
import { useState } from 'react'
import { Navigate } from 'react-router-dom'
import { requestMagicLink } from '../api/auth'
import { ApiError } from '../api/client'
import { useAuth } from '../auth/useAuth'
import { BrandMark } from '../components/BrandMark'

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
    <div className="auth-page auth-page-art">
      <div className="login-preview">
        <div className="login-art">
          <div className="brand">
            <BrandMark />
            <div className="brand-text">
              <div className="brand-name">Open Kindle RSS</div>
              <div className="brand-sub">Reading Inbox</div>
            </div>
          </div>
          <div>
            <h2>
              把今天的文章，
              <br />
              安静地送到 Kindle。
            </h2>
            <p>订阅、筛选、生成 EPUB，并通过你自己的 SMTP 投递。数据与节奏都由你掌控。</p>
          </div>
          <div className="login-quote">“少即是多的信息流” · 个人 RSS 阅读收件箱</div>
        </div>

        <div className="login-panel">
          <h3>登录 Open Kindle RSS</h3>
          <p>
            输入部署方允许登录的邮箱，我们会发送一封包含一次性登录链接的邮件。首次登录会自动创建账户。
          </p>

          {sent ? (
            <Alert
              className="login-alert"
              type="success"
              showIcon
              message="登录邮件已发送"
              description="如果该邮箱被允许登录，登录链接已发送。请查收邮件并在有效期内打开链接。"
            />
          ) : null}

          {error ? <Alert className="login-alert" type="error" showIcon message={error} /> : null}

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

          <p className="login-footnote">
            未开放匿名注册；如需调整允许登录的邮箱，请联系部署管理员。
          </p>
        </div>
      </div>
    </div>
  )
}
