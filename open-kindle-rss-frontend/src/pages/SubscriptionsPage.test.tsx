import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { discoveredSource, subscriptionId, subscriptionView } from '../test/fixtures'
import { jsonResponse, renderApp, type MockRequest } from '../test/helpers'

function baseHandler(request: MockRequest): Response | undefined {
  if (request.pathname === '/api/v1/subscriptions' && request.method === 'GET') {
    return jsonResponse({ items: [subscriptionView] })
  }
  if (
    request.pathname === `/api/v1/subscriptions/${subscriptionId}/status` &&
    request.method === 'GET'
  ) {
    return jsonResponse({ subscription: subscriptionView, entryCount: 12 })
  }
  return undefined
}

describe('订阅管理页面', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('展示订阅与条目数，启停操作提交 PATCH 与 CSRF 令牌', async () => {
    const user = userEvent.setup()
    const { fetchMock } = renderApp('/subscriptions', (request) => {
      if (
        request.pathname === `/api/v1/subscriptions/${subscriptionId}` &&
        request.method === 'PATCH'
      ) {
        return jsonResponse({
          subscription: { ...subscriptionView, enabled: false },
        })
      }
      return baseHandler(request)
    })

    expect(await screen.findByText('钛媒体')).toBeTruthy()
    expect(await screen.findByText('12 篇')).toBeTruthy()

    await user.click(screen.getByRole('switch', { name: '停用 钛媒体' }))

    expect(await screen.findByText('已停用该订阅源。')).toBeTruthy()
    const patchCall = fetchMock.mock.calls.find(
      ([url, init]) =>
        String(url) === `/api/v1/subscriptions/${subscriptionId}` && init?.method === 'PATCH',
    )
    expect(patchCall).toBeTruthy()
    expect(patchCall?.[1]?.body).toBe(JSON.stringify({ enabled: false }))
    const headers = patchCall?.[1]?.headers as Record<string, string>
    expect(headers['X-CSRF-Token']).toBe('csrf-token')
  })

  it('发现 Feed 成功后可在弹窗内订阅来源', async () => {
    const user = userEvent.setup()
    const discoveredId = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
    const { fetchMock } = renderApp('/subscriptions', (request) => {
      if (request.pathname === '/api/v1/catalog/discover' && request.method === 'POST') {
        return jsonResponse({ source: { ...discoveredSource, id: discoveredId }, created: true })
      }
      if (request.pathname === '/api/v1/subscriptions' && request.method === 'POST') {
        return jsonResponse(
          {
            subscription: { ...subscriptionView, id: '99999999-9999-4999-8999-999999999999' },
            created: true,
          },
          201,
        )
      }
      return baseHandler(request)
    })

    expect(await screen.findByText('钛媒体')).toBeTruthy()
    await user.click(screen.getByRole('button', { name: /发现 Feed/ }))

    const modal = await screen.findByText(
      '输入公网 HTTP/HTTPS 地址（RSS/Atom 或包含 Feed 链接的网页），后端会执行安全校验与受限抓取。',
    )
    const dialog = modal.closest('.ant-modal') as HTMLElement
    const urlInput = within(dialog).getByLabelText('Feed 地址')
    await user.type(urlInput, 'https://example.org/feed.xml')
    await user.click(within(dialog).getByRole('button', { name: /开始发现/ }))

    expect(await within(dialog).findByText('订阅该来源')).toBeTruthy()
    const discoverCall = fetchMock.mock.calls.find(
      ([url, init]) => String(url) === '/api/v1/catalog/discover' && init?.method === 'POST',
    )
    expect(discoverCall?.[1]?.body).toBe(JSON.stringify({ url: 'https://example.org/feed.xml' }))

    await user.click(within(dialog).getByRole('button', { name: /订阅该来源/ }))

    await waitFor(() => {
      expect(screen.getByText('已订阅：示例来源')).toBeTruthy()
    })
    const createCall = fetchMock.mock.calls.find(
      ([url, init]) => String(url) === '/api/v1/subscriptions' && init?.method === 'POST',
    )
    expect(createCall?.[1]?.body).toBe(
      JSON.stringify({ feedSourceId: discoveredId, displayName: null }),
    )
    const headers = createCall?.[1]?.headers as Record<string, string>
    expect(headers['X-CSRF-Token']).toBe('csrf-token')
  })
})
