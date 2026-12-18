import { apiRequest } from './client'

export interface AuthUser {
  id: string
  email: string
}

export interface SessionDetails {
  expiresAt: string
}

export interface AuthSessionResponse {
  user: AuthUser
  session: SessionDetails
  csrfToken: string
}

export interface MagicLinkResponse {
  message: string
}

export function requestMagicLink(email: string): Promise<MagicLinkResponse> {
  return apiRequest<MagicLinkResponse>('/api/v1/auth/magic-link', {
    method: 'POST',
    body: { email },
  })
}

export function verifyMagicLink(token: string): Promise<AuthSessionResponse> {
  return apiRequest<AuthSessionResponse>('/api/v1/auth/verify', {
    method: 'POST',
    body: { token },
  })
}

export function fetchSession(): Promise<AuthSessionResponse> {
  return apiRequest<AuthSessionResponse>('/api/v1/auth/me')
}

export function logoutSession(csrfToken: string): Promise<void> {
  return apiRequest<void>('/api/v1/auth/logout', {
    method: 'POST',
    csrfToken,
  })
}
