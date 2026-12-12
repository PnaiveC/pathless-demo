const { app, BrowserWindow, Menu, Tray, nativeImage, nativeTheme, dialog, shell, ipcMain, net, protocol } = require('electron')
const { pathToFileURL } = require('node:url')
const { createServer } = require('node:http')
const { randomBytes } = require('node:crypto')
const fs = require('node:fs/promises')
const path = require('node:path')
const { validateTemplate, createTemplate } = require('./core.cjs')
const { maxFileBytes, taskId, materialRequest, directory, saveFiles, materialFile, fileToOpen, exportTask,
  loadSettings, saveSettings, digest, batchExists, batchConflict, separateBatch } = require('./task-files.cjs')
const { worksheetHtml, printWorksheet } = require('./worksheet.cjs')

protocol.registerSchemesAsPrivileged([{ scheme: 'pathless', privileges: {
  standard: true, secure: true, supportFetchAPI: true,
} }])
const desktopAssets = new Map([
  ['/desktop.html', path.join(__dirname, 'desktop.html')],
  ['/desktop.js', path.join(__dirname, 'desktop.js')],
  ['/desktop-pdf.mjs', path.join(__dirname, 'desktop-pdf.mjs')],
  ['/pdf.mjs', require.resolve('pdfjs-dist/legacy/build/pdf.mjs')],
  ['/pdf.worker.mjs', require.resolve('pdfjs-dist/legacy/build/pdf.worker.mjs')],
])

const workbench = new URL(process.env.WORKBENCH_ORIGIN || 'http://127.0.0.1:5173')
if (!['http:', 'https:'].includes(workbench.protocol)) throw new Error('工作台地址须使用 HTTP 或 HTTPS')
const origin = workbench.origin
const host = '127.0.0.1'
const port = Number(process.env.PATHLESS_AGENT_PORT || 17831)
if (!Number.isInteger(port) || port < 1 || port > 65535) throw new Error('Agent 端口无效')
let state
let settingsFile
let win
let tray
let quitting = false
let session
let inProgress = false
let currentTask
let pendingSave
let pendingEvidence
const operations = new Map()

async function chooseWorkspace() {
  const choice = await desktopPrompt(() => dialog.showOpenDialog(win, { title: '选择练习目录', properties: ['openDirectory'] }))
  if (choice.canceled) return
  await updateState({ ...state, workspace: await fs.realpath(choice.filePaths[0]) })
}

async function updateState(next) {
  await saveSettings(settingsFile, next)
  state = next
}

function paired(request) {
  return session?.expires > Date.now() && request.headers.authorization === 'Bearer ' + session.token
}

function showWindow() {
  win.show()
  win.focus()
}

async function requestEvidence(input, request, response) {
  const id = taskId(input.taskId)
  const limit = Math.min(4000, Math.floor(input.limit))
  if (!(limit > 0)) throw new Error('请先为摘录留出空间')
  const token = randomBytes(16).toString('hex')
  const cancel = () => pendingEvidence?.resolve('')
  const decision = new Promise(resolve => {
    pendingEvidence = { token, limit, title: String(input.title || id).slice(0, 300), resolve }
  })
  response.once('close', cancel)
  win.webContents.once('render-process-gone', cancel)
  win.webContents.once('did-start-loading', cancel)
  try {
    await refreshDesktop()
    showWindow()
    const text = await decision
    if (!paired(request)) return reply(response, 403, '配对已过期，请重新选取成果')
    return reply(response, 200, { text })
  } finally {
    response.off('close', cancel)
    win.webContents.off('render-process-gone', cancel)
    win.webContents.off('did-start-loading', cancel)
    pendingEvidence = undefined
    await refreshDesktop()
  }
}

async function desktopTask() {
  if (pendingEvidence) {
    const { token, limit, title } = pendingEvidence
    return { title, evidence: { token, limit } }
  }
  if (!currentTask) return {}
  const local = await taskMaterials('/task', currentTask)
  return { ...currentTask, ...local, folder: state.tasks[currentTask.taskId]?.folder,
    preview: pendingSave?.preview }
}

async function refreshDesktop() {
  if (win && !win.isDestroyed()) win.webContents.send('task:changed', await desktopTask())
}

function desktopFeedback(feedback, error = '') {
  if (win && !win.isDestroyed()) win.webContents.send('task:feedback', { feedback, error })
}

async function confirmTaskSave(input, material, folder, worksheet) {
  const preview = {
    folder,
    files: material.files.map(file => file.name),
    text: [material.files.filter(file => /\.(md|txt|csv|json|[cm]?[jt]sx?|vue|css|html|py|go|java)$/i.test(file.name))
      .map(file => file.name + '\n' + file.bytes.subarray(0, 2000).toString('utf8')).join('\n\n'),
    worksheet ? input.worksheet.problems.map((problem, index) =>
      (index + 1) + '. ' + problem.question + '\n\n解析\n' + problem.solution).join('\n\n') : '']
      .filter(Boolean).join('\n\n').slice(0, 12000),
  }
  let resolveDecision
  const decision = new Promise(resolve => { resolveDecision = resolve })
  pendingSave = { preview, resolve: resolveDecision }
  try {
    await refreshDesktop()
    showWindow()
    return await decision
  } finally {
    pendingSave = undefined
  }
}

async function desktopPrompt(action) {
  const wasHidden = !win.isVisible()
  showWindow()
  try { return await action() }
  finally { if (wasHidden) win.hide() }
}

function desktopAction(action) {
  return async () => {
    if (inProgress) return
    inProgress = true
    try { await action() }
    catch (error) { dialog.showErrorBox('Agent 操作失败', error.message) }
    finally { inProgress = false }
  }
}

async function openPath(target) {
  const error = await shell.openPath(target)
  if (error) throw new Error(error)
}

function trayIcon() {
  const width = 16
  const bitmap = Buffer.alloc(width * width * 4)
  for (let y = 1; y < 15; y++) {
    for (let x = 1; x < 15; x++) {
      const letter = (x >= 4 && x <= 5 && y >= 4 && y <= 12) ||
        (x >= 4 && x <= 11 && (y === 4 || y === 8)) || (x === 11 && y >= 4 && y <= 8)
      bitmap.set(letter ? [255, 255, 255, 255] : [138, 89, 37, 255], (y * width + x) * 4)
    }
  }
  return nativeImage.createFromBitmap(bitmap, { width, height: width })
}

function trayMenu() {
  const next = new URL(workbench)
  next.hash = 'next-task'
  return Menu.buildFromTemplate([
    { label: '打开工作台', click: desktopAction(() => shell.openExternal(workbench.href)) },
    { label: '开始今天下一项任务', click: desktopAction(() => shell.openExternal(next.href)) },
    { label: '打开练习目录', click: desktopAction(() => openPath(state.workspace)) },
    { label: '切换练习目录', click: desktopAction(chooseWorkspace) },
    { type: 'separator' },
    { label: session?.expires > Date.now() ? '已配对' : '等待配对', enabled: false },
    { label: '撤销配对', click: () => { session = undefined } },
    { label: '显示 Agent', click: showWindow },
    { label: '退出', click: () => { if (!inProgress) app.quit() } },
  ])
}

async function taskMaterials(route, input) {
  const id = taskId(input.taskId)
  const existing = state.tasks[id]
  if (route === '/task/desktop') {
    currentTask = { taskId: id, title: typeof input.title === 'string' ? input.title.slice(0, 300) : '',
      date: typeof input.date === 'string' ? input.date.slice(0, 10) : '', completedOn: input.completedOn,
      links: input.links, done: input.done === true }
    await refreshDesktop()
    showWindow()
    return { status: 'opened' }
  }
  if (route === '/task/relink') {
    const choice = await desktopPrompt(() =>
      dialog.showOpenDialog(win, { title: '重新关联任务目录', properties: ['openDirectory'] }))
    if (choice.canceled) return { status: 'cancelled' }
    const folder = await fs.realpath(choice.filePaths[0])
    await updateState({ ...state, tasks: { ...state.tasks, [id]: { folder, files: existing?.files ?? [] } } })
    return { status: 'linked' }
  }
  if (route === '/task') {
    if (!existing) return { status: 'new', files: [] }
    const available = await directory(existing.folder).then(() => true, () => false)
    if (!available) return { status: 'missing', files: [] }
    const files = await Promise.all(existing.files.map(name => materialFile(existing.folder, name).then(() => name, () => null)))
    const batches = (existing.batches ?? []).filter(batch => batch.saved && batch.files.every(file => files.includes(file.name)))
      .map(batch => batch.id)
    return { status: 'ready', files: files.filter(Boolean), batches }
  }
  if (route === '/task/sync') return synchronizeMaterials(input, existing)
  const starting = route === '/task/start'
  if (starting && existing) {
    try {
      let folder = await directory(existing.folder)
      if (input.projectBatchId) {
        const receipt = existing.batches?.find(batch => batch.id === input.projectBatchId && batch.saved)
        const project = receipt?.files.find(file => /^(?:同步更新-[a-f0-9]{12}(?:-\d+)?\/)?练习项目\//.test(file.name))
        if (!project) throw new Error('请先同步当前版本的练习项目')
        const projectFile = await materialFile(folder, project.name)
        const relative = project.name.split('/')
        const projectDepth = relative.indexOf('练习项目') + 1
        folder = await directory(path.resolve(projectFile, ...relative.slice(projectDepth).map(() => '..')))
      }
      await openPath(folder)
      return { status: 'opened' }
    } catch {
      throw new Error('无法打开任务目录，请在本地材料管理中重新关联后重试')
    }
  }
  if (route === '/task/open') {
    if (!existing) throw new Error('任务尚无本地目录')
    const target = input.name === undefined ? await directory(existing.folder) :
      await fileToOpen(existing.folder, existing.files.find(name => name === input.name) ?? '')
    await openPath(target)
    return { status: 'opened' }
  }
  if (route === '/task/export') {
    if (!existing) throw new Error('任务尚无本地目录')
    await directory(existing.folder)
    const choice = await desktopPrompt(() => dialog.showSaveDialog(win, {
      title: '导出任务归档和本地材料', defaultPath: path.join(app.getPath('documents'), path.basename(existing.folder) + '.zip'),
      filters: [{ name: 'ZIP', extensions: ['zip'] }],
    }))
    if (choice.canceled || !choice.filePath) return { status: 'cancelled' }
    const target = /\.zip$/i.test(choice.filePath) ? choice.filePath : choice.filePath + '.zip'
    await exportTask(existing.folder, input, target)
    return { status: 'exported' }
  }
  const html = route === '/task/worksheet' ? worksheetHtml(input.worksheet) : undefined
  const material = materialRequest(html ? {
    ...input, files: [{ name: '练习题与答案.pdf', encoding: 'text', data: '' }],
  } : input)
  const folder = existing?.folder ?? path.join(state.workspace, material.date, material.directory)
  currentTask = { taskId: id, title: typeof input.title === 'string' ? input.title.slice(0, 300) : '',
    date: material.date, done: input.done === true, completedOn: input.completedOn, links: input.links }
  const wasHidden = !win.isVisible()
  let approved
  try { approved = await confirmTaskSave(input, material, folder, html) }
  finally { if (starting && wasHidden) win.hide() }
  if (!approved) return { status: 'cancelled' }
  if (html) material.files[0].bytes = await printWorksheet(BrowserWindow, html)
  if (!existing) {
    await directory(state.workspace)
    await directory(path.dirname(folder), true)
    await directory(folder, true)
  }
  const original = state
  const files = [...new Map([...(existing?.files ?? []), ...material.files.map(file => file.name)]
    .map(name => [name.toLowerCase(), name])).values()]
  await updateState({ ...state, tasks: { ...state.tasks, [id]: { ...existing, folder, files } } })
  try { await saveFiles(folder, material.files) }
  catch (error) {
    await updateState(original)
    throw error
  }
  if (starting) {
    try {
      await openPath(await directory(folder))
      return { status: 'opened' }
    } catch { return { status: 'saved' } }
  }
  return { status: 'created', files }
}

async function synchronizeMaterials(input, existing) {
  if (typeof input.batchId !== 'string' || !/^[a-f0-9]{64}$/.test(input.batchId)) throw new Error('同步批次无效')
  const worksheet = input.worksheet ? worksheetHtml(input.worksheet) : undefined
  const supplied = Array.isArray(input.files) ? input.files : []
  const material = materialRequest({ ...input, files: worksheet ? [
    ...supplied, { name: '练习题与答案.pdf', encoding: 'text', data: '' },
  ] : supplied })
  const folder = existing?.folder ?? path.join(state.workspace, material.date, material.directory)
  const signature = digest(JSON.stringify({
    files: material.files.map(file => [file.name, digest(file.bytes)]), worksheet,
  }))
  const previous = (existing?.batches ?? []).find(batch => batch.id === input.batchId)
  if (previous && previous.signature !== signature) throw new Error('同步内容已变化，请重新打开任务')
  if (await batchExists(folder, previous)) {
    if (!previous.saved) {
      const batches = existing.batches.map(receipt => receipt.id === previous.id ? { ...receipt, saved: true } : receipt)
      await updateState({ ...state, tasks: { ...state.tasks, [material.id]: { ...existing, batches } } })
    }
    return { status: 'synced' }
  }

  if (input.separateFolder === true) material.files = await separateBatch(folder, material.files, input.batchId)
  if (await batchConflict(folder, material.files)) return { status: 'conflict' }
  currentTask = { taskId: material.id, title: typeof input.title === 'string' ? input.title.slice(0, 300) : '',
    date: material.date, done: input.done === true, completedOn: input.completedOn, links: input.links }
  if (!await confirmTaskSave(input, material, folder, worksheet)) return { status: 'cancelled' }
  if (worksheet) material.files.at(-1).bytes = await printWorksheet(BrowserWindow, worksheet)
  if (!existing) {
    await directory(state.workspace)
    await directory(path.dirname(folder), true)
    await directory(folder, true)
  }
  const original = state
  const files = [...new Map([...(existing?.files ?? []), ...material.files.map(file => file.name)]
    .map(name => [name.toLowerCase(), name])).values()]
  const receipt = { id: input.batchId, signature, saved: false,
    files: material.files.map(file => ({ name: file.name, digest: digest(file.bytes) })) }
  const batches = [...(existing?.batches ?? []).filter(batch => batch.id !== input.batchId).slice(-19), receipt]
  await updateState({ ...state, tasks: { ...state.tasks, [material.id]: { folder, files, batches } } })
  try { await saveFiles(folder, material.files) }
  catch (error) {
    await updateState(original)
    if (error.code === 'EEXIST') return { status: 'conflict' }
    throw error
  }
  const saved = batches.map(batch => batch.id === receipt.id ? { ...receipt, saved: true } : batch)
  await updateState({ ...state, tasks: { ...state.tasks, [material.id]: { folder, files, batches: saved } } })
  return { status: 'synced' }
}

async function importTaskFiles() {
  const choice = await desktopPrompt(() => dialog.showOpenDialog(win, {
    title: '选择要添加到任务的文件', properties: ['openFile', 'multiSelections'],
  }))
  if (choice.canceled) return { status: 'cancelled' }
  if (choice.filePaths.length > 40) throw new Error('一次最多添加 40 个文件')
  const files = []
  let total = 0
  for (const source of choice.filePaths) {
    const handle = await fs.open(source, 'r')
    try {
      const stat = await handle.stat()
      if (!stat.isFile() || total + stat.size > maxFileBytes) throw new Error('材料大小超过 16 MiB，或所选项目不是文件')
      const buffer = Buffer.alloc(stat.size)
      const { bytesRead } = await handle.read(buffer, 0, buffer.length, 0)
      total += bytesRead
      files.push({ name: path.basename(source), encoding: 'base64', data: buffer.subarray(0, bytesRead).toString('base64') })
    } finally { await handle.close() }
  }
  return taskMaterials('/task/save', { ...currentTask, files })
}

async function previewTaskFile(name) {
  const linked = currentTask && state.tasks[currentTask.taskId]
  if (typeof name !== 'string' || !linked?.files.includes(name)) throw new Error('文件不属于当前任务')
  const isPdf = /\.pdf$/i.test(name)
  if (!isPdf && !/\.(md|txt|csv|json|[cm]?[jt]sx?|py|go|java|css|html|xml|yaml|yml|rs|c|cpp|sh|ps1)$/i.test(name)) {
    return { kind: 'external' }
  }
  const target = await materialFile(linked.folder, name)
  const handle = await fs.open(target, 'r')
  try {
    const info = await handle.stat()
    const max = isPdf ? maxFileBytes : 256 * 1024
    if (isPdf && info.size > max) return { kind: 'external' }
    const bytes = Buffer.alloc(Math.min(info.size, max))
    let offset = 0
    while (offset < bytes.length) {
      const { bytesRead } = await handle.read(bytes, offset, bytes.length - offset, offset)
      if (!bytesRead) break
      offset += bytesRead
    }
    const content = bytes.subarray(0, offset)
    return isPdf ? { kind: 'pdf', content: content.toString('base64') } :
      { kind: 'text', content: content.toString('utf8'), truncated: info.size > max }
  } finally { await handle.close() }
}

function registerDesktop() {
  const trusted = event => event.sender === win.webContents && event.senderFrame === win.webContents.mainFrame
  ipcMain.handle('task:state', event => trusted(event) ? desktopTask() : undefined)
  ipcMain.handle('task:preview', (event, name) => trusted(event) ? previewTaskFile(name) : undefined)
  ipcMain.handle('desktop:theme', event => trusted(event) && nativeTheme.shouldUseDarkColors)
  const updateTheme = () => win.webContents.send('desktop:theme', nativeTheme.shouldUseDarkColors)
  nativeTheme.on('updated', updateTheme)
  win.once('closed', () => nativeTheme.off('updated', updateTheme))
  ipcMain.on('task:evidence', (event, token, text) => {
    if (!trusted(event) || !pendingEvidence || token !== pendingEvidence.token) return
    if (typeof text === 'string' && text.length <= pendingEvidence.limit) pendingEvidence.resolve(text.trim())
  })
  ipcMain.on('task:decision', (event, accepted) => {
    if (trusted(event) && typeof accepted === 'boolean') pendingSave?.resolve(accepted)
  })
  ipcMain.handle('task:action', async (event, action, name) => {
    if (!trusted(event)) return
    if (inProgress) throw new Error('请先完成当前 Agent 操作')
    inProgress = true
    try {
      if (action === 'workbench') return await shell.openExternal(workbench.href)
      if (!currentTask) throw new Error('请先从工作台发送任务')
      if (action === 'import') return await importTaskFiles()
      if (action === 'export' && currentTask.done) return await taskMaterials('/task/export', currentTask)
      if (action === 'relink') return await taskMaterials('/task/relink', currentTask)
      if (action === 'open' && (name === undefined || typeof name === 'string')) {
        return await taskMaterials('/task/open', { ...currentTask, name })
      }
      throw new Error('未知文件操作')
    } finally {
      inProgress = false
      await refreshDesktop()
    }
  })
}

function reply(response, status, body) {
  response.writeHead(status, { 'Content-Type': typeof body === 'string' ? 'text/plain; charset=utf-8' : 'application/json; charset=utf-8' })
  response.end(typeof body === 'string' ? body : JSON.stringify(body))
}

async function readJson(request) {
  const chunks = []
  let size = 0
  const materials = request.url === '/task/save' || request.url === '/task/sync'
  for await (const chunk of request) {
    size += chunk.length
    if (size > (materials ? Math.ceil(maxFileBytes / 3) * 4 + 32768 : 80_000)) {
      throw new Error('请求过大')
    }
    chunks.push(chunk)
  }
  return JSON.parse(Buffer.concat(chunks).toString('utf8'))
}

async function record(template, outcome) {
  const line = JSON.stringify({ at: new Date().toISOString(), operationId: template.operationId,
    relativePath: template.relativePath, outcome })
  try { await fs.appendFile(path.join(app.getPath('userData'), 'operations.jsonl'), line + '\n') }
  catch { dialog.showErrorBox('日志未保存', '请检查 Agent 数据目录。模板结果仍会返回工作台。') }
}

const server = createServer(async (request, response) => {
  if (request.headers.host !== host + ':' + port || request.headers.origin !== origin) {
    reply(response, 403, '工作台来源未授权')
    return
  }
  response.setHeader('Access-Control-Allow-Origin', origin)
  response.setHeader('Vary', 'Origin')
  if (request.method === 'OPTIONS') {
    response.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS')
    response.setHeader('Access-Control-Allow-Headers', 'Content-Type, Authorization')
    response.setHeader('Access-Control-Allow-Private-Network', 'true')
    reply(response, 200, '')
    return
  }
  if (request.method === 'GET' && request.url === '/status') {
    reply(response, 200, { status: 'ready', paired: paired(request) })
    return
  }
  if (request.method !== 'POST' ||
      !/^application\/json(?:\s*;|$)/i.test(request.headers['content-type'] || '')) {
    reply(response, 415, '仅接受 JSON 请求')
    return
  }
  if (inProgress) {
    reply(response, 409, '请先处理当前 Agent 对话框')
    return
  }
  inProgress = true
  let updateDesktop = false
  try {
    if (request.url === '/pair') {
      await readJson(request)
      const { response: choice } = await desktopPrompt(() => dialog.showMessageBox(win, {
        type: 'question', title: '连接工作台', message: '允许此工作台访问已关联的任务材料并请求保存文件？',
        detail: origin, buttons: ['拒绝', '允许'], cancelId: 0, defaultId: 0,
      }))
      if (choice !== 1) return reply(response, 403, '已拒绝连接')
      session = { token: randomBytes(32).toString('hex'), expires: Date.now() + 900_000 }
      return reply(response, 200, { token: session.token })
    }
    if (!paired(request)) {
      return reply(response, 401, '配对已失效，请重试')
    }
    if (request.url === '/task/evidence') {
      const input = await readJson(request)
      if (!response.destroyed) await requestEvidence(input, request, response)
      return
    }
    if (['/task', '/task/desktop', '/task/save', '/task/start', '/task/open', '/task/relink', '/task/worksheet', '/task/export', '/task/sync'].includes(request.url)) {
      updateDesktop = ['/task/save', '/task/start', '/task/worksheet', '/task/sync'].includes(request.url)
      const result = await taskMaterials(request.url, await readJson(request))
      if (updateDesktop) {
        await refreshDesktop().catch(() => {})
        updateDesktop = false
        const feedback = {
          created: '材料已保存。', saved: '材料已保存。未能打开目录，请重试。',
          opened: '已打开练习目录。', cancelled: '已取消保存。', synced: '资料已同步。',
        }
        desktopFeedback(feedback[result.status] || '')
      }
      return reply(response, 200, result)
    }
    if (request.url !== '/preview') return reply(response, 404, '入口不存在')
    const template = validateTemplate(await readJson(request))
    const previous = operations.get(template.operationId)
    if (previous) {
      if (JSON.stringify(previous.template) !== JSON.stringify(template)) return reply(response, 409, '操作内容已变化')
      return reply(response, 200, previous.result)
    }
    const workspace = state.workspace
    const { response: choice } = await desktopPrompt(() => dialog.showMessageBox(win, {
      type: 'question', title: '预览模板', message: template.relativePath,
      detail: workspace + '\n\n' + template.content, buttons: ['取消', '确认创建'], cancelId: 0, defaultId: 0,
    }))
    let result = { status: 'cancelled' }
    try {
      if (choice === 1) result = await createTemplate(workspace, template)
      operations.set(template.operationId, { template, result })
      await record(template, result.status)
    } catch (error) {
      await record(template, 'failed')
      throw error
    }
    return reply(response, 200, result)
  } catch (error) {
    const message = error.code === 'EEXIST' ? '同名文件已存在' : error.code ? '无法访问所选目录' : error.message
    if (updateDesktop) desktopFeedback('', message)
    reply(response, 422, message)
  } finally {
    inProgress = false
    if (updateDesktop) void refreshDesktop().catch(() => {})
  }
})

if (process.env.PATHLESS_DEV_PROFILE) app.setPath('userData', process.env.PATHLESS_DEV_PROFILE)
const primaryInstance = app.requestSingleInstanceLock()
if (!primaryInstance) app.quit()
else app.whenReady().then(async () => {
  protocol.handle('pathless', request => {
    const resource = new URL(request.url)
    const filename = resource.host === 'desktop' && desktopAssets.get(resource.pathname)
    return filename ? net.fetch(pathToFileURL(filename).href) : new Response(null, { status: 404 })
  })
  settingsFile = path.join(app.getPath('userData'), 'task-materials.json')
  const workspace = process.env.PATHLESS_DEV_WORKSPACE || path.join(app.getPath('documents'), 'pathless')
  state = await loadSettings(settingsFile, workspace)
  if (state.workspace === workspace) {
    await fs.mkdir(workspace, { recursive: true })
    state.workspace = await fs.realpath(workspace)
  }
  win = new BrowserWindow({ width: 760, height: 680, minWidth: 440, minHeight: 390, title: 'Pathless Agent',
    webPreferences: { sandbox: true, contextIsolation: true, nodeIntegration: false, preload: path.join(__dirname, 'preload.cjs') } })
  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }))
  win.webContents.on('will-navigate', event => event.preventDefault())
  registerDesktop()
  await win.loadURL('pathless://desktop/desktop.html')
  win.on('close', event => {
    if (!quitting) { event.preventDefault(); pendingSave?.resolve(false); pendingEvidence?.resolve(''); win.hide() }
  })
  Menu.setApplicationMenu(null)
  tray = new Tray(trayIcon())
  tray.setToolTip('Pathless Agent')
  function refreshTray() { tray.setContextMenu(trayMenu()) }
  tray.on('right-click', refreshTray)
  tray.on('double-click', showWindow)
  refreshTray()
  server.on('error', () => {
    dialog.showErrorBox('Agent 无法监听', '端口 ' + port + ' 已被占用或不可用。')
    app.quit()
  })
  server.listen(port, host)
}).catch(error => {
  dialog.showErrorBox('Agent 启动失败', error.message)
  app.quit()
})
app.on('second-instance', () => { if (win) showWindow() })
app.on('before-quit', () => { quitting = true })
