<script setup lang="ts">
import { computed } from 'vue'
import MarkdownIt from 'markdown-it'

const props = defineProps<{text: string; path?: string}>()
// Keep model HTML inert and avoid third-party requests from embedded media.
const markdown = new MarkdownIt({ html: false, linkify: false }).disable(['image', 'link', 'autolink'])
const formatted = computed(() => !props.path || /\.(md|markdown)$/i.test(props.path))
const content = computed(() => markdown.render(props.text))
</script>

<template>
  <div v-if="formatted" class="study-text" v-html="content"></div>
  <pre v-else>{{ text }}</pre>
</template>

<style scoped>
.study-text {line-height:1.85;overflow-wrap:anywhere;overflow-x:auto}
.study-text :deep(:is(h1,h2,h3,h4)) {font-size:1.1em;margin:1.3em 0 .5em}
.study-text :deep(p) {margin:.65em 0}
.study-text :deep(:is(ol,ul)) {padding-left:1.5em}
.study-text :deep(pre) {padding:1em;background:var(--wash);border-radius:10px;overflow:auto}
.study-text :deep(:is(td,th)) {border:1px solid var(--border);padding:.4em}
</style>
