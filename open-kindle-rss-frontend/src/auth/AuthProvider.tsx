import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import { fetchSession, logoutSession, verifyMagicLink } from '../api/auth'
import { ApiError, AUTH_EXPIRED_EVENT } from '../api/client'
import { AuthContext, type AuthContextValue } from './context'

type AuthState =
  | { status: 'loading'; errorMessage: null }
  | {
      status: 'authenticated'
      user: NonNullable<AuthContextValue['user']>
      session: NonNullable<AuthContextValue['session']>
      csrfToken: string
      errorMessage: null
    }
  | { status: 'anonymous'; errorMessage: null }
  | { status: 'error'; errorMessage: string }

export function AuthProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<AuthState>({ status: 'loading', errorMessage: null })

  const refresh = useCallback(async () => {
    setState({ status: 'loading', errorMessage: null })
    try {
      const result = await fetchSession()
      setState({
        status: 'authenticated',
        user: result.user,
        session: result.session,
        csrfToken: result.csrfToken,
        errorMessage: null,
      })
    } catch (cause) {
      if (cause instanceof ApiError && cause.status === 401) {
        setState({ status: 'anonymous', errorMessage: null })
      } else {
        setState({
          status: 'error',
          errorMessage: cause instanceof Error ? cause.message : '无法检查登录状态。',
        })
      }
    }
  }, [])

  const verifyToken = useCallback(async (token: string) => {
    const result = await verifyMagicLink(token)
    setState({
      status: 'authenticated',
      user: result.user,
      session: result.session,
      csrfToken: result.csrfToken,
      errorMessage: null,
    })
  }, [])

  const logout = useCallback(async () => {
    if (state.status !== 'authenticated') {
      setState({ status: 'anonymous', errorMessage: null })
      return
    }
    await logoutSession(state.csrfToken)
    setState({ status: 'anonymous', errorMessage: null })
  }, [state])

  useEffect(() => {
    // 初始挂载时异步读取当前会话；回调内更新状态发生在 await 之后。
    // oxlint-disable-next-line react/set-state-in-effect
    void refresh()
  }, [refresh])

  useEffect(() => {
    const handleExpired = () => setState({ status: 'anonymous', errorMessage: null })
    window.addEventListener(AUTH_EXPIRED_EVENT, handleExpired)
    return () => window.removeEventListener(AUTH_EXPIRED_EVENT, handleExpired)
  }, [])

  const value = useMemo<AuthContextValue>(
    () => ({
      status: state.status,
      user: state.status === 'authenticated' ? state.user : null,
      session: state.status === 'authenticated' ? state.session : null,
      csrfToken: state.status === 'authenticated' ? state.csrfToken : null,
      errorMessage: state.status === 'error' ? state.errorMessage : null,
      refresh,
      verifyToken,
      logout,
    }),
    [state, refresh, verifyToken, logout],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
