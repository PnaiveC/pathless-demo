<script setup lang="ts">
import { ref } from 'vue'
import Ridge from './Ridge.vue'
import Mark from './Mark.vue'

const password = defineModel<string>({ required: true })
defineProps<{ busy: boolean; error: string }>()
defineEmits<{ submit: [] }>()
const reveal = ref(false)
</script>

<template>
  <main class="entrance">
    <section class="poster">
      <Ridge/>
      <Mark/>
      <div class="caption"><h2>每次练习，都有下文。</h2><p>沿着上次的反馈，继续今天的学习。</p></div>
    </section>
    <section class="access">
      <form :aria-busy="busy" @submit.prevent="$emit('submit')">
        <div class="kicker">PATHLESS　 /　 学习工作台</div>
        <h1>欢迎回来</h1>
        <label for="password">工作台密码</label>
        <div class="password">
          <input id="password" v-model="password" :type="reveal ? 'text' : 'password'" autocomplete="current-password"
            placeholder="输入密码" :aria-invalid="!!error" :readonly="busy" required>
          <button type="button" :aria-label="reveal ? '隐藏密码' : '显示密码'" @click="reveal = !reveal">{{ reveal ? '隐藏' : '显示' }}</button>
        </div>
        <p v-if="error" class="notice error" role="alert">{{ error }}</p>
        <button class="primary" :disabled="busy">{{ busy ? '正在登录…' : '进入工作台' }}　→</button>
        <a href="?trial=vue" class="try">
          <span><small>免登录体验课　·　约 3 分钟</small><strong>Vue 3 里的购物车总价</strong></span>
          <span aria-hidden="true">↗</span>
        </a>
      </form>
    </section>
  </main>
</template>