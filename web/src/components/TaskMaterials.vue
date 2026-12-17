<script setup lang="ts">
import StudyText from './StudyText.vue'
import { computed, ref } from 'vue'
import { activeGeneration, generationLabel } from '../generation'
import type { MaterialRequestState } from '../generation'
import type { GenerationJob, MaterialBundle, MaterialOperation, Pack, SyncState, Task, Worksheet } from '../types'

const props = defineProps<{
  task: Task; pack?: Pack; worksheet?: Worksheet; bundles: MaterialBundle[]; jobs: GenerationJob[]
  requests: MaterialRequestState
  syncState: SyncState; busy: boolean; syncMessage: string; conflict: boolean
}>()
const emit = defineEmits<{
  prepare: []; sync: []; alternate: []; generate: [operation: MaterialOperation, regenerate: boolean]
  command: [id: string, action: 'cancel' | 'retry']
}>()
const issue = ref('')
const syncLabels: Record<SyncState, string> = {
  disconnected: 'Agent 待连接', pending: '待同步', syncing: '正在同步', synced: '已同步', updated: '资料已更新', failed: '同步失败',
}
const links = computed(() => {
  const sources = new Map((props.pack?.webSources ?? []).map(item => [item.url, item]))
  return Array.from(new Set([...(props.task.links ?? []), ...(props.pack?.reference ? [props.pack.reference] : [])])).map(url => {
    const source = sources.get(url)
    const parsed = new URL(url)
    const filename = parsed.pathname.split('/').filter(Boolean).at(-1)
    const downloadable = filename && /\.(pdf|txt|md|zip|csv|docx|pptx)$/i.test(filename)
    const title = source?.title && source.title !== parsed.hostname ? source.title :
      url === props.pack?.reference ? 'Go 官方参考' : linkName(parsed, filename)
    return { url, title,
      filename: downloadable ? filename : undefined, source }
  })
})
const operations: { operation: MaterialOperation; label: string }[] = [
  { operation: 'worksheet', label: '练习单' }, { operation: 'notes', label: '学习资料' }, { operation: 'scaffold', label: '练习项目' },
]

function linkName(url: URL, filename?: string) {
  if (!filename) return url.hostname
  try { return decodeURIComponent(filename).replace(/\.(?:html?|md)$/i, '').replace(/[-_]+/g, ' ') }
  catch { return url.hostname }
}

function saveDownload(name: string, data: Blob) {
  const url = URL.createObjectURL(data)
  const link = document.createElement('a')
  link.href = url
  link.download = name
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

function downloadText(name: string, value: string) {
  saveDownload(name.split('/').at(-1) ?? '学习资料.txt', new Blob([value], { type: 'text/plain;charset=utf-8' }))
}

async function downloadLink(url: string, name: string) {
  issue.value = ''
  try {
    const response = await fetch(url, { credentials: 'omit', signal: AbortSignal.timeout(10000) })
    if (!response.ok || Number(response.headers.get('content-length')) > 16 * 1024 * 1024) throw new Error()
    const file = await response.blob()
    if (file.size > 16 * 1024 * 1024 || file.type.startsWith('text/html')) throw new Error()
    saveDownload(name, file)
  } catch {
    issue.value = '当前页面无法直接下载这个文件，请从来源页获取。'
  }
}

function downloadWorksheet() {
  if (!props.worksheet) return
  const lines = ['# ' + props.worksheet.title, ...props.worksheet.problems.flatMap((item, index) => [
    `## ${index + 1}. ${item.question}`, '答案与解析', item.solution,
  ])]
  downloadText('练习单.md', lines.join('\n\n'))
}

const jobFor = (operation: MaterialOperation) => props.jobs.find(item => item.operation === operation)
const prepared = (operation: MaterialOperation) => operation === 'worksheet' ? Boolean(props.worksheet) :
  props.bundles.some(bundle => bundle.kind === operation)
</script>

<template>
  <section v-if="!task.done || links.length || bundles.length || pack?.template || worksheet || syncMessage" class="resource prepared-materials" aria-labelledby="prepared-materials-title">
    <div class="material-heading">
      <h3 id="prepared-materials-title">准备的资料</h3>
      <span class="sync-control">
        <button class="sync-icon" type="button" :data-state="syncState" aria-label="同步到本地 Agent"
          aria-describedby="material-sync-state" :aria-disabled="busy || syncState === 'syncing'" @click="!(busy || syncState === 'syncing') && emit('sync')">
          <svg v-if="syncState === 'synced'" aria-hidden="true" viewBox="0 0 24 24"><path d="m5 12 4 4L19 6"/></svg>
          <svg v-else-if="syncState === 'failed'" aria-hidden="true" viewBox="0 0 24 24"><circle cx="12" cy="12" r="8"/><path d="M12 7.5v5m0 3h0"/></svg>
          <svg v-else aria-hidden="true" viewBox="0 0 24 24"><path d="M20 4v5h-5M4 20v-5h5M5 9a8 8 0 0 1 13-3l2 3m-16 6 2 3a8 8 0 0 0 13-3"/></svg>
          <span v-if="syncState === 'updated'" class="sync-update-dot"></span>
        </button>
        <span class="sync-tooltip" aria-hidden="true">同步到本地 Agent</span>
      </span>
    </div>
    <p id="material-sync-state" class="sr-only" role="status">{{ syncLabels[syncState] }}</p>
    <p v-if="syncMessage" class="notice" :class="{ error: syncState === 'failed' }" role="status">{{ syncMessage }}</p>
    <button v-if="conflict" type="button" class="secondary" :disabled="busy" @click="emit('alternate')">另存到同步更新文件夹</button>

    <div v-if="links.length" class="material-section">
      <h4>相关链接</h4>
      <ul class="material-list">
        <li v-for="link in links" :key="link.url">
          <div>
            <a :href="link.url" target="_blank" rel="noopener noreferrer">{{ link.title }} <span aria-hidden="true">↗</span></a>
            <details v-if="link.source"><summary>查看提取依据</summary><p>{{ link.source.excerpt }}</p></details>
          </div>
          <button v-if="link.filename" type="button" class="material-download" :aria-label="'下载 ' + link.title" @click="downloadLink(link.url, link.filename)">↓</button>
        </li>
      </ul>
      <p v-if="issue" class="notice error" role="alert">{{ issue }}</p>
    </div>

    <div v-if="bundles.length || pack?.template || worksheet" class="material-section">
      <h4>文件资源</h4>
      <ul class="material-list">
        <li v-if="pack?.template">
          <details><summary>{{ pack.templatePath ?? '练习说明.md' }}</summary><StudyText :text="pack.template" /></details>
          <button type="button" class="material-download" aria-label="下载练习说明" @click="downloadText(pack.templatePath ?? '练习说明.md', pack.template)">↓</button>
        </li>
        <li v-for="bundle in bundles" :key="bundle.id">
          <details class="material-bundle">
            <summary>{{ bundle.kind === 'scaffold' ? '练习项目' : (bundle.files[0]?.path ?? '学习资料') }} <span class="muted">{{ bundle.kind === 'scaffold' ? `· ${bundle.files.length} 个文件` : '' }}</span></summary>
            <p class="muted">{{ bundle.summary }}</p>
            <ul class="material-list file-tree">
              <li v-for="file in bundle.files" :key="file.path"><details><summary>{{ file.path }}</summary><p>{{ file.description }}</p><StudyText :text="file.content" :path="file.path" /></details>
                <button type="button" class="material-download" :aria-label="'下载 ' + file.path" @click="downloadText(file.path, file.content)">↓</button></li>
            </ul>
          </details>
          <button v-if="bundle.files.length === 1" type="button" class="material-download" aria-label="下载学习资料" @click="downloadText(bundle.files[0]!.path, bundle.files[0]!.content)">↓</button>
        </li>
        <li v-if="worksheet">
          <details><summary>{{ worksheet.title }} · {{ worksheet.problems.length }} 道题</summary>
            <ol><li v-for="(item, index) in worksheet.problems" :key="index" class="lines">{{ item.question }}
              <details><summary>答案与解析</summary><p class="lines">{{ item.solution }}</p></details>
            </li></ol>
          </details>
          <button type="button" class="material-download" aria-label="下载练习单" @click="downloadWorksheet">↓</button>
        </li>
      </ul>
    </div>

    <div v-if="!task.done" class="material-section material-actions">
      <button v-if="!pack" type="button" class="secondary" :disabled="busy" @click="emit('prepare')">准备材料</button>
      <template v-for="item in operations" :key="item.operation">
        <div v-if="item.operation !== 'scaffold' || task.kind === 'coding'" class="material-action">
          <button v-if="requests[item.operation]?.pending" type="button" class="secondary" disabled
            :aria-label="item.label + '提交中'">提交中…</button>
          <template v-else-if="jobFor(item.operation) && activeGeneration(jobFor(item.operation))">
            <span role="status">{{ item.label }} · {{ generationLabel(jobFor(item.operation)!) }}</span>
            <button type="button" class="text-button" :disabled="busy" @click="emit('command', jobFor(item.operation)!.id, 'cancel')">取消</button>
          </template>
          <template v-else-if="jobFor(item.operation)?.status === 'failed' || jobFor(item.operation)?.status === 'cancelled'">
            <span class="muted">{{ item.label }} · {{ jobFor(item.operation)?.error || '已取消' }}</span>
            <button type="button" class="secondary" :disabled="busy" @click="emit('command', jobFor(item.operation)!.id, 'retry')">重试</button>
          </template>
          <button v-else type="button" :class="prepared(item.operation) ? 'text-button' : 'secondary'" :disabled="busy"
            @click="emit('generate', item.operation, prepared(item.operation))">{{ prepared(item.operation) ? '重新生成' : '生成' }}{{ item.label }}</button>
          <span v-if="requests[item.operation]?.error" role="alert">{{ item.label }} · {{ requests[item.operation]?.error }}</span>
        </div>
      </template>
    </div>
  </section>
</template>
