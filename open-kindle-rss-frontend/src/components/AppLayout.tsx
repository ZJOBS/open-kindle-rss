import { LogoutOutlined } from '@ant-design/icons'
import { Alert, Button, Card, Layout, Space, Typography } from 'antd'
import { useState } from 'react'
import { Outlet, useNavigate } from 'react-router-dom'
import { useAuth } from '../auth/useAuth'

const { Header, Content, Footer } = Layout

export function AppLayout() {
  const auth = useAuth()
  const navigate = useNavigate()
  const [loggingOut, setLoggingOut] = useState(false)
  const [logoutError, setLogoutError] = useState<string | null>(null)

  const handleLogout = async () => {
    setLoggingOut(true)
    setLogoutError(null)
    try {
      await auth.logout()
      navigate('/login', { replace: true })
    } catch {
      setLogoutError('退出登录失败，请稍后重试。')
    } finally {
      setLoggingOut(false)
    }
  }

  return (
    <Layout className="app-shell">
      <Header className="app-header">
        <div className="app-brand">
          <Typography.Title level={3} className="app-title">
            Open Kindle RSS
          </Typography.Title>
          <Typography.Text className="app-subtitle">个人 RSS 阅读收件箱</Typography.Text>
        </div>
        {auth.status === 'authenticated' ? (
          <Space className="app-header-actions">
            <Typography.Text type="secondary">{auth.user?.email}</Typography.Text>
            <Button
              size="small"
              icon={<LogoutOutlined />}
              loading={loggingOut}
              onClick={() => void handleLogout()}
            >
              退出登录
            </Button>
          </Space>
        ) : null}
      </Header>
      <Content className="app-content">
        {logoutError ? (
          <Alert
            className="layout-alert"
            type="error"
            showIcon
            message={logoutError}
            closable
            onClose={() => setLogoutError(null)}
          />
        ) : null}
        <Outlet />
      </Content>
      <Footer className="app-footer">
        <Card size="small" variant="borderless">
          <Typography.Text type="secondary">
            阶段 1：邮件登录、会话与限流已启用，业务功能将在后续阶段接入。
          </Typography.Text>
        </Card>
      </Footer>
    </Layout>
  )
}
