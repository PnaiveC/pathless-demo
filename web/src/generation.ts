import type { GenerationJob, GenerationOperation, MaterialOperation } from './types'

export const materialOperations = ['worksheet', 'notes', 'scaffold'] as const

export function isMaterialOperation(operation: GenerationOperation): operation is MaterialOperation {
  return materialOperations.some(material => material === operation)
}

export type MaterialRequestState = Partial<Record<MaterialOperation, { pending: boolean; error: string }>>

export function activeGeneration(job?: GenerationJob) {
  return job?.status === 'queued' || job?.status === 'running'
}

export function generationLabel(job: GenerationJob) {
  if (job.status === 'queued') return '正在排队…'
  if (job.status === 'running') {
    if (job.phase === 'reading_sources') return '正在读取参考资料…'
    if (!job.phase) return '正在准备输入…'
    return job.operation === 'routes' ? '正在生成学习路线…' : '正在生成…'
  }
  if (job.status === 'succeeded') return job.operation === 'routes' ? '学习路线待选择' : '生成结果已就绪'
  if (job.status === 'cancelled') return '已取消生成'
  if (job.status === 'stale') return '生成结果已失效'
  return '生成失败'
}
