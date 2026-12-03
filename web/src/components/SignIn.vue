<script setup lang="ts">
import { ref } from 'vue'

const password = defineModel<string>({ required: true })
defineProps<{ busy: boolean; error: string }>()
defineEmits<{ submit: [] }>()
const reveal = ref(false)
</script>

<template>
  <main class="sign-in">
    <section class="sign-in-access" aria-labelledby="sign-in-title">
      <div class="sign-in-brand"><i aria-hidden="true"></i>Pathless</div>
      <form class="sign-in-form" :aria-busy="busy" @submit.prevent="$emit('submit')">
        <header>
          <h1 id="sign-in-title">登录工作台</h1>
          <p>查看今天要做的事，继续推进你的目标。</p>
        </header>
        <div class="sign-in-field">
          <label for="workbench-password">工作台密码</label>
          <div class="sign-in-input">
            <input id="workbench-password" v-model="password" :type="reveal ? 'text' : 'password'"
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
    <div class="sign-in-preview" aria-hidden="true">
      <div class="sign-in-example">
        <div class="example-kicker"><i></i> 今日待办</div>
        <p class="example-title">专注下一步。</p>
        <div class="example-task">
          <span class="example-dot"></span>
          <div><small>Go 学习计划</small><strong>编写第一个命令行工具</strong></div>
          <span class="example-arrow">↗</span>
        </div>
        <div class="example-task example-done">
          <span class="example-dot">✓</span>
          <div><small>已完成</small><strong>准备本地开发环境</strong></div>
        </div>
      </div>
    </div>
  </main>
</template>

<style scoped>
.sign-in{min-height:100dvh;display:grid;grid-template-columns:minmax(360px,5fr) minmax(0,6fr);background:#f8faf9;color:#172d29}
.sign-in-access{position:relative;display:grid;place-items:center;padding:108px clamp(28px,7vw,100px) 86px}
.sign-in-brand{position:absolute;top:36px;left:clamp(28px,5vw,76px);display:flex;align-items:center;gap:12px;font-size:24px;font-weight:760;letter-spacing:-.055em}
.sign-in-brand i{width:24px;height:24px;border:3px solid #16705d;border-width:0 3px 3px 0;transform:rotate(45deg) translate(-3px,-3px);border-radius:3px}
.sign-in-form{width:min(100%,380px);display:grid;gap:26px;animation:arrive .24s ease-out both}
.sign-in-form h1{font-size:clamp(33px,4vw,48px);letter-spacing:-.055em}
.sign-in-form header p{margin-top:12px;color:#49605a}
.sign-in-field{display:grid;gap:8px}
.sign-in-field label{font-weight:650}
.sign-in-input{display:flex;align-items:center;border:1px solid #a9bdb5;border-radius:10px;background:white}
.sign-in-input:focus-within{border-color:#16705d;box-shadow:0 0 0 2px #16705d}
.sign-in-input input{min-width:0;flex:1;min-height:50px;border:0;border-radius:inherit;padding:10px 14px;background:transparent;outline:none}
.sign-in-input button{flex:none;margin-right:3px;min-height:44px;font-size:13px;color:#176251}
.sign-in-error{color:#a23227;font-size:14px}
.sign-in-submit{min-height:52px;background:#12624f;color:white;padding:10px 16px;display:flex;align-items:center;justify-content:space-between;font-weight:700;border-radius:10px;transition:background .16s}
.sign-in-submit:hover:not(:disabled){background:#0d4e3e}
.sign-in-submit span{font-size:23px;line-height:1}
.sign-in-preview{display:grid;place-items:center;position:relative;overflow:hidden;isolation:isolate;margin:18px 18px 18px 0;border-radius:25px;background:#122f2a;color:#f3fbf5;padding:44px clamp(24px,6vw,92px)}
.sign-in-preview::before{content:"";position:absolute;z-index:-1;width:min(82%,660px);aspect-ratio:1;top:-20%;right:-21%;border:1px solid #65978755;border-radius:24%;transform:rotate(35deg);box-shadow:0 0 0 32px #65978720,0 0 0 65px #65978717,0 0 0 102px #65978712,0 0 0 144px #6597870c}
.sign-in-example{width:min(100%,470px)}
.example-kicker{display:flex;align-items:center;gap:10px;color:#b9dfca;font-size:14px}
.example-kicker i{width:8px;height:8px;border-radius:50%;background:#87dfb3}
.example-title{font-size:clamp(38px,5.5vw,78px);font-weight:730;line-height:1.12;letter-spacing:-.075em;margin:15px 0 33px}
.example-task{display:flex;align-items:center;gap:13px;background:#f2f8f1;color:#19392f;padding:15px 17px;border-radius:13px}
.example-task div{display:grid;gap:2px}
.example-task small{color:#46675a}
.example-dot{width:23px;height:23px;flex:none;display:grid;place-items:center;border:1px solid #5c8b76;border-radius:50%;font-size:13px}
.example-arrow{margin-left:auto;font-size:21px}
.example-done{margin-top:10px;background:#24473e;color:#e7f5ec}
.example-done small{color:#c4e2d1}
@keyframes arrive{from{transform:translateY(8px)}to{transform:translateY(0)}}
@media(max-width:790px){
  .sign-in{grid-template-columns:1fr}
  .sign-in-access{min-height:100dvh;padding:108px 26px 70px}
  .sign-in-brand{top:29px;left:26px}
  .sign-in-preview{display:none}
}
@media(prefers-reduced-motion:reduce){.sign-in-form{animation:none}.sign-in-submit{transition:none}}
</style>
