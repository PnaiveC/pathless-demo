<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'

import DateField from './components/DateField.vue'
import SignIn from './components/SignIn.vue'
import PlanEditor from './components/PlanEditor.vue'
import TaskDetail from './components/TaskDetail.vue'
import { agentState, clearPairing, localRequest, pairAgent, type AgentState, type LocalMaterial } from './agentClient'
import { downloadMaterial } from './materialFiles'
import { dateAfter, splitLinks, todayInShanghai } from './dates'
import type { Activity, Adjustment, Assessment, Goal, Pack, Proposal, ResultForm, Review, RouteChoice, Selection, Task, Worksheet } from './types'
const today = todayInShanghai()
const goals = ref<Goal[]>([])
const activeGoals = computed(() => goals.value.filter(goal => !goal.archived))
const tasks = ref<Task[]>([])
const activeGoal = ref('')
const selected = computed(() => goals.value.find(goal => goal.id === activeGoal.value))
const day = ref(today)
const page = ref<'today' | 'plan' | 'archive'>('today')
const planTasks = ref<Task[]>([])
const archivedTasks = ref<Task[]>([])
const archiveMonth = ref(today.slice(0, 7))
const archivePlan = ref('')
const connection = ref<AgentState>('offline')
const connectionLabels = { offline: 'Agent 未运行', available: 'Agent 待连接', paired: 'Agent 已连接' }
const agentAction = ref<'open' | 'worksheet' | 'link'>()
const filter = ref<'open' | 'all' | 'done' | 'blocked'>('open')
const menuOpen = ref(false)
const personOpen = ref(false)
const goalActions = ref('')
const editor = ref<'new' | 'supplement'>()
const quickOpen = ref(false)
const preferencesOpen = ref(false)
const postponeTask = ref<Task>()
const postponeDate = ref(today)
type Removal = { mode: 'delete' | 'reset' | 'resetPlans' } | { mode: 'deletePlan'; goal: Goal }
const removing = ref<Removal & { key: string }>()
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
const overlayOpen = computed(() => Boolean(editor.value || active.value || quickOpen.value || preferencesOpen.value || postponeTask.value || removing.value))
const assessment = ref<Assessment>()
const assessedEvidence = ref('')
const selfConfirmed = ref(false)
const onDate = computed(() => tasks.value.filter(task => task.date === day.value))
const completed = computed(() => onDate.value.filter(task => task.done).length)
const blockers = computed(() => onDate.value.filter(task => !task.done && task.outcome === 'blocked').length)
const percentage = computed(() => onDate.value.length ? Math.round(100 * completed.value / onDate.value.length) : 0)
const displayDate = computed(() => new Intl.DateTimeFormat('zh-CN', { weekday: 'long', month: 'long', day: 'numeric', timeZone: 'Asia/Shanghai' }).format(new Date(day.value + 'T12:00:00+08:00')))
const visibleTasks = computed(() => {
  if (page.value === 'archive') {
    return archivedTasks.value.filter(task => !archivePlan.value ||
      (archivePlan.value === 'independent' ? !task.goalId : task.goalId === archivePlan.value))
  }
  const list = page.value === 'plan' ? planTasks.value : tasks.value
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
  postponeDate.value = dateAfter(task.date && task.date > today ? task.date : today, 1)
}

async function postpone() {
  const task = postponeTask.value
  if (!task) return
  const goal = goals.value.find(item => item.id === task.goalId)
  await api('/tasks/' + task.id, { date: postponeDate.value, baseRevision: goal?.revision }, 'PATCH')
  postponeTask.value = undefined
  await refresh()
  message.value = '已推迟到 ' + postponeDate.value
}

async function removeRecords(mode: 'cancel' | Removal['mode'], taskIds: string[] = [], goalId?: string, key?: string) {
  const change = await api<{ tasks: number; goals: number }>('/workspace/remove',
    { mode, taskIds, goalId, confirmed: mode !== 'cancel' }, 'POST', key)
  removing.value = undefined
  preferencesOpen.value = false
  stopSelection()
  if (mode === 'reset' || mode === 'resetPlans' || (page.value === 'plan' && goalId === activeGoal.value)) {
    page.value = 'today'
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
  editor.value = mode
  menuOpen.value = false
}

function getProposal(input: object) {
  return api<Proposal>('/plans/preview', input)
}

function suggestRoutes(input: object) {
  return api<{ choices: RouteChoice[] }>('/plans/routes', input)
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
  activeGoal.value = goal.id
  page.value = 'today'
  day.value = today
  filter.value = 'open'
  await refresh()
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
  active.value = undefined
  editor.value = undefined
  goals.value = []
  tasks.value = []
  planTasks.value = []
  activeGoal.value = ''
  page.value = 'today'
  personOpen.value = false
  login.value = true
}
async function openPlan(id: string) {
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
  assessment.value = await api<Assessment>('/tasks/' + active.value.id + '/assessment', { evidence, feeling: result.value.feeling })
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
const review = ref<Review>()
const revisedDeadline = ref('')
const reschedule = ref<Record<string, string>>({})

const result = ref<ResultForm>({ date: today, outcome: 'done', minutes: 15, notes: '', feeling: '' })
const activityKey = ref(crypto.randomUUID())
const newTaskDate = ref(today)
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
    try { await refresh(); rememberVisit() }
    catch (failure) {
      if ((failure as { status?: number }).status !== 401) throw failure
    }
    sessionReady.value = true
  })
}

async function signIn() {
  await api('/session', { password: password.value })
  rememberVisit()
  password.value = ''
  page.value = 'today'
  day.value = today
  filter.value = 'open'
  closeOverlays()
  closeMenus()
  login.value = false
  await refresh()
}

function rememberVisit() {
  try { localStorage.setItem('pathless-visited', 'yes') } catch { /* Storage can be disabled. */ }
}

async function refresh() {
  const [loadedGoals, loadedTasks, undo] = await Promise.all([
    api<Goal[]>('/goals'), api<Task[]>('/tasks?date=' + encodeURIComponent(day.value)), api<{ available: boolean }>('/workspace/undo'),
  ])
  canUndo.value = undo.available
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
  if (!activeGoal.value) activeGoal.value = activeGoals.value[0]?.id ?? ''
  await startRequestedTask()
}

async function startRequestedTask() {
  if (window.location.hash !== '#next-task') return
  window.history.replaceState(null, '', window.location.pathname + window.location.search)
  page.value = 'today'
  filter.value = 'open'
  const task = visibleTasks.value.find(item => item.date === today && item.outcome !== 'blocked')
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
  newTaskDate.value = task.date ?? day.value
  result.value.outcome = 'done'
  result.value.feeling = ''
  result.value.notes = ''
  result.value.date = today
  activityKey.value = crypto.randomUUID()
  pack.value = undefined
  worksheet.value = undefined
  const taskPath = '/tasks/' + task.id
  const [activities, materials, exercises] = await Promise.all([
    api<Activity[]>(taskPath + '/activities'),
    optionalMaterial<Pack>(taskPath + '/pack'),
    optionalMaterial<Worksheet>(taskPath + '/worksheet'),
  ])
  history.value = activities
  pack.value = materials
  worksheet.value = exercises
}

async function optionalMaterial<T>(path: string) {
  try { return await api<T>(path) }
  catch (e) { if ((e as { status?: number }).status !== 404) throw e }
}

async function moveTask() {
  if (!active.value) return
  const goal = goals.value.find(item => item.id === active.value?.goalId)
  const moved = await api<Task>('/tasks/' + active.value.id,
    { date: newTaskDate.value, baseRevision: goal?.revision }, 'PATCH')
  await selectTask(moved)
  await refresh()
  message.value = '已更新安排日期'
}

async function saveActivity() {
  const task = active.value
  if (!task || (result.value.outcome === 'done' && !selfConfirmed.value)) return
  await api('/tasks/' + task.id + '/activities', {
    ...result.value, notes: result.value.notes.trim(),
    assessmentId: assessment.value && assessedEvidence.value === result.value.notes.trim() ? assessment.value.id : '',
    minutes: result.value.outcome === 'notDone' ? 0 : result.value.minutes,
  }, 'POST', activityKey.value)
  await selectTask(await api<Task>('/tasks/' + task.id))
  await refresh()
  message.value = '已保存行动记录'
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

async function copyTemplate() {
  await navigator.clipboard.writeText(pack.value?.template ?? '')
  message.value = '已复制模板'
}

async function sendLink(url: string) {
  agentAction.value = 'link'
  message.value = '正在读取链接文件…'
  try { await saveLocal(await downloadMaterial(url)) }
  catch (failure) { message.value = ''; throw failure }
}

async function saveLocal(files: LocalMaterial[]) {
  await saveTaskMaterial('/task/save', { files })
}

async function generateWorksheet() {
  if (!active.value) return
  worksheet.value = await api<Worksheet>('/tasks/' + active.value.id + '/worksheet', {})
}

async function saveWorksheet() {
  agentAction.value = 'worksheet'
  if (worksheet.value) await saveTaskMaterial('/task/worksheet', { worksheet: worksheet.value })
}

async function saveTaskMaterial(route: string, material: object) {
  const task = active.value
  if (!task) return
  const reply = await sendToDesktop<{ status: string }>(route, { ...desktopTask(task), ...material },
    '请在桌面 Agent 预览材料并确认保存。首次使用需先确认连接。')
  message.value = reply.status === 'created' ? '已保存到任务目录' : '已取消保存'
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
  const materials = pack.value
  const name = materials?.templatePath ?? 'README.md'
  const data = materials?.template ?? [
    '# ' + task.title,
    materials?.firstStep ?? task.firstStep,
    materials?.exercise ?? task.exercise,
    task.standard ? '完成标准：' + task.standard : '',
  ].filter(Boolean).join('\n\n')
  try {
    const reply = await sendToDesktop<{ status: 'opened' | 'saved' | 'cancelled' }>('/task/start',
      { ...desktopTask(task), date: task.date ?? today, files: [{ name, encoding: 'text', data }] },
      '首次创建时，请在桌面确认练习材料。')
    message.value = { opened: '已打开练习目录。', saved: '材料已保存。未能打开目录，请重试。', cancelled: '已取消本地创建。' }[reply.status]
  } catch (failure) {
    if ((failure as { status?: number }).status === 404) throw new Error('打开练习目录需要 Pathless Agent 0.2.2 或更高版本。')
    throw failure
  }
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
  if (login.value || busy.value || window.location.hash !== '#next-task') return
  day.value = today
  void run(refresh)
}
function dismissOverlay() {
  if (busy.value) return
  closeOverlays()
}

function closeOverlays() {
  editor.value = undefined
  active.value = undefined
  quickOpen.value = false
  preferencesOpen.value = false
  postponeTask.value = undefined
  removing.value = undefined
}

function closeMenus() {
  menuOpen.value = false
  personOpen.value = false
  goalActions.value = ''
}

function escapeShell() {
  if (goalActions.value) {
    document.querySelector<HTMLElement>('.plan-actions[aria-expanded="true"]')?.focus()
  }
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
  removing.value = { ...request, key: crypto.randomUUID() }
}

async function requestReset(mode: 'reset' | 'resetPlans') {
  preferencesOpen.value = false
  requestRemoval({ mode })
  await nextTick()
  focusOverlay()
}

let opener: HTMLElement | null = null
let openerFallback: HTMLElement | null = null
watch(overlayOpen, async open => {
  if (open) {
    opener = document.activeElement instanceof HTMLElement ? document.activeElement : null
    openerFallback = opener?.closest('.add-menu') ? document.querySelector('.add-wrap > button') :
      opener?.closest('.profile-menu') ? document.querySelector('.profile-trigger') :
      opener?.closest('.plan-entry')?.querySelector('.plan-actions') ?? null
    document.body.classList.add('dialog-open')
    await nextTick()
    focusOverlay()
  } else {
    document.body.classList.remove('dialog-open')
    await nextTick()
    const restore = opener?.isConnected && opener.getClientRects().length ? opener : openerFallback
    const target = restore?.isConnected ? restore : document.querySelector<HTMLElement>('.today-nav')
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
onMounted(() => {
  void initializeSession()
  void checkConnection()
  window.addEventListener('hashchange', followTrayLink)
  statusTimer = setInterval(checkConnection, 10000)
})
onUnmounted(() => {
  document.body.classList.remove('dialog-open')
  clearInterval(statusTimer)
  window.removeEventListener('hashchange', followTrayLink)
})
</script>

<template>
  <main v-if="!sessionReady" class="session-status">
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-else role="status">正在连接工作台…</p>
    <button v-if="error" class="secondary" @click="initializeSession">重试</button>
  </main>
  <SignIn v-else-if="login" v-model="password" :busy="busy" :error="error" @submit="run(signIn)" />

  <div v-else class="shell" @click="closeMenus" @keydown.esc="escapeShell">
    <aside class="sidebar" :inert="overlayOpen">
      <div class="brand"><span class="brandmark">◈</span> Pathless</div>
      <div class="add-wrap" @click.stop>
        <button class="primary add" :aria-expanded="menuOpen" @click="personOpen = false; goalActions = ''; menuOpen = !menuOpen"><span aria-hidden="true">＋</span> 添加</button>
        <div v-if="menuOpen" class="add-menu">
          <button @click="startEditor('new')">新建计划</button>
          <button :disabled="!activeGoals.length" @click="startEditor('supplement')">调整已有计划</button>
          <button @click="menuOpen = false; quickOpen = true">添加想做的事</button>
        </div>
      </div>
      <nav aria-label="待办导航">
        <button class="nav-item today-nav" :class="{ selected: page === 'today' }" @click="page = 'today'; filter = 'open'"><span class="nav-icon" aria-hidden="true">◫</span>今日</button>
        <button class="nav-item" :class="{ selected: page === 'archive' }" :disabled="busy" @click="run(openArchive)">完成归档</button>
        <div class="nav-heading">已有计划</div>
        <div v-for="goal in activeGoals" :key="goal.id" class="plan-entry">
          <button class="nav-item plan-link" :class="{ selected: page === 'plan' && activeGoal === goal.id }" :title="goal.title" :disabled="busy" @click="run(() => openPlan(goal.id))"><span class="plan-dot" aria-hidden="true"></span><span class="truncate">{{ goal.title }}</span></button>
          <button class="nav-item plan-actions" :aria-label="'更多操作：' + goal.title" :aria-expanded="goalActions === goal.id"
            :aria-controls="'plan-actions-' + goal.id" :disabled="busy" @click.stop="menuOpen = false; personOpen = false; goalActions = goalActions === goal.id ? '' : goal.id"><span aria-hidden="true">•••</span></button>
          <ul v-show="goalActions === goal.id" :id="'plan-actions-' + goal.id" class="plan-action-list">
            <li><button class="nav-item" :disabled="busy" @click.stop="requestRemoval({ mode: 'deletePlan', goal }); goalActions = ''">删除计划</button></li>
          </ul>
        </div>
        <p v-if="!activeGoals.length" class="muted nav-empty">暂无计划</p>
      </nav>
      <div class="person" @click.stop>
        <button class="nav-item agent-link" :disabled="busy" @click="personOpen = false; run(connectAgent)">
          <span class="connection-dot" :data-state="connection" aria-hidden="true"></span><span role="status">{{ connectionLabels[connection] }}</span>
        </button>
        <button class="nav-item profile-trigger" aria-controls="profile-menu" :aria-expanded="personOpen" @click="menuOpen = false; goalActions = ''; personOpen = !personOpen"><span aria-hidden="true">◉</span>个人中心</button>
        <div id="profile-menu" v-show="personOpen" class="profile-menu">
          <button class="nav-item" @click="preferencesOpen = true; personOpen = false">设置 <span aria-hidden="true">›</span></button>
          <button class="nav-item" :disabled="busy" @click="run(logout)">退出登录</button>
        </div>
      </div>
    </aside>

    <main class="workspace" :inert="overlayOpen">
      <header class="workspace-head">
        <div><p v-if="page !== 'archive'" class="eyebrow">{{ page === 'today' ? displayDate : '计划明细' }}</p><h1>{{ page === 'today' ? '今日待办' : page === 'archive' ? '完成归档' : selected?.title }}</h1></div>
        <DateField v-if="page === 'today'" :model-value="day" label="执行日" :disabled="busy" @update:model-value="day = $event; run(refresh)" />
        <button v-else-if="page === 'plan'" class="secondary" @click="startEditor('supplement')">调整计划</button>
        <div v-else class="row">
          <label>完成月份 <input v-model="archiveMonth" type="month" :disabled="busy" @change="archiveMonth ||= today.slice(0, 7); run(openArchive)"></label>
          <label>计划 <select v-model="archivePlan" aria-label="筛选计划"><option value="">全部</option><option value="independent">独立任务</option><option v-for="goal in activeGoals" :key="goal.id" :value="goal.id">{{ goal.title }}</option></select></label>
        </div>
      </header>
      <p v-if="error && !editor && !active && !removing" class="notice error" role="alert">{{ error }}</p>
      <p v-if="message && !editor && !active" class="notice" role="status">{{ message }}</p>
      <button v-if="canUndo" class="text-button" :disabled="busy" @click="run(undoRemoval)">撤销最近移除</button>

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
      <section v-else-if="page === 'plan' && selected" class="panel overview">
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
        </div>
        <div class="row">
          <button class="primary" :disabled="busy" @click="run(() => selectTask(nextTask!))">开始任务 <span aria-hidden="true">→</span></button>
          <details><summary>更多操作</summary><div class="row">
            <button class="text-button" :disabled="busy" @click="choosePostponement(nextTask!)">推迟</button>
            <button class="text-button" :disabled="busy" @click="run(() => removeRecords('cancel', [nextTask!.id]))">取消任务</button>
          </div></details>
        </div>
      </section>

      <div v-if="visibleTasks.length || !nextTask" class="list-head">
        <div><h2>{{ page === 'plan' ? '计划任务' : page === 'archive' ? '已完成任务' : { open: '待完成任务', all: '所有任务', done: '已完成任务', blocked: '受阻任务' }[filter] }}</h2><p v-if="page === 'today' && pendingDescription && ['open', 'all'].includes(filter)" class="muted">另含 {{ pendingDescription }} 项逾期任务</p></div>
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
          <div class="task-meta"><span class="task-plan"><i></i>{{ planLabel(task.goalId) }}</span><span class="status" :class="{ ready: task.packReady && !task.done, done: task.done, blocked: task.outcome === 'blocked' }">{{ stateLabel(task) }}</span></div>
          <h3>{{ task.title }}</h3>
          <label v-if="selecting" class="row"><input v-model="checkedTasks" type="checkbox" :value="task.id">选择「{{ task.title }}」</label>
          <details v-else-if="!task.done"><summary>更多操作</summary><div class="row">
            <button class="text-button" :disabled="busy" @click="choosePostponement(task)">推迟</button>
            <button class="text-button" :disabled="busy" @click="run(() => removeRecords('cancel', [task.id]))">取消任务</button>
          </div></details>
          <p v-if="task.links?.length" class="card-links"><a :href="task.links[0]" :title="task.links[0]" target="_blank" rel="noopener noreferrer">打开链接 ↗</a><span v-if="task.links.length > 1">另有 {{ task.links.length - 1 }} 条</span></p>
          <p v-if="task.standard" class="criterion">{{ task.standard }}</p>
          <div class="task-bottom"><span><template v-if="task.minutes">{{ task.minutes }} 分钟</template><template v-if="page === 'archive' && task.completedOn"> · 完成于 {{ task.completedOn }}</template><template v-else-if="task.date && (page === 'plan' || task.date !== day)">{{ task.minutes ? ' · ' : '' }}{{ task.date }}</template></span><button class="start" :disabled="busy" @click="run(() => selectTask(task))">{{ task.done ? '查看记录' : task.outcome === 'blocked' ? '查看受阻' : '开始任务' }} <span aria-hidden="true">→</span></button></div>
        </article>
          </div>
        </section>
      </div>
      <div v-else-if="!nextTask" class="empty"><strong>{{ page === 'today' && filter === 'open' ? '没有待完成的任务' : '当前没有任务' }}</strong><button v-if="!goals.length" class="secondary" @click="startEditor('new')">新建计划</button></div>

    </main>

    <div v-if="overlayOpen" ref="overlay" class="scrim" @click.self="dismissOverlay" @keydown.tab="containTab">
      <PlanEditor v-if="editor" :mode="editor" :goals="activeGoals" :current-id="activeGoal" :today="today"
        :suggest-routes="suggestRoutes" :adjust="getAdjustment" :apply-adjustment="applyAdjustment"
        :preview="getProposal" :confirm="applyProposal" @close="editor = undefined" @busy="busy = $event" />
      <TaskDetail v-else-if="active" :key="active.id" v-model:moved-date="newTaskDate" v-model:confirmed="selfConfirmed"
        :task="active" :name="activeName" :busy="busy" :error="error" :message="message" :pack="pack"
        :assessment="assessment" :history="history" :elapsed="elapsed" :form="result" :worksheet="worksheet" :agent-action="agentAction"
        @close="active = undefined" @move="run(moveTask)" @assess="run(evaluateTask)" @invalidate="assessment = undefined; selfConfirmed = false"
        @save="run(saveActivity)" @prepare="run(() => prepare({ taskId: active?.id }))" @copy="run(copyTemplate)"
        @feedback="run(() => startTask($event))"
        @launch="run(launchPractice)" @local="run(openDesktopTask)"
        @download="run(() => sendLink($event))"
        @worksheet="run(generateWorksheet)" @save-worksheet="run(saveWorksheet)"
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
        <div class="sheet-head"><h2 id="postpone-title">推迟「{{ postponeTask.title }}」</h2><button class="close" aria-label="关闭" :disabled="busy" @click="dismissOverlay">×</button></div>
        <p v-if="error" class="notice error" role="alert">{{ error }}</p>
        <form class="row" @submit.prevent="run(postpone)">
          <DateField v-model="postponeDate" label="新日期" />
          <button class="primary" :disabled="busy || postponeDate <= (postponeTask.date && postponeTask.date > today ? postponeTask.date : today)">确认推迟</button>
        </form>
      </section>
      <section v-else-if="removing" class="sheet" role="dialog" aria-modal="true" aria-labelledby="remove-title">
        <div class="sheet-head"><h2 id="remove-title">{{ removalLabels[removing.mode].title }}</h2><button class="close" aria-label="关闭" :disabled="busy" @click="dismissOverlay">×</button></div>
        <p v-if="removing.mode === 'deletePlan'">将移除「{{ removing.goal.title }}」和该计划下的全部待办，包括已完成任务。</p>
        <p v-else-if="removing.mode === 'resetPlans'">当前所有计划及其待办将被移除。独立待办会保留。</p>
        <p v-else-if="removing.mode === 'reset'">所有计划及待办将从当前工作台移除，包括独立待办和已完成任务。</p>
        <p v-else>将移除所选的 {{ checkedTasks.length }} 项。关联计划的剩余安排会随之更新。</p>
        <p>操作保留行动历史和本地文件。可撤销最近一次移除。</p>
        <p v-if="error" class="notice error" role="alert">{{ error }}</p>
        <div class="row">
          <button class="secondary" :disabled="busy" @click="dismissOverlay">返回</button>
          <button class="danger" :disabled="busy" @click="run(confirmRemoval)">{{ removalLabels[removing.mode].confirm }}</button>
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

<style src="./workbench.css"></style>
