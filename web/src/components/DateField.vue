<script setup lang="ts">
import { computed, ref } from 'vue'
import { dateAfter, todayInShanghai } from '../dates'

const value = defineModel<string>({ required: true })
const props = defineProps<{ label: string; min?: string; disabled?: boolean; mode?: 'date' | 'month' }>()
const open = ref(false)
const picker = ref<HTMLInputElement>()
const shortcut = ref<HTMLButtonElement>()
const today = todayInShanghai()
const presets = computed(() => props.mode === 'month' ? [
  { label: '上个月', date: dateAfter(today.slice(0, 7) + '-01', 0, -1).slice(0, 7) },
  { label: '本月', date: today.slice(0, 7) },
  { label: '下个月', date: dateAfter(today.slice(0, 7) + '-01', 0, 1).slice(0, 7) },
] : [
  { label: '当天', date: today },
  { label: '三天后', date: dateAfter(today, 3) },
  { label: '下周', date: dateAfter(today, 7) },
  { label: '下个月', date: dateAfter(today, 0, 1) },
  { label: '三个月后', date: dateAfter(today, 0, 3) },
])

function select(day: string) {
  if (!day || (props.min && day < props.min)) return
  value.value = day
  open.value = false
}

function selectPreset(day: string) {
  select(day)
  shortcut.value?.focus()
}

function selectNative(event: Event) {
  const input = event.target as HTMLInputElement
  select(input.value)
  input.value = value.value
}

function closeWithEscape(event: KeyboardEvent) {
  if (!open.value) return
  event.stopPropagation()
  open.value = false
  shortcut.value?.focus()
}

function closeOnBlur(event: FocusEvent) {
  if (!(event.currentTarget as HTMLElement).contains(event.relatedTarget as Node | null)) open.value = false
}

function calendar() {
  if (!picker.value) return
  try { picker.value.showPicker() }
  catch { open.value = true }
}
</script>

<template>
  <div class="date-field" @focusout="closeOnBlur" @keydown.esc="closeWithEscape">
    <div class="date-control">
      <button type="button" ref="shortcut" class="date-text" :aria-label="label + ' ' + value" :aria-expanded="open" :disabled="disabled" @click="open = !open">{{ value.replaceAll('-', '/') }} <span aria-hidden="true">⌄</span></button>
      <button type="button" class="calendar-button" :aria-label="'打开' + label + '日历'" :disabled="disabled" @click="calendar">▦</button>
      <input ref="picker" class="native-date" :type="mode ?? 'date'" tabindex="-1" :aria-label="label + ' 日历'" :value="value" :min="min" :disabled="disabled" @change="selectNative">
    </div>
    <div v-if="open" class="date-options" :aria-label="label + '快捷期限'">
      <button v-for="item in presets" :key="item.label" type="button" :disabled="!!min && item.date < min" @click="selectPreset(item.date)">{{ item.label }} <small>{{ item.date.replaceAll('-', '/') }}</small></button>
    </div>
  </div>
</template>
