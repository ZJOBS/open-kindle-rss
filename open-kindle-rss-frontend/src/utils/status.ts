export type PillTone = 'green' | 'amber' | 'gray' | 'red' | 'blue'

export function feedStatusTone(status: string): PillTone {
  switch (status) {
    case 'ACTIVE':
    case 'SUCCESS':
    case 'IDLE':
      return 'green'
    case 'POLLING':
    case 'RETRY_WAIT':
    case 'READY':
      return 'amber'
    case 'INVALID':
    case 'FAILED':
    case 'UNCERTAIN':
      return 'red'
    default:
      return 'gray'
  }
}

export function batchStatusTone(status: string): PillTone {
  switch (status) {
    case 'SENT':
    case 'READY':
      return 'green'
    case 'PLANNED':
    case 'BUILDING':
    case 'SENDING':
      return 'amber'
    case 'FAILED':
    case 'UNCERTAIN':
    case 'PARTIAL':
      return 'red'
    default:
      return 'gray'
  }
}

export function batchStatusLabel(status: string): string {
  switch (status) {
    case 'PLANNED':
      return '已登记'
    case 'BUILDING':
      return '构建中'
    case 'READY':
      return '待发送'
    case 'SENDING':
      return '发送中'
    case 'SENT':
      return '已发送'
    case 'PARTIAL':
      return '部分发送'
    case 'FAILED':
      return '失败'
    case 'UNCERTAIN':
      return '结果不确定'
    case 'CANCELLED':
      return '已取消'
    default:
      return status
  }
}

export function contentStatusLabel(status: string): string {
  switch (status) {
    case 'PENDING':
      return '等待抓取'
    case 'FETCHING':
      return '抓取中'
    case 'READY':
      return '正文已提取'
    case 'UNAVAILABLE':
      return '正文不可用'
    case 'RETRY_WAIT':
      return '等待重试'
    default:
      return status
  }
}

export function contentStatusTone(status: string): PillTone {
  switch (status) {
    case 'READY':
      return 'green'
    case 'PENDING':
    case 'FETCHING':
    case 'RETRY_WAIT':
      return 'amber'
    case 'UNAVAILABLE':
      return 'red'
    default:
      return 'gray'
  }
}
