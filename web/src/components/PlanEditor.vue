<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import DateField from './DateField.vue'
import MinutesField from './MinutesField.vue'
import { dateAfter, inferDeadline, splitLinks } from '../dates'
import { extractPlanSource, sourceTextLimit } from '../planSource'
import { activeGeneration, generationLabel } from '../generation'
import type { Adjustment, GenerationJob, Goal, Proposal, RouteChoice, RouteResult, Selection, SourceWarning, WebSource } from '../types'

const props = defineProps<{
  mode: 'new' | 'supplement'; goals: Goal[]; currentId: string; today: string
  initialIdea?: string
  resume?: GenerationJob
  enqueue: (operation: 'routes' | 'plan', draft: string, input: object) => Promise<GenerationJob>
  command: (id: string, action: 'cancel' | 'retry') => Promise<void>
  adjust: (id: string, idea: string) => Promise<Adjustment>
  applyAdjustment: (id: string, draft: Adjustment, idea: string) => Promise<void>
  confirm: (id: string, selections: Selection[]) => Promise<void>
}>()
const emit = defineEmits<{ close: []; busy: [value: boolean] }>()
const initial = props.resume?.input
const draft = props.resume?.subjectId ?? crypto.randomUUID()
const goalId = ref(props.currentId)
const idea = ref(initial?.idea ?? props.initialIdea ?? '')
const foundation = ref(initial?.foundation ?? '')
const deadline = ref(initial?.deadline ?? (props.mode === 'supplement' ? props.goals.find(goal => goal.id === goalId.value)?.deadline ?? props.today : dateAfter(props.today, 6)))
const explicitDate = ref(Boolean(initial?.deadline))
const links = ref(initial?.links?.join('\n') ?? '')
const minutes = ref(initial?.minutes ?? 45)
watch(idea, value => {
  const daily = value.match(/每[天日]\s*(\d{1,3})\s*分钟/)
  if (daily && Number(daily[1]) > 0) minutes.value = Number(daily[1])
}, { immediate: !initial })
const error = ref('')
const pending = ref(false)
const proposal = ref<Proposal>()
const routes = ref<RouteChoice[]>([])
const routeJobId = ref('')
const sources = ref<WebSource[]>([])
const sourceWarnings = ref<SourceWarning[]>([])
const unreadLinks = computed(() => props.resume?.status === 'failed' && props.resume.error?.startsWith('无法读取参考链接')
  ? splitLinks((props.resume.input?.links ?? []).join('\n')) : [])
const adjustment = ref<Adjustment>()
const source = ref<Awaited<ReturnType<typeof extractPlanSource>> | undefined>(initial?.source && !initial.useManualSource
  ? { ...initial.source, truncated: false } : undefined)
const sourceConfirmed = ref(Boolean(source.value))
const manual = ref(initial?.useManualSource ? initial.source?.text ?? '' : '')
const entries = ref<(Selection & { checked: boolean; linkText: string })[]>([])
const chosen = computed(() => entries.value.filter(entry => entry.checked))
const inferred = computed(() => !explicitDate.value && inferDeadline(idea.value, props.today) === deadline.value)
watch([idea, foundation, links, minutes, goalId, deadline, manual], clearResult)
watch(() => source.value?.text, () => { clearResult(); sourceConfirmed.value = false })
watch([idea, goalId], () => {
  if (!explicitDate.value) {
    deadline.value = inferDeadline(idea.value, props.today) ??
      (props.mode === 'supplement' ? props.goals.find(goal => goal.id === goalId.value)?.deadline ?? props.today : dateAfter(props.today, 6))
  }
}, { immediate: true })

watch(() => props.resume, job => {
  if (job?.status !== 'succeeded' || !job.result) return
  if (job.operation === 'routes') {
    const result = job.result as RouteResult
    routes.value = result.choices
    sources.value = result.webSources ?? []
    sourceWarnings.value = result.sourceWarnings ?? []
    routeJobId.value = job.id
  }
  if (job.operation === 'plan') {
    const result = job.result as Proposal & Pick<RouteResult, 'webSources' | 'sourceWarnings'>
    proposal.value = result
    sources.value = result.webSources ?? []
    sourceWarnings.value = result.sourceWarnings ?? []
    entries.value = result.tasks.map((task, index) => ({ index, checked: true, title: task.title,
      standard: task.standard ?? '', firstStep: task.firstStep ?? '', exercise: task.exercise ?? '', linkText: '' }))
  }
}, { immediate: true })

function clearResult() {
  proposal.value = undefined
  routes.value = []
  routeJobId.value = ''
  adjustment.value = undefined
}

async function run(work: () => Promise<void>, closeOnSuccess = false) {
  pending.value = true
  error.value = ''
  emit('busy', true)
  try { await work() }
  catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
    return
  }
  finally { pending.value = false; emit('busy', false) }
  if (closeOnSuccess) emit('close')
}

function planInput() {
  if (!manual.value.trim() && source.value && !sourceConfirmed.value) throw new Error('请先核对并确认使用提取的文字')
  return {
    idea: idea.value, foundation: foundation.value, deadline: deadline.value, links: splitLinks(links.value), minutes: minutes.value,
    ...(manual.value.trim() ? { useManualSource: true, source: { name: '网页摘录', text: manual.value.trim() } }
      : source.value ? { source: { name: source.value.name, text: source.value.text } } : {}),
  }
}

async function generate() {
  if (props.mode === 'supplement') {
    adjustment.value = await props.adjust(goalId.value, idea.value)
    return
  }
  await props.enqueue('routes', draft, planInput())
}

async function chooseRoute(choice: RouteChoice) {
  await props.enqueue('plan', draft, { ...planInput(), sourceJobId: routeJobId.value,
    routeSelection: choice.title + '。' + choice.approach + '。' + choice.tradeoff })
}

async function selectSource(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  source.value = undefined
  sourceConfirmed.value = false
  proposal.value = undefined
  routes.value = []
  await run(async () => { source.value = await extractPlanSource(file) })
}

async function save() {
  if (!proposal.value) return
  await props.confirm(proposal.value.id, chosen.value.map(({ checked, linkText, ...entry }) => ({ ...entry, links: splitLinks(linkText) })))
}
</script>

<template>
  <section class="sheet" role="dialog" aria-modal="true" aria-labelledby="editor-title">
    <div class="sheet-head"><h2 id="editor-title">{{ mode === 'new' ? '添加学习目标' : '调整计划' }}</h2><button class="close" aria-label="关闭" :disabled="pending" @click="emit('close')">×</button></div>
    <p v-if="error" class="notice error" role="alert">{{ error }}</p>
    <section v-if="resume && resume.status !== 'succeeded'" class="resource stack" aria-label="生成进度">
      <p role="status">{{ generationLabel(resume) }}</p><p v-if="resume.error" class="notice error">{{ resume.error }}</p>
      <button v-if="activeGeneration(resume)" type="button" class="text-button" :disabled="pending" @click="run(() => command(resume!.id, 'cancel'))">取消生成</button>
      <button v-else-if="resume.status === 'failed' || resume.status === 'cancelled'" type="button" class="secondary" :disabled="pending" @click="run(() => command(resume!.id, 'retry'))">重试原请求</button>
    </section>
    <form v-if="!activeGeneration(resume)" class="stack" @submit.prevent="run(generate)">
      <label v-if="mode === 'supplement'">现有计划<select v-model="goalId" required :disabled="pending"><option disabled value="">请选择</option><option v-for="goal in goals" :key="goal.id" :value="goal.id">{{ goal.title }}</option></select></label>
      <label>{{ mode === 'new' ? '想做什么？' : '有什么变化？' }}<textarea v-model.trim="idea" :disabled="pending" :placeholder="mode === 'new' ? '例如，备战一周后的算法考试' : '例如，加上标准输入练习，但这周总时间不变'" rows="3" maxlength="4000" required></textarea></label>
      <div v-if="mode === 'new'" class="row"><div>截止日 <DateField :model-value="deadline" :min="today" :disabled="pending" label="截止日" @update:model-value="explicitDate = true; deadline = $event"></DateField></div><p v-if="inferred" class="muted">已从描述推断，可修改。</p></div>
      <details v-if="mode === 'new'" :open="Boolean(resume?.input?.links?.length)"><summary>添加链接或资料</summary><div class="stack">
      <label>计划链接 <textarea v-model="links" :disabled="pending" rows="2" placeholder="每行一个 HTTP 或 HTTPS 链接"></textarea></label>
      <template v-if="mode === 'new'">
        <label>网页摘录（链接无法读取时）<textarea v-model="manual" :maxlength="sourceTextLimit" :disabled="pending" rows="3" placeholder="可从原网页粘贴要交给 AI 的文字"></textarea></label>
        <label>计划资料（可选）<input type="file" accept=".txt,.md,.pdf" :disabled="pending" @change="selectSource"></label>
        <section v-if="source" class="resource stack">
          <div class="row"><strong>{{ source.name }}</strong><button type="button" class="text-button" :disabled="pending" @click="source = undefined">移除</button></div>
          <p v-if="source.truncated" class="muted">只提取了前 100 页、最多 24,000 字符。请检查是否覆盖需要的内容。</p>
          <label>提取文字<textarea v-model="source.text" :maxlength="sourceTextLimit" :disabled="pending" rows="5"></textarea></label>
          <label class="check"><input v-model="sourceConfirmed" type="checkbox" :disabled="pending">将这段文字交给 AI 作为计划依据</label>
        </section>
      </template>
      </div></details>
      <details v-if="mode === 'new'"><summary>补充基础和可用时间</summary><div class="stack">
        <label>当前基础<input v-model.trim="foundation" :disabled="pending"></label>
        <MinutesField v-model="minutes" label="每天可用分钟" />
      </div></details>
      <button class="primary" :disabled="pending">{{ pending ? '正在生成…' : mode === 'new' ? '比较学习路线' : '预览计划变更' }}</button>
    </form>
    <div v-if="sourceWarnings.length || sources.length || unreadLinks.length" class="resource stack">
      <h3>参考资料</h3>
      <details v-for="source in sources" :key="source.url"><summary>{{ source.title }}</summary><p>{{ source.excerpt }}</p><a :href="source.url" target="_blank" rel="noopener noreferrer">打开原网页</a></details>
      <p v-for="warning in sourceWarnings" :key="warning.url" class="muted"><a :href="warning.url" target="_blank" rel="noopener noreferrer">打开原网页</a> · {{ warning.message }}</p>
      <p v-for="link in unreadLinks" :key="link" class="muted"><a :href="link" target="_blank" rel="noopener noreferrer">打开原网页</a> · {{ link }}</p>
    </div>
    <section v-if="routes.length && !proposal" class="resource route-options">
      <article v-for="(choice, index) in routes" :key="index" class="proposal-task">
        <h3>{{ choice.title }}</h3>
        <p>{{ choice.approach }}</p><p class="muted">{{ choice.tradeoff }}</p>
        <button type="button" class="secondary" :disabled="pending" @click="run(() => chooseRoute(choice))">选这条路线</button>
      </article>
    </section>
    <section v-if="adjustment" class="resource stack">
      <p>{{ adjustment.advice }}</p>
      <ul v-if="adjustment.changes.length"><li v-for="(edit, index) in adjustment.changes" :key="index">
        {{ edit.id ? (edit.withdrawn ? '移除 ' : '改期 ') + adjustment.titles[edit.id] : '新增 ' + edit.title }}<template v-if="edit.date"> · {{ edit.date }}</template>
      </li></ul>
      <button v-if="adjustment.changes.length" type="button" class="primary" :disabled="pending"
        @click="run(() => applyAdjustment(goalId, adjustment!, idea), true)">应用变更</button>
    </section>
    <form v-if="proposal" class="resource" @submit.prevent="run(save, true)">
      <h3>{{ proposal.goal.title }}</h3><p class="lines">{{ proposal.route }}</p><p class="lines muted">{{ proposal.reason }}</p>
      <p v-if="proposal.goal.source" class="lines">资料依据 · {{ proposal.goal.source.name }}<br>{{ proposal.goal.source.basis }}</p>
      <ul><li v-for="entry in chosen" :key="entry.index">{{ entry.title }}</li></ul>
      <details><summary>调整要安排的任务</summary>
      <label class="check"><input type="checkbox" :checked="chosen.length === entries.length" :indeterminate="chosen.length > 0 && chosen.length < entries.length" :disabled="pending" @change="entries.forEach(entry => entry.checked = ($event.target as HTMLInputElement).checked)">全选能力</label>
      <div v-for="entry in entries" :key="entry.index" class="proposal-task">
        <label class="check"><input v-model="entry.checked" type="checkbox" :disabled="pending">{{ entry.title }}</label>
        <details v-if="entry.checked"><summary>编辑条目</summary><div class="stack">
          <label>能力名称 <input v-model.trim="entry.title" :disabled="pending" required></label>
          <label>完成标准 <textarea v-model.trim="entry.standard" :disabled="pending" required></textarea></label>
          <label>第一步 <textarea v-model.trim="entry.firstStep" :disabled="pending" required></textarea></label>
          <label>练习内容 <textarea v-model.trim="entry.exercise" :disabled="pending" required></textarea></label>
          <label>待办链接 <textarea v-model="entry.linkText" :disabled="pending" placeholder="每行一个链接"></textarea></label>
        </div></details>
      </div>
      </details>
      <button class="primary" :disabled="pending || !chosen.length">确认并安排待办</button>
    </form>
  </section>
</template>
