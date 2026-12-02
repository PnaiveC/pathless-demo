const { app, BrowserWindow, Menu, dialog, shell } = require('electron')
const { createServer } = require('node:http')
const { randomBytes } = require('node:crypto')
const fs = require('node:fs/promises')
const path = require('node:path')
const { validateTemplate, createTemplate } = require('./core.cjs')

const origin = new URL(process.env.WORKBENCH_ORIGIN || 'http://127.0.0.1:5173').origin
const host = '127.0.0.1'
const port = 17831
let workspace
let win
let session
let inProgress = false
const operations = new Map()

async function chooseWorkspace() {
  const choice = await dialog.showOpenDialog(win, { title: '选择模板工作目录', properties: ['openDirectory'] })
  if (!choice.canceled) workspace = await fs.realpath(choice.filePaths[0])
  return !choice.canceled
}

function reply(response, status, body) {
  response.writeHead(status, { 'Content-Type': typeof body === 'string' ? 'text/plain; charset=utf-8' : 'application/json; charset=utf-8' })
  response.end(typeof body === 'string' ? body : JSON.stringify(body))
}

async function readJson(request) {
  const chunks = []
  let size = 0
  for await (const chunk of request) {
    size += chunk.length
    if (size > 80_000) throw new Error('模板请求过大')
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
    reply(response, 200, { status: 'ready' })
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
  try {
    if (request.url === '/pair') {
      await readJson(request)
      const { response: choice } = await dialog.showMessageBox(win, {
        type: 'question', title: '连接工作台', message: '允许此工作台请求预览模板？',
        detail: origin, buttons: ['拒绝', '允许'], cancelId: 0, defaultId: 0,
      })
      if (choice !== 1) return reply(response, 403, '已拒绝连接')
      session = { token: randomBytes(32).toString('hex'), expires: Date.now() + 900_000 }
      return reply(response, 200, { token: session.token })
    }
    if (!session || session.expires < Date.now() || request.headers.authorization !== 'Bearer ' + session.token) {
      return reply(response, 401, '配对已失效，请重试')
    }
    if (request.url !== '/preview') return reply(response, 404, '入口不存在')
    const template = validateTemplate(await readJson(request))
    const previous = operations.get(template.operationId)
    if (previous) {
      if (JSON.stringify(previous.template) !== JSON.stringify(template)) return reply(response, 409, '操作内容已变化')
      return reply(response, 200, previous.result)
    }
    if (!workspace && !await chooseWorkspace()) return reply(response, 200, { status: 'cancelled' })
    const { response: choice } = await dialog.showMessageBox(win, {
      type: 'question', title: '预览模板', message: template.relativePath,
      detail: workspace + '\n\n' + template.content, buttons: ['取消', '确认创建'], cancelId: 0, defaultId: 0,
    })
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
    reply(response, 422, message)
  } finally {
    inProgress = false
  }
})

app.whenReady().then(async () => {
  win = new BrowserWindow({ width: 440, height: 250, title: '工作台 Agent',
    webPreferences: { sandbox: true, contextIsolation: true, nodeIntegration: false } })
  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }))
  await win.loadURL('data:text/html;charset=utf-8,' + encodeURIComponent(
    '<!doctype html><meta charset="utf-8"><title>工作台 Agent</title><main style="font:16px Segoe UI,sans-serif;padding:22px"><h1>工作台 Agent</h1><p>在工作台点「在 Agent 中预览」。也可从菜单选择工作目录。</p></main>'))
  Menu.setApplicationMenu(Menu.buildFromTemplate([{ label: '工作目录', submenu: [
    { label: '选择目录', click: () => { if (!inProgress) void chooseWorkspace() } },
    { label: '打开目录', click: () => { if (workspace) void shell.openPath(workspace) } },
    { label: '撤销配对', click: () => { session = undefined } },
  ] }]))
  server.on('error', () => dialog.showErrorBox('Agent 无法监听', '端口 17831 已被占用或不可用。'))
  server.listen(port, host)
})
app.on('window-all-closed', () => app.quit())
