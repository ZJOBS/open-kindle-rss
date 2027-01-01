import type { ReactNode } from 'react'
import type { PillTone } from '../utils/status'

interface StatusPillProps {
  tone?: PillTone
  children: ReactNode
}

export function StatusPill({ tone = 'green', children }: StatusPillProps) {
  return <span className={`status-pill ${tone}`}>{children}</span>
}
