<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import DateField from './DateField.vue'
import MinutesField from './MinutesField.vue'
import { inferDeadline, splitLinks } from '../dates'
import { extractPlanSource, sourceTextLimit } from '../planSource'
import type { Goal, Proposal, Selection } from '../types'

const props = defineProps<{
  mode: 'new' | 'supplement'; goals: Goal[]; currentId: string; today: string
  preview: (input: object) => Promise<Proposal>
  confirm: (id: string, selections: Selection[]) => Promise<void>
}>()
const emit = defineEmits<{ close: []; busy: [value: boolean] }>()
const goalId = ref(props.currentId)
const idea = ref('')
const foundation = ref('')
const deadline = ref(props.mode === 'supplement' ? props.goals.find(goal => goal.id === goalId.value)?.deadline ?? props.today : props.today)
const explicitDate = ref(false)
const links = ref('')
const minutes = ref(45)
const error = ref('')
const pending = ref(false)
const proposal = ref<Proposal>()
const source = ref<Awaited<ReturnType<typeof extractPlanSource>>>()
const sourceConfirmed = ref(false)
const entries = ref<(Selection & { checked: boolean; linkText: string })[]>([])
const chosen = computed(() => entries.value.filter(entry => entry.checked))
const inferred = computed(() => !explicitDate.value && inferDeadline(idea.value, props.today) === deadline.value)
watch([idea, foundation, links, minutes, goalId, deadline], () => { proposal.value = undefined })
watch(() => source.value?.text, () => { proposal.value = undefined; sourceConfirmed.value = false })
watch([idea, goalId], () => {
  if (!explicitDate.value) {
    deadline.value = inferDeadline(idea.value, props.today) ??
      (props.mode === 'supplement' ? props.goals.find(goal => goal.id === goalId.value)?.deadline ?? props.today : props.today)
  }
})

async function run(work: () => Promise<void>) {
  pending.value = true
  error.value = ''
  emit('busy', true)
  try { await work() }
  catch (e) { error.value = e instanceof Error ? e.message : String(e) }
  finally { pending.value = false; emit('busy', false) }
}

async function generate() {
  if (source.value && !sourceConfirmed.value) throw new Error('请先核对并确认使用提取的文字')
  const plan = await props.preview({
    idea: idea.value, foundation: foundation.value, deadline: deadline.value, links: splitLinks(links.value),
    ...(source.value ? { source: { name: source.value.name, text: source.value.text } } : {}),
    ...(props.mode === 'supplement' ? { goalId: goalId.value } : { minutes: minutes.value }),
  })
  entries.value = plan.tasks.map((task, index) => ({ index, checked: true, title: task.title,
    standard: task.standard ?? '', firstStep: task.firstStep ?? '', exercise: task.exercise ?? '', linkText: '' }))
  proposal.value = plan
}

async function selectSource(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  source.value = undefined
  sourceConfirmed.value = false
  proposal.value = undefined
  await run(async () => { source.value = await extractPlanSource(file) })
}

async function save() {
  if (!proposal.value) return
  await props.confirm(proposal.value.id, chosen.value.map(({ checked, linkText, ...entry }) => ({ ...entry, links: splitLinks(linkText) })))
}
</script>

<template>
  <section class="sheet" role="dialog" aria-modal="true" aria-labelledby="editor-title">
    <div class="sheet-head"><h2 id="editor-title">{{ mode === 'new' ? '新建计划' : '补充已有计划' }}</h2><button class="close" aria-label="关闭" :disabled="pending" @click="emit('close')">×</button></div>
    <p v-if="error" class="notice error" role="alert">{{ error }}</p>
    <form class="stack" @submit.prevent="run(generate)">
      <label v-if="mode === 'supplement'">现有计划<select v-model="goalId" required :disabled="pending"><option disabled value="">请选择</option><option v-for="goal in goals" :key="goal.id" :value="goal.id">{{ goal.title }}</option></select></label>
      <label>{{ mode === 'new' ? '想做什么？' : '想补充什么？' }}<textarea v-model.trim="idea" :disabled="pending" :placeholder="mode === 'new' ? '例如，备战一周后的算法考试' : '例如，我也想练几道难题'" rows="3" maxlength="4000" required></textarea></label>
      <div class="row"><div>截止日 <DateField :model-value="deadline" :min="today" :disabled="pending" label="截止日" @update:model-value="explicitDate = true; deadline = $event"></DateField></div><p v-if="inferred" class="muted">已从描述推断，可修改。</p></div>
      <details><summary>{{ mode === 'new' ? '添加链接或资料' : '添加链接' }}</summary><div class="stack">
      <label>计划链接 <textarea v-model="links" :disabled="pending" rows="2" placeholder="每行一个 HTTP 或 HTTPS 链接"></textarea></label>
      <template v-if="mode === 'new'">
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
      <button class="primary" :disabled="pending">{{ pending && !proposal ? '正在梳理能力条目…' : proposal ? '重新生成路线' : '生成推荐路线' }}</button>
    </form>
    <form v-if="proposal" class="resource" @submit.prevent="run(save)">
      <h3>{{ proposal.goal.title }}</h3><p class="lines">{{ proposal.route }}</p><p class="lines muted">{{ proposal.reason }}</p>
      <p v-if="proposal.goal.source" class="lines">资料依据 · {{ proposal.goal.source.name }}<br>{{ proposal.goal.source.basis }}</p>
      <p class="muted">选择要练习的能力。确认后，系统按期限和预算分配待办。</p>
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
      <button class="primary" :disabled="pending || !chosen.length">确认并分配待办</button>
    </form>
  </section>
</template>
