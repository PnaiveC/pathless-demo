const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const { tmpdir } = require('node:os')
const { randomUUID } = require('node:crypto')
const { unzipSync } = require('fflate')
const { materialRequest, directory, saveFiles, fileToOpen, exportTask, loadSettings, saveSettings } = require('./task-files.cjs')

test('persists a dated project and rolls back files from a conflicting batch', async t => {
  const root = await fs.realpath(await fs.mkdtemp(path.join(tmpdir(), 'pathless-material-')))
  t.after(() => fs.rm(root, { recursive: true, force: true }))
  const taskId = randomUUID()
  const input = { taskId, date: '2026-12-02', title: '离散结构', files: [
    { name: '练习.txt', encoding: 'text', data: '关系与闭包' },
    { name: 'tests/check.js', encoding: 'text', data: '// test' },
  ] }
  const task = materialRequest(input)
  const dated = await directory(path.join(root, task.date), true)
  const folder = await directory(path.join(dated, task.directory), true)
  await saveFiles(folder, task.files)
  const settings = path.join(root, 'profile', 'settings.json')
  const state = { workspace: root, tasks: { [taskId]: { folder, files: task.files.map(file => file.name) } } }
  await saveSettings(settings, state)
  assert.deepEqual(await loadSettings(settings, 'other'), state)
  assert.equal(await fileToOpen(folder, '练习.txt'), path.join(folder, '练习.txt'))
  await assert.rejects(fileToOpen(folder, 'tests/check.js'))
  const batch = materialRequest({ ...input, files: [
    { name: 'earlier.txt', encoding: 'text', data: 'temporary' },
    { name: '练习.txt', encoding: 'text', data: 'overwrites original' },
  ] })
  await assert.rejects(saveFiles(folder, batch.files), { code: 'EEXIST' })
  await assert.rejects(fs.access(path.join(folder, 'earlier.txt')), { code: 'ENOENT' })
  assert.equal(await fs.readFile(path.join(folder, '练习.txt'), 'utf8'), '关系与闭包')
  for (const name of ['../escape.txt', 'COM¹.md', 'folder/trailing. ', 'bad:name.txt']) {
    assert.throws(() => materialRequest({ ...input, files: [{ name, encoding: 'text', data: '' }] }))
  }
  const target = path.join(root, 'archive.zip')
  await exportTask(folder, { ...input, completedOn: '2026-12-03', links: ['https://example.test/source'] }, target)
  const exported = unzipSync(await fs.readFile(target))
  assert.equal(Buffer.from(exported['材料/练习.txt']).toString(), '关系与闭包')
  assert.equal(Buffer.from(exported['材料/tests/check.js']).toString(), '// test')
  const manifest = JSON.parse(Buffer.from(exported['任务.json']).toString())
  assert.equal(manifest.id, taskId)
  assert.deepEqual(manifest.sources, ['https://example.test/source'])
  await assert.rejects(exportTask(folder, input, target), { code: 'EEXIST' })
})
