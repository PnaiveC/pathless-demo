<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { extractPlanSource } from '../planSource'
import { activeGeneration, generationLabel } from '../generation'
import type { MaterialRequestState } from '../generation'
import type { Feedback } from '../coach'
import MinutesField from './MinutesField.vue'
import TaskMaterials from './TaskMaterials.vue'
import type { Activity, Assessment, GenerationJob, MaterialBundle, MaterialOperation, Pack, Task, ResultForm, SupplementPreview, SyncState, Worksheet } from '../types'

const props = defineProps<{
  task: Task; name: string; busy: boolean; error: string; message: string; pack?: Pack
  feedback?: Partial<Feedback>; assessment?: Assessment; history: Activity[]; elapsed: number; form: ResultForm; worksheet?: Worksheet
  agentAction?: 'open'; bundles: MaterialBundle[]; jobs: GenerationJob[]; supplement?: GenerationJob
  materialRequests: MaterialRequestState
  syncState: SyncState; syncMessage: string; syncConflict: boolean
}>()
const confirmed = defineModel<boolean>('confirmed', { required: true })
const emit = defineEmits<{
  lesson: []
  close: []; assess: []; invalidate: []; save: []; prepare: []; start: []
  evidence: []; launch: []; local: []; reopen: []; sync: []; alternate: []
  generate: [operation: MaterialOperation, regenerate: boolean]; command: [id: string, action: 'cancel' | 'retry']
  supplement: [request: string]; applySupplement: [id: string]
}>()

const executionPanel = ref<HTMLDetailsElement>()
const supplementOpen = ref(false)
const supplementRequest = ref('')
const supplementPreview = computed(() => props.supplement?.status === 'succeeded' ? props.supplement.result as SupplementPreview | undefined : undefined)
function openSupplement() {
  supplementRequest.value ||= props.supplement?.input?.request ?? ''
  supplementOpen.value = !supplementOpen.value
}

function startLearning() {
  if (executionPanel.value) executionPanel.value.open = true
  emit('start')
  executionPanel.value?.focus({ preventScroll: true })
  executionPanel.value?.scrollIntoView({ block: 'start' })
}

const notesLimit = 4000
const evidenceFile = ref<{ name: string; text: string; truncated: boolean }>()
const evidenceError = ref('')
watch(() => props.jobs.some(job => activeGeneration(job)), running => {
  if (running && executionPanel.value) executionPanel.value.open = true
}, { flush: 'post' })
const resultPanel = ref<HTMLDetailsElement>()
const reviewResult = ref<HTMLElement>()
watch(() => props.assessment, value => {
  if (value) reviewResult.value?.scrollIntoView({block: 'nearest'})
}, {flush: 'post'})
function showResult() {
  const panel = resultPanel.value
  if (!panel) return
  panel.open = true
  const evidence = panel.querySelector('details')
  if (evidence) evidence.open = true
  panel.querySelector('summary')?.focus({ preventScroll: true })
  panel.scrollIntoView({ block: 'start', behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth' })
}
const readingEvidence = ref(false)
const evidenceHeader = computed(() => (props.form.notes.trim() ? '\n\n' : '') + '本地成果 · ' + (evidenceFile.value?.name ?? '') + '\n')
const evidenceRoom = computed(() => Math.max(0, notesLimit - props.form.notes.trimEnd().length - evidenceHeader.value.length))

async function readEvidence(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  evidenceError.value = ''
  evidenceFile.value = undefined
  readingEvidence.value = true
  try {
    const result = await extractPlanSource(file)
    const headerSize = (props.form.notes.trim() ? 2 : 0) + ('本地成果 · ' + result.name + '\n').length
    const room = Math.max(0, notesLimit - props.form.notes.trimEnd().length - headerSize)
    evidenceFile.value = { ...result, text: result.text.slice(0, room), truncated: result.truncated || result.text.length > room }
  } catch (error) {
    evidenceError.value = error instanceof Error ? error.message : '无法读取成果文件'
  } finally { readingEvidence.value = false }
}

function addEvidence() {
  const selected = evidenceFile.value?.text.trim()
  if (!selected || selected.length > evidenceRoom.value) return
  props.form.notes = props.form.notes.trimEnd() + evidenceHeader.value + selected
  evidenceFile.value = undefined
  emit('invalidate')
}

const choices = { done: '完成', partial: '部分完成', blocked: '受阻', notDone: '未做' }
const outcomes: Record<string, string> = { ...choices, reopened: '重新开始', practice: '复习' }
const labels = { met: '证据支持达标', partial: '部分达标', insufficient: '证据不足' }
const feelings = { easy: '轻轻松松', simple: '游刃有余', medium: '一般般', difficult: '有点难', crazy: '难度过高' }
</script>

<template>
  <section class="sheet task-sheet" role="dialog" aria-modal="true" aria-labelledby="task-title">
    <div class="sheet-head"><div><p class="eyebrow">{{ name }}</p><h2 id="task-title">{{ task.title }}</h2></div><div class="row">
      <button v-if="task.goalId" class="secondary" :disabled="busy" @click="emit('lesson')">互动练习</button>
      <button class="primary" :disabled="busy" @click="showResult">{{ task.done ? '提交复习' : '提交成果' }}</button>
      <button class="close" aria-label="关闭" :disabled="busy" @click="emit('close')">×</button>
    </div></div>
    <p v-if="error && !agentAction" class="notice error" role="alert">{{ error }}</p><p v-if="message && !agentAction" class="notice" role="status">{{ message }}</p>
    <section v-if="feedback?.verdict" class="coach-tip">
      <strong>上次评估 · {{ labels[feedback.verdict] }}</strong>
      <p>{{ feedback.reason }}</p><p v-if="feedback.next">下一步 · {{ feedback.next }}</p>
    </section>
    <div class="exercise-copy">
      <h3>练习内容</h3><p class="lines">{{ pack?.firstStep || task.firstStep || task.title }}</p>
      <p v-if="pack?.exercise || task.exercise" class="lines">{{ pack?.exercise || task.exercise }}</p>
      <template v-if="task.standard"><h3>完成标准</h3><p class="lines">{{ task.standard }}</p></template>
    </div>
    <details class="practice-tools" ref="executionPanel" tabindex="-1">
      <summary>学习资料与桌面项目 <span class="muted">{{ jobs.some(job => activeGeneration(job)) ? '正在生成…' : bundles.length || worksheet || pack?.template ? '查看资料' : task.done ? '打开本地材料' : '生成讲解、练习' }}</span></summary>
    <TaskMaterials :task="task" :pack="pack" :worksheet="worksheet" :bundles="bundles" :jobs="jobs" :requests="materialRequests" :busy="busy"
      :sync-state="syncState" :sync-message="syncMessage" :conflict="syncConflict"
      @prepare="emit('prepare')" @sync="emit('sync')" @alternate="emit('alternate')"
      @generate="(operation, regenerate) => emit('generate', operation, regenerate)" @command="(id, action) => emit('command', id, action)" />
    <section class="resource desktop-handoff">
      <button v-if="bundles.some(bundle => bundle.kind === 'scaffold') && syncState !== 'synced'" class="primary" :disabled="busy || syncState === 'syncing'" @click="emit('sync')">同步练习项目到 Agent</button>
      <button v-else-if="task.kind === 'coding' || pack?.template || bundles.some(bundle => bundle.kind === 'scaffold')" class="primary" :disabled="busy" @click="emit('launch')">在 Agent 打开练习项目 <span aria-hidden="true">↗</span></button>
      <details><summary>本地材料管理</summary>
        <p class="muted">可预览、添加文件、重新关联目录或导出已完成的任务。</p>
        <button class="secondary" :disabled="busy" @click="emit('local')">管理本地材料</button>
      </details>
      <p v-if="agentAction === 'open' && (message || error)" class="notice handoff-status" :class="{ error }" :role="error ? 'alert' : 'status'">{{ error || message }}</p>
    </section>
    </details>
    <details ref="resultPanel" class="quick result-record">
      <summary>{{ task.done ? '记录复习，不改变完成状态' : '记录结果' }}</summary>
      <form class="stack" @submit.prevent="emit('save')">
        <div class="row">
          <label v-if="!task.done">结果<select v-model="form.outcome" aria-label="结果"><option v-for="(label, value) in choices" :key="value" :value="value">{{ label }}</option></select></label>
          <MinutesField v-if="form.outcome !== 'notDone'" v-model="form.minutes" label="实际分钟" />
        </div>
        <details class="resource" open>
          <summary>提交成果与评估</summary>
          <div class="stack">
            <label>感觉怎么样<select v-model="form.feeling" aria-label="感觉怎么样" @change="emit('invalidate')"><option value="">可选</option><option v-for="(label, value) in feelings" :key="value" :value="value">{{ label }}</option></select></label>
            <label>执行证据<textarea v-model="form.notes" rows="3" :maxlength="notesLimit" placeholder="粘贴关键代码、运行结果，或说明你如何验证了这一步。" @input="emit('invalidate')"></textarea></label>
            <button type="button" class="secondary" :disabled="busy" @click="emit('evidence')">从桌面 Agent 选取成果</button>
            <label>网页直接选取（TXT、Markdown 或 PDF）<input type="file" accept=".txt,.md,.pdf" :disabled="busy || readingEvidence" @change="readEvidence"></label>
            <p v-if="evidenceError" class="notice error" role="alert">{{ evidenceError }}</p>
            <section v-if="evidenceFile" class="resource stack">
              <label>成果摘录 · {{ evidenceFile.name }}<textarea v-model="evidenceFile.text" :maxlength="evidenceRoom" rows="4" :disabled="busy"></textarea></label>
              <p v-if="evidenceFile.truncated" class="muted">摘录有截取，可以在剩余 {{ evidenceRoom }} 字符内调整要提交的内容。</p>
              <div class="row"><button type="button" class="secondary" :disabled="busy || !evidenceFile.text.trim() || evidenceFile.text.trim().length > evidenceRoom" @click="addEvidence">附到执行证据</button><button type="button" class="text-button" :disabled="busy" @click="evidenceFile = undefined">移除</button></div>
            </section>
            <button v-if="task.standard" type="button" class="secondary" :disabled="busy || !form.notes.trim()" @click="emit('assess')">{{ busy ? '处理中…' : '请 AI 按标准评估' }}</button>
            <div v-if="assessment" role="status" ref="reviewResult" class="coach-tip"><strong>{{ labels[assessment.verdict] }}</strong><p class="lines">{{ assessment.reason }}</p><p v-if="assessment.next" class="lines muted">下一步 · {{ assessment.next }}</p><p class="muted">保存后，这次反馈会用于推荐练习。</p></div>
          </div>
        </details>
        <label v-if="form.outcome === 'done'" class="check"><input v-model="confirmed" type="checkbox" required>{{ task.standard ? '我确认已达到任务标准' : '我确认已完成此任务' }}</label>
        <button class="primary" :disabled="busy">{{ busy ? '处理中…' : task.done ? '保存复习' : '保存结果' }}</button>
      </form>
    </details>
    <details v-if="history.length" class="quick"><summary>行动记录 · 实际 {{ elapsed }} 分钟</summary><ul>
      <li v-for="entry in history" :key="entry.id">{{ entry.date }} · {{ outcomes[entry.outcome] }}<template v-if="entry.outcome !== 'reopened'"> · {{ entry.minutes }} 分钟 {{ entry.notes }}</template><p v-if="entry.assessment" class="muted">{{ labels[entry.assessment.verdict] }} · {{ entry.assessment.reason }}</p></li>
    </ul></details>
    <template v-if="!task.done">
      <section v-if="supplementOpen" id="task-supplement" class="resource stack" aria-labelledby="task-supplement-title">
        <h3 id="task-supplement-title">补充当前任务</h3>
        <template v-if="supplement && activeGeneration(supplement)">
          <p role="status">{{ generationLabel(supplement) }}</p>
          <button type="button" class="text-button" :disabled="busy" @click="emit('command', supplement.id, 'cancel')">取消生成</button>
        </template>
        <template v-else>
          <p v-if="supplement?.error" class="notice error">{{ supplement.error }}</p>
          <div v-if="supplementPreview" class="stack">
            <p><strong>{{ supplementPreview.summary }}</strong></p>
            <p v-if="supplementPreview.firstStep" class="lines">第一步 · {{ supplementPreview.firstStep }}</p>
            <p v-if="supplementPreview.exercise" class="lines">练习 · {{ supplementPreview.exercise }}</p>
            <details v-if="supplementPreview.notes"><summary>预览补充资料</summary><p class="lines">{{ supplementPreview.notes }}</p></details>
            <button type="button" class="primary" :disabled="busy" @click="emit('applySupplement', supplement!.id)">应用到当前任务</button>
          </div>
          <form v-else class="stack" @submit.prevent="emit('supplement', supplementRequest.trim())">
            <label>想补充什么？<textarea v-model="supplementRequest" rows="3" maxlength="4000" :disabled="busy" placeholder="例如，补一个能看出变化的练习样例" required></textarea></label>
            <div class="row"><button type="submit" class="secondary" :disabled="busy || !supplementRequest.trim()">生成修改预览</button>
              <button v-if="supplement?.status === 'failed' || supplement?.status === 'cancelled'" type="button" class="text-button" :disabled="busy" @click="emit('command', supplement.id, 'retry')">重试</button></div>
          </form>
        </template>
      </section>
      <div class="task-preview-footer">
        <button type="button" class="text-button" aria-controls="task-supplement" :aria-expanded="supplementOpen" @click="openSupplement">还需要补充？</button>
        <button type="button" class="secondary" :disabled="busy" @click="startLearning">开始练习</button>
      </div>
    </template>
    <button v-else class="secondary" :disabled="busy" @click="emit('reopen')">重新开始任务</button>
  </section>
</template>
