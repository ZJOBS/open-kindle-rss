import { Button, Result, Spin } from 'antd'
import { useEffect, useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { ApiError } from '../api/client'
import { useAuth } from '../auth/useAuth'
import { BrandMark } from '../components/BrandMark'

function describeVerifyError(cause: unknown): string {
  if (cause instanceof ApiError) {
    if (cause.code === 'INVALID_OR_EXPIRED_TOKEN') {
      return '登录链接无效、已过期或已被使用，请重新获取登录邮件。'
    }
    if (cause.status === 0) {
      return '无法连接服务器，请检查网络后重新获取登录链接。'
    }
  }
  return '登录失败，请重新获取登录邮件。'
}

export function VerifyPage() {
  const navigate = useNavigate()
  const { verifyToken } = useAuth()
  const [token] = useState(() => new URLSearchParams(window.location.search).get('token'))
  const verification = useRef<Promise<void> | null>(null)
  const [error, setError] = useState<string | null>(() =>
    token ? null : '登录链接缺少必要参数，请重新获取登录邮件。',
  )

  useEffect(() => {
    // 读取 token 后立即从地址栏清除，避免留在历史记录或后续请求的 Referer 中。
    window.history.replaceState(window.history.state, '', window.location.pathname)

    if (!token) {
      return
    }

    if (verification.current === null) {
      verification.current = verifyToken(token)
        .then(() => {
          navigate('/', { replace: true })
        })
        .catch((cause: unknown) => {
          setError(describeVerifyError(cause))
        })
    }
  }, [navigate, token, verifyToken])

  if (error) {
    return (
      <div className="auth-page">
        <div className="auth-card-panel">
          <div className="auth-brand-row">
            <BrandMark />
            <span>Open Kindle RSS</span>
          </div>
          <Result
            status="error"
            title="登录链接无效或已失效"
            subTitle={error}
            extra={
              <Link to="/login">
                <Button type="primary">重新获取登录链接</Button>
              </Link>
            }
          />
        </div>
      </div>
    )
  }

  return (
    <div className="auth-page">
      <div className="auth-card-panel">
        <div className="auth-brand-row">
          <BrandMark />
          <span>Open Kindle RSS</span>
        </div>
        <div className="auth-loading">
          <Spin size="large" />
          <h4>正在验证登录链接…</h4>
          <p>验证完成后将自动进入应用。</p>
        </div>
      </div>
    </div>
  )
}
