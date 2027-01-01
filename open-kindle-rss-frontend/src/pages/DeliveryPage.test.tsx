import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  batchId,
  deliveryBatchDetail,
  deliveryBatchSent,
  deliveryPlanView,
  opsStatus,
} from '../test/fixtures'
import { jsonResponse, renderApp, type MockRequest } from '../test/helpers'

function baseHandler(request: MockRequest): Response | undefined {
  if (request.pathname === '/api/v1/delivery-plan' && request.method === 'GET') {
    return jsonResponse({ plan: deliveryPlanView })
  }
  if (request.pathname === '/api/v1/delivery/batches' && request.method === 'GET') {
    return jsonResponse({ items: [deliveryBatchSent], nextCursor: null })
  }
  if (request.pathname === '/api/v1/operations/status' && request.method === 'GET') {
    return jsonResponse(opsStatus)
  }
  if (request.pathname === `/api/v1/delivery/batches/${batchId}` && request.method === 'GET') {
    return jsonResponse(deliveryBatchDetail)
  }
  return undefined
}

async function openBatchDetail() {
  expect(await screen.findByRole('heading', { name: '投递与批次' })).toBeTruthy()
  await waitFor(() => {
    expect(document.querySelector('.batch-row-button')).toBeTruthy()
  })
  const row = document.querySelector('.batch-row-button') as HTMLElement
  await userEvent.setup().click(row)
  expect(await screen.findByText('不可变条目快照')).toBeTruthy()
}

describe('投递与批次页面', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('保存投递计划时要求重新输入完整 Kindle 邮箱并提交完整字段', async () => {
    const user = userEvent.setup()
    const { fetchMock } = renderApp('/delivery', (request) => {
      if (request.pathname === '/api/v1/delivery-plan' && request.method === 'PUT') {
        return jsonResponse({
          plan: { ...deliveryPlanView, planVersion: 3, updatedAt: '2027-01-01T10:00:00Z' },
        })
      }
      return baseHandler(request)
    })

    expect(await screen.findByText('r***@kindle.com')).toBeTruthy()
    await user.click(screen.getByRole('button', { name: /编辑计划/ }))

    const hint = await screen.findByText(
      '服务端不会回传完整 Kindle 邮箱，因此每次保存都需要重新输入。时区使用 IANA 标识（例如 Asia/Shanghai）。',
    )
    const modal = hint.closest('.ant-modal') as HTMLElement
    const emailInput = within(modal).getByLabelText('Kindle 收件邮箱')
    expect((emailInput as HTMLInputElement).value).toBe('')

    await user.click(within(modal).getByRole('button', { name: '保存计划' }))
    expect(await within(modal).findByText('请输入完整的 Kindle 收件邮箱')).toBeTruthy()

    await user.type(emailInput, 'reader@kindle.com')
    await user.click(within(modal).getByRole('button', { name: '保存计划' }))

    expect(await screen.findByText('投递计划已保存；完整收件邮箱不会在响应中回显。')).toBeTruthy()
    const putCall = fetchMock.mock.calls.find(
      ([url, init]) => String(url) === '/api/v1/delivery-plan' && init?.method === 'PUT',
    )
    expect(putCall).toBeTruthy()
    expect(putCall?.[1]?.body).toBe(
      JSON.stringify({
        enabled: true,
        kindleEmail: 'reader@kindle.com',
        timezone: 'Asia/Shanghai',
        localTime: '23:00:00',
        scheduleConfig: { windowPolicy: 'DAILY_V1' },
      }),
    )
    const headers = putCall?.[1]?.headers as Record<string, string>
    expect(headers['X-CSRF-Token']).toBe('csrf-token')
  })

  it('已发送批次重发前必须勾选风险确认，并提交 confirmResend=true', async () => {
    const user = userEvent.setup()
    const newBatchId = '99999999-9999-4999-8999-999999999999'
    const { fetchMock } = renderApp('/delivery', (request) => {
      if (
        request.pathname === `/api/v1/delivery/batches/${batchId}/send` &&
        request.method === 'POST'
      ) {
        return jsonResponse({
          ...deliveryBatchDetail,
          batch: {
            ...deliveryBatchSent,
            id: newBatchId,
            status: 'READY',
            sentAt: null,
            resentFromBatchId: batchId,
          },
        })
      }
      return baseHandler(request)
    })

    await openBatchDetail()
    expect(screen.getByText('测试文章标题')).toBeTruthy()
    expect(screen.getByText('第 1 次尝试')).toBeTruthy()

    await user.click(screen.getByRole('button', { name: /确认重发/ }))
    const title = await screen.findByText('确认重发已结束批次？')
    const modal = title.closest('.ant-modal') as HTMLElement
    const checkbox = within(modal).getByRole('checkbox')
    const confirmButton = within(modal).getByRole('button', {
      name: /确认重发/,
    }) as HTMLButtonElement
    expect(confirmButton.disabled).toBe(true)

    await user.click(checkbox)
    expect(confirmButton.disabled).toBe(false)
    await user.click(confirmButton)

    expect(await screen.findByText(/已创建重发批次/)).toBeTruthy()
    const sendCall = fetchMock.mock.calls.find(
      ([url, init]) =>
        String(url) === `/api/v1/delivery/batches/${batchId}/send` && init?.method === 'POST',
    )
    expect(sendCall?.[1]?.body).toBe(JSON.stringify({ confirmResend: true }))
    const headers = sendCall?.[1]?.headers as Record<string, string>
    expect(headers['X-CSRF-Token']).toBe('csrf-token')
  })

  it('批次详情可下载 EPUB 并处理文件名', async () => {
    const user = userEvent.setup()
    const createObjectURL = vi.fn(() => 'blob:epub-test')
    const revokeObjectURL = vi.fn()
    const originalCreate = URL.createObjectURL
    const originalRevoke = URL.revokeObjectURL
    Object.defineProperty(URL, 'createObjectURL', {
      value: createObjectURL,
      configurable: true,
      writable: true,
    })
    Object.defineProperty(URL, 'revokeObjectURL', {
      value: revokeObjectURL,
      configurable: true,
      writable: true,
    })

    try {
      const { fetchMock } = renderApp('/delivery', (request) => {
        if (
          request.pathname === `/api/v1/delivery/batches/${batchId}/download` &&
          request.method === 'GET'
        ) {
          return new Response(new Blob(['epub-bytes']), {
            status: 200,
            headers: {
              'Content-Type': 'application/epub+zip',
              'Content-Disposition': 'attachment; filename="open-kindle-rss-2027-01-01.epub"',
            },
          })
        }
        return baseHandler(request)
      })

      await openBatchDetail()
      await user.click(screen.getByRole('button', { name: /下载 EPUB/ }))

      await waitFor(() => {
        expect(createObjectURL).toHaveBeenCalledTimes(1)
      })
      expect(revokeObjectURL).toHaveBeenCalledWith('blob:epub-test')
      const downloadCall = fetchMock.mock.calls.find(
        ([url, init]) =>
          String(url) === `/api/v1/delivery/batches/${batchId}/download` &&
          init?.method === undefined,
      )
      expect(downloadCall).toBeTruthy()
    } finally {
      Object.defineProperty(URL, 'createObjectURL', {
        value: originalCreate,
        configurable: true,
        writable: true,
      })
      Object.defineProperty(URL, 'revokeObjectURL', {
        value: originalRevoke,
        configurable: true,
        writable: true,
      })
    }
  })
})
