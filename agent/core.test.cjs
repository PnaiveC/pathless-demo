const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const { tmpdir } = require('node:os')
const path = require('node:path')
const { randomUUID } = require('node:crypto')
const { createTemplate } = require('./core.cjs')

test('only creates a new template inside the chosen workspace', async () => {
  const directory = await fs.realpath(await fs.mkdtemp(path.join(tmpdir(), 'pathless-agent-')))
  const template = { operationId: randomUUID(), relativePath: 'exercise.md', content: 'first' }
  await createTemplate(directory, template)
  await assert.rejects(createTemplate(directory, { ...template, content: 'second' }), { code: 'EEXIST' })
  await assert.rejects(createTemplate(directory, { ...template, relativePath: '../escape.md' }))
  await assert.rejects(createTemplate(directory, { ...template, relativePath: 'CON.md' }))
  assert.equal(await fs.readFile(path.join(directory, 'exercise.md'), 'utf8'), 'first')
  await fs.unlink(path.join(directory, 'exercise.md'))
  await fs.rmdir(directory)
})
