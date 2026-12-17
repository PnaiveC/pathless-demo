<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import Mark from './Mark.vue'
import Ridge from './Ridge.vue'

const lessons = [
  {
    title: '让总价跟着数量变化',
    prompt: '每本笔记本 32 元。选一行代码补全 total，让它在数量变化时自动更新。',
    setup: 'const qty = ref(2)\nconst price = 32',
    options: ['ref(qty.value * price)', 'computed(() => qty.value * price)', 'computed(() => qty * price)'],
    answer: 1, variable: 'total',
    hints: ['ref 只保存了创建时的乘积。试着把数量改成 3，看看总价有没有跟上。', '', '在脚本里，qty 是一个 ref 对象。读取其中的数字需要 .value。'],
    success: 'computed 在求值时跟踪 qty.value。数量变化后，下次读取总价会得到新结果。'
  },
  {
    title: '找出真正会变化的值',
    prompt: '先只看数量。把 2 改成 3 时，哪个表达式会重新计算并返回 6？',
    setup: 'const qty = ref(2)', variable: 'doubled',
    options: ['computed(() => qty.value * 2)', 'ref(qty.value * 2)'],
    answer: 0, hints: ['', 'ref(2 * 2) 只会保留 4。试试把运算放进一个读取 qty.value 的函数中。'],
    success: '这里的函数每次重新计算都会读取最新的数量。现在把 2 换成商品单价，再试一次。'
  },
  {
    title: '把同一思路用到搜索里',
    prompt: '搜索框绑定了 query。希望输入变化时自动筛选书名，清空后展示全部。选出正确的实现。',
    setup: "const query = ref('')\nconst books = ['Vue 入门', 'CSS 设计', 'Vue 实战']", variable: 'results',
    options: ['ref(books.filter(b => b.includes(query.value)))', 'computed(() => books.filter(b => b === query.value))', 'computed(() => books.filter(b => b.includes(query.value)))'],
    answer: 2, hints: ['输入 Vue 后列表仍然有三本。这里保存了首次筛选的结果，没有跟踪后续输入。', '全等匹配要求完整书名。试着只输入 Vue，观察两本相关的书有没有留下。', ''],
    success: '你把计算属性用到了列表筛选。修改关键词和清空输入都能得到预期结果。'
  }
]
const key = 'pathless.vue.practice.v1'
const volatile = ref(false)
function load(): number[] {
  try {
    const data = JSON.parse(localStorage.getItem(key) || '[]')
    return Array.isArray(data) && data.every(i => Number.isInteger(i) && i >= 0 && i <= 2) ? data : []
  } catch { volatile.value = true; return [] }
}
const attempts = ref<number[]>(load())
function replay(log: number[]) {
  let index = 0
  const results: { index: number; correct: boolean }[] = []
  for (const i of log) {
    const item = lessons[index]
    if (!item || !item.options[i]) break
    const correct = i === item.answer
    results.push({index, correct})
    if (correct) index = [2, 0, 3][index]
    else if (index === 0) index = 1
  }
  return { index, results }
}
const progress = computed(() => replay(attempts.value))
const index = computed(() => progress.value.index)
const lesson = computed(() => lessons[index.value])
const choice = ref(-1)
const checked = ref(false)
const explanation = ref<HTMLElement>()
const qty = ref(2)
const query = ref('')
const books = ['Vue 入门', 'CSS 设计', 'Vue 实战']
const matching = computed(() => choice.value === 0 ? books : books.filter(b => choice.value === 1 ? b === query.value : b.includes(query.value)))
const total = computed(() => {
  if (index.value === 1) return choice.value === 0 ? qty.value * 2 : 4
  return [64, qty.value * 32, 'NaN'][choice.value]
})
const correct = computed(() => lesson.value?.answer === choice.value)
const confirmReset = ref(false)
const last = computed(() => progress.value.results.at(-1))
watch(attempts, value => {
  try { localStorage.setItem(key, JSON.stringify(value)) } catch { volatile.value = true }
})
function check() {
  if (choice.value < 0) return
  checked.value = true
  qty.value = 3
  query.value = 'Vue'
  nextTick(() => explanation.value?.scrollIntoView({block: 'nearest'}))
}
function proceed(reset = false) {
  attempts.value = reset ? [] : [...attempts.value, choice.value]
  confirmReset.value = checked.value = false
  choice.value = -1
  qty.value = 2
  query.value = ''
  window.scrollTo(0,0)
  document.getElementById('lesson')?.focus()
}
</script>

<template>
  <main class="lab">
    <header class="home-head"><Mark/><a href="./">返回工作台　→</a></header>
    <div class="lab-grid">
      <aside>
        <Ridge/>
        <div class="lab-route">
          <div class="kicker">VUE 3　 /　 体验课</div>
          <h2>理解计算属性</h2>
          <p v-for="i in [0,1,2].filter(i => i !== 1 || index === 1 || progress.results.some(r => r.index === 1))" :key="i" :class="{here: index === i}">
            {{ progress.results.some(r => r.index === i && r.correct) ? '✓' : i === index ? '→' : '○' }}　{{ ['购物车总价','补练 · 响应式依赖','迁移 · 书名搜索'][i] }}
          </p>
          <small>{{ volatile ? '浏览器未允许保存进度' : '每步结束后保存在此浏览器' }}</small>
          <button v-if="attempts.length && !confirmReset" class="text-button" @click="confirmReset = true">重新开始</button>
          <div v-if="confirmReset"><button class="danger" @click="proceed(true)">清除体验进度</button><button @click="confirmReset = false">取消</button></div>
        </div>
      </aside>
      <article id="lesson" tabindex="-1">
        <template v-if="lesson">
          <div class="kicker">{{ index === 1 ? '补练' : index === 2 ? '02　/　02' : '01　/　02' }}　·　交互练习</div>
          <h1>{{ lesson.title }}</h1>
          <p v-if="last && !last.correct" class="coach-tip">{{ index === 1 ? '上次的结果没有随数量正确更新。先简化成一道乘法题。' : '上次的筛选没有通过验证。试试用部分书名和空输入来检查。' }}</p>
          <p>{{ lesson.prompt }}</p>
          <pre>{{ lesson.setup }}
const {{ lesson.variable }} = <b>{{ lesson.options[choice] || '___' }}</b></pre>
          <button v-for="(option,i) in lesson.options" :key="option" class="option" :aria-pressed="choice === i" :disabled="checked" @click="choice = i">
            <span>{{ 'ABC'[i] }}</span><code>{{ option }}</code>
          </button>
          <div class="live">
            <template v-if="index === 2">
              <input v-model="query" placeholder="搜索书名" aria-label="搜索书名">
              <span>{{ choice < 0 ? '请选择实现' : matching.join('、') || '没有匹配项' }}</span>
            </template>
            <template v-else>
              <div class="row"><button aria-label="减少数量" :disabled="qty <= 1" @click="qty--">−</button>{{ qty }}<button aria-label="增加数量" :disabled="qty >= 9" @click="qty++">＋</button></div>
              <span>{{ index === 1 ? '两倍数量' : '总价' }}　<strong>{{ choice < 0 ? '—' : (index === 1 ? '' : '¥ ') + total }}</strong></span>
            </template>
          </div>
          <div v-if="checked" ref="explanation" class="coach-tip" role="status">
            <strong>{{ correct ? '验证通过' : '再看一个细节' }}</strong>
            <p>{{ correct ? lesson.success : lesson.hints[choice] }}</p>
          </div>
          <button v-if="!checked" class="primary" :disabled="choice < 0" @click="check">验证答案　→</button>
          <button v-else class="primary" @click="proceed()">{{ correct ? ['挑战下一题','回到购物车','查看学习小结'][index] : index === 0 ? '开始补练' : '再试一次' }}　→</button>
        </template>
        <template v-else>
          <div class="kicker">学习小结</div><h1>两次验证都通过了</h1>
          <p>你完成了购物车计算和书名筛选，共尝试 {{ attempts.length }} 次。</p>
          <div class="coach-tip"><strong>{{ progress.results.some(r => r.index === 1) ? '从补练到独立应用' : '从数字到列表' }}</strong>
          <p>两道题都用到了同一个规律。把会变化的输入放进计算属性的函数里读取，让 Vue 追踪这些依赖。</p></div>
          <h2>留给你的下一步</h2>
          <p>给购物车增加一个可修改的折扣率。保持数量不变，检查调整折扣后总价能否同步更新。</p>
          <a href="./">返回工作台，创建自己的目标 →</a>
        </template>
      </article>
    </div>
  </main>
</template>
