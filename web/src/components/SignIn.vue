<script setup lang="ts">
import { nextTick, ref } from 'vue'

const password = defineModel<string>({ required: true })
defineProps<{ busy: boolean; error: string }>()
defineEmits<{ submit: [] }>()
const reveal = ref(false)
const expanded = ref(false)
const field = ref<HTMLInputElement>()
let returning = false
try { returning = localStorage.getItem('pathless-visited') === 'yes' } catch { /* Storage can be disabled. */ }

async function start() {
  expanded.value = true
  await nextTick()
  field.value?.focus()
}
</script>

<template>
  <main class="sign-in" :class="{ expanded }">
    <div class="sign-in-brand"><i aria-hidden="true"></i>Pathless</div>
    <section class="sign-in-preview" aria-label="关于 Pathless">
      <div class="sign-in-example">
        <template v-if="returning">
          <p class="example-kicker">今日待办 · 示例</p>
          <p class="example-title">从下一步开始。</p>
          <div class="example-task"><span class="example-dot" aria-hidden="true"></span><div><small>Go 学习计划 · 25 分钟</small><strong>编写第一个命令行工具</strong></div></div>
        </template>
        <template v-else>
          <p class="example-title">把想做的事，<br>变成今天的行动。</p>
          <p>安排可执行的任务，把第一步和所需资料放在手边。</p>
        </template>
        <button class="sign-in-submit mobile-start" type="button" @click="start">开始使用 <span aria-hidden="true">→</span></button>
      </div>
    </section>
    <section class="sign-in-access" aria-labelledby="sign-in-title">
      <form class="sign-in-form" :aria-busy="busy" @submit.prevent="$emit('submit')">
        <header>
          <h1 id="sign-in-title">登录工作台</h1>
          <p>查看今天要做的事，继续推进你的目标。</p>
        </header>
        <div class="sign-in-field">
          <label for="workbench-password">工作台密码</label>
          <div class="sign-in-input">
            <input id="workbench-password" ref="field" v-model="password" :type="reveal ? 'text' : 'password'"
              autocomplete="current-password" :aria-invalid="error ? 'true' : undefined"
              :aria-describedby="error ? 'sign-in-error' : undefined" :readonly="busy" required>
            <button type="button" @click="reveal = !reveal">{{ reveal ? '隐藏密码' : '显示密码' }}</button>
          </div>
          <p v-if="error" id="sign-in-error" class="sign-in-error" role="alert">{{ error }}</p>
        </div>
        <button class="sign-in-submit" :disabled="busy">
          {{ busy ? '正在登录…' : '进入工作台' }}<span aria-hidden="true">→</span>
        </button>
      </form>
    </section>
  </main>
</template>

<style scoped>
.sign-in{position:relative;min-height:100dvh;display:grid;grid-template-columns:minmax(0,6fr) minmax(360px,5fr);background:var(--canvas);color:var(--ink)}
.sign-in-access{position:relative;display:grid;place-items:center;padding:108px clamp(28px,7vw,100px) 86px}
.sign-in-brand{position:absolute;z-index:1;top:36px;left:clamp(28px,5vw,76px);display:flex;align-items:center;gap:12px;font-size:24px;font-weight:760;letter-spacing:-.055em}
.sign-in-brand i{width:24px;height:24px;border:3px solid var(--blue);border-width:0 3px 3px 0;transform:rotate(45deg) translate(-3px,-3px);border-radius:3px}
.sign-in-form{width:min(100%,380px);display:grid;gap:26px;animation:arrive .24s ease-out both}
.sign-in-form h1{font-size:clamp(33px,4vw,48px);letter-spacing:-.055em}
.sign-in-form header p{margin-top:12px;color:var(--muted)}
.sign-in-field{display:grid;gap:8px}
.sign-in-field label{font-weight:650}
.sign-in-input{display:flex;align-items:center;border:1px solid var(--border);border-radius:10px;background:var(--surface)}
.sign-in-input:focus-within{border-color:var(--blue);box-shadow:0 0 0 2px var(--blue)}
.sign-in-input input{min-width:0;flex:1;min-height:50px;border:0;border-radius:inherit;padding:10px 14px;background:transparent;outline:none}
.sign-in-input button{flex:none;margin-right:3px;min-height:44px;font-size:13px;color:var(--link)}
.sign-in-error{color:var(--error-ink);font-size:14px}
.sign-in-submit{min-height:52px;background:var(--blue);color:var(--on-blue);padding:10px 16px;display:flex;align-items:center;justify-content:space-between;font-weight:700;border-radius:10px;transition:filter .16s}
.sign-in-submit span{font-size:23px;line-height:1}
.sign-in-preview{display:grid;place-items:center;position:relative;overflow:hidden;isolation:isolate;margin:18px 0 18px 18px;border:1px solid var(--border);border-radius:25px;padding:100px clamp(24px,6vw,92px) 52px;background:radial-gradient(ellipse at 85% 80%,var(--glow),transparent 67%),linear-gradient(148deg,var(--surface),var(--pale))}
.sign-in-preview::before{content:"";position:absolute;z-index:-1;inset:0;background:linear-gradient(var(--grid) 1px,transparent 1px),linear-gradient(90deg,var(--grid) 1px,transparent 1px);background-size:38px 38px;mask-image:linear-gradient(150deg,transparent 20%,black)}
.sign-in-preview::after{content:"";position:absolute;z-index:-1;width:min(80%,620px);aspect-ratio:1;bottom:-34%;right:-22%;border:1px solid var(--grid);border-radius:24%;transform:rotate(37deg);box-shadow:0 0 0 32px var(--grid),0 0 0 68px var(--grid)}
.sign-in-example{width:min(100%,470px)}
.example-kicker,.sign-in-example>p:not(.example-title){color:var(--muted)}
.example-title{font-size:clamp(30px,4.1vw,54px);font-weight:730;line-height:1.2;letter-spacing:-.055em;text-wrap:balance;margin:15px 0 25px}
.example-task{display:flex;align-items:center;gap:13px;background:var(--surface);padding:15px 17px;border:1px solid var(--border);border-radius:13px}
.example-task div{display:grid;gap:2px}
.example-task small{color:var(--muted)}
.example-dot{width:18px;height:18px;flex:none;border:1px solid var(--link);border-radius:50%}
.mobile-start{display:none}
@keyframes arrive{from{transform:translateY(8px)}to{transform:translateY(0)}}
@media(max-width:790px){
  .sign-in{display:block;padding:70px 14px 16px}
  .sign-in-access{display:none;padding:26px 12px}
  .sign-in-brand{top:22px;left:26px}
  .sign-in-preview{margin:0;padding:32px 22px;min-height:300px}
  .mobile-start{display:flex;margin-top:24px;width:100%}
  .expanded .sign-in-access{display:grid}
  .expanded .mobile-start{display:none}
  .sign-in:has(.sign-in-error) .sign-in-access{display:grid}
}
@media(prefers-reduced-motion:reduce){.sign-in-form{animation:none}.sign-in-submit{transition:none}}
</style>
