const fs = require('node:fs/promises')
const path = require('node:path')
const { createHash, randomUUID } = require('node:crypto')

const maxFileBytes = 16 * 1024 * 1024
const reserved = /^(con|prn|aux|nul|com[1-9¹²³]|lpt[1-9¹²³])(?:\.|$)/i
const openable = /\.(pdf|md|txt)$/i

function taskId(id) {
  if (typeof id !== 'string' || !/^[a-f\d]{8}(?:-[a-f\d]{4}){3}-[a-f\d]{12}$/i.test(id)) {
    throw new Error('任务标识无效')
  }
  return id.toLowerCase()
}

function fileName(name) {
  if (typeof name !== 'string' || name.length > 180 || name.split('/').some(part =>
    !part || /[<>:"\\|?*\x00-\x1f]/.test(part) || /[. ]$/.test(part) || reserved.test(part))) {
    throw new Error('文件路径无效')
  }
  return name
}

function materialRequest(input) {
  const id = taskId(input.taskId)
  const date = input.date
  if (typeof date !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(date) ||
      !Number.isFinite(Date.parse(date)) || new Date(date).toISOString().slice(0, 10) !== date) {
    throw new Error('请先为任务选择有效的计划日期')
  }
  if (!Array.isArray(input.files) || !input.files.length || input.files.length > 40) {
    throw new Error('每次可保存 1 到 40 个文件')
  }
  const seen = new Set()
  let total = 0
  const files = input.files.map(file => {
    const name = fileName(file.name)
    if (seen.has(name.toLowerCase())) throw new Error('材料内有重名文件')
    seen.add(name.toLowerCase())
    if (typeof file.data !== 'string' || !['text', 'base64'].includes(file.encoding)) {
      throw new Error('材料内容无效')
    }
    const bytes = Buffer.from(file.data, file.encoding === 'text' ? 'utf8' : 'base64')
    if (file.encoding === 'base64' && bytes.toString('base64') !== file.data) throw new Error('文件编码无效')
    total += bytes.length
    if (total > maxFileBytes) throw new Error('材料大小超过 16 MiB')
    return { name, bytes }
  })
  const title = String(input.title || '').replace(/[^\p{L}\p{N} _-]/gu, '-').trim()
  const label = [...title].slice(0, 44).join('') || 'task'
  return { id, date, directory: label + '-' + id, files }
}

async function directory(target, create = false) {
  if (create) await fs.mkdir(target).catch(error => { if (error.code !== 'EEXIST') throw error })
  const info = await fs.lstat(target)
  if (!info.isDirectory()) throw Object.assign(new Error('目录路径已变化，请重新定位'), { code: 'ENOTDIR' })
  if (await fs.realpath(target) !== target) throw new Error('目录路径已变化，请重新定位')
  return target
}

async function pathFor(root, name, create = false) {
  const segments = fileName(name).split('/')
  const base = segments.pop()
  let parent = await directory(root)
  for (const segment of segments) parent = await directory(path.join(parent, segment), create)
  return path.join(parent, base)
}

async function saveFiles(folder, files) {
  const created = []
  try {
    for (const file of files) {
      const target = await pathFor(folder, file.name, true)
      const handle = await fs.open(target, 'wx')
      created.push(target)
      try { await handle.writeFile(file.bytes) }
      finally { await handle.close() }
    }
  } catch (error) {
    await Promise.allSettled(created.map(target => fs.unlink(target)))
    throw error
  }
}

async function materialFile(folder, name) {
  const target = await pathFor(folder, name)
  if (!(await fs.lstat(target)).isFile() || await fs.realpath(target) !== target) {
    throw new Error('文件路径已变化')
  }
  return target
}

async function batchExists(folder, receipt) {
  if (!receipt) return false
  const checks = await Promise.all(receipt.files.map(async file => {
    try {
      const target = await materialFile(folder, file.name)
      if (receipt.saved) return true
      if ((await fs.stat(target)).size > maxFileBytes) return false
      return digest(await fs.readFile(target)) === file.digest
    } catch (error) {
      if (error.code === 'ENOENT') return false
      throw error
    }
  }))
  return checks.every(Boolean)
}

async function batchConflict(folder, files) {
  for (const file of files) {
    try {
      const target = await pathFor(folder, file.name)
      await fs.lstat(target)
      return true
    } catch (error) {
      if (error.code === 'ENOTDIR') return true
      if (error.code !== 'ENOENT') throw error
    }
  }
  return false
}

async function separateBatch(folder, files, batchId) {
  const label = '同步更新-' + batchId.slice(0, 12)
  for (let attempt = 1; attempt <= 20; attempt++) {
    const prefix = attempt === 1 ? label : label + '-' + attempt
    const candidates = files.map(file => ({ ...file, name: fileName(prefix + '/' + file.name) }))
    if (!await batchConflict(folder, candidates)) return candidates
  }
  throw new Error('可用同步目录已用尽，请整理本地任务目录后再试')
}

const digest = content => createHash('sha256').update(content).digest('hex')

async function fileToOpen(folder, name) {
  if (!openable.test(name)) throw new Error('请打开任务目录，在编辑器中处理此文件')
  return materialFile(folder, name)
}

async function exportTask(folder, task, target) {
  const { zipSync } = require('fflate')
  const files = Object.create(null)
  let bytes = 0
  let entries = 0
  const limit = 128 * 1024 * 1024
  const metadata = JSON.stringify({
    id: taskId(task.taskId), title: String(task.title || '').slice(0, 300),
    scheduledDate: String(task.date || '').slice(0, 10), completedOn: String(task.completedOn || '').slice(0, 10),
    sources: Array.isArray(task.links) ? task.links.filter(link => typeof link === 'string').slice(0, 20) : [],
  }, null, 2)
  files['任务.json'] = Buffer.from(metadata)
  async function collect(parent, prefix) {
    for (const entry of await fs.readdir(await directory(parent), { withFileTypes: true })) {
      if (++entries > 4000) throw new Error('归档最多包含 4,000 个文件和目录')
      const relative = fileName(prefix + entry.name)
      const current = path.join(parent, entry.name)
      if (entry.isDirectory()) {
        files['材料/' + relative + '/'] = new Uint8Array(0)
        await collect(current, relative + '/')
      } else {
        const source = await materialFile(folder, relative)
        const info = await fs.stat(source)
        if (info.size > limit - bytes) throw new Error('归档材料超过 128 MiB')
        const data = await fs.readFile(source)
        if ((bytes += data.length) > limit) throw new Error('归档材料超过 128 MiB')
        files['材料/' + relative] = data
      }
    }
  }
  await collect(folder, '')
  const data = zipSync(files, { level: 1 })
  const handle = await fs.open(target, 'wx')
  try { await handle.writeFile(data) }
  catch (error) {
    await handle.close()
    await fs.rm(target, { force: true })
    throw error
  }
  await handle.close()
}

async function loadSettings(file, workspace) {
  try {
    const state = JSON.parse(await fs.readFile(file, 'utf8'))
    return { workspace: state.workspace, tasks: state.tasks }
  } catch (error) {
    if (error.code !== 'ENOENT') throw error
    return { workspace, tasks: {} }
  }
}

async function saveSettings(file, state) {
  await fs.mkdir(path.dirname(file), { recursive: true })
  const temporary = file + '.' + randomUUID() + '.tmp'
  try {
    await fs.writeFile(temporary, JSON.stringify(state), { flag: 'wx' })
    await fs.rename(temporary, file)
  } finally {
    await fs.rm(temporary, { force: true })
  }
}

module.exports = { maxFileBytes, taskId, materialRequest, directory, saveFiles, materialFile, fileToOpen, exportTask,
  loadSettings, saveSettings, digest, batchExists, batchConflict, separateBatch }
