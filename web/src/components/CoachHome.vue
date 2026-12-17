<script setup lang="ts">
import { computed } from 'vue'
import type { Goal, GenerationJob } from '../types'
import { practiceOrder, reviewLabel, type LearningStep } from '../coach'
import Ridge from './Ridge.vue'

const props = defineProps<{ goals: Goal[]; steps: LearningStep[]; drafts: GenerationJob[]; busy: boolean }>()
defineEmits<{ open: [step: LearningStep]; plan: [id: string]; create: []; resume: []; trial: []; schedule: [] }>()
const idea = defineModel<string>({ required: true })
const chosen = defineModel<string>('chosen', { required: true })
const ordered = computed(() => practiceOrder(props.steps))
const goal = computed(() => props.goals.find(g => g.id === chosen.value)
  ?? props.goals.find(g => g.id === ordered.value[0]?.goalId) ?? props.goals[0])
const route = computed(() => props.steps.filter(s => s.goalId === goal.value?.id)
  .sort((a,b) => (a.date || '9999').localeCompare(b.date || '9999')))
const recent = computed(() => route.value.flatMap(step => step.evidence.map(entry => ({step,entry})))
  .sort((a,b) => b.entry.date.localeCompare(a.entry.date) || (b.entry.recordedAt || 0) - (a.entry.recordedAt || 0)).slice(0, 3))
const count = computed(() => route.value.filter(s => s.done).length)
const step = computed(() => ordered.value.find(s => s.goalId === goal.value?.id))
const visibleRoute = computed(() => {
  const current = step.value ? route.value.indexOf(step.value) : route.value.length
  const start = Math.max(0, Math.min(current - 1, route.value.length - 6))
  return route.value.slice(start, start + 6)
})
const review = computed(() => step.value && reviewLabel(step.value))
const blocked = computed(() => step.value?.outcome === 'blocked')
const skip = computed(() => ordered.value.find(s => s.goalId === goal.value?.id && !s.done && !reviewLabel(s) && s !== step.value))
const examples = ['用 Vue 3 做一个能搜索的书架', '用 Python 分析一份消费记录', '用 SQL 写出每周销售报表']
</script>

<template>
  <div class="coach">
    <header class="home-head">
      <h1>{{ goal ? '继续学习' : drafts.length ? '继续规划' : '你想学会什么？' }}</h1>
      <select v-if="goals.length > 1" aria-label="切换学习目标" :value="goal?.id" @change="chosen = ($event.target as HTMLSelectElement).value">
        <option v-for="g in goals" :key="g.id" :value="g.id">{{ g.title }}</option>
      </select>
      <button v-else-if="goal" class="text-button" @click="$emit('create')">＋ 新目标</button>
    </header>
    <section class="vista">
      <Ridge/>
      <div v-if="goal" class="brief">
        <div class="kicker">{{ review || (blocked ? '回到卡住的地方' : step ? '下一步' : '路线回顾') }}　/　{{ goal.title }}</div>
        <h2>{{ step?.title || (route.length ? '已走完当前安排' : '暂无练习安排') }}</h2>
        <p v-if="review">{{ step?.feedback?.next || step?.feedback?.reason }}</p>
        <p v-else-if="blocked">上次在这里遇到了困难。打开练习，告诉教练你卡在哪一步，获取补充讲解。</p>
        <p v-else>{{ step?.firstStep || step?.standard || goal.outcome }}</p>
        <div class="row">
          <button v-if="step" class="primary" :disabled="busy" @click="$emit('open', step)">{{ review ? '开始补练' : blocked ? '查看练习' : '继续学习' }}　→</button>
          <button v-else class="primary" :disabled="busy" @click="$emit('plan', goal.id)">查看学习路线　→</button>
          <button v-if="skip && review" class="text-button" :disabled="busy" @click="$emit('open', skip)">按原计划继续</button>
          <span v-else-if="step?.minutes && !review" class="muted">约 {{ step.minutes }} 分钟</span>
        </div>
      </div>
      <div v-else-if="drafts.length" class="brief">
        <div class="kicker">学习草稿</div><h2>{{ drafts[0].label || '新的学习路线' }}</h2>
        <button class="primary" :disabled="busy" @click="$emit('resume')">继续规划　→</button>
      </div>
      <form v-else class="brief" @submit.prevent="$emit('create')">
        <label for="idea" class="kicker">从一个想做出的作品开始</label>
        <textarea id="idea" v-model="idea" rows="3" maxlength="4000" placeholder="例如，四周内用 Vue 做一个能搜索的书架"></textarea>
        <button class="primary" :disabled="busy">设置学习条件　→</button>
      </form>
    </section>
    <div v-if="goal" class="columns">
      <section>
        <div class="home-head"><h2>学习路线</h2><button class="text-button" :disabled="busy" @click="$emit('plan', goal.id)">查看全部 →</button></div>
        <div class="row muted"><progress :value="count" :max="route.length || 1"></progress>已完成 {{ count }} / {{ route.length }} 步</div>
        <button v-for="item in visibleRoute" :key="item.id" class="track" :class="{current: step === item}" :disabled="busy" @click="$emit('open', item)">
          <i aria-hidden="true">{{ item.done ? '✓' : item === step ? '●' : '' }}</i>
          <span>{{ item.title }}</span><small>{{ reviewLabel(item) || (item.done ? '已完成' : item.outcome === 'blocked' ? '受阻' : item.date?.slice(5)) }}</small>
        </button>
      </section>
      <section>
        <div class="home-head"><h2>最近反馈</h2><button class="text-button" @click="$emit('schedule')">学习安排 →</button></div>
        <p v-if="!recent.length" class="muted">提交练习并保存评估后，这里会留下每一次反馈。需要补练的内容会优先出现在上方。</p>
        <button v-for="{step: item,entry} in recent" :key="entry.id" class="note" :disabled="busy" @click="$emit('open', item)">
          <small>{{ entry.date }}　{{ entry.assessment ? ({met:'达标',partial:'部分达标',insufficient:'证据不足'})[entry.assessment.verdict] : '学习记录' }}</small>
          <strong>{{ item.title }}</strong><span>{{ entry.assessment?.reason || entry.notes }}</span>
        </button>
      </section>
    </div>
    <div v-else-if="!drafts.length" class="columns">
      <section><h2>试试这些目标</h2>
        <button v-for="sample in examples" :key="sample" class="track" @click="idea = sample; $emit('create')">{{ sample }} <small>↗</small></button>
      </section>
      <section><h2>先体验一节课</h2><p class="muted">修改购物车里的商品数量，看看 Vue 如何计算总价。练习进度保存在此浏览器。</p>
        <button class="secondary" @click="$emit('trial')">Vue 3 · 响应式练习　→</button>
      </section>
    </div>
  </div>
</template>
