import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  deliveryPlanView,
  entryDetail,
  entryId,
  entrySummary,
  opsStatus,
  subscriptionView,
} from '../test/fixtures'
import { jsonResponse, renderApp, type MockRequest } from '../test/helpers'

function baseHandler(request: MockRequest): Response | undefined {
  if (request.pathname === '/api/v1/entries' && request.method === 'GET') {
    return jsonResponse({ items: [entrySummary], nextCursor: null })
  }
  if (request.pathname === '/api/v1/favorites' && request.method === 'GET') {
    return jsonResponse({ items: [], nextCursor: null })
  }
  if (request.pathname === '/api/v1/subscriptions' && request.method === 'GET') {
    return jsonResponse({ items: [subscriptionView] })
  }
  if (request.pathname === '/api/v1/delivery-plan' && request.method === 'GET') {
    return jsonResponse({ plan: deliveryPlanView })
  }
  if (request.pathname === '/api/v1/operations/status' && request.method === 'GET') {
    return jsonResponse(opsStatus)
  }
  return undefined
}

describe('文章库页面', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('加载文章列表、切换收藏并携带 CSRF 令牌，打开详情抽屉展示正文', async () => {
    const user = userEvent.setup()
    const requests: MockRequest[] = []
    const { fetchMock } = renderApp('/', (request) => {
      requests.push(request)
      if (request.pathname === `/api/v1/entries/${entryId}/favorite` && request.method === 'PUT') {
        return jsonResponse({ entryId, favorite: true })
      }
      if (request.pathname === `/api/v1/entries/${entryId}` && request.method === 'GET') {
        return jsonResponse({ entry: entryDetail })
      }
      return baseHandler(request)
    })

    expect(await screen.findByText('测试文章标题')).toBeTruthy()
    expect(screen.getByText('这是一段测试摘要。')).toBeTruthy()
    expect(screen.getByText('订阅源')).toBeTruthy()

    await user.click(screen.getByRole('button', { name: '收藏 测试文章标题' }))

    await waitFor(() => {
      expect(screen.getByText('已加入收藏。')).toBeTruthy()
    })
    expect(screen.getByRole('button', { name: '取消收藏 测试文章标题' })).toBeTruthy()
    const favoriteCall = fetchMock.mock.calls.find(
      ([url, init]) =>
        String(url) === `/api/v1/entries/${entryId}/favorite` && init?.method === 'PUT',
    )
    expect(favoriteCall).toBeTruthy()
    const favoriteHeaders = favoriteCall?.[1]?.headers as Record<string, string>
    expect(favoriteHeaders['X-CSRF-Token']).toBe('csrf-token')

    await user.click(screen.getByText('测试文章标题'))

    expect(await screen.findByText('这是正文纯文本内容。')).toBeTruthy()
    expect(screen.getByText('文章详情')).toBeTruthy()
    expect(requests.some((item) => item.pathname === `/api/v1/entries/${entryId}`)).toBe(true)
  })
})
