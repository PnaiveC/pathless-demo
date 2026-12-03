const view = id => document.getElementById(id)
let task
let busy = false
let deciding = false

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
    view('error').textContent = ''
    view('feedback').textContent = ''
  }
  task = state
  view('title').textContent = state.title || '本地任务材料'
  view('context').textContent = state.taskId ? (state.date ? '计划日期 ' + state.date : '此任务尚未安排日期') :
    '在工作台打开一项任务，选择「在 Agent 打开」。'
  view('workbench').disabled = busy || Boolean(state.preview)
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
  view('location').textContent = state.status === 'missing' ? '目录不可用，请重新关联。原位置 ' + state.folder :
    (state.folder || '首次保存将在练习目录中创建任务文件夹。')
  view('actions').replaceChildren(
    ...(state.date && state.status !== 'missing' ? [button('添加文件', 'import')] : []),
    ...(ready ? [button('打开目录', 'open')] : []),
    ...(ready && state.done ? [button('导出 ZIP', 'export')] : []),
    ...(state.status !== 'new' ? [button('重新关联', 'relink')] : []),
  )
  list('files', state.files, name => /\.(pdf|md|txt)$/i.test(name) ? button(name, 'open', name) : name)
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
view('cancel').addEventListener('click', () => decide(false))
window.desktop.onChange(render)
window.desktop.onFeedback(({ feedback, error }) => {
  view('feedback').textContent = feedback
  view('error').textContent = error
})
window.desktop.state().then(render, showError)
