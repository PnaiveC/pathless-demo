const view = id => document.getElementById(id)
let task
let busy = false
let deciding = false
let selectedFile
let fileRevision = 0
let pdfLoad
let pdf
let pdfRender
let pageNumber = 1

const resultText = { created: '材料已保存。', cancelled: '操作已取消。', linked: '任务目录已关联。', exported: 'ZIP 已导出。' }

function button(label, action, name) {
  const element = document.createElement('button')
  element.textContent = label
  element.disabled = busy || Boolean(task?.preview)
  element.addEventListener('click', () => perform(action, name))
  return element
}

function list(target, values, create) {
  view(target).replaceChildren(...values.map(value => {
    const item = document.createElement('li')
    item.append(create(value))
    return item
  }))
}

function render(state) {
  const newPreview = state.preview && !task?.preview
  if (task?.taskId !== state.taskId) {
    resetFile()
    view('error').textContent = ''
    view('feedback').textContent = ''
  }
  if (state.evidence?.token !== task?.evidence?.token) {
    view('source').value = ''
    view('excerpt').value = ''
    view('excerpt').maxLength = state.evidence?.limit || 4000
    view('transfer').disabled = true
    view('extract-status').textContent = ''
  }
  task = state
  view('evidence').hidden = !state.evidence
  view('title').textContent = state.title || '本地任务材料'
  view('context').textContent = state.evidence ? '回传到当前学习步骤' : state.taskId ? (state.date ? '计划日期 ' + state.date : '此任务尚未安排日期') :
    '在工作台打开一项任务，选择「在 Agent 打开」。'
  view('workbench').disabled = busy || Boolean(state.preview || state.evidence)
  view('library').hidden = !state.taskId || Boolean(state.preview)
  view('preview').hidden = !state.preview
  if (state.preview) {
    view('destination').textContent = state.preview.folder
    list('incoming', state.preview.files, name => name)
    view('content').textContent = state.preview.text
    view('content').hidden = !state.preview.text
    view('cancel').disabled = deciding
    view('save').disabled = deciding
    if (newPreview) view('preview-title').focus()
    return
  }
  deciding = false
  if (!state.taskId) return
  const ready = state.status === 'ready'
  view('location').textContent = state.status === 'missing' ? '目录不可用，请重新关联。' :
    state.status === 'new' ? '首次保存将在练习目录中创建任务文件夹。' : ''
  view('folder-details').hidden = !state.folder
  view('folder-path').textContent = state.folder || ''
  view('actions').replaceChildren(
    ...(state.date && state.status !== 'missing' ? [button('添加文件', 'import')] : []),
    ...(ready ? [button('打开目录', 'open')] : []),
    ...(ready && state.done ? [button('导出 ZIP', 'export')] : []),
    ...(state.status !== 'new' ? [button('重新关联', 'relink')] : []),
  )
  view('reader-grid').hidden = !state.files.length
  if (selectedFile && !state.files.includes(selectedFile)) resetFile()
  list('files', state.files, name => {
    const file = document.createElement('button')
    file.textContent = name
    file.setAttribute('aria-pressed', String(name === selectedFile))
    file.addEventListener('click', () => {
      for (const item of view('files').querySelectorAll('button')) item.setAttribute('aria-pressed', String(item === file))
      void selectFile(name)
    })
    return file
  })
}

function resetFile() {
  fileRevision++
  selectedFile = undefined
  pdfRender?.cancel()
  pdfRender = undefined
  void pdfLoad?.destroy().catch(() => {})
  pdfLoad = undefined
  pdf = undefined
  view('file-text').hidden = true
  view('file-text').textContent = ''
  view('pdf-view').hidden = true
  view('file-status').textContent = ''
  view('file-title').textContent = '选择一个文件'
  view('open-file').hidden = true
}

async function renderPdfPage(number) {
  if (!pdf || pdfRender || number < 1 || number > pdf.numPages) return
  const document = pdf
  pageNumber = number
  view('pdf-prev').disabled = true
  view('pdf-next').disabled = true
  try {
    const page = await document.getPage(number)
    if (pdf !== document) return
    const original = page.getViewport({ scale: 1 })
    const viewport = page.getViewport({ scale: Math.min(2, 1000 / Math.max(original.width, original.height)) })
    const canvas = view('pdf-canvas')
    canvas.width = Math.ceil(viewport.width)
    canvas.height = Math.ceil(viewport.height)
    pdfRender = page.render({ canvas, viewport })
    await pdfRender.promise
    if (pdf === document) {
      view('pdf-page').textContent = pageNumber + ' / ' + document.numPages
      canvas.parentElement.scrollTop = 0
    }
  } catch (error) {
    if (pdf === document) {
      console.warn('PDF page preview failed:', error)
      view('file-status').textContent = '无法显示这一页，可用默认应用打开 PDF。'
    }
  } finally {
    if (pdf === document) {
      pdfRender = undefined
      view('pdf-prev').disabled = pageNumber <= 1
      view('pdf-next').disabled = pageNumber >= document.numPages
    }
  }
}

async function selectFile(name) {
  resetFile()
  const revision = fileRevision
  selectedFile = name
  view('file-title').textContent = name
  const canOpen = /\.(pdf|md|txt)$/i.test(name)
  view('open-file').hidden = !canOpen
  view('file-status').textContent = '正在加载预览…'
  try {
    const result = await window.desktop.preview(name)
    if (revision !== fileRevision) return
    view('file-status').textContent = ''
    if (result.kind === 'text') {
      view('file-text').textContent = result.content
      view('file-text').hidden = false
      if (result.truncated) view('file-status').textContent = '仅显示文件开头。'
    } else if (result.kind === 'pdf') {
      const { openPdf } = await import('./desktop-pdf.mjs')
      if (revision !== fileRevision) return
      pdfLoad = openPdf(result.content)
      const document = await pdfLoad.promise
      if (revision !== fileRevision) return
      pdf = document
      view('pdf-view').hidden = false
      await renderPdfPage(1)
    } else {
      view('file-status').textContent = canOpen ? '此文件可用默认应用打开。' : '此格式请从任务目录打开。'
    }
  } catch (error) {
    if (revision === fileRevision) {
      console.warn('File preview failed:', error)
      view('file-status').textContent = canOpen ? '预览失败，可用默认应用打开。' : '预览失败，请检查任务目录。'
    }
  }
}

function showError(error) {
  view('feedback').textContent = ''
  view('error').textContent = error.message.replace(/^Error invoking remote method '[^']+': Error: /, '')
}

async function perform(action, name) {
  if (busy || task?.preview) return
  busy = true
  view('error').textContent = ''
  view('feedback').textContent = '正在处理…'
  if (task) render(task)
  try {
    const result = await window.desktop.action(action, name)
    view('feedback').textContent = resultText[result?.status] || ''
  } catch (error) { showError(error) }
  finally {
    busy = false
    if (task) render(task)
  }
}

function decide(accepted) {
  if (deciding || !task?.preview) return
  deciding = true
  render(task)
  window.desktop.decide(accepted)
}

view('workbench').addEventListener('click', () => perform('workbench'))
view('save').addEventListener('click', () => decide(true))
view('open-file').addEventListener('click', () => perform('open', selectedFile))
view('pdf-prev').addEventListener('click', () => renderPdfPage(pageNumber - 1))
view('pdf-next').addEventListener('click', () => renderPdfPage(pageNumber + 1))
view('cancel').addEventListener('click', () => decide(false))
window.desktop.onChange(render)
const applyTheme = dark => { document.documentElement.dataset.theme = dark ? 'dark' : 'light' }
window.desktop.onTheme(applyTheme)
window.desktop.theme().then(applyTheme)
window.desktop.onFeedback(({ feedback, error }) => {
  view('feedback').textContent = feedback
  view('error').textContent = error
})
window.desktop.state().then(render, showError)

async function extractText(file) {
  if (file.size > 10 * 1024 * 1024) throw new Error('请选择 10 MB 以内的文件')
  if (!/\.pdf$/i.test(file.name)) {
    const text = new TextDecoder('utf-8', { fatal: true }).decode(await file.arrayBuffer())
    if (text.includes('\0')) throw new Error('请选择文本文件')
    return text
  }
  const { openPdf } = await import('./desktop-pdf.mjs')
  const load = openPdf(new Uint8Array(await file.arrayBuffer()).toBase64())
  try {
    const doc = await load.promise
    const lines = []
    for (let i = 1; i <= doc.numPages && lines.length < 100000; i++) {
      const page = await doc.getPage(i)
      const content = await page.getTextContent()
      for (const item of content.items) if (item.str) lines.push(item.str + (item.hasEOL ? '\n' : ' '))
    }
    return lines.join('')
  } finally { await load.destroy() }
}

view('source').onchange = async () => {
  const file = view('source').files[0]
  const token = task.evidence?.token
  const current = () => token === task.evidence?.token && file === view('source').files[0]
  view('excerpt').value = ''
  view('transfer').disabled = true
  view('extract-status').textContent = ''
  if (!file) return
  try {
    const text = (await extractText(file)).trim()
    if (!current()) return
    if (!text) throw new Error('未提取到文字，请选择其他文件')
    const limit = task.evidence.limit
    view('excerpt').value = text.slice(0, limit)
    view('extract-status').textContent = text.length > limit ? '已截取开头，可编辑或替换，最多 ' + limit + ' 字符。' : '请核对要回传的内容。'
    view('transfer').disabled = false
  } catch {
    if (current()) view('extract-status').textContent = '无法提取文字，请选择 10 MB 以内的 UTF-8 文本或带文字层的 PDF。'
  }
}
view('excerpt').oninput = () => { view('transfer').disabled = !view('excerpt').value.trim() }
view('discard').onclick = () => window.desktop.evidence(task.evidence.token, '')
view('transfer').onclick = () => window.desktop.evidence(task.evidence.token, view('excerpt').value)
