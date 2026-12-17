import { Card, Layout, Typography } from 'antd'
import { Outlet } from 'react-router-dom'

const { Header, Content, Footer } = Layout

export function AppLayout() {
  return (
    <Layout className="app-shell">
      <Header className="app-header">
        <Typography.Title level={3} className="app-title">
          Open Kindle RSS
        </Typography.Title>
        <Typography.Text className="app-subtitle">个人 RSS 阅读收件箱</Typography.Text>
      </Header>
      <Content className="app-content">
        <Outlet />
      </Content>
      <Footer className="app-footer">
        <Card size="small" variant="borderless">
          <Typography.Text type="secondary">
            阶段 0 工程骨架：当前仅验证前后端构建与健康检查，业务功能尚未实现。
          </Typography.Text>
        </Card>
      </Footer>
    </Layout>
  )
}
