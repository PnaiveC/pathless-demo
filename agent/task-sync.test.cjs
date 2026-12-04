const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const { tmpdir } = require('node:os')
const { batchExists, batchConflict, separateBatch, digest, saveFiles, saveSettings, loadSettings } = require('./task-files.cjs')

test('recovers a pending receipt only when the whole batch matches and preserves local edits after confirmation', async t => {
  const folder = await fs.realpath(await fs.mkdtemp(path.join(tmpdir(), 'pathless-sync-')))
  t.after(() => fs.rm(folder, { recursive: true, force: true }))
  const files = [{ name: 'README.md', bytes: Buffer.from('one') }, { name: 'src/App.vue', bytes: Buffer.from('two') }]
  const receipt = { id: 'test', saved: false, files: files.map(file => ({ name: file.name, digest: digest(file.bytes) })) }

  await saveFiles(folder, files.slice(0, 1))
  assert.equal(await batchExists(folder, receipt), false)
  await saveFiles(folder, files.slice(1))
  assert.equal(await batchExists(folder, receipt), true)
  await fs.writeFile(path.join(folder, 'README.md'), 'local edits')
  assert.equal(await batchExists(folder, receipt), false)

  const settings = path.join(folder, 'settings.json')
  await saveSettings(settings, { workspace: folder, tasks: { t: { batches: [{ ...receipt, saved: true }] } } })
  const stored = await loadSettings(settings)
  assert.equal(await batchExists(folder, stored.tasks.t.batches[0]), true)
  await fs.unlink(path.join(folder, 'src', 'App.vue'))
  assert.equal(await batchExists(folder, stored.tasks.t.batches[0]), false)
})

test('finds a separate sync directory without replacing colliding files or directories', async t => {
  const folder = await fs.realpath(await fs.mkdtemp(path.join(tmpdir(), 'pathless-sync-')))
  t.after(() => fs.rm(folder, { recursive: true, force: true }))
  const id = 'a'.repeat(64)
  const files = [{ name: 'src/App.vue', bytes: Buffer.from('generated') }]
  await fs.writeFile(path.join(folder, 'src'), 'local file')
  assert.equal(await batchConflict(folder, files), true)

  const first = await separateBatch(folder, files, id)
  assert.equal(first[0].name, '同步更新-aaaaaaaaaaaa/src/App.vue')
  await saveFiles(folder, first)
  const next = await separateBatch(folder, files, id)
  assert.equal(next[0].name, '同步更新-aaaaaaaaaaaa-2/src/App.vue')
  assert.equal(await fs.readFile(path.join(folder, 'src'), 'utf8'), 'local file')
})
