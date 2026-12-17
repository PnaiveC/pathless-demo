export type Goal = { links?: string[]; route?: string; supplements?: string[]; source?: { name: string; basis: string }; id: string; title: string; outcome: string; foundation: string; start: string; deadline: string; minutes: number; revision: number; archived?: boolean }
export type Task = { links?: string[]; firstStep?: string; exercise?: string; packReady?: boolean; materialCount?: number; contentRevision?: number; id: string; title: string; goalId?: string; date?: string; originalDate?: string; completedOn?: string; originalMinutes?: number; minutes?: number; standard?: string; outcome?: string; kind?: string; done?: boolean; needsTemplate?: boolean; startFeedback?: string }
export type Activity = { recordedAt?: number; assessment?: Assessment; id: string; date: string; outcome: string; minutes: number; notes: string }
export type Pack = { firstStep: string; exercise: string; standard: string; reference?: string; template?: string; templatePath?: string; webSources?: WebSource[] }
export type Worksheet = { title: string; problems: { question: string; solution: string }[] }
export type DraftTask = Omit<Task, 'id'> & { id?: string; reason?: string; difficulty?: string }
export type Draft = { baseRevision: number; tasks: DraftTask[]; overloads: { date: string; deficit: number }[] }
export type RouteChoice = { title: string; approach: string; tradeoff: string }
export type Adjustment = { baseRevision: number; advice: string; changes: (DraftTask & { withdrawn?: boolean })[]; titles: Record<string, string> }
export type Review = Partial<Adjustment> & { backlog: Task[]; remaining: number; budget: number; deficit: number; blocked: boolean; advice?: string; overloads: { date: string; deficit: number }[] }

export type Assessment = { id: string; verdict: 'met' | 'partial' | 'insufficient'; reason: string; next: string }
export type Proposal = { id: string; goal: Goal; route: string; reason: string; tasks: DraftTask[]; overloads: Draft['overloads'] }


export type Selection = { index: number; title: string; standard: string; firstStep: string; exercise: string; links?: string[] }
export type ResultForm = { date: string; outcome: string; minutes: number; notes: string; feeling: string }

export type WebSource = { title: string; url: string; resolvedUrl: string; retrievedAt: string; excerpt: string }
export type SourceWarning = { url: string; message: string }
export type MaterialOperation = 'notes' | 'scaffold' | 'worksheet'
export type GenerationOperation = 'routes' | 'plan' | 'supplement' | MaterialOperation
export type GenerationStatus = 'queued' | 'running' | 'succeeded' | 'failed' | 'cancelled' | 'stale'
export type GenerationJob = {
  id: string; subjectId: string; operation: GenerationOperation; status: GenerationStatus
  phase: string; error: string; updatedAt: string; label?: string
  input?: { idea?: string; foundation?: string; deadline?: string; links?: string[]; minutes?: number; source?: { name: string; text: string }; useManualSource?: boolean; request?: string }
  result?: unknown
}
export type RouteResult = { choices: RouteChoice[]; webSources?: WebSource[]; sourceWarnings?: SourceWarning[] }
export type MaterialFile = { path: string; content: string; description: string }
export type MaterialBundle = { id: string; kind: 'notes' | 'scaffold' | 'supplement'; summary: string; createdAt: string; files: MaterialFile[] }
export type SupplementPreview = { summary: string; firstStep: string; exercise: string; notes: string }
export type SyncState = 'disconnected' | 'pending' | 'syncing' | 'synced' | 'updated' | 'failed'
