import { Button, Result, Spin } from 'antd'
import { Navigate, Outlet, useLocation } from 'react-router-dom'
import { useAuth } from './useAuth'

export function RequireAuth() {
  const auth = useAuth()
  const location = useLocation()

  if (auth.status === 'loading') {
    return (
      <div className="auth-loading">
        <Spin size="large" />
        <span>正在检查登录状态…</span>
      </div>
    )
  }

  if (auth.status === 'error') {
    return (
      <Result
        status="warning"
        title="无法检查登录状态"
        subTitle={auth.errorMessage ?? '请稍后重试。'}
        extra={
          <Button type="primary" onClick={() => void auth.refresh()}>
            重试
          </Button>
        }
      />
    )
  }

  if (auth.status === 'anonymous') {
    return <Navigate to="/login" replace state={{ from: location.pathname }} />
  }

  return <Outlet />
}
