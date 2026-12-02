<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'

type Goal = { id: string; title: string; outcome: string; foundation: string; start: string; deadline: string; minutes: number; revision: number; archived?: boolean }
type Task = { id: string; title: string; goalId?: string; date?: string; originalDate?: string; completedOn?: string; originalMinutes?: number; minutes?: number; standard?: string; outcome?: string; kind?: string; done?: boolean; needsTemplate?: boolean; startFeedback?: string }
type Activity = { id: string; date: string; outcome: string; minutes: number; notes: string }
type Pack = { firstStep: string; exercise: string; standard: string; reference?: string; template?: string; templatePath?: string }
type DraftTask = Omit<Task, 'id'> & { id?: string; reason?: string; difficulty?: string }
type Draft = { baseRevision: number; tasks: DraftTask[]; overloads: { date: string; deficit: number }[] }
type Review = { backlog: Task[]; remaining: number; budget: number; deficit: number; blocked: boolean; advice?: string; overloads: { date: string; deficit: number }[] }

const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai' }).format(new Date())
const goals = ref<Goal[]>([])
const tasks = ref<Task[]>([])
const activeGoal = ref('')
const selected = computed(() => goals.value.find(goal => goal.id === activeGoal.value))
const day = ref(today)
const password = ref('')
const login = ref(false)
const busy = ref(false)
const error = ref('')
const message = ref('')
const goalForm = ref({ title: '', outcome: '', foundation: '', start: today, deadline: today, minutes: 45 })
const taskForm = ref({ title: '', date: today, minutes: 30, standard: '', kind: 'reading', needsTemplate: false })
const quick = ref('')
const active = ref<Task>()
const history = ref<Activity[]>([])
const pack = ref<Pack>()
const draft = ref<Draft>()
const review = ref<Review>()
const revisedDeadline = ref('')
const reschedule = ref<Record<string, string>>({})
const outcomeLabels: Record<string, string> = { done: '完成', partial: '部分完成', blocked: '受阻', notDone: '未做', practice: '复习' }
const result = ref({ date: today, outcome: 'done', minutes: 15, remaining: 15, notes: '', feeling: '' })
const activityKey = ref(crypto.randomUUID())
const newTaskDate = ref(today)
const elapsed = computed(() => history.value.filter(item => item.outcome !== 'practice').reduce((sum, item) => sum + item.minutes, 0))
const agentUrl = 'http://127.0.0.1:17831'
let agentToken = ''

async function api<T = void>(path: string, body?: object, method = 'POST', key = crypto.randomUUID()): Promise<T> {
  const response = await fetch('/api/v1' + path, body === undefined ? {} : {
    method, headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key }, body: JSON.stringify(body),
  })
  if (!response.ok) {
    if (response.status === 401) login.value = true
    const detail = await response.json().catch(() => ({}))
    throw Object.assign(new Error(detail.message || '服务暂不可用，请重试'), { status: response.status })
  }
  const text = await response.text()
  return (text ? JSON.parse(text) : undefined) as T
}

async function run(work: () => Promise<void>) {
  busy.value = true
  error.value = ''
  message.value = ''
  try { await work() }
  catch (e) { error.value = e instanceof Error ? e.message : String(e) }
  finally { busy.value = false }
}

async function refresh() {
  const [loadedGoals, loadedTasks] = await Promise.all([
    api<Goal[]>('/goals'), api<Task[]>('/tasks?date=' + encodeURIComponent(day.value)),
  ])
  goals.value = loadedGoals
  tasks.value = loadedTasks
  if (!activeGoal.value) activeGoal.value = loadedGoals.find(goal => !goal.archived)?.id ?? ''
}

function changeGoal() {
  draft.value = undefined
  review.value = undefined
  revisedDeadline.value = selected.value?.deadline ?? ''
}

async function saveGoal() {
  const goal = await api<Goal>('/goals', goalForm.value)
  activeGoal.value = goal.id
  changeGoal()
  await refresh()
}

async function createTask() {
  if (!selected.value) return
  await api('/tasks', { ...taskForm.value, goalId: selected.value.id, baseRevision: selected.value.revision })
  taskForm.value.title = ''
  await refresh()
}

async function selectTask(task: Task) {
  active.value = task
  newTaskDate.value = task.date ?? day.value
  result.value.outcome = task.done ? 'practice' : 'done'
  result.value.notes = ''
  result.value.date = today
  activityKey.value = crypto.randomUUID()
  pack.value = undefined
  history.value = await api<Activity[]>('/tasks/' + task.id + '/activities')
  try { pack.value = await api<Pack>('/tasks/' + task.id + '/pack') }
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
  if (!task) return
  await api('/tasks/' + task.id + '/activities', {
    ...result.value, minutes: result.value.outcome === 'notDone' ? 0 : result.value.minutes,
  }, 'POST', activityKey.value)
  await selectTask(await api<Task>('/tasks/' + task.id))
  await refresh()
  message.value = '已保存行动记录'
}

async function startTask(feedback: string) {
  const task = active.value
  if (!task || task.startFeedback) return
  const goal = goals.value.find(item => item.id === task.goalId)
  active.value = await api<Task>('/tasks/' + task.id, { startFeedback: feedback, baseRevision: goal?.revision }, 'PATCH')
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
  message.value = '已准备 ' + packs.length + ' 项'
}

async function createDraft() {
  if (selected.value) draft.value = await api<Draft>('/goals/' + selected.value.id + '/drafts', { date: day.value })
}

async function confirmDraft() {
  if (!selected.value || !draft.value) return
  const goalId = selected.value.id
  const days = draft.value.tasks.map(task => task.date).filter((date): date is string => !!date).sort()
  await api('/goals/' + goalId + '/changes', { ...draft.value, reason: '确认近期计划' })
  draft.value = undefined
  await refresh()
  if (days[0]) await prepare({ goalId, date: days[0] })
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

async function sendTemplate() {
  if (!pack.value?.template || !pack.value.templatePath) return
  async function agent(path: string, body: object) {
    const response = await fetch(agentUrl + path, {
      method: 'POST', headers: { 'Content-Type': 'application/json', ...(agentToken ? { Authorization: 'Bearer ' + agentToken } : {}) },
      body: JSON.stringify(body),
    }).catch(() => { throw new Error('无法连接本地 Agent，可复制模板继续') })
    if (!response.ok) {
      if (response.status === 401) agentToken = ''
      throw new Error(await response.text())
    }
    return response.json()
  }
  if (!agentToken) agentToken = (await agent('/pair', {})).token
  const reply = await agent('/preview', { operationId: crypto.randomUUID(), relativePath: pack.value.templatePath, content: pack.value.template })
  message.value = reply.status === 'created' ? '已创建模板' : '已取消写入'
}

onMounted(() => run(refresh))
</script>

<template>
  <main>
    <header>
      <h1>目标执行工作台</h1>
      <input v-if="!login" v-model="day" type="date" aria-label="执行日" @change="run(refresh)">
    </header>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-if="message" role="status">{{ message }}</p>
    <form v-if="login" class="card" @submit.prevent="run(async () => { await api('/session', { password }); login = false; password = ''; await refresh() })">
      <h2>登录工作台</h2>
      <label>工作台密码 <input v-model="password" type="password" autocomplete="current-password" required></label>
      <button :disabled="busy">登录</button>
    </form>
    <template v-else>
      <div class="layout">
        <section class="card">
          <h2>待执行任务</h2>
          <form class="row" @submit.prevent="run(async () => { await api('/tasks', { title: quick }); quick = ''; await refresh() })">
            <input v-model.trim="quick" placeholder="添加独立待办" aria-label="独立待办" required>
            <button :disabled="busy">添加</button>
          </form>
          <p v-if="!tasks.length" class="muted">这一天还没有任务。</p>
          <ul class="tasks">
            <li v-for="task in tasks" :key="task.id">
              <button class="task" :class="{ current: active?.id === task.id }" @click="run(() => selectTask(task))">
                <strong>{{ task.title }}</strong>
                <span>{{ task.done ? '已完成' : task.date && task.date < day ? '逾期 · ' + task.date : task.outcome ? outcomeLabels[task.outcome] : '未结' }}{{ task.minutes ? ' · ' + task.minutes + ' 分钟' : '' }}</span>
                <span v-if="task.standard">{{ task.standard }}</span>
              </button>
            </li>
          </ul>
        </section>

        <section v-if="active" :key="active.id" class="card">
          <h2>{{ active.title }}</h2>
          <p v-if="active.standard">完成标准 · {{ active.standard }}</p>
          <form v-if="!active.done" class="row" @submit.prevent="run(moveTask)">
            <label>调整安排日 <input v-model="newTaskDate" type="date" required></label>
            <button :disabled="busy || newTaskDate === active.date">保存日期</button>
          </form>
          <div v-if="!active.startFeedback" class="row">
            <button @click="run(() => startTask('ready'))">能直接开始</button>
            <select aria-label="还需准备的内容" @change="run(() => startTask(($event.target as HTMLSelectElement).value))">
              <option value="" selected disabled>还需准备</option><option>资料</option><option>文件</option><option>步骤</option><option>其他</option>
            </select>
          </div>
          <div v-if="pack" class="resource">
            <p>{{ pack.firstStep }}</p><p>{{ pack.exercise }}</p>
            <a v-if="pack.reference" :href="pack.reference" target="_blank" rel="noopener noreferrer">Go 官方入门资料</a>
            <template v-if="pack.template">
              <pre>{{ pack.template }}</pre>
              <div class="row"><button @click="run(copyTemplate)">复制模板</button><button @click="run(sendTemplate)">在 Agent 中预览</button></div>
            </template>
          </div>
          <button v-else :disabled="busy" @click="run(() => prepare({ taskId: active?.id }))">准备材料</button>
          <h3>记录结果</h3>
          <form @submit.prevent="run(saveActivity)">
            <div class="row">
              <label>执行日 <input v-model="result.date" type="date" :max="today" required></label>
              <label>结果 <select v-model="result.outcome"><option v-for="(label, key) in outcomeLabels" :key="key" :value="key" :disabled="active.done ? key !== 'practice' : key === 'practice'">{{ label }}</option></select></label>
              <label v-if="result.outcome !== 'notDone'">实际分钟 <input v-model.number="result.minutes" type="number" min="1" max="1440" required></label>
              <label v-if="['partial', 'blocked'].includes(result.outcome)">剩余分钟 <input v-model.number="result.remaining" type="number" min="1" max="1440" required></label>
            </div>
            <label>产出、余项或阻碍 <textarea v-model="result.notes" :required="['partial', 'blocked'].includes(result.outcome)"></textarea></label>
            <label>难度反馈 <select v-model="result.feeling"><option value="">可选</option><option>偏易</option><option>合适</option><option>偏难</option></select></label>
            <button :disabled="busy">保存结果</button>
          </form>
          <p v-if="history.length">实际 {{ elapsed }} 分钟<span v-if="active.originalMinutes !== undefined && active.originalMinutes !== null">，原预计 {{ active.originalMinutes }} 分钟<span v-if="elapsed !== active.originalMinutes">，{{ elapsed < active.originalMinutes ? '少用' : '多用' }} {{ Math.abs(elapsed - active.originalMinutes) }} 分钟</span></span></p>
          <p v-if="active.completedOn && active.originalDate">实际完成 {{ active.completedOn }} · 原定 {{ active.originalDate }}<span v-if="active.completedOn !== active.originalDate"> · {{ active.completedOn < active.originalDate ? '提前' : '推迟' }} {{ Math.abs(Date.parse(active.completedOn) - Date.parse(active.originalDate)) / 86400000 }} 天</span></p>
          <ul><li v-for="item in history" :key="item.id">{{ item.date }} · {{ outcomeLabels[item.outcome] }} · {{ item.minutes }} 分钟 {{ item.notes }}</li></ul>
        </section>

        <section class="card wide">
          <h2>目标与计划</h2>
          <details :open="goals.length === 0">
            <summary>创建目标</summary>
            <form @submit.prevent="run(saveGoal)">
              <label>标题 <input v-model.trim="goalForm.title" required></label>
              <label>期望产出 <input v-model.trim="goalForm.outcome"></label>
              <label>起始水平 <input v-model.trim="goalForm.foundation"></label>
              <div class="row"><label>开始日 <input v-model="goalForm.start" type="date" required></label><label>截止日 <input v-model="goalForm.deadline" type="date" required></label><label>每日分钟 <input v-model.number="goalForm.minutes" type="number" min="0" max="1440" required></label></div>
              <button :disabled="busy">保存目标</button>
            </form>
          </details>
          <template v-if="goals.length">
            <label>当前目标 <select v-model="activeGoal" @change="changeGoal"><option v-for="goal in goals" :key="goal.id" :value="goal.id" :disabled="goal.archived">{{ goal.title }}</option></select></label>
            <form v-if="selected" @submit.prevent="run(createTask)">
              <div class="row"><label>任务 <input v-model.trim="taskForm.title" required></label><label>安排日期 <input v-model="taskForm.date" type="date" required></label><label>预计分钟 <input v-model.number="taskForm.minutes" type="number" min="1" max="1440" required></label></div>
              <label>完成标准 <input v-model.trim="taskForm.standard" required></label>
              <div class="row"><label>任务形式 <select v-model="taskForm.kind"><option value="reading">阅读</option><option value="coding">编码</option></select></label><label v-if="taskForm.kind === 'coding'"><input v-model="taskForm.needsTemplate" type="checkbox"> 需要模板</label></div>
              <button :disabled="busy">排入任务</button>
            </form>
            <div v-if="selected" class="row actions"><button :disabled="busy" @click="run(createDraft)">生成近期草案</button><button :disabled="busy" @click="run(() => closeDay())">结束今天</button></div>
          </template>
          <form v-if="draft" @submit.prevent="run(confirmDraft)">
            <h3>近期计划草案</h3>
            <p v-for="item in draft.overloads" :key="item.date" class="error">{{ item.date }} 有 {{ item.deficit }} 分钟超出预算，请修改后确认。</p>
            <div v-for="(entry, index) in draft.tasks" :key="index" class="resource">
              <div class="row"><input v-model.trim="entry.title" aria-label="任务标题" required><input v-model="entry.date" type="date" aria-label="安排日期" required><input v-model.number="entry.minutes" type="number" min="1" aria-label="预计分钟" required></div>
              <input v-model.trim="entry.standard" aria-label="完成标准" required>
              <p v-if="entry.reason">{{ entry.difficulty }} · {{ entry.reason }}</p>
              <button type="button" @click="draft.tasks.splice(index, 1)">移除</button>
            </div>
            <button type="button" @click="draft.tasks.push({ title: '', date: day, minutes: 15, standard: '', kind: 'reading' })">添加任务</button>
            <button :disabled="busy">确认草案</button>
          </form>
          <section v-if="review" class="resource">
            <h3>日结</h3>
            <p>剩余 {{ review.remaining }} 分钟，后续可用 {{ review.budget }} 分钟<span v-if="review.deficit">，缺口 {{ review.deficit }} 分钟</span>。</p>
            <p v-for="load in review.overloads" :key="load.date">{{ load.date }} 超出 {{ load.deficit }} 分钟</p>
            <p v-if="review.blocked">还有任务受阻。</p>
            <p v-if="review.advice" class="advice">{{ review.advice }}</p>
            <div v-for="item in review.backlog" :key="item.id" class="row">
              <label>为「{{ item.title }}」选择新日期 <input v-model="reschedule[item.id]" type="date"></label>
            </div>
            <label>目标截止日 <input v-model="revisedDeadline" type="date"></label>
            <div class="row"><button :disabled="busy" @click="run(() => closeDay(true, true))">请求调整建议</button><button :disabled="busy" @click="run(() => finishDay(true))">确认调整并备料</button><button :disabled="busy" @click="run(() => finishDay(false))">保留安排并备料</button></div>
          </section>
        </section>
      </div>
    </template>
  </main>
</template>

<style>
:root { font: 16px/1.55 'Segoe UI', 'Microsoft YaHei', sans-serif; background: #f2f1ed; color: #222923; }
* { box-sizing: border-box; }
body { margin: 0; }
main { max-width: 1120px; margin: auto; padding: 32px 20px; }
header, .row { display: flex; gap: 12px; align-items: center; flex-wrap: wrap; }
header { justify-content: space-between; margin-bottom: 18px; border-bottom: 1px solid #d6d8cd; }
h1 { font-size: 30px; letter-spacing: -.04em; }
h2 { font-size: 21px; margin-top: 0; }
h3 { font-size: 17px; }
.layout { display: grid; grid-template-columns: minmax(260px, 1fr) minmax(300px, 1.3fr); gap: 18px; align-items: start; }
.wide { grid-column: 1 / -1; }
.card { background: #fffdf8; border: 1px solid #d6d8cd; border-radius: 12px; padding: 20px; }
form, label { display: grid; gap: 8px; }
form { margin: 12px 0; justify-items: start; }
label { color: #485348; font-size: 14px; }
input, textarea, select, button { color: inherit; font: inherit; padding: 7px 10px; border: 1px solid #aab2a3; border-radius: 6px; background: #fff; max-width: 100%; }
input[type='number'] { width: 110px; }
button { background: #245940; border-color: #245940; color: #fff; cursor: pointer; }
button:disabled { opacity: .65; cursor: wait; }
.tasks { list-style: none; padding: 0; }
.task { background: transparent; color: #222923; width: 100%; text-align: left; display: grid; gap: 2px; border-color: #d6d8cd; margin-bottom: 8px; }
.task.current { border-color: #397557; background: #e8f2e7; }
.task span, .muted { color: #526154; font-size: 14px; }
.error { color: #9d291f; }
.resource { margin: 12px 0; padding: 12px; background: #f0f4ec; border-radius: 8px; }
.advice, pre { white-space: pre-wrap; overflow-wrap: anywhere; }
.actions { margin: 12px 0; }
@media (max-width: 670px) { .layout { grid-template-columns: minmax(0, 1fr); } }
</style>
