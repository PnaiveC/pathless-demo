<script setup lang="ts">
import { computed, ref } from 'vue'
import type { AgentState } from '../agentClient'
import { extractPlanSource } from '../planSource'
import DateField from './DateField.vue'
import MinutesField from './MinutesField.vue'
import type { Activity, Assessment, Pack, Task, ResultForm, Worksheet } from '../types'

const props = defineProps<{
  task: Task; name: string; busy: boolean; error: string; message: string; pack?: Pack
  assessment?: Assessment; history: Activity[]; elapsed: number; form: ResultForm; connection: AgentState; worksheet?: Worksheet
  agentAction?: 'open' | 'template' | 'worksheet' | 'link'
}>()
const movedDate = defineModel<string>('movedDate', { required: true })
const confirmed = defineModel<boolean>('confirmed', { required: true })
const emit = defineEmits<{
  close: []; move: []; assess: []; invalidate: []; save: []; prepare: []; copy: []; agent: []; feedback: [value: string]
  local: []; download: [url: string]; worksheet: []; saveWorksheet: []; reopen: []
}>()

const notesLimit = 4000
const evidenceFile = ref<{ name: string; text: string; truncated: boolean }>()
const evidenceError = ref('')
const resultPanel = ref<HTMLDetailsElement>()
function showResult() {
  const panel = resultPanel.value
  if (!panel) return
  panel.open = true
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

const outcomes: Record<string, string> = { done: '完成', partial: '部分完成', blocked: '受阻', notDone: '未做', reopened: '重新开始' }
const labels = { met: '证据支持达标', partial: '部分达标', insufficient: '证据不足' }
const feelings = { easy: '轻轻松松', simple: '游刃有余', medium: '一般般', difficult: '有点难', crazy: '难度过高' }
</script>

<template>
  <section class="sheet task-sheet" role="dialog" aria-modal="true" aria-labelledby="task-title">
    <div class="sheet-head"><div><p class="eyebrow">{{ name }}</p><h2 id="task-title">{{ task.title }}</h2></div><div class="row">
      <button v-if="!task.done" class="secondary" :disabled="busy" @click="showResult">记录结果</button>
      <button class="close" aria-label="关闭" :disabled="busy" @click="emit('close')">×</button>
    </div></div>
    <p v-if="error && !agentAction" class="notice error" role="alert">{{ error }}</p><p v-if="message && !agentAction" class="notice" role="status">{{ message }}</p>
    <div v-if="pack" class="resource">
      <h3>开始执行</h3><p class="lines">{{ pack.firstStep }}</p><p class="lines">{{ pack.exercise }}</p>
    </div>
    <div v-if="task.standard" class="resource"><h3>完成标准</h3><p class="lines">{{ task.standard }}</p></div>
    <section v-if="task.links?.length" class="resource">
      <h3>相关链接</h3><ul class="links"><li v-for="link in task.links" :key="link"><a :href="link" target="_blank" rel="noopener noreferrer">{{ link }}</a>
        <button v-if="task.date" class="text-button" :disabled="busy" @click="emit('download', link)">发送文件到 Agent</button></li></ul>
      <p v-if="agentAction === 'link' && (message || error)" class="notice" :class="{ error }" :role="error ? 'alert' : 'status'">{{ error || message }}</p>
    </section>
    <div v-if="pack && (pack.template || pack.reference)" class="resource">
      <h3>资料与工具</h3>
      <a v-if="pack.reference" :href="pack.reference" target="_blank" rel="noopener noreferrer">Go 官方参考</a>
      <details v-if="pack.template">
        <summary>本地模板</summary><pre>{{ pack.template }}</pre><div class="row">
        <button class="secondary" :disabled="busy" @click="emit('copy')">复制模板</button>
        <button v-if="task.date && pack.templatePath" class="secondary" :disabled="busy" @click="emit('agent')">发送模板到 Agent</button>
      </div></details>
      <p v-if="agentAction === 'template' && (message || error)" class="notice" :class="{ error }" :role="error ? 'alert' : 'status'">{{ error || message }}</p>
    </div>
    <button v-if="!pack" class="secondary" :disabled="busy" @click="emit('prepare')">准备材料</button>
    <section class="resource">
      <h3>打印练习</h3>
      <button v-if="!worksheet" class="secondary" :disabled="busy" @click="emit('worksheet')">生成练习单</button>
      <template v-else>
        <details><summary>{{ worksheet.title }} · AI 生成 · {{ worksheet.problems.length }} 道题</summary>
          <ol><li v-for="(item, index) in worksheet.problems" :key="index" class="lines">{{ item.question }}
            <details><summary>答案与解析</summary><p class="lines">{{ item.solution }}</p></details>
          </li></ol>
        </details>
        <button v-if="task.date" class="secondary" :disabled="busy" @click="emit('saveWorksheet')">发送练习单到 Agent</button>
      </template>
      <p v-if="agentAction === 'worksheet' && (message || error)" class="notice" :class="{ error }" :role="error ? 'alert' : 'status'">{{ error || message }}</p>
    </section>
    <section class="resource desktop-handoff">
      <div><h3>桌面 Agent</h3><p class="muted">{{ connection === 'offline' ? '启动 Pathless Agent 后可在桌面管理本地材料。' : '在桌面预览、添加和打开此任务的本地文件。' }}</p></div>
      <button class="secondary" :disabled="busy" @click="emit('local')">在 Agent 打开 <span aria-hidden="true">↗</span></button>
      <p v-if="agentAction === 'open' && (message || error)" class="notice handoff-status" :class="{ error }" :role="error ? 'alert' : 'status'">{{ error || message }}</p>
    </section>
    <div v-if="!task.startFeedback && !task.done && pack" class="row feedback">
      <button class="text-button" :disabled="busy" @click="emit('feedback', 'ready')">能直接开始</button>
      <select aria-label="还需准备的内容" :disabled="busy" @change="emit('feedback', ($event.target as HTMLSelectElement).value)"><option value="" selected disabled>还需准备</option><option>资料</option><option>文件</option><option>步骤</option><option>其他</option></select>
    </div>
    <details v-if="!task.done" ref="resultPanel" class="quick result-record">
      <summary>记录结果</summary>
      <form class="stack" @submit.prevent="emit('save')">
        <label>执行证据<textarea v-model="form.notes" rows="3" :maxlength="notesLimit" placeholder="如果不好判断做的怎么样或者希望有更准确评估、安排，您可补充相关记录，让我为您评估" @input="emit('invalidate')"></textarea></label>
        <label>选取本地成果（TXT、Markdown 或 PDF）<input type="file" accept=".txt,.md,.pdf" :disabled="busy || readingEvidence" @change="readEvidence"></label>
        <p v-if="evidenceError" class="notice error" role="alert">{{ evidenceError }}</p>
        <section v-if="evidenceFile" class="resource stack">
          <label>成果摘录 · {{ evidenceFile.name }}<textarea v-model="evidenceFile.text" :maxlength="evidenceRoom" rows="4" :disabled="busy"></textarea></label>
          <p v-if="evidenceFile.truncated" class="muted">摘录有截取，可以在剩余 {{ evidenceRoom }} 字符内调整要提交的内容。</p>
          <div class="row"><button type="button" class="secondary" :disabled="busy || !evidenceFile.text.trim() || evidenceFile.text.trim().length > evidenceRoom" @click="addEvidence">附到执行证据</button><button type="button" class="text-button" :disabled="busy" @click="evidenceFile = undefined">移除</button></div>
        </section>
        <div class="row">
          <label>结果<select v-model="form.outcome" aria-label="结果"><option v-for="(label, value) in outcomes" :key="value" :value="value">{{ label }}</option></select></label>
          <MinutesField v-if="form.outcome !== 'notDone'" v-model="form.minutes" label="实际分钟" />
          <label>感觉怎么样<select v-model="form.feeling" aria-label="感觉怎么样" @change="emit('invalidate')"><option value="">可选</option><option v-for="(label, value) in feelings" :key="value" :value="value">{{ label }}</option></select></label>
        </div>
        <button v-if="task.standard" type="button" class="secondary" :disabled="busy || !form.notes.trim()" @click="emit('assess')">请 AI 按标准评估</button>
        <div v-if="assessment" class="resource"><strong>{{ labels[assessment.verdict] }}</strong><p class="lines">{{ assessment.reason }}</p><p v-if="assessment.next" class="lines muted">{{ assessment.next }}</p></div>
        <label v-if="form.outcome === 'done'" class="check"><input v-model="confirmed" type="checkbox" required>{{ task.standard ? '我确认已达到任务标准' : '我确认已完成此任务' }}</label>
        <button class="primary" :disabled="busy">保存结果</button>
      </form>
    </details>
    <details v-if="history.length" class="quick"><summary>行动记录 · 实际 {{ elapsed }} 分钟</summary><ul>
      <li v-for="entry in history" :key="entry.id">{{ entry.date }} · {{ entry.outcome === 'practice' ? '历史复习记录' : outcomes[entry.outcome] }}<template v-if="entry.outcome !== 'reopened'"> · {{ entry.minutes }} 分钟 {{ entry.notes }}</template><p v-if="entry.assessment" class="muted">{{ labels[entry.assessment.verdict] }} · {{ entry.assessment.reason }}</p></li>
    </ul></details>
    <details v-if="!task.done" class="quick"><summary>修改安排日期</summary><form class="row" @submit.prevent="emit('move')"><DateField v-model="movedDate" label="调整日期" /><button class="secondary" :disabled="busy || movedDate === task.date">保存日期</button></form></details>
    <button v-else class="secondary" :disabled="busy" @click="emit('reopen')">重新开始任务</button>
  </section>
</template>
