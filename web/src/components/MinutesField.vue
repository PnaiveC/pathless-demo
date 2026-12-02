<script setup lang="ts">
const value = defineModel<number>({ required: true })
defineProps<{ label: string }>()
const minutes = [5, 10, 15, 20, 25, 30, 40, 45, 50, 60, 75, 90, 120, 150, 180, 240, 300, 360, 480, 600, 720]
</script>

<template>
  <label>{{ label }}
    <select v-model.number="value" :aria-label="label">
      <option v-for="amount in [...new Set([...minutes, value])].sort((a, b) => a - b)" :key="amount" :value="amount">{{ amount }} 分钟</option>
    </select>
  </label>
</template>
