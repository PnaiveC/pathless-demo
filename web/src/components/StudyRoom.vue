<script setup lang="ts">
import { computed, ref, nextTick } from 'vue'
import Mark from './Mark.vue'
import Ridge from './Ridge.vue'
import type { Task } from '../types'

type Question = {
  title: string; prompt: string; setup: string; options: string[]; answer: number
  hints: string[]; feedback: string[]; explanation: string; inputs: string[]; outputs: string[]
}
type Course = {
  version: string; sequence: number; events: number[]; questions: Question[]
  index?: number; hints?: number; choice?: number
}
const props = defineProps<{task: Task; api: <T>(path: string, body: object) => Promise<T>}>()
defineEmits<{back: []; practice: []}>()
const course = ref<Course>()
const stage = computed(() => course.value?.index ?? 0)
const q = computed(() => course.value?.questions[stage.value])
const hints = computed(() => course.value?.hints ?? 0)
const checked = computed(() => (course.value?.choice ?? -1) >= 0)
const selected = ref(-1)
const sample = ref(0)
const busy = ref(false)
const error = ref('')
const panel = ref<HTMLElement>()
const feedback = ref<HTMLElement>()
const labels = ['动手试一试', '拆开练一步', '换个场景']
const attempts = computed(() => {
  const log: {question: Question; choice: number; helped: boolean; correct: boolean}[] = []
  let index = 0, helped = false
  for (const event of course.value?.events || []) {
    if (event === 3) helped = true
    else if (event === 4) helped = false
    else {
      const question = course.value!.questions[index]
      const correct = event === question.answer
      log.push({question, choice: event, helped, correct})
      index = correct ? [2,0,3][index] : [1,1,2][index]
    }
  }
  return log
})
async function send(event?: number) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    const data = course.value
    const response = await props.api<Course>('/tasks/' + props.task.id + '/lesson',
      event === undefined ? {} : {version: data?.version, sequence: data?.sequence, event})
    course.value = response
    if (event !== 3 && !(event === undefined && data?.version === response.version && data?.sequence === response.sequence))
      selected.value = response.choice ?? -1
    if (event !== undefined && event < 3) {
      await nextTick()
      feedback.value?.scrollIntoView({block:'nearest'})
    }
    if (event === 4) {
      sample.value = 0
      await nextTick()
      panel.value?.focus()
      window.scrollTo(0, 0)
    }
  } catch (e) { error.value = e instanceof Error ? e.message : '暂时无法连接，请重试' }
  finally { busy.value = false }
}
send()
</script>

<template>
  <main class="lab study">
    <header class="home-head"><Mark/><button class="text-button" @click="$emit('back')">返回工作台　→</button></header>
    <div class="lab-grid">
      <aside>
        <Ridge/>
        <div class="lab-route">
          <div class="kicker">互动练习 · {{ task.minutes || 15 }} 分钟任务</div>
          <h2>{{ task.title }}</h2>
          <p v-for="(label,i) in labels" v-show="i !== 1 || stage === 1 || attempts.some(a => !a.correct)" :key="label" :class="{here:stage === i}">
            {{ stage === i ? '→' : attempts.some(a => a.question === course?.questions[i] && a.correct) ? '✓' : '○' }}　{{ label }}
          </p>
          <small>练习按模型答案判定，未运行代码。提交后自动保存进度。</small>
          <button class="text-button" @click="$emit('practice')">任务资料与作品提交 ↗</button>
        </div>
      </aside>
      <article ref="panel" tabindex="-1">
        <template v-if="!course && busy">
          <div class="kicker">正在准备互动练习</div>
          <h2>{{ task.title }}</h2>
          <progress aria-label="生成练习中"></progress>
          <p role="status">正在根据目标和基础准备问题、提示和示例。可以先返回工作台。</p>
        </template>
        <template v-if="q">
          <div class="kicker">{{ labels[stage] }}　·　单选</div>
          <h1>{{ q.title }}</h1>
          <p>{{ q.prompt }}</p>
          <pre>{{ q.setup }}</pre>
          <button v-for="(option,i) in q.options" :key="i" class="option" :aria-pressed="selected === i"
            :disabled="busy || checked" @click="selected = i"><span>{{ 'ABC'[i] }}</span><code>{{ option }}</code></button>
          <p v-for="hint in q.hints.slice(0,hints)" :key="hint" class="notice">{{ hint }}</p>
          <div v-if="!checked" class="row">
            <button class="primary" :disabled="busy || selected < 0" @click="send(selected)">验证答案</button>
            <button v-if="hints < 2" class="text-button" :disabled="busy" @click="send(3)">{{ hints ? '再给一点提示' : '给个方向' }}</button>
          </div>
          <template v-else>
            <div ref="feedback" class="notice" role="status"><strong>{{ selected === q.answer ? '答对了' : '再想一想' }}</strong>
              <p>{{ q.feedback[selected] }}</p>
            </div>
            <button class="primary" :disabled="busy" @click="send(4)">{{ selected === q.answer ? ['换个场景 →','回到原题 →','查看小结 →'][stage] : stage === 0 ? '拆开练一步 →' : '再试一次' }}</button>
            <details :key="course?.sequence">
              <summary>查看解析与输入输出示例</summary>
              <p>{{ q.explanation }}</p>
              <div class="live"><select v-model="sample" aria-label="选择示例输入"><option v-for="(input,i) in q.inputs" :key="i" :value="i">{{ input }}</option></select>
                <output>→ {{ q.outputs[sample] }}</output></div>
              <small>模型推演示例</small>
            </details>
          </template>
        </template>
        <template v-else-if="course">
          <div class="kicker">练习小结　/　已保存</div>
          <h1>把刚才的做法用到作品里</h1>
          <details v-for="(a,i) in attempts" :key="i">
            <summary>{{ a.correct ? a.helped ? '提示后答对' : '无提示答对' : '已回练' }}　·　{{ a.question.title }}</summary>
            <p>{{ a.question.prompt }}</p><pre>{{ a.question.options[a.choice] }}</pre>
            <p>{{ a.question.feedback[a.choice] }}</p>
          </details>
          <h2>下一次挑战</h2>
          <p>{{ task.standard || task.title }}</p>
          <p class="muted">作品是否符合要求还需单独验证。</p>
          <button class="primary" @click="$emit('practice')">查看任务并提交作品 →</button>
        </template>
        <div v-if="error" role="alert" class="notice error">{{ error }}
          <button class="text-button" :disabled="busy" @click="send()">重新载入</button>
        </div>
      </article>
    </div>
  </main>
</template>

<style scoped>
.study {overflow-wrap:anywhere}
.study h1 {font-size:clamp(22px,3vw,30px);line-height:1.4}
.study pre,.study code,.study p {white-space:pre-wrap;overflow-wrap:anywhere;min-width:0}
.study details {border-top:1px solid var(--border);padding:14px 0}
.study summary {cursor:pointer;color:var(--link)}
.study details p,.study .live {margin-top:12px;line-height:1.8}
.study select {max-width:100%}
.study progress {accent-color:var(--blue);width:100%}
</style>
