export type HealthStatus = 'UP' | 'DOWN' | 'OUT_OF_SERVICE' | 'UNKNOWN'

export interface HealthResponse {
  status: HealthStatus
}

export async function fetchReadiness(signal?: AbortSignal): Promise<HealthResponse> {
  const response = await fetch('/actuator/health/readiness', {
    headers: { Accept: 'application/json' },
    signal,
  })

  if (!response.ok) {
    throw new Error(`后端返回 HTTP ${response.status}`)
  }

  return (await response.json()) as HealthResponse
}
