import { createContext } from 'react'
import type { AuthUser, SessionDetails } from '../api/auth'

export type AuthStatus = 'loading' | 'authenticated' | 'anonymous' | 'error'

export interface AuthContextValue {
  status: AuthStatus
  user: AuthUser | null
  session: SessionDetails | null
  csrfToken: string | null
  errorMessage: string | null
  refresh: () => Promise<void>
  verifyToken: (token: string) => Promise<void>
  logout: () => Promise<void>
}

export const AuthContext = createContext<AuthContextValue | null>(null)
