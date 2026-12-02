<script setup lang="ts">
import { ref } from 'vue'
import { agentAvailable } from '../agentClient'
import DateField from './DateField.vue'
import MinutesField from './MinutesField.vue'
import type { Activity, Assessment, Pack, Task, ResultForm } from '../types'

defineProps<{
  task: Task; name: string; busy: boolean; error: string; message: string; pack?: Pack
  assessment?: Assessment; history: Activity[]; elapsed: number; form: ResultForm
}>()
const movedDate = defineModel<string>('movedDate', { required: true })
const confirmed = defineModel<boolean>('confirmed', { required: true })
const emit = defineEmits<{
  close: []; move: []; assess: []; invalidate: []; save: []; prepare: []; copy: []; agent: []; feedback: [value: string]
}>()

const agentState = ref('')
async function checkAgent(event: Event) {
  if (!(event.target as HTMLDetailsElement).open) return
  agentState.value = '正在检测本地连接'
  agentState.value = await agentAvailable() ? 'Agent 可连接' : 'Agent 未连接，可复制模板'
}
const outcomes: Record<string, string> = { done: '完成', partial: '部分完成', blocked: '受阻', notDone: '未做' }
const labels = { met: '证据支持达标', partial: '部分达标', insufficient: '证据不足' }
const feelings = { easy: '轻轻松松', simple: '游刃有余', medium: '一般般', difficult: '有点难', crazy: '难度过高' }
</script>

<template>
  <section class="sheet task-sheet" role="dialog" aria-modal="true" aria-labelledby="task-title">
    <div class="sheet-head"><div><p class="eyebrow">{{ name }}</p><h2 id="task-title">{{ task.title }}</h2></div><button class="close" aria-label="关闭" :disabled="busy" @click="emit('close')">×</button></div>
    <p v-if="error" class="notice error" role="alert">{{ error }}</p><p v-if="message" class="notice" role="status">{{ message }}</p>
    <div v-if="task.standard" class="resource"><h3>完成标准</h3><p class="lines">{{ task.standard }}</p></div>
    <section v-if="task.links?.length" class="resource">
      <h3>相关链接</h3><ul class="links"><li v-for="link in task.links" :key="link"><a :href="link" target="_blank" rel="noopener noreferrer">{{ link }}</a></li></ul>
    </section>
    <div v-if="pack" class="resource">
      <h3>开始这里</h3><p class="lines">{{ pack.firstStep }}</p><p class="lines">{{ pack.exercise }}</p>
      <a v-if="pack.reference" :href="pack.reference" target="_blank" rel="noopener noreferrer">Go 官方参考</a>
      <details v-if="pack.template" @toggle="checkAgent">
        <summary>本地模板</summary><p v-if="agentState" class="muted" role="status">{{ agentState }}</p><pre>{{ pack.template }}</pre><div class="row">
        <button class="secondary" :disabled="busy" @click="emit('copy')">复制模板</button>
        <button class="secondary" :disabled="busy" @click="emit('agent')">在 Agent 中预览</button>
      </div></details>
    </div>
    <button v-else class="secondary" :disabled="busy" @click="emit('prepare')">准备材料</button>
    <div v-if="!task.startFeedback && !task.done && pack" class="row feedback">
      <button class="text-button" :disabled="busy" @click="emit('feedback', 'ready')">能直接开始</button>
      <select aria-label="还需准备的内容" :disabled="busy" @change="emit('feedback', ($event.target as HTMLSelectElement).value)"><option value="" selected disabled>还需准备</option><option>资料</option><option>文件</option><option>步骤</option><option>其他</option></select>
    </div>
    <details v-if="!task.done" class="quick">
      <summary>记录结果</summary>
      <form class="stack" @submit.prevent="emit('save')">
        <label>执行证据<textarea v-model="form.notes" rows="3" maxlength="4000" placeholder="如果不好判断做的怎么样或者希望有更准确评估、安排，您可补充相关记录，让我为您评估" @input="emit('invalidate')"></textarea></label>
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
      <li v-for="entry in history" :key="entry.id">{{ entry.date }} · {{ entry.outcome === 'practice' ? '历史复习记录' : outcomes[entry.outcome] }} · {{ entry.minutes }} 分钟 {{ entry.notes }}<p v-if="entry.assessment" class="muted">{{ labels[entry.assessment.verdict] }} · {{ entry.assessment.reason }}</p></li>
    </ul></details>
    <details v-if="!task.done" class="quick"><summary>修改安排日期</summary><form class="row" @submit.prevent="emit('move')"><DateField v-model="movedDate" label="调整日期" /><button class="secondary" :disabled="busy || movedDate === task.date">保存日期</button></form></details>
  </section>
</template>
