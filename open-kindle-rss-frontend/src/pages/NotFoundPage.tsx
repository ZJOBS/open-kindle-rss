import { Button, Result } from 'antd'
import { Link } from 'react-router-dom'

export function NotFoundPage() {
  return (
    <Result
      status="404"
      title="页面不存在"
      subTitle="当前工程骨架只提供系统状态页。"
      extra={
        <Link to="/">
          <Button type="primary">返回系统状态</Button>
        </Link>
      }
    />
  )
}
