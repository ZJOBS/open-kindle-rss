import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  backlogStatus,
  cleanupApplyReport,
  cleanupDryRunReport,
  deliveryPlanView,
  opsDiagnostics,
  opsStatus,
  privacyPreview,
  privacyReport,
  recoveryReport,
} from '../test/fixtures'
import { jsonResponse, renderApp } from '../test/helpers'

describe('系统设置与运维页面', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('展示运维摘要，并支持暂停/恢复安全门控与恢复扫描', async () => {
    const user = userEvent.setup()
    let paused = false
    const { fetchMock } = renderApp('/settings', (request) => {
      if (request.pathname === '/api/v1/delivery-plan' && request.method === 'GET') {
        return jsonResponse({ plan: deliveryPlanView })
      }
      if (request.pathname === '/api/v1/operations/status' && request.method === 'GET') {
        return jsonResponse({
          ...opsStatus,
          deliverySafety: {
            ...opsStatus.deliverySafety,
            autoDeliveryPaused: paused,
            pauseReason: paused ? 'MANUAL_PAUSE' : null,
            pausedAt: paused ? '2027-01-01T09:20:00Z' : null,
          },
        })
      }
      if (request.pathname === '/api/v1/operations/diagnostics' && request.method === 'GET') {
        return jsonResponse(opsDiagnostics)
      }
      if (request.pathname === '/api/v1/operations/delivery-backlog' && request.method === 'GET') {
        return jsonResponse({
          ...backlogStatus,
          backlogHeld: true,
          pendingWindows: 2,
        })
      }
      if (
        request.pathname === '/api/v1/operations/privacy/deletion-preview' &&
        request.method === 'GET'
      ) {
        return jsonResponse(privacyPreview)
      }
      if (
        request.pathname === '/api/v1/operations/delivery-safety/pause' &&
        request.method === 'POST'
      ) {
        paused = true
        return jsonResponse({
          ...opsStatus.deliverySafety,
          autoDeliveryPaused: true,
          pauseReason: 'MANUAL_PAUSE',
          pausedAt: '2027-01-01T09:20:00Z',
        })
      }
      if (
        request.pathname === '/api/v1/operations/delivery-safety/resume' &&
        request.method === 'POST'
      ) {
        paused = false
        return jsonResponse({
          ...opsStatus.deliverySafety,
          autoDeliveryPaused: false,
          pauseReason: null,
        })
      }
      if (request.pathname === '/api/v1/operations/recovery/run' && request.method === 'POST') {
        return jsonResponse(recoveryReport)
      }
      return undefined
    })

    expect(await screen.findByText('数据库与诊断')).toBeTruthy()
    expect((await screen.findAllByText('已恢复')).length).toBeGreaterThan(0)

    await user.click(screen.getByRole('button', { name: /暂停自动投递/ }))
    const pauseConfirm = await screen.findByText('暂停自动投递？')
    const pop = pauseConfirm.closest('.ant-popover') as HTMLElement
    await user.click(within(pop).getByRole('button', { name: /暂\s*停/ }))

    expect(await screen.findByText('自动投递已暂停；手动批次与手动发送不受影响。')).toBeTruthy()
    expect(await screen.findByRole('button', { name: /确认核查后恢复/ })).toBeTruthy()
    const pauseCall = fetchMock.mock.calls.find(
      ([url, init]) =>
        String(url) === '/api/v1/operations/delivery-safety/pause' && init?.method === 'POST',
    )
    const pauseHeaders = pauseCall?.[1]?.headers as Record<string, string>
    expect(pauseHeaders['X-CSRF-Token']).toBe('csrf-token')

    await user.click(screen.getByRole('button', { name: /确认核查后恢复/ }))
    const resumeTitle = await screen.findByText('确认恢复自动投递？')
    const resumeModal = resumeTitle.closest('.ant-modal') as HTMLElement
    const resumeButton = within(resumeModal).getByRole('button', {
      name: /确认恢复/,
    }) as HTMLButtonElement
    expect(resumeButton.disabled).toBe(true)
    await user.click(within(resumeModal).getByRole('checkbox'))
    expect(resumeButton.disabled).toBe(false)
    await user.click(resumeButton)

    expect(
      await screen.findByText('自动投递安全门控已恢复；不会自动重发 UNCERTAIN 批次。'),
    ).toBeTruthy()
    const resumeCall = fetchMock.mock.calls.find(
      ([url, init]) =>
        String(url) === '/api/v1/operations/delivery-safety/resume' && init?.method === 'POST',
    )
    expect(resumeCall?.[1]?.body).toBe(JSON.stringify({ confirmBacklogReviewed: true }))

    await user.click(screen.getByRole('button', { name: /执行恢复扫描/ }))
    const recoveryConfirm = await screen.findByText('立即执行恢复扫描？')
    const recoveryPop = recoveryConfirm.closest('.ant-popover') as HTMLElement
    await user.click(within(recoveryPop).getByRole('button', { name: /执行扫描/ }))

    expect(await screen.findByText('最近一次扫描结果')).toBeTruthy()
    expect(screen.getByText('恢复扫描已完成；不会自动重发任何邮件。')).toBeTruthy()
  })

  it('清理必须先 dry-run 且勾选确认，提交 confirmApply=true', async () => {
    const user = userEvent.setup()
    const { fetchMock } = renderApp('/settings', (request) => {
      if (request.pathname === '/api/v1/delivery-plan' && request.method === 'GET') {
        return jsonResponse({ plan: deliveryPlanView })
      }
      if (request.pathname === '/api/v1/operations/status' && request.method === 'GET') {
        return jsonResponse(opsStatus)
      }
      if (request.pathname === '/api/v1/operations/diagnostics' && request.method === 'GET') {
        return jsonResponse(opsDiagnostics)
      }
      if (request.pathname === '/api/v1/operations/delivery-backlog' && request.method === 'GET') {
        return jsonResponse(backlogStatus)
      }
      if (
        request.pathname === '/api/v1/operations/privacy/deletion-preview' &&
        request.method === 'GET'
      ) {
        return jsonResponse(privacyPreview)
      }
      if (request.pathname === '/api/v1/operations/cleanup/dry-run' && request.method === 'POST') {
        return jsonResponse(cleanupDryRunReport)
      }
      if (request.pathname === '/api/v1/operations/cleanup/apply' && request.method === 'POST') {
        return jsonResponse(cleanupApplyReport)
      }
      return undefined
    })

    const applyButton = (await screen.findByRole('button', {
      name: /确认执行清理/,
    })) as HTMLButtonElement
    expect(applyButton.disabled).toBe(true)

    await user.click(screen.getByRole('button', { name: /执行清理 dry-run/ }))
    expect(await screen.findByText(/清理 dry-run 结果/)).toBeTruthy()
    expect(applyButton.disabled).toBe(false)

    await user.click(applyButton)
    const title = await screen.findByText('确认执行保留期清理？')
    const modal = title.closest('.ant-modal') as HTMLElement
    const confirmButton = within(modal).getByRole('button', {
      name: /确认执行清理/,
    }) as HTMLButtonElement
    expect(confirmButton.disabled).toBe(true)
    await user.click(within(modal).getByRole('checkbox'))
    expect(confirmButton.disabled).toBe(false)
    await user.click(confirmButton)

    expect(
      await screen.findByText('显式清理已完成；收藏、进行中与 UNCERTAIN 批次引用的内容受保护。'),
    ).toBeTruthy()
    const applyCall = fetchMock.mock.calls.find(
      ([url, init]) =>
        String(url) === '/api/v1/operations/cleanup/apply' && init?.method === 'POST',
    )
    expect(applyCall?.[1]?.body).toBe(JSON.stringify({ confirmApply: true }))
    const applyHeaders = applyCall?.[1]?.headers as Record<string, string>
    expect(applyHeaders['X-CSRF-Token']).toBe('csrf-token')
  })

  it('隐私删除需确认，成功后展示报告并在返回时回到登录页', async () => {
    const user = userEvent.setup()
    const { fetchMock } = renderApp('/settings', (request) => {
      if (request.pathname === '/api/v1/delivery-plan' && request.method === 'GET') {
        return jsonResponse({ plan: deliveryPlanView })
      }
      if (request.pathname === '/api/v1/operations/status' && request.method === 'GET') {
        return jsonResponse(opsStatus)
      }
      if (request.pathname === '/api/v1/operations/diagnostics' && request.method === 'GET') {
        return jsonResponse(opsDiagnostics)
      }
      if (request.pathname === '/api/v1/operations/delivery-backlog' && request.method === 'GET') {
        return jsonResponse(backlogStatus)
      }
      if (
        request.pathname === '/api/v1/operations/privacy/deletion-preview' &&
        request.method === 'GET'
      ) {
        return jsonResponse(privacyPreview)
      }
      if (request.pathname === '/api/v1/operations/privacy/delete' && request.method === 'POST') {
        return jsonResponse(privacyReport)
      }
      return undefined
    })

    await user.click(await screen.findByRole('button', { name: /删除我的个人数据/ }))
    const title = await screen.findByText('确认删除我的个人数据？')
    const modal = title.closest('.ant-modal') as HTMLElement
    const confirmButton = within(modal).getByRole('button', {
      name: /确认永久删除/,
    }) as HTMLButtonElement
    expect(confirmButton.disabled).toBe(true)
    await user.click(within(modal).getByRole('checkbox'))
    expect(confirmButton.disabled).toBe(false)
    await user.click(confirmButton)

    expect(await screen.findByText('个人数据已删除')).toBeTruthy()
    expect(await screen.findByText('个人数据已删除，账户已匿名停用，当前会话已失效')).toBeTruthy()
    const deleteCall = fetchMock.mock.calls.find(
      ([url, init]) =>
        String(url) === '/api/v1/operations/privacy/delete' && init?.method === 'POST',
    )
    expect(deleteCall?.[1]?.body).toBe(JSON.stringify({ confirmDelete: true }))
    const headers = deleteCall?.[1]?.headers as Record<string, string>
    expect(headers['X-CSRF-Token']).toBe('csrf-token')

    await user.click(screen.getByRole('button', { name: /返回登录/ }))

    await waitFor(() => {
      expect(screen.getByText('登录 Open Kindle RSS')).toBeTruthy()
    })
  })
})
