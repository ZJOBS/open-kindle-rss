import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { filterPreviewView, filterRuleView, ruleId, subscriptionView } from '../test/fixtures'
import { jsonResponse, renderApp, type MockRequest } from '../test/helpers'

function baseHandler(request: MockRequest): Response | undefined {
  if (request.pathname === '/api/v1/filter-rules' && request.method === 'GET') {
    return jsonResponse({ items: [filterRuleView] })
  }
  if (request.pathname === '/api/v1/subscriptions' && request.method === 'GET') {
    return jsonResponse({ items: [subscriptionView] })
  }
  return undefined
}

describe('过滤规则页面', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('新建全局规则时提交 subscriptionId=null 与 CSRF 令牌', async () => {
    const user = userEvent.setup()
    const newRule = {
      ...filterRuleView,
      id: '88888888-8888-4888-8888-888888888888',
      name: '广告过滤',
      value: '广告',
    }
    const { fetchMock } = renderApp('/rules', (request) => {
      if (request.pathname === '/api/v1/filter-rules' && request.method === 'POST') {
        return jsonResponse({ rule: newRule }, 201)
      }
      return baseHandler(request)
    })

    expect(await screen.findByText('周报过滤')).toBeTruthy()
    await user.click(screen.getByRole('button', { name: /新建规则/ }))

    const title = await screen.findByText('新建过滤规则')
    const modal = title.closest('.ant-modal') as HTMLElement
    await user.type(within(modal).getByLabelText('规则名称'), '广告过滤')
    await user.type(within(modal).getByLabelText('匹配值'), '广告')
    await user.click(within(modal).getByRole('button', { name: '保存规则' }))

    expect(await screen.findByText('过滤规则已创建。')).toBeTruthy()
    const postCall = fetchMock.mock.calls.find(
      ([url, init]) => String(url) === '/api/v1/filter-rules' && init?.method === 'POST',
    )
    expect(postCall).toBeTruthy()
    expect(postCall?.[1]?.body).toBe(
      JSON.stringify({
        subscriptionId: null,
        name: '广告过滤',
        field: 'TITLE',
        operator: 'CONTAINS',
        value: '广告',
        enabled: true,
      }),
    )
    const headers = postCall?.[1]?.headers as Record<string, string>
    expect(headers['X-CSRF-Token']).toBe('csrf-token')
  })

  it('支持启停、删除规则与规则预览', async () => {
    const user = userEvent.setup()
    const { fetchMock } = renderApp('/rules', (request) => {
      if (request.pathname === `/api/v1/filter-rules/${ruleId}` && request.method === 'PATCH') {
        return jsonResponse({ rule: { ...filterRuleView, enabled: false } })
      }
      if (request.pathname === `/api/v1/filter-rules/${ruleId}` && request.method === 'DELETE') {
        return new Response(null, { status: 204 })
      }
      if (request.pathname === '/api/v1/filter-rules/preview' && request.method === 'POST') {
        return jsonResponse(filterPreviewView)
      }
      return baseHandler(request)
    })

    expect(await screen.findByText('周报过滤')).toBeTruthy()

    await user.click(screen.getByRole('button', { name: /规则预览/ }))
    expect(await screen.findByText('评估条目')).toBeTruthy()
    expect(screen.getByText('已排除')).toBeTruthy()
    expect(screen.getByText('命中：周报过滤')).toBeTruthy()
    const previewCall = fetchMock.mock.calls.find(
      ([url, init]) => String(url) === '/api/v1/filter-rules/preview' && init?.method === 'POST',
    )
    expect(previewCall?.[1]?.body).toBe(JSON.stringify({ limit: 30 }))

    await user.click(screen.getByRole('switch', { name: '停用 周报过滤' }))
    expect(await screen.findByText('规则已停用。')).toBeTruthy()
    const patchCall = fetchMock.mock.calls.find(
      ([url, init]) => String(url) === `/api/v1/filter-rules/${ruleId}` && init?.method === 'PATCH',
    )
    expect(patchCall?.[1]?.body).toBe(JSON.stringify({ enabled: false }))

    await user.click(screen.getByRole('button', { name: /删除 周报过滤/ }))
    const confirmTitle = await screen.findByText('删除该过滤规则？')
    const pop = confirmTitle.closest('.ant-popover') as HTMLElement
    await user.click(within(pop).getByRole('button', { name: /删\s*除/ }))

    await waitFor(() => {
      expect(screen.getByText('过滤规则已删除。')).toBeTruthy()
    })
    const deleteCall = fetchMock.mock.calls.find(
      ([url, init]) =>
        String(url) === `/api/v1/filter-rules/${ruleId}` && init?.method === 'DELETE',
    )
    expect(deleteCall).toBeTruthy()
    const headers = deleteCall?.[1]?.headers as Record<string, string>
    expect(headers['X-CSRF-Token']).toBe('csrf-token')
  })
})
