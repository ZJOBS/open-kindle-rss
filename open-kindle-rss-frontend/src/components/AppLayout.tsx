import {
  AppstoreOutlined,
  FilterOutlined,
  LogoutOutlined,
  ReadOutlined,
  SearchOutlined,
  SendOutlined,
  SettingOutlined,
} from '@ant-design/icons'
import { Alert, Button, Input } from 'antd'
import { useEffect, useRef, useState, type ReactNode } from 'react'
import { Outlet, useLocation, useNavigate } from 'react-router-dom'
import { useAuth } from '../auth/useAuth'
import { BrandMark } from './BrandMark'

interface NavItem {
  path: string
  label: string
  icon: ReactNode
}

const NAV_ITEMS: NavItem[] = [
  { path: '/', label: '总览与文章库', icon: <AppstoreOutlined /> },
  { path: '/subscriptions', label: '订阅管理', icon: <ReadOutlined /> },
  { path: '/delivery', label: '投递与批次', icon: <SendOutlined /> },
  { path: '/rules', label: '过滤规则', icon: <FilterOutlined /> },
  { path: '/settings', label: '系统设置', icon: <SettingOutlined /> },
]

function isActive(path: string, pathname: string): boolean {
  if (path === '/') {
    return pathname === '/'
  }
  return pathname === path || pathname.startsWith(`${path}/`)
}

function currentLabel(pathname: string): string {
  const matched = NAV_ITEMS.find((item) => isActive(item.path, pathname))
  return matched?.label ?? '页面'
}

const TODAY_TEXT = new Intl.DateTimeFormat('zh-CN', {
  year: 'numeric',
  month: 'long',
  day: 'numeric',
  weekday: 'short',
}).format(new Date())

export function AppLayout() {
  const auth = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const [loggingOut, setLoggingOut] = useState(false)
  const [logoutError, setLogoutError] = useState<string | null>(null)
  const searchRef = useRef<HTMLInputElement | null>(null)
  const currentQuery =
    location.pathname === '/' ? (new URLSearchParams(location.search).get('q') ?? '') : ''
  const [searchValue, setSearchValue] = useState(currentQuery)

  useEffect(() => {
    // 地址栏搜索词随导航变化时同步输入框内容。
    // oxlint-disable-next-line react/set-state-in-effect
    setSearchValue(currentQuery)
  }, [currentQuery])

  useEffect(() => {
    const handleKeyDown = (event: KeyboardEvent) => {
      if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === 'k') {
        event.preventDefault()
        searchRef.current?.focus()
      }
    }
    window.addEventListener('keydown', handleKeyDown)
    return () => window.removeEventListener('keydown', handleKeyDown)
  }, [])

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

  const handleSearch = () => {
    const query = searchValue.trim()
    navigate(query ? `/?q=${encodeURIComponent(query)}` : '/')
  }

  const label = currentLabel(location.pathname)

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <BrandMark />
          <div className="brand-text">
            <div className="brand-name">Open Kindle RSS</div>
            <div className="brand-sub">Reading Inbox</div>
          </div>
        </div>

        <div className="nav-label">工作台</div>
        <nav className="nav" aria-label="主导航">
          {NAV_ITEMS.map((item) => (
            <button
              key={item.path}
              type="button"
              className={`nav-item${isActive(item.path, location.pathname) ? ' active' : ''}`}
              aria-current={isActive(item.path, location.pathname) ? 'page' : undefined}
              title={item.label}
              onClick={() => navigate(item.path)}
            >
              <span className="nav-icon">{item.icon}</span>
              <span className="label">{item.label}</span>
            </button>
          ))}
        </nav>

        <div className="sidebar-note">
          <div className="dot-line">
            <span className="pulse" />
            个人 RSS 阅读收件箱
          </div>
          <p>密钥与 SMTP 凭据仅由部署环境提供；页面只展示后端返回的脱敏状态。</p>
        </div>

        <div className="sidebar-user">
          <div className="avatar" aria-hidden="true">
            {(auth.user?.email ?? '?').slice(0, 1).toUpperCase()}
          </div>
          <div className="user-meta">
            <div className="user-name" title={auth.user?.email}>
              {auth.user?.email ?? ''}
            </div>
            <div className="user-role">个人实例</div>
          </div>
          <Button
            type="text"
            className="icon-btn"
            icon={<LogoutOutlined />}
            loading={loggingOut}
            aria-label="退出登录"
            title="退出登录"
            onClick={() => void handleLogout()}
          />
        </div>
      </aside>

      <div className="main">
        <header className="topbar">
          <div className="crumbs">
            <span>工作台</span>
            <span>/</span>
            <strong>{label}</strong>
          </div>
          <div className="topbar-right">
            <div className="top-search">
              <SearchOutlined />
              <Input
                ref={(node) => {
                  searchRef.current = node?.input ?? null
                }}
                value={searchValue}
                onChange={(event) => setSearchValue(event.target.value)}
                onPressEnter={handleSearch}
                placeholder="搜索文章标题、作者、正文…"
                aria-label="搜索文章"
                allowClear
              />
              <span className="kbd">⌘ K</span>
            </div>
            <span className="topbar-date">{TODAY_TEXT}</span>
          </div>
        </header>

        <main className="content">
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
        </main>
      </div>
    </div>
  )
}
