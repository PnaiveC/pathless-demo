import type { Activity, Assessment, Task } from './types'

export type Feedback = Omit<Assessment, 'id'> & { date: string; recordedAt?: string }
export type LearningStep = Task & { materials: string[]; evidence: Activity[]; feedback?: Partial<Feedback> }

export function reviewLabel(step: LearningStep) {
  switch (step.feedback?.verdict) {
    case 'partial': return '针对性补练'
    case 'insufficient': return '补充验证'
    default: return ''
  }
}

export function practiceOrder(steps: LearningStep[]) {
  function priority(step: LearningStep) {
    if (reviewLabel(step)) return 0
    if (step.outcome === 'partial') return 1
    if (step.outcome === 'blocked') return 3
    return 2
  }
  return steps.filter(step => step.goalId && (!step.done || reviewLabel(step)))
    .sort((a, b) => priority(a) - priority(b)
      || (reviewLabel(a) ? (b.feedback?.date || '').localeCompare(a.feedback?.date || '') : 0)
      || (reviewLabel(a) ? (b.feedback?.recordedAt || '').localeCompare(a.feedback?.recordedAt || '') : 0)
      || (a.date || '9999').localeCompare(b.date || '9999'))
}
