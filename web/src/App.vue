<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'

import StudyText from './components/StudyText.vue'
import StudyRoom from './components/StudyRoom.vue'
import CoachHome from './components/CoachHome.vue'
import Mark from './components/Mark.vue'
import { practiceOrder, reviewLabel, type LearningStep } from './coach'
import DateField from './components/DateField.vue'
import SignIn from './components/SignIn.vue'
import PlanEditor from './components/PlanEditor.vue'
import TaskDetail from './components/TaskDetail.vue'
import { agentState, clearPairing, localRequest, pairAgent, type AgentState, type LocalMaterial } from './agentClient'
import { splitLinks, todayInShanghai } from './dates'
import { activeGeneration, generationLabel, isMaterialOperation } from './generation'
import type { MaterialRequestState } from './generation'
import type { Activity, Adjustment, Assessment, GenerationJob, GenerationOperation, Goal, MaterialBundle, MaterialOperation, Pack, ResultForm, Review, Selection, SyncState, Task, Worksheet } from './types'
const today = todayInShanghai()
const goals = ref<Goal[]>([])
const activeGoals = computed(() => goals.value.filter(goal => !goal.archived))
const tasks = ref<Task[]>([])
const activeGoal = ref(localStorage.getItem('pathless.goal') || '')
watch(activeGoal, id => localStorage.setItem('pathless.goal', id))
const studying = ref(sessionStorage.getItem('pathless.lesson') || '')
watch(studying, id => sessionStorage.setItem('pathless.lesson', id))
const currentLesson = computed(() => learning.value.find(item => item.id === studying.value))
function study(task: Task) {
  if (active.value?.id === task.id && result.value.notes.trim()) {
    pendingNotes.set(task.id, result.value.notes)
  }
  active.value = undefined
  studying.value = task.id
  activeGoal.value = task.goalId || ''
  window.scrollTo(0, 0)
}
function practice(task: Task) {
  studying.value = ''
  run(() => selectTask(task))
}
const selected = computed(() => goals.value.find(goal => goal.id === activeGoal.value))
const day = ref(today)
const pages = { home: '学习工作台', today: '学习安排', plan: '学习目标', library: '学习资料', archive: '完成归档', profile: '个人中心', membership: '会员方案' }
const page = ref<keyof typeof pages>('home')
const sections = ['路线', '资料', '实践', '成果'] as const
const section = ref<typeof sections[number]>('路线')
const navOpen = ref(false)
watch(page, () => { navOpen.value = false; window.scrollTo(0, 0) })
function onNavClick(event: MouseEvent) {
  if ((event.target as HTMLElement).closest('button.nav-item:not(.plan-actions)')) navOpen.value = false
}
function trial() { window.location.assign('?trial=vue') }
const learning = ref<LearningStep[]>([])
const goalIdea = ref('')
const libraryGoal = ref('')
const materialType = ref('')
const scopedSteps = computed(() => learning.value.filter(step => {
  if (page.value === 'plan') return step.goalId === activeGoal.value
  if (page.value !== 'library' || !libraryGoal.value) return true
  return libraryGoal.value === 'independent' ? !step.goalId : step.goalId === libraryGoal.value
}))
const resources = computed(() => scopedSteps.value.filter(step => step.materials.length &&
  (!materialType.value || step.materials.includes(materialType.value))))
const outcomes = computed(() => scopedSteps.value.flatMap(step => step.evidence.map(entry => ({ step, entry })))
  .sort((a, b) => b.entry.date.localeCompare(a.entry.date)))
watch([page, activeGoal], () => { materialType.value = '' })
const planTasks = ref<Task[]>([])
const archivedTasks = ref<Task[]>([])
const archiveMonth = ref(today.slice(0, 7))
const archivePlan = ref('')
const connection = ref<AgentState>('offline')
const connectionLabels = { offline: 'Agent 未运行', available: 'Agent 待连接', paired: 'Agent 已连接' }
const agentAction = ref<'open'>()
const filter = ref<'open' | 'all' | 'done' | 'blocked'>('open')
const menuOpen = ref(false)
const connectOpen = ref(false)
const goalActions = ref('')
const taskActions = ref('')
const hoveredTaskAction = ref('')
const editor = ref<'new' | 'supplement'>()
const resumedDraft = ref<GenerationJob>()
const quickOpen = ref(false)
const preferencesOpen = ref(false)
const postponeTask = ref<Task>()
const postponeDate = ref(today)
type Removal = { mode: 'delete' | 'reset' | 'resetPlans' } | { mode: 'deletePlan'; goal: Goal }
const removing = ref<Removal & { key: string }>()
const resetImpact = ref<{ goals: number; tasks: number }>()
const removalLabels = {
  delete: { title: '删除所选任务', confirm: '确认删除' },
  deletePlan: { title: '删除计划', confirm: '确认删除' },
  resetPlans: { title: '是否重置当前所有计划？', confirm: '是，重置计划' },
  reset: { title: '重置工作台', confirm: '确认重置' },
}
const selecting = ref(false)
const checkedTasks = ref<string[]>([])
const canUndo = ref(false)
const overlay = ref<HTMLElement>()
const overlayOpen = computed(() => Boolean(editor.value || active.value || quickOpen.value || preferencesOpen.value || postponeTask.value || removing.value || connectOpen.value))
const assessment = ref<Assessment>()
const assessedEvidence = ref('')
const selfConfirmed = ref(false)
const onDate = computed(() => tasks.value.filter(task => task.date === day.value))
const completed = computed(() => onDate.value.filter(task => task.done).length)
const todayCompleted = computed(() => onDate.value.filter(task => task.done))
const blockers = computed(() => onDate.value.filter(task => !task.done && task.outcome === 'blocked').length)
const percentage = computed(() => onDate.value.length ? Math.round(100 * completed.value / onDate.value.length) : 0)
const displayDate = computed(() => new Intl.DateTimeFormat('zh-CN', { weekday: 'long', month: 'long', day: 'numeric', timeZone: 'Asia/Shanghai' }).format(new Date(day.value + 'T12:00:00+08:00')))
const visibleTasks = computed(() => {
  if (page.value === 'archive') {
    return archivedTasks.value.filter(task => !archivePlan.value ||
      (archivePlan.value === 'independent' ? !task.goalId : task.goalId === archivePlan.value))
  }
  const list = page.value === 'plan' ? planTasks.value : tasks.value
  if (page.value === 'plan' && section.value === '实践') return list.filter(step => step.kind === 'coding' || step.exercise || step.needsTemplate || learning.value.find(item => item.id === step.id)?.materials.some(type => type.startsWith('练习')))
  return list.filter(task => page.value === 'plan' || filter.value === 'all' ||
    (filter.value === 'open' && !task.done) || (filter.value === 'done' && task.date === day.value && task.done) ||
    (filter.value === 'blocked' && task.date === day.value && !task.done && task.outcome === 'blocked'))
    .sort((a, b) => Number(!!a.done) - Number(!!b.done) ||
      Number(b.date === day.value && !!b.packReady && b.outcome !== 'blocked') -
      Number(a.date === day.value && !!a.packReady && a.outcome !== 'blocked') ||
      (a.date ?? '').localeCompare(b.date ?? ''))
})
const pendingDescription = computed(() => tasks.value.filter(task => task.date && task.date < day.value && !task.done).length)
const nextTask = computed(() => !selecting.value && page.value === 'today' && filter.value === 'open'
  ? visibleTasks.value.find(task => task.date === day.value && task.outcome !== 'blocked')
  : undefined)
const listedTasks = computed(() => visibleTasks.value.filter(task => task !== nextTask.value))
const taskGroups = computed(() => {
  if (page.value === 'today') return [{ label: '', tasks: listedTasks.value }]
  const byDate = new Map<string, Task[]>()
  for (const task of listedTasks.value) {
    const date = (page.value === 'archive' ? task.completedOn : task.date) || ''
    const group = byDate.get(date)
    if (group) group.push(task)
    else byDate.set(date, [task])
  }
  return Array.from(byDate).sort(([a], [b]) => page.value === 'archive' ? b.localeCompare(a) : (a || '9999').localeCompare(b || '9999'))
    .map(([date, tasks]) => ({ label: date || (page.value === 'archive' ? '完成日期未知' : '待安排'), tasks }))
})
const activeName = computed(() => planLabel(active.value?.goalId))

function planLabel(id?: string) {
  return goals.value.find(goal => goal.id === id)?.title ?? '想做的事'
}

function stateLabel(task: Task) {
  if (task.done) return '已完成'
  if (task.outcome === 'blocked') return '受阻'
  if (task.outcome === 'partial') return '进行中'
  if (task.date && task.date < day.value) return '逾期'
  return task.packReady ? '可以开始' : '待开始'
}

watch([page, day, filter, activeGoal, archiveMonth, archivePlan], stopSelection)

function stopSelection() {
  selecting.value = false
  checkedTasks.value = []
}

function choosePostponement(task: Task) {
  postponeTask.value = task
  postponeDate.value = task.date ?? today
  closeMenus()
}

async function postpone() {
  const task = postponeTask.value
  if (!task) return
  const goal = goals.value.find(item => item.id === task.goalId)
  await api('/tasks/' + task.id, { date: postponeDate.value, baseRevision: goal?.revision }, 'PATCH')
  postponeTask.value = undefined
  await refresh()
  message.value = '已更新安排日期'
}

async function removeRecords(mode: 'cancel' | Removal['mode'], taskIds: string[] = [], goalId?: string, key?: string) {
  const change = await api<{ tasks: number; goals: number }>('/workspace/remove',
    { mode, taskIds, goalId, confirmed: mode !== 'cancel' }, 'POST', key)
  removing.value = undefined
  preferencesOpen.value = false
  stopSelection()
  if (mode === 'reset' || mode === 'resetPlans' || (page.value === 'plan' && goalId === activeGoal.value)) {
    if (page.value !== 'profile') page.value = 'today'
    activeGoal.value = ''
    filter.value = 'open'
    review.value = undefined
  }
  await refresh()
  if (page.value === 'archive') await openArchive()
  message.value = {
    reset: '工作台已重置',
    resetPlans: `已重置 ${change.goals} 个计划`,
    deletePlan: '已删除计划',
    cancel: '已取消待办',
    delete: `已删除 ${change.tasks} 项任务`,
  }[mode]
}

async function confirmRemoval() {
  const request = removing.value
  if (!request) return
  await removeRecords(request.mode, request.mode === 'delete' ? checkedTasks.value : [],
    request.mode === 'deletePlan' ? request.goal.id : undefined, request.key)
}

async function undoRemoval() {
  await api('/workspace/undo', {})
  await refresh()
  if (page.value === 'archive') await openArchive()
  message.value = '已恢复最近移除的记录'
}

function startEditor(mode: 'new' | 'supplement') {
  resumedDraft.value = undefined
  editor.value = mode
  menuOpen.value = false
}

function getAdjustment(id: string, idea: string) {
  return api<Adjustment>('/goals/' + id + '/adjustments', { idea })
}

async function applyAdjustment(id: string, draft: Adjustment, idea = '') {
  if (!draft.changes.length) return
  await api('/goals/' + id + '/changes', {
    baseRevision: draft.baseRevision, tasks: draft.changes, reason: draft.advice,
    ...(idea ? { supplement: idea } : {}),
  })
  review.value = undefined
  await refresh()
  await prepare({ goalId: id, date: day.value })
  message.value = '已应用计划变更'
}

function applyReview() {
  const draft = review.value
  if (!selected.value || !draft?.changes?.length || draft.baseRevision === undefined || !draft.advice || !draft.titles) return
  return applyAdjustment(selected.value.id, { ...draft, changes: draft.changes, baseRevision: draft.baseRevision,
    advice: draft.advice, titles: draft.titles })
}

async function applyProposal(previewId: string, selections: Selection[]) {
  const goal = await api<Goal>('/plans/confirm', { previewId, selections })
  goalIdea.value = ''
  activeGoal.value = goal.id
  section.value = '路线'
  page.value = 'home'
  day.value = today
  filter.value = 'open'
  await refresh()
  void pollGenerations()
  message.value = '计划已确认，首批执行资料已准备'
}

async function addQuick() {
  await api('/tasks', { title: quick.value, date: quickDate.value, links: splitLinks(quickLinks.value) })
  quick.value = ''
  quickLinks.value = ''
  await refresh()
  quickOpen.value = false
}

async function logout() {
  await api('/session', undefined, 'DELETE')
  clearPairing()
  pendingNotes.clear()
  active.value = undefined
  editor.value = undefined
  studying.value = ''
  learning.value = []
  goalIdea.value = ''
  goals.value = []
  tasks.value = []
  planTasks.value = []
  activeGoal.value = ''
  page.value = 'today'
  resumedDraft.value = undefined
  generationSession++
  generationJobs.value = []
  materialRequests.value.clear()
  awaitingMaterialRefresh.clear()
  login.value = true
}
async function openPlan(id: string) {
  section.value = '路线'
  activeGoal.value = id
  changeGoal()
  page.value = 'plan'
  const data = await api<{ tasks: Task[] }>('/goals/' + id + '/overview')
  planTasks.value = data.tasks
}

async function openArchive() {
  page.value = 'archive'
  archivedTasks.value = []
  archivedTasks.value = await api<Task[]>('/archive?date=' + archiveMonth.value + '-01')
}

async function evaluateTask() {
  if (!active.value || !result.value.notes.trim()) return
  const evidence = result.value.notes.trim()
  const { feeling } = result.value
  const id = active.value.id
  const reply = await api<Assessment>('/tasks/' + id + '/assessment', { evidence, feeling })
  if (active.value?.id !== id || evidence !== result.value.notes.trim() || result.value.feeling !== feeling) return
  assessment.value = reply
  if (reply.verdict !== 'met' && result.value.outcome === 'done' && !selfConfirmed.value) result.value.outcome = 'partial'
  assessedEvidence.value = evidence
}
const password = ref('')
const login = ref(false)
const sessionReady = ref(false)
const busy = ref(false)
const error = ref('')
const message = ref('')
const quick = ref('')
const quickLinks = ref('')
const quickDate = ref(today)
const active = ref<Task>()
const history = ref<Activity[]>([])
const pack = ref<Pack>()
const worksheet = ref<Worksheet>()
const bundles = ref<MaterialBundle[]>([])
const generationJobs = ref<GenerationJob[]>([])
let generationSession = 0
const materialRequests = ref(new Map<string, MaterialRequestState>())
const activeMaterialRequests = computed(() => materialRequests.value.get(active.value?.id ?? '') ?? {})
const awaitingMaterialRefresh = new Set<string>()
const supplement = ref<GenerationJob>()
const activeResources = computed(() => generationJobs.value.filter(job => job.subjectId === active.value?.id && job.status !== 'stale'))
const draftJobs = computed(() => {
  const drafts = new Map<string, GenerationJob>()
  for (const job of generationJobs.value.filter(item => item.status !== 'stale' && ['plan', 'routes'].includes(item.operation))) {
    if (!drafts.has(job.subjectId)) drafts.set(job.subjectId, job)
  }
  return Array.from(drafts.values())
})
const syncInProgress = ref('')
const syncMessage = ref('')
const syncConflict = ref(false)
const syncFailed = ref(false)
const batches = ref<string[]>([])
const batchId = ref('')
const localFiles = computed<LocalMaterial[]>(() => {
  const files: LocalMaterial[] = bundles.value.flatMap(bundle => bundle.files.map(file => ({
    name: bundle.kind === 'scaffold' ? '练习项目/' + file.path : file.path, encoding: 'text', data: file.content,
  })))
  if (pack.value?.template) files.push({ name: pack.value.templatePath ?? '练习说明.md', encoding: 'text', data: pack.value.template })
  return files
})
const syncState = computed<SyncState>(() => {
  if (connection.value !== 'paired') return 'disconnected'
  if (syncInProgress.value && syncInProgress.value === active.value?.id) return 'syncing'
  if (syncFailed.value) return 'failed'
  if (batchId.value && batches.value.includes(batchId.value)) return 'synced'
  return batches.value.length && batchId.value ? 'updated' : 'pending'
})
watch([localFiles, worksheet, () => active.value?.id], async () => {
  const id = active.value?.id
  const content = JSON.stringify({ files: localFiles.value, worksheet: worksheet.value })
  batchId.value = ''
  if (!id || (!localFiles.value.length && !worksheet.value)) return
  const hash = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(content))
  if (active.value?.id === id && content === JSON.stringify({ files: localFiles.value, worksheet: worksheet.value })) {
    batchId.value = Array.from(new Uint8Array(hash), byte => byte.toString(16).padStart(2, '0')).join('')
  }
})
const review = ref<Review>()
const revisedDeadline = ref('')
const reschedule = ref<Record<string, string>>({})

const pendingNotes = new Map<string, string>()
const result = ref<ResultForm>({ date: today, outcome: 'done', minutes: 15, notes: '', feeling: '' })
const activityKey = ref(crypto.randomUUID())
const elapsed = computed(() => history.value.filter(item => item.outcome !== 'practice').reduce((sum, item) => sum + item.minutes, 0))

async function api<T = void>(path: string, body?: object, method = 'POST', key: string = crypto.randomUUID()): Promise<T> {
  const response = await fetch('/api/v1' + path, body === undefined ? { method: method === 'DELETE' ? 'DELETE' : 'GET' } : {
    method, headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key }, body: JSON.stringify(body),
  })
  if (!response.ok) {
    if (response.status === 401) login.value = true
    const detail = await response.json().catch(() => ({}))
    const fallback = response.status === 401 && path === '/session' ? '密码不正确，请重试。' : '服务暂不可用，请重试'
    throw Object.assign(new Error(detail.message || fallback), { status: response.status })
  }
  const text = await response.text()
  return (text ? JSON.parse(text) : undefined) as T
}

function compareGenerationTimes(left: GenerationJob, right: GenerationJob) {
  return left.updatedAt.slice(0, -1).localeCompare(right.updatedAt.slice(0, -1))
}

function rememberGeneration(job: GenerationJob) {
  const previous = generationJobs.value.find(item => item.id === job.id)
  if (previous && compareGenerationTimes(previous, job) > 0) return
  if (isMaterialOperation(job.operation) && job.status === 'succeeded' && previous?.status !== 'succeeded') {
    awaitingMaterialRefresh.add(job.subjectId)
  }
  generationJobs.value = [job, ...generationJobs.value.filter(item => item.id !== job.id)]
    .sort((left, right) => compareGenerationTimes(right, left))
}

async function enqueueGeneration(operation: GenerationOperation, subjectId: string, input: object) {
  const session = generationSession
  const job = await api<GenerationJob>('/generations', { operation, subjectId, input })
  if (session === generationSession) {
    rememberGeneration(job)
    if (editor.value && (operation === 'routes' || operation === 'plan')) resumedDraft.value = job
    if (operation === 'supplement') supplement.value = job
  }
  return job
}

async function generationCommand(id: string, action: 'cancel' | 'retry') {
  const session = generationSession
  const job = await api<GenerationJob>(`/generations/${id}/${action}`, {})
  if (session !== generationSession) return
  rememberGeneration(job)
  if (resumedDraft.value?.id === id) resumedDraft.value = job
  if (supplement.value?.id === id) supplement.value = job
}

async function openGeneration(job: GenerationJob) {
  resumedDraft.value = await api<GenerationJob>('/generations/' + job.id)
  editor.value = 'new'
}

let polling = false
async function pollGenerations() {
  if (polling || login.value || !sessionReady.value) return
  polling = true
  const session = generationSession
  const before = new Map(generationJobs.value.map(job => [job.id, job]))
  try {
    const jobs = await api<GenerationJob[]>('/generations')
    if (login.value || session !== generationSession) return
    const current = new Map(generationJobs.value.map(job => [job.id, job]))
    const merged = new Map(jobs.map(job => [job.id, job]))
    for (const [id, local] of current) {
      const remote = merged.get(id)
      if (remote ? compareGenerationTimes(local, remote) > 0 : before.get(id) !== local) merged.set(id, local)
    }
    for (const job of merged.values()) {
      if (isMaterialOperation(job.operation) && job.status === 'succeeded' && current.get(job.id)?.status !== 'succeeded') {
        awaitingMaterialRefresh.add(job.subjectId)
      }
    }
    generationJobs.value = [...merged.values()].sort((left, right) => compareGenerationTimes(right, left))
    const draft = resumedDraft.value
    if (editor.value && draft && jobs.some(job => job.id === draft.id && job.updatedAt !== draft.updatedAt)) {
      const updated = await api<GenerationJob>('/generations/' + draft.id)
      if (editor.value && resumedDraft.value?.id === draft.id) resumedDraft.value = updated
    }
    const activeId = active.value?.id
    const latestSupplement = activeResources.value.find(job => job.operation === 'supplement')
    if (activeId && (latestSupplement?.id !== supplement.value?.id || latestSupplement?.updatedAt !== supplement.value?.updatedAt)) {
      await loadSupplement(activeId)
    }
    await Promise.allSettled([...awaitingMaterialRefresh].map(async id => {
      awaitingMaterialRefresh.delete(id)
      try {
        if (active.value?.id === id) await loadTaskMaterials(id)
        await updateMaterialCount(id)
        const index = await api<LearningStep[]>('/learning')
        if (session === generationSession) learning.value = index
      } catch {
        if (session === generationSession) awaitingMaterialRefresh.add(id)
      }
    }))
  } catch { /* The next poll recovers from a temporary network interruption. */ }
  finally { polling = false }
}

async function loadSupplement(taskId: string) {
  const job = activeResources.value.find(item => item.operation === 'supplement')
  const latest = job ? await api<GenerationJob>('/generations/' + job.id) : undefined
  if (active.value?.id === taskId) supplement.value = latest
}

async function updateMaterialCount(id: string) {
  const task = [...tasks.value, ...planTasks.value, ...archivedTasks.value].find(item => item.id === id)
  if (!task) return
  const updated = await api<Task>('/tasks/' + id)
  for (const list of [tasks.value, planTasks.value, archivedTasks.value]) {
    const row = list.find(item => item.id === id)
    if (row) row.materialCount = updated.materialCount
  }
}

async function run(work: () => Promise<void>) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  message.value = ''
  agentAction.value = undefined
  try { await work() }
  catch (e) { error.value = e instanceof Error ? e.message : String(e) }
  finally { busy.value = false }
}

async function initializeSession() {
  await run(async () => {
    try { await refresh() }
    catch (failure) {
      if ((failure as { status?: number }).status !== 401) throw failure
    }
    sessionReady.value = true
  })
}

async function signIn() {
  await api('/session', { password: password.value })
  password.value = ''
  page.value = 'home'
  day.value = today
  filter.value = 'open'
  closeOverlays()
  closeMenus()
  login.value = false
  await refresh()
}

async function refresh() {
  const [loadedGoals, loadedTasks, undo, steps] = await Promise.all([
    api<Goal[]>('/goals'), api<Task[]>('/tasks?date=' + encodeURIComponent(day.value)), api<{ available: boolean }>('/workspace/undo'), api<LearningStep[]>('/learning'),
  ])
  canUndo.value = undo.available
  learning.value = steps
  if (libraryGoal.value !== 'independent' && !loadedGoals.some(goal => goal.id === libraryGoal.value && !goal.archived)) libraryGoal.value = ''
  goals.value = loadedGoals
  tasks.value = loadedTasks
  if (archivePlan.value && archivePlan.value !== 'independent' && !activeGoals.value.some(goal => goal.id === archivePlan.value)) {
    archivePlan.value = ''
  }
  if (activeGoal.value && !activeGoals.value.some(goal => goal.id === activeGoal.value)) {
    activeGoal.value = ''
    if (page.value === 'plan') page.value = 'today'
    changeGoal()
  }
  if (page.value === 'plan' && activeGoal.value) {
    planTasks.value = (await api<{ tasks: Task[] }>('/goals/' + activeGoal.value + '/overview')).tasks
  }
  if (!activeGoal.value) activeGoal.value = practiceOrder(steps)[0]?.goalId ?? activeGoals.value[0]?.id ?? ''
  await startRequestedTask()
}

async function startRequestedTask() {
  const lessonId = window.location.hash.match(/^#lesson-([a-f0-9-]+)$/)?.[1]
  if (lessonId) {
    const step = learning.value.find(item => item.id === lessonId)
    window.history.replaceState(null, '', window.location.pathname + window.location.search)
    if (step?.goalId) study(step)
    else message.value = '这节课已不可用，请从工作台重新选择。'
    return
  }
  if (window.location.hash !== '#next-task') return
  window.history.replaceState(null, '', window.location.pathname + window.location.search)
  page.value = 'today'
  filter.value = 'open'
  const task = practiceOrder(learning.value)[0] ?? visibleTasks.value.find(item => item.date === today && item.outcome !== 'blocked')
  if (task?.goalId) { page.value = 'home'; study(task); return }
  if (task) await selectTask(task)
  else message.value = '今天没有可以开始的任务'
}

function changeGoal() {
  review.value = undefined
  revisedDeadline.value = selected.value?.deadline ?? ''
}

async function selectTask(task: Task) {
  active.value = task
  assessment.value = undefined
  assessedEvidence.value = ''
  selfConfirmed.value = false
  history.value = []
  result.value.outcome = task.done ? 'practice' : 'done'
  result.value.minutes = task.done ? 5 : task.minutes || 15
  result.value.feeling = ''
  result.value.notes = pendingNotes.get(task.id) || ''
  pendingNotes.delete(task.id)
  result.value.date = today
  activityKey.value = crypto.randomUUID()
  pack.value = undefined
  worksheet.value = undefined
  bundles.value = []
  batches.value = []
  supplement.value = undefined
  syncMessage.value = ''
  syncFailed.value = false
  syncConflict.value = false
  const taskPath = '/tasks/' + task.id
  const [activities] = await Promise.all([
    api<Activity[]>(taskPath + '/activities'), loadTaskMaterials(task.id), loadSupplement(task.id),
  ])
  if (active.value?.id === task.id) history.value = activities
  void readAgentBatches(task.id)
}

async function readMaterials(id: string) {
  const taskPath = '/tasks/' + id
  const [materials, exercises, resources] = await Promise.all([
    optionalMaterial<Pack>(taskPath + '/pack'),
    optionalMaterial<Worksheet>(taskPath + '/worksheet'),
    api<MaterialBundle[]>(taskPath + '/materials'),
  ])
  return { materials, exercises, resources }
}

const readingId = ref('')
const readingStep = computed(() => resources.value.find(step => step.id === readingId.value) ?? resources.value[0])
const reading = ref<Awaited<ReturnType<typeof readMaterials>>>()
const readingError = ref('')
watch(() => page.value === 'library' || (page.value === 'plan' && section.value === '资料') ? readingStep.value : undefined,
  async (step, _, cleanup) => {
    let current = true
    cleanup(() => { current = false })
    reading.value = undefined
    readingError.value = ''
    if (!step) return
    try {
      const data = await readMaterials(step.id)
      if (current) reading.value = data
    } catch { if (current) readingError.value = '无法读取资料，请重新打开学习步骤。' }
  })

async function loadTaskMaterials(id: string) {
  const { materials, exercises, resources } = await readMaterials(id)
  if (active.value?.id === id) {
    pack.value = materials
    worksheet.value = exercises
    bundles.value = resources
  }
}

async function optionalMaterial<T>(path: string) {
  try { return await api<T>(path) }
  catch (e) { if ((e as { status?: number }).status !== 404) throw e }
}

async function saveActivity() {
  const task = active.value
  if (!task || (result.value.outcome === 'done' && !selfConfirmed.value)) return
  await api('/tasks/' + task.id + '/activities', {
    ...result.value, notes: result.value.notes.trim(),
    assessmentId: assessment.value && assessedEvidence.value === result.value.notes.trim() ? assessment.value.id : '',
    minutes: result.value.outcome === 'notDone' ? 0 : result.value.minutes,
  }, 'POST', activityKey.value)
  active.value = undefined
  await refresh()
  message.value = task.done ? '复习记录已保存，原完成状态保持不变。' : '学习记录已保存。'
}

async function startTask(feedback: string) {
  const task = active.value
  if (!task || task.startFeedback) return
  const goal = goals.value.find(item => item.id === task.goalId)
  await api<Task>('/tasks/' + task.id, { startFeedback: feedback, baseRevision: goal?.revision }, 'PATCH')
  active.value = await api<Task>('/tasks/' + task.id)
  await refresh()
}

async function prepare(request: object) {
  const packs = await api<Pack[]>('/packs/prepare', request)
  if (active.value) {
    pack.value = await api<Pack>('/tasks/' + active.value.id + '/pack').catch((e: { status?: number }) => {
      if (e.status === 404) return undefined
      throw e
    })
  }
  await refresh()
  message.value = '已准备 ' + packs.length + ' 项'
}

async function closeDay(suggest = false, manual = false) {
  if (!selected.value) return
  review.value = await api<Review>('/goals/' + selected.value.id + '/reviews', { date: day.value, suggest, manual })
  revisedDeadline.value = selected.value.deadline
  reschedule.value = Object.fromEntries(review.value.backlog.map(task => [task.id, '']))
  if (!suggest && (review.value.blocked || review.value.deficit || review.value.overloads.length)) {
    review.value = await api<Review>('/goals/' + selected.value.id + '/reviews', { date: day.value, suggest: true })
  }
}

async function finishDay(change: boolean) {
  if (!selected.value) return
  const goalId = selected.value.id
  if (change) {
    const edits = Object.entries(reschedule.value).filter(([, date]) => date).map(([id, date]) => ({ id, date }))
    await api('/goals/' + goalId + '/changes', { baseRevision: selected.value.revision, deadline: revisedDeadline.value, tasks: edits, reason: '日结调整' })
    await refresh()
  }
  const future = await api<Task[]>('/goals/' + goalId + '/schedule?date=' + day.value)
  review.value = undefined
  if (future[0]?.date) await prepare({ goalId, date: future[0].date })
}

async function runMaterialRequest(taskId: string, operation: MaterialOperation, work: () => Promise<unknown>) {
  const requests = materialRequests.value
  if (!requests.has(taskId)) requests.set(taskId, {})
  const state = requests.get(taskId)!
  if (state[operation]?.pending) return
  state[operation] = { pending: true, error: '' }
  try {
    await work()
    delete state[operation]
    if (!Object.keys(state).length && requests.get(taskId) === state) requests.delete(taskId)
  } catch (failure) {
    state[operation] = { pending: false, error: failure instanceof Error ? failure.message : String(failure) }
  }
}

async function generateMaterial(operation: MaterialOperation, regenerate: boolean) {
  const taskId = active.value?.id
  if (!taskId) return
  await runMaterialRequest(taskId, operation, () =>
    enqueueGeneration(operation, taskId, regenerate ? { regeneration: crypto.randomUUID() } : {}))
}

async function commandForTask(id: string, action: 'cancel' | 'retry') {
  const job = generationJobs.value.find(item => item.id === id)
  if (job && isMaterialOperation(job.operation)) {
    await runMaterialRequest(job.subjectId, job.operation, () => generationCommand(id, action))
  } else {
    await run(() => generationCommand(id, action))
  }
}

async function supplementTask(request: string) {
  if (!active.value || !request) return
  await enqueueGeneration('supplement', active.value.id, { request })
}

async function applySupplement(id: string) {
  const task = active.value
  if (!task) return
  await api(`/generations/${id}/apply`, {})
  supplement.value = undefined
  generationJobs.value = generationJobs.value.filter(job => job.id !== id)
  active.value = await api<Task>('/tasks/' + task.id)
  await loadTaskMaterials(task.id)
  await refresh()
  message.value = '已应用当前任务的补充'
}

async function readAgentBatches(id: string) {
  if (connection.value !== 'paired') return
  try {
    const info = await localRequest<{ batches?: string[] }>('/task', { taskId: id }, false)
    if (active.value?.id === id) batches.value = info.batches ?? []
  } catch { /* Connection status is checked separately. */ }
}

async function syncMaterials(separateFolder = false) {
  const task = active.value
  if (!task || syncInProgress.value) return
  if (connection.value !== 'paired') { await showConnection(); return }
  if (!batchId.value) { syncMessage.value = '准备文件或生成练习单后即可同步。'; return }
  if (batches.value.includes(batchId.value)) { syncMessage.value = '当前资料已同步到本地 Agent。'; return }
  syncInProgress.value = task.id
  syncFailed.value = false
  syncConflict.value = false
  syncMessage.value = '请在桌面 Agent 预览文件并确认保存。'
  const id = batchId.value
  try {
    const result = await localRequest<{ status: 'synced' | 'conflict' | 'cancelled' }>('/task/sync', {
      ...desktopTask(task), date: task.date ?? today, batchId: id,
      files: localFiles.value, worksheet: worksheet.value, separateFolder,
    }, false)
    if (active.value?.id !== task.id) return
    syncConflict.value = result.status === 'conflict'
    syncFailed.value = syncConflict.value
    if (result.status === 'synced') batches.value = [...new Set([...batches.value, id])]
    syncMessage.value = { synced: '资料已同步到任务目录。', conflict: '目录中已有同名文件，可另存一份。', cancelled: '已取消同步。' }[result.status]
  } catch (failure) {
    if (active.value?.id !== task.id) return
    syncFailed.value = true
    syncMessage.value = (failure as { status?: number }).status === 404 ? '当前 Agent 版本需要更新后才能同步。'
      : failure instanceof Error ? failure.message : '同步失败，请重试。'
  } finally {
    syncInProgress.value = ''
    await checkConnection()
  }
}

function desktopTask(task: Task) {
  return { taskId: task.id, title: task.title, date: task.date, done: task.done, completedOn: task.completedOn, links: task.links }
}

async function sendToDesktop<T>(route: string, payload: object, pending: string) {
  message.value = pending
  try { return await localRequest<T>(route, payload) }
  finally {
    message.value = ''
    await checkConnection()
  }
}

async function launchPractice() {
  const task = active.value
  if (!task) return
  agentAction.value = 'open'
  if (bundles.value.some(bundle => bundle.kind === 'scaffold') && syncState.value !== 'synced') {
    throw new Error('请先在准备的资料中同步练习项目，再打开任务目录。')
  }
  const materials = pack.value
  const projectBatchId = bundles.value.some(bundle => bundle.kind === 'scaffold') ? batchId.value : undefined
  const name = materials?.templatePath ?? 'README.md'
  const data = materials?.template ?? [
    '# ' + task.title,
    materials?.firstStep ?? task.firstStep,
    materials?.exercise ?? task.exercise,
    task.standard ? '完成标准：' + task.standard : '',
  ].filter(Boolean).join('\n\n')
  try {
    const reply = await sendToDesktop<{ status: 'opened' | 'saved' | 'cancelled' }>('/task/start',
      { ...desktopTask(task), date: task.date ?? today, projectBatchId, files: [{ name, encoding: 'text', data }] },
      '首次创建时，请在桌面确认练习材料。')
    message.value = { opened: '已打开练习目录。', saved: '材料已保存。未能打开目录，请重试。', cancelled: '已取消本地创建。' }[reply.status]
  } catch (failure) {
    if ((failure as { status?: number }).status === 404) throw new Error('打开练习目录需要 Pathless Agent 0.2.2 或更高版本。')
    throw failure
  }
}

async function importEvidence() {
  const task = active.value
  if (!task) return
  const original = result.value.notes
  const prefix = original.trimEnd() ? original.trimEnd() + '\n\n' : ''
  const limit = 4000 - prefix.length
  if (limit <= 0) throw new Error('请先为摘录留出空间')
  agentAction.value = undefined
  const { text } = await sendToDesktop<{ text: string }>('/task/evidence',
    { taskId: task.id, title: task.title, limit }, '请在桌面 Agent 选择文件并确认摘录。')
  if (!text || active.value?.id !== task.id) return
  if (result.value.notes !== original) throw new Error('证据已修改，请重新选取摘录')
  result.value.notes = prefix + text
  assessment.value = undefined
  selfConfirmed.value = false
  message.value = '摘录已加入执行证据。核对后可请求 AI 评估。'
}

async function openDesktopTask() {
  const task = active.value
  if (!task) return
  agentAction.value = 'open'
  try { await sendToDesktop('/task/desktop', desktopTask(task), '正在打开桌面 Agent…') }
  catch (failure) {
    if ((failure as { status?: number }).status === 404) throw new Error('此操作需要新版桌面 Agent。请更新安装后重试。')
    throw failure
  }
  message.value = '已在桌面 Agent 打开任务。'
}

async function reopenTask() {
  const task = active.value
  if (!task) return
  const reopened = await api<Task>('/tasks/' + task.id + '/reopen', {})
  page.value = 'today'
  day.value = today
  filter.value = 'open'
  await refresh()
  await selectTask(reopened)
  message.value = '已重新开始任务'
}

async function checkConnection() { connection.value = await agentState() }
async function showConnection() {
  error.value = ''
  message.value = ''
  closeMenus()
  connectOpen.value = true
  await nextTick()
  focusOverlay()
}

async function handleConnection() {
  await connectAgent()
  if (connection.value !== 'paired') return
  closeConnection()
  if (active.value) void readAgentBatches(active.value.id)
}

function closeConnection() {
  if (!connectOpen.value) return
  connectOpen.value = false
  if (active.value) void nextTick(focusOverlay)
}

async function connectAgent() {
  await checkConnection()
  if (connection.value === 'offline') {
    message.value = '请从开始菜单启动 Pathless Agent，再点此重试。'
    return
  }
  if (connection.value === 'paired') {
    message.value = 'Agent 已连接。可从任务里直接打开本地练习。'
    return
  }
  message.value = '请在桌面 Agent 确认连接。'
  try { await pairAgent() }
  finally { message.value = ''; await checkConnection() }
  message.value = 'Agent 已连接。'
}
function followTrayLink() {
  if (login.value || busy.value || !/^#(next-task$|lesson-)/.test(window.location.hash)) return
  day.value = today
  void run(refresh)
}
function dismissOverlay() {
  if (busy.value) return
  if (connectOpen.value) { closeConnection(); return }
  closeOverlays()
}

function closeOverlays() {
  connectOpen.value = false
  editor.value = undefined
  active.value = undefined
  quickOpen.value = false
  preferencesOpen.value = false
  postponeTask.value = undefined
  removing.value = undefined
}

function closeMenus() {
  menuOpen.value = false
  goalActions.value = ''
  taskActions.value = ''
  hoveredTaskAction.value = ''
}

function escapeShell() {
  if (goalActions.value) {
    document.querySelector<HTMLElement>('.plan-actions[aria-expanded="true"]')?.focus()
  }
  if (taskActions.value || hoveredTaskAction.value) document.querySelector<HTMLElement>('.task-menu-trigger[aria-expanded="true"]')?.focus()
  closeMenus()
  dismissOverlay()
}

function focusOverlay() {
  const target = overlay.value?.querySelector<HTMLElement>('[role="dialog"]')
  target?.setAttribute('tabindex', '-1')
  target?.focus({ preventScroll: true })
}

function requestRemoval(request: Removal) {
  error.value = ''
  resetImpact.value = undefined
  removing.value = { ...request, key: crypto.randomUUID() }
}

async function requestReset(mode: 'reset' | 'resetPlans') {
  preferencesOpen.value = false
  requestRemoval({ mode })
  await nextTick()
  focusOverlay()
  await run(async () => { resetImpact.value = await api('/workspace/' + mode) })
}

let opener: HTMLElement | null = null
let openerFallback: HTMLElement | null = null
watch(overlayOpen, async open => {
  if (open) {
    navOpen.value = false
    opener = document.activeElement instanceof HTMLElement ? document.activeElement : null
    openerFallback = opener?.closest('.add-menu') ? document.querySelector('.add-wrap > button') :
      opener?.closest('.plan-entry')?.querySelector('.plan-actions') ?? opener?.closest('.task-menu')?.querySelector('.task-menu-trigger') ?? null
    document.body.classList.add('dialog-open')
    await nextTick()
    focusOverlay()
  } else {
    document.body.classList.remove('dialog-open')
    await nextTick()
    const restore = opener?.isConnected && opener.getClientRects().length ? opener : openerFallback
    const target = restore?.isConnected ? restore : document.querySelector<HTMLElement>(window.matchMedia('(max-width:700px)').matches ? '.menu-toggle' : '.today-nav')
    target?.focus({ preventScroll: true })
  }
})
function containTab(event: KeyboardEvent) {
  const controls = Array.from(overlay.value?.querySelectorAll<HTMLElement>('button:not(:disabled), input:not(:disabled), select:not(:disabled), textarea:not(:disabled), a[href], summary') ?? [])
    .filter(control => control.getClientRects().length > 0 && control.tabIndex >= 0)
  const first = controls.at(0)
  const last = controls.at(-1)
  const focused = document.activeElement
  if (!controls.some(control => control === focused) || (event.shiftKey ? focused === first : focused === last)) {
    event.preventDefault()
    const boundary = event.shiftKey ? last : first
    boundary?.focus()
  }
}
let statusTimer: ReturnType<typeof setInterval>
let generationTimer: ReturnType<typeof setInterval>
onMounted(() => {
  void initializeSession()
  void checkConnection()
  window.addEventListener('hashchange', followTrayLink)
  statusTimer = setInterval(checkConnection, 10000)
  generationTimer = setInterval(pollGenerations, 1600)
})
onUnmounted(() => {
  document.body.classList.remove('dialog-open')
  clearInterval(statusTimer)
  clearInterval(generationTimer)
  window.removeEventListener('hashchange', followTrayLink)
})
</script>

<template>
  <main v-if="!sessionReady" class="session-status">
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-else role="status">正在连接工作台…</p>
    <button v-if="error" class="secondary" @click="initializeSession">重试</button>
    <button class="text-button" @click="trial">免登录体验 Vue 练习 →</button>
  </main>
  <SignIn v-else-if="login" v-model="password" :busy="busy" :error="error" @submit="run(signIn)" />

  <StudyRoom v-else-if="currentLesson" :key="currentLesson.id" :task="currentLesson" :api="api"
    @back="studying = ''" @practice="practice(currentLesson)" />
  <div v-else class="shell" @click="closeMenus" @keydown.esc="escapeShell">
    <aside class="sidebar" :class="{expanded: navOpen}" @click.capture="onNavClick" :inert="overlayOpen" @keydown.esc="navOpen = false">
      <Mark/>
      <button class="menu-toggle secondary" :aria-expanded="navOpen" @click="navOpen = !navOpen">{{ navOpen ? '收起菜单' : '菜单' }}</button>
      <nav aria-label="学习导航">
        <button class="nav-item" :class="{ selected: page === 'home' }" @click="page = 'home'"><svg viewBox="0 0 24 24"><path d="M3 10 12 3l9 7v11h-7v-7h-4v7H3Z"/></svg>工作台</button>
        <button class="nav-item" :class="{ selected: page === 'library' }" @click="page = 'library'"><svg viewBox="0 0 24 24"><path d="M3 4h4q5 0 5 3 0-3 5-3h4v15h-4q-5 0-5 2 0-2-5-2H3ZM12 7v14"/></svg>学习资料</button>
        <button class="nav-item today-nav" :class="{ selected: page === 'today' }" @click="page = 'today'; filter = 'open'"><svg viewBox="0 0 24 24"><path d="M3 6h18v15H3ZM7 3v5m10-5v5M3 11h18"/></svg>学习安排</button>
        <div class="nav-heading nav-heading-row">
          <span>学习目标</span>
          <div class="add-wrap" @click.stop>
            <button class="add-plan-button" aria-label="添加" :aria-expanded="menuOpen" @click="goalActions = ''; menuOpen = !menuOpen">＋</button>
            <div v-if="menuOpen" class="add-menu">
              <button @click="startEditor('new')">添加学习目标</button>
              <button :disabled="!activeGoals.length" @click="startEditor('supplement')">调整已有计划</button>
              <button @click="menuOpen = false; quickOpen = true">添加想做的事</button>
            </div>
          </div>
        </div>
        <button v-for="job in draftJobs" :key="job.subjectId" class="draft-nav" :disabled="busy" @click="run(() => openGeneration(job))">
          <span v-if="activeGeneration(job)" class="draft-spinner" aria-hidden="true"></span>
          <span><strong>{{ job.label || '新学习计划' }}</strong><small role="status">{{ generationLabel(job) }}</small></span>
        </button>
        <div v-for="goal in activeGoals" :key="goal.id" class="plan-entry">
          <button class="nav-item plan-link" :class="{ selected: page === 'plan' && activeGoal === goal.id }" :title="goal.title" :disabled="busy" @click="run(() => openPlan(goal.id))"><span class="plan-dot" aria-hidden="true"></span><span class="truncate">{{ goal.title }}</span></button>
          <button class="nav-item plan-actions" :aria-label="'更多操作：' + goal.title" :aria-expanded="goalActions === goal.id"
            :aria-controls="'plan-actions-' + goal.id" :disabled="busy" @click.stop="menuOpen = false; goalActions = goalActions === goal.id ? '' : goal.id"><span aria-hidden="true">•••</span></button>
          <ul v-show="goalActions === goal.id" :id="'plan-actions-' + goal.id" class="plan-action-list">
            <li><button class="nav-item" :disabled="busy" @click.stop="requestRemoval({ mode: 'deletePlan', goal }); goalActions = ''">删除计划</button></li>
          </ul>
        </div>
        <p v-if="!draftJobs.length && !activeGoals.length" class="muted nav-empty">暂无计划</p>
      </nav>
      <div class="person">
        <button class="nav-item" @click="trial"><svg viewBox="0 0 24 24"><path d="M5 4v16l15-8Z"/></svg>体验课</button>
        <button class="nav-item profile-trigger" :class="{ selected: page === 'profile' || page === 'membership' }" :disabled="busy" @click="page = 'profile'"><svg viewBox="0 0 24 24"><circle cx="12" cy="8" r="4"/><path d="M4 21a8 7 0 0 1 16 0"/></svg>个人中心 <span class="profile-chevron" aria-hidden="true">›</span></button>
      </div>
    </aside>

    <main class="workspace" :inert="overlayOpen">
      <div class="workspace-toolbar">
        <span>{{ pages[page] }}</span>
        <button class="agent-link" type="button" :disabled="busy" @click="showConnection">
          <span class="connection-dot" :data-state="connection" aria-hidden="true"></span><span role="status">{{ connectionLabels[connection] }}</span>
        </button>
      </div>
      <header v-if="page !== 'home'" class="workspace-head">
        <div>
          <h1>{{ page === 'plan' ? selected?.title : pages[page] }}</h1>
          <p v-if="page === 'today'" class="muted today-detail">{{ displayDate }} · {{ onDate.length - completed }} 项待办，已完成 {{ completed }} 项</p>
          <p v-else-if="page === 'profile'" class="muted today-detail">管理计划与完成记录</p>
        </div>
        <DateField v-if="page === 'today'" :model-value="day" label="执行日" :disabled="busy" @update:model-value="day = $event; run(refresh)" />
        <button v-else-if="page === 'plan'" class="secondary" @click="startEditor('supplement')">调整计划</button>
        <div v-else-if="page === 'archive'" class="row">
          <div>完成月份 <DateField :model-value="archiveMonth" mode="month" label="完成月份" :disabled="busy" @update:model-value="archiveMonth = $event; run(openArchive)" /></div>
          <label>计划 <select v-model="archivePlan" aria-label="筛选计划"><option value="">全部</option><option value="independent">独立任务</option><option v-for="goal in activeGoals" :key="goal.id" :value="goal.id">{{ goal.title }}</option></select></label>
        </div>
      </header>
      <p v-if="error && !overlayOpen" class="notice error" role="alert">{{ error }}</p>
      <p v-if="message && !editor && !active" class="notice" role="status">{{ message }}</p>
      <CoachHome v-model:chosen="activeGoal" v-if="page === 'home'" v-model="goalIdea" :goals="activeGoals" :steps="learning" :drafts="draftJobs" :busy="busy"
        @open="step => step.done && !reviewLabel(step) ? practice(step) : study(step)" @plan="id => run(() => openPlan(id))" @create="startEditor('new')"
        @resume="run(() => openGeneration(draftJobs[0]))" @trial="trial" @schedule="page = 'today'; filter = 'open'" />
      <section v-if="page === 'membership'" class="stack membership">
        <div class="learning-hero"><h2>为持续学习增加 AI 额度</h2><p>会员方案筹备中，价格、额度与续订规则待定。</p></div>
        <div class="route-options"><article class="panel"><h2>当前工作台</h2><p>比较路线、准备资料、开展本地实践与评估成果。</p></article>
        <article class="panel"><h2>会员方案 · 筹备中</h2><p>计划提供更多资料生成与成果评估额度。</p></article></div>
        <button class="secondary" @click="page = 'profile'">返回个人中心</button>
      </section>
      <nav v-if="page === 'plan'" class="learning-tabs" aria-label="目标内容">
        <button v-for="tab in sections" :key="tab" :aria-pressed="section === tab" @click="section = tab; stopSelection()">{{ tab }}</button>
      </nav>
      <section v-if="page === 'library' || (page === 'plan' && section === '资料')" class="panel stack">
        <div class="row">
          <label v-if="page === 'library'">学习目标<select v-model="libraryGoal"><option value="">全部目标</option><option value="independent">独立事项</option><option v-for="goal in activeGoals" :key="goal.id" :value="goal.id">{{ goal.title }}</option></select></label>
          <label>资料类型<select v-model="materialType"><option value="">全部类型</option><option v-for="type in ['参考资料','学习讲解','练习说明','练习项目','练习单']" :key="type">{{ type }}</option></select></label>
        </div>
        <div v-if="readingStep" class="library-layout">
          <div class="stack"><button v-for="step in resources" :key="step.id" class="learning-row" :aria-pressed="readingStep.id === step.id" @click="readingId = step.id"><strong>{{ step.title }}</strong><br>{{ planLabel(step.goalId) }} · {{ step.materials.join(' / ') }}</button></div>
          <article class="stack">
            <h2>{{ readingStep.title }}</h2>
            <button class="secondary" :disabled="busy" @click="run(() => selectTask(readingStep!))">打开学习步骤 · 生成、下载或同步到 Agent</button>
            <p v-if="readingError" role="alert">{{ readingError }}</p>
            <p v-else-if="!reading" role="status">正在读取资料…</p>
            <template v-else>
              <template v-if="!materialType || materialType === '参考资料'">
                <a v-for="url in new Set([...(readingStep.links || []), ...(reading.materials?.reference ? [reading.materials.reference] : [])])" :key="url" :href="url" target="_blank" rel="noopener noreferrer">{{ reading.materials?.webSources?.find(source => source.url === url)?.title || url }} ↗</a>
              </template>
              <StudyText v-if="reading.materials?.template && (!materialType || materialType === '练习说明')" :text="reading.materials.template" />
              <template v-for="bundle in reading.resources" :key="bundle.id">
                <section v-if="!materialType || materialType === (bundle.kind === 'scaffold' ? '练习项目' : '学习讲解')">
                  <h3>{{ bundle.kind === 'scaffold' ? '练习项目' : '学习讲解' }} · AI 生成</h3><p>{{ bundle.summary }}</p>
                  <details v-for="file in bundle.files" :key="file.path" :open="bundle.files.length === 1"><summary>{{ file.path }}</summary><StudyText :text="file.content" :path="file.path" /></details>
                </section>
              </template>
              <section v-if="reading.exercises && (!materialType || materialType === '练习单')"><h3>{{ reading.exercises.title }}</h3>
                <ol><li v-for="(problem,index) in reading.exercises.problems" :key="index">{{ problem.question }}<details><summary>查看解析</summary>{{ problem.solution }}</details></li></ol>
              </section>
            </template>
          </article>
        </div>
        <p v-if="!resources.length">暂无匹配资料。打开学习步骤即可生成讲解、练习单或项目。</p>
      </section>
      <section v-if="page === 'plan' && section === '成果'" class="panel stack">
        <h2>成果与反馈</h2>
        <p v-if="!outcomes.length">提交并保存学习证据后，可在这里回顾记录与评估。</p>
        <button v-for="{step, entry} in outcomes" :key="entry.id" class="learning-row" :disabled="busy" @click="run(() => selectTask(step))">
          <strong>{{ step.title }}</strong> · {{ entry.date }}<br>{{ entry.assessment?.reason || entry.notes.slice(0,120) }}
          <span v-if="entry.assessment?.next"><br>下一步 · {{ entry.assessment.next }}</span>
        </button>
      </section>
      <section v-if="page === 'profile'" class="profile-management" aria-labelledby="profile-management-title">
        <h2 id="profile-management-title">账户与学习记录</h2>
        <div class="panel profile-rows">
          <div class="profile-row"><div><h3>桌面 Agent</h3><p class="muted">保存练习项目、打开目录、确认回传成果摘录。</p></div><button class="secondary" @click="showConnection">{{ connectionLabels[connection] }}</button></div>
          <div class="profile-row"><h3>我的方案</h3><button class="secondary" @click="page = 'membership'">查看会员方案</button></div>
        </div>
        <div class="panel profile-rows">
          <div class="profile-row"><div><h3>撤销最近移除</h3><p class="muted">恢复最近一次符合条件的移除操作</p></div><button class="secondary" :disabled="busy || !canUndo" @click="run(undoRemoval)">撤销</button></div>
          <div class="profile-row"><div><h3>完成归档</h3><p class="muted">查看已完成的任务</p></div><button class="secondary" :disabled="busy" @click="run(openArchive)">查看</button></div>
          <div class="profile-row"><div><h3>重置计划</h3><p class="muted">查看受影响的计划及待办</p></div><button class="outline-danger" :disabled="busy || !activeGoals.length" @click="requestReset('resetPlans')">重置计划</button></div>
        </div>
        <div class="row profile-account"><button class="text-button" :disabled="busy" @click="preferencesOpen = true">设置</button><button class="text-button" :disabled="busy" @click="run(logout)">退出登录</button></div>
      </section>
      <template v-else-if="page === 'today' || page === 'archive' || (page === 'plan' && (section === '路线' || section === '实践'))">
      <section v-if="page === 'today'" class="summary" aria-label="当天任务统计">
        <div class="summary-left">
          <div class="metrics">
            <button :class="{ metricActive: filter === 'all' }" @click="filter = 'all'"><span>当天任务</span><strong>{{ onDate.length }}</strong></button>
            <button :class="{ metricActive: filter === 'done' }" @click="filter = 'done'"><span>已完成</span><strong>{{ completed }}</strong></button>
            <button :class="{ metricActive: filter === 'blocked' }" @click="filter = 'blocked'"><span>受阻</span><strong>{{ blockers }}</strong></button>
          </div>
          <div class="progress"><progress :value="percentage" max="100" aria-label="完成进度"></progress><b>{{ percentage }}%</b></div>
        </div>
      </section>
      <section v-else-if="page === 'plan' && selected && section === '路线'" class="panel overview">
        <p class="muted">截止 {{ selected.deadline }} · 每日预算 {{ selected.minutes }} 分钟</p>
        <p><strong>{{ selected.outcome }}</strong></p>
        <p v-if="selected.route">{{ selected.route }}</p>
        <p v-if="selected.source" class="lines">资料依据 · {{ selected.source.name }}<br>{{ selected.source.basis }}</p>
        <ul v-if="selected.supplements?.length"><li v-for="(item, index) in selected.supplements" :key="index">{{ item }}</li></ul>
        <button class="secondary" :disabled="busy" @click="run(() => closeDay())">查看日结</button>
        <section v-if="review" class="resource">
          <h3>日结</h3>
          <p>剩余 {{ review.remaining }} 分钟，后续可用 {{ review.budget }} 分钟<span v-if="review.deficit">，缺口 {{ review.deficit }} 分钟</span>。</p>
          <p v-if="review.advice" class="lines">{{ review.advice }}</p>
          <template v-if="review.changes?.length">
            <ul><li v-for="(edit, index) in review.changes" :key="index">
              {{ edit.id ? (edit.withdrawn ? '移除 ' : '改期 ') + review.titles?.[edit.id] : '新增 ' + edit.title }}<template v-if="edit.date"> · {{ edit.date }}</template>
            </li></ul>
            <button class="primary" :disabled="busy" @click="run(async () => { await applyReview() })">应用建议变更</button>
          </template>
          <label v-for="item in review.backlog" :key="item.id">调整「{{ item.title }}」<DateField :model-value="reschedule[item.id] || day" label="新安排日期" @update:model-value="reschedule[item.id] = $event" /></label>
          <label>目标截止日<DateField v-model="revisedDeadline" label="目标截止日" /></label>
          <div class="row"><button class="secondary" :disabled="busy" @click="run(() => closeDay(true, true))">请求建议</button><button class="primary" :disabled="busy" @click="run(() => finishDay(true))">确认调整</button><button class="secondary" :disabled="busy" @click="run(() => finishDay(false))">保留安排</button></div>
        </section>
      </section>

      <section v-if="nextTask" class="next-task" aria-labelledby="next-task-title">
        <div>
          <p class="eyebrow">下一步 · {{ planLabel(nextTask.goalId) }}<template v-if="nextTask.minutes"> · {{ nextTask.minutes }} 分钟</template></p>
          <h2 id="next-task-title">{{ nextTask.title }}</h2>
          <p v-if="nextTask.firstStep || nextTask.standard">{{ nextTask.firstStep || nextTask.standard }}</p>
          <small v-if="nextTask.materialCount" class="muted">{{ nextTask.materialCount }} 份资料</small>
        </div>
        <div class="row">
          <button class="primary" :disabled="busy" @click="run(() => selectTask(nextTask!))">开始学习 <span aria-hidden="true">→</span></button>
        </div>
        <div class="task-menu" @pointerenter="$event.pointerType === 'mouse' && (hoveredTaskAction = nextTask.id)" @pointerleave="hoveredTaskAction = ''" @click.stop>
          <button type="button" class="task-menu-trigger" :disabled="busy" :aria-expanded="[taskActions, hoveredTaskAction].includes(nextTask.id)"
            :aria-controls="'task-actions-' + nextTask.id" :aria-label="'更多操作：' + nextTask.title" @click="taskActions = taskActions === nextTask.id ? '' : nextTask.id">···</button>
          <div v-show="[taskActions, hoveredTaskAction].includes(nextTask.id)" :id="'task-actions-' + nextTask.id" class="task-menu-options">
            <button type="button" :disabled="busy" @click="choosePostponement(nextTask)">编辑任务</button>
            <button type="button" :disabled="busy" @click="closeMenus(); run(() => removeRecords('cancel', [nextTask!.id]))">取消任务</button>
          </div>
        </div>
      </section>

      <div v-if="visibleTasks.length || !nextTask" class="list-head">
        <div><h2>{{ page === 'plan' ? (section === '实践' ? '实践与练习' : '近期学习步骤') : page === 'archive' ? '已完成任务' : { open: '待完成任务', all: '所有任务', done: '已完成任务', blocked: '受阻任务' }[filter] }}</h2><p v-if="page === 'today' && pendingDescription && ['open', 'all'].includes(filter)" class="muted">另含 {{ pendingDescription }} 项逾期任务</p></div>
        <div v-if="visibleTasks.length" class="row">
          <template v-if="selecting">
            <button class="text-button" :disabled="busy" @click="checkedTasks = visibleTasks.map(task => task.id)">全选当前列表</button>
            <button class="secondary" :disabled="busy || !checkedTasks.length" @click="requestRemoval({ mode: 'delete' })">删除所选（{{ checkedTasks.length }}）</button>
            <button class="text-button" :disabled="busy" @click="stopSelection">完成选择</button>
          </template>
          <button v-else class="text-button" :disabled="busy" @click="selecting = true">批量管理</button>
        </div>
        <button v-if="page === 'today' && filter !== 'open'" class="text-button" @click="filter = 'open'">返回待完成</button>
      </div>
      <div v-if="listedTasks.length" class="task-groups">
        <section v-for="group in taskGroups" :key="group.label" class="task-group" :aria-label="group.label || '任务列表'">
          <h3 v-if="group.label" class="muted">{{ group.label }}</h3>
          <div class="task-grid">
        <article v-for="task in group.tasks" :key="task.id" class="task-card">
          <h3>{{ task.title }}</h3>
          <div class="task-meta"><span class="task-plan">{{ planLabel(task.goalId) }}<template v-if="task.minutes"> · {{ task.minutes }} 分钟</template></span><span v-if="task.done || task.outcome === 'blocked' || (task.date && task.date < day)" class="status" :class="{ done: task.done, blocked: task.outcome === 'blocked' }">{{ stateLabel(task) }}</span></div>
          <label v-if="selecting" class="row"><input v-model="checkedTasks" type="checkbox" :value="task.id">选择「{{ task.title }}」</label>
          <div v-else-if="!task.done" class="task-menu" @pointerenter="$event.pointerType === 'mouse' && (hoveredTaskAction = task.id)" @pointerleave="hoveredTaskAction = ''" @click.stop>
            <button type="button" class="task-menu-trigger" :disabled="busy" :aria-expanded="[taskActions, hoveredTaskAction].includes(task.id)"
              :aria-controls="'task-actions-' + task.id" :aria-label="'更多操作：' + task.title" @click="taskActions = taskActions === task.id ? '' : task.id">···</button>
            <div v-show="[taskActions, hoveredTaskAction].includes(task.id)" :id="'task-actions-' + task.id" class="task-menu-options">
              <button type="button" :disabled="busy" @click="choosePostponement(task)">编辑任务</button>
              <button type="button" :disabled="busy" @click="closeMenus(); run(() => removeRecords('cancel', [task.id]))">取消任务</button>
            </div>
          </div>
          <p v-if="task.firstStep || task.standard" class="criterion">{{ task.firstStep || task.standard }}</p>
          <div class="task-bottom"><span><template v-if="task.materialCount">{{ task.materialCount }} 份资料</template><template v-if="page === 'archive' && task.completedOn">{{ task.materialCount ? ' · ' : '' }}完成于 {{ task.completedOn }}</template><template v-else-if="task.date && (page === 'plan' || task.date !== day)">{{ task.materialCount ? ' · ' : '' }}{{ task.date }}</template></span><button class="start" :disabled="busy" @click="run(() => selectTask(task))">{{ task.done ? '查看记录' : task.outcome === 'blocked' ? '查看受阻' : '开始学习' }} <span aria-hidden="true">→</span></button></div>
        </article>
          </div>
        </section>
      </div>
      <div v-else-if="!nextTask" class="empty"><strong>{{ page === 'today' && filter === 'open' ? '没有待完成的任务' : '当前没有任务' }}</strong><button v-if="!goals.length" class="secondary" @click="startEditor('new')">添加学习目标</button></div>
      <section v-if="page === 'today' && filter === 'open' && !selecting && todayCompleted.length" class="completed-today">
        <h2>已完成</h2>
        <button v-for="task in todayCompleted" :key="task.id" type="button" class="completed-task" :disabled="busy" @click="run(() => selectTask(task))"><span aria-hidden="true">✓</span>{{ task.title }}</button>
      </section>
      </template>
    </main>

    <div v-if="overlayOpen" ref="overlay" class="scrim" @click.self="dismissOverlay" @keydown.tab="containTab">
      <section v-if="connectOpen" class="sheet connection-sheet" role="dialog" aria-modal="true" aria-labelledby="connection-title">
        <div class="sheet-head"><h2 id="connection-title">连接工作台</h2><button class="close" aria-label="关闭" :disabled="busy" @click="closeConnection">×</button></div>
        <p class="muted">{{ connection === 'offline' ? '请启动 Pathless Agent，再连接当前工作台。' : '连接后，在桌面确认将任务资料保存到本地目录。' }}</p>
        <p v-if="error" class="notice error" role="alert">{{ error }}</p><p v-if="message" class="notice" role="status">{{ message }}</p>
        <button class="primary" :disabled="busy" @click="run(handleConnection)">{{ connection === 'paired' ? '完成' : '连接本地 Agent' }}</button>
      </section>
      <PlanEditor v-else-if="editor" :key="resumedDraft?.id || editor" :mode="editor" :goals="activeGoals" :current-id="activeGoal" :today="today"
        :initial-idea="editor === 'new' ? goalIdea : ''" :resume="resumedDraft" :enqueue="enqueueGeneration" :command="generationCommand" :adjust="getAdjustment" :apply-adjustment="applyAdjustment"
        :confirm="applyProposal" @close="editor = undefined; resumedDraft = undefined" @busy="busy = $event" />
      <TaskDetail v-else-if="active" @lesson="study(active)" :key="active.id" v-model:confirmed="selfConfirmed"
        :task="active" :name="activeName" :busy="busy" :error="error" :message="message" :pack="pack"
        :feedback="learning.find(s => s.id === active?.id)?.feedback" :assessment="assessment" :history="history" :elapsed="elapsed" :form="result" :worksheet="worksheet" :agent-action="agentAction"
        :bundles="bundles" :jobs="activeResources" :material-requests="activeMaterialRequests" :supplement="supplement" :sync-state="syncState" :sync-message="syncMessage" :sync-conflict="syncConflict"
        @close="active = undefined" @assess="run(evaluateTask)" @invalidate="assessment = undefined; selfConfirmed = false"
        @save="run(saveActivity)" @prepare="run(() => prepare({ taskId: active?.id }))" @start="run(() => startTask('ready'))"
        @evidence="run(importEvidence)" @launch="run(launchPractice)" @local="run(openDesktopTask)"
        @generate="generateMaterial" @command="commandForTask"
        @supplement="request => run(() => supplementTask(request))" @apply-supplement="id => run(() => applySupplement(id))"
        @sync="syncMaterials()" @alternate="syncMaterials(true)"
        @reopen="run(reopenTask)" />
      <section v-else-if="quickOpen" class="sheet" role="dialog" aria-modal="true" aria-labelledby="quick-title">
        <div class="sheet-head"><h2 id="quick-title">添加想做的事</h2><button class="close" aria-label="关闭" :disabled="busy" @click="dismissOverlay">×</button></div>
        <p v-if="error" class="notice error" role="alert">{{ error }}</p>
        <form class="stack" @submit.prevent="run(addQuick)">
          <label>想做的事<input v-model.trim="quick" required></label>
          <div>安排日期 <DateField v-model="quickDate" label="安排日期" /></div>
          <label>待办链接<textarea v-model="quickLinks" rows="2" placeholder="每行一个 HTTP 或 HTTPS 链接"></textarea></label>
          <button class="primary" :disabled="busy">添加</button>
        </form>
      </section>
      <section v-else-if="postponeTask" class="sheet" role="dialog" aria-modal="true" aria-labelledby="postpone-title">
        <div class="sheet-head"><h2 id="postpone-title">编辑任务</h2><button class="close" aria-label="关闭" :disabled="busy" @click="dismissOverlay">×</button></div>
        <p class="muted">{{ postponeTask.title }}</p>
        <p v-if="error" class="notice error" role="alert">{{ error }}</p>
        <form class="row" @submit.prevent="run(postpone)">
          <DateField v-model="postponeDate" label="安排日期" />
          <button class="primary" :disabled="busy || postponeDate === postponeTask.date">保存日期</button>
        </form>
      </section>
      <section v-else-if="removing" class="sheet" role="dialog" aria-modal="true" aria-labelledby="remove-title">
        <div class="sheet-head"><h2 id="remove-title">{{ removalLabels[removing.mode].title }}</h2><button class="close" aria-label="关闭" :disabled="busy" @click="dismissOverlay">×</button></div>
        <p v-if="removing.mode === 'deletePlan'">将移除「{{ removing.goal.title }}」和该计划下的全部待办，包括已完成任务。</p>
        <template v-else-if="removing.mode === 'resetPlans' || removing.mode === 'reset'">
          <p v-if="resetImpact">将移除 {{ resetImpact.goals }} 个计划及 {{ resetImpact.tasks }} 项待办，包括已完成任务。{{ removing.mode === 'resetPlans' ? '独立待办会保留。' : '这也包括独立待办。' }}</p>
          <p v-else-if="!error" role="status">正在读取影响范围…</p>
        </template>
        <p v-else>将移除所选的 {{ checkedTasks.length }} 项。关联计划的剩余安排会随之更新。</p>
        <p>操作保留行动历史和本地文件。可撤销最近一次移除。</p>
        <p v-if="error" class="notice error" role="alert">{{ error }}</p>
        <div class="row">
          <button class="secondary" :disabled="busy" @click="dismissOverlay">返回</button>
          <button v-if="error && !resetImpact && (removing.mode === 'reset' || removing.mode === 'resetPlans')" class="secondary" :disabled="busy" @click="requestReset(removing.mode)">重试读取范围</button>
          <button v-else class="danger" :disabled="busy || (!resetImpact && (removing.mode === 'reset' || removing.mode === 'resetPlans'))" @click="run(confirmRemoval)">{{ removalLabels[removing.mode].confirm }}</button>
        </div>
      </section>
      <section v-else class="sheet" role="dialog" aria-modal="true" aria-labelledby="preferences-title">
        <div class="sheet-head"><h2 id="preferences-title">设置</h2><button class="close" aria-label="关闭" :disabled="busy" @click="dismissOverlay">×</button></div>
        <p>外观跟随系统的浅色或深色模式。</p>
        <button class="secondary" :disabled="busy" @click="requestReset('resetPlans')">重置计划</button>
        <button class="secondary" :disabled="busy" @click="requestReset('reset')">重置工作台（含独立待办）</button>
        <button class="secondary agent-link" :disabled="busy" @click="run(connectAgent)">{{ connectionLabels[connection] }}</button>
        <p v-if="error" class="notice error" role="alert">{{ error }}</p>
        <p v-if="message" class="notice" role="status">{{ message }}</p>
      </section>
    </div>
  </div>
</template>
