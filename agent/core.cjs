const fs = require('node:fs/promises')
const path = require('node:path')

function validateTemplate(input) {
  if (!input || !/^[a-zA-Z0-9-]{1,96}\.md$/.test(input.relativePath || '') ||
      typeof input.content !== 'string' || Buffer.byteLength(input.content) > 65_536 ||
      !/^[\da-f-]{36}$/i.test(input.operationId || '')) {
    throw new Error('模板或操作标识无效')
  }
  if (/^(con|prn|aux|nul|com[1-9]|lpt[1-9])\.md$/i.test(input.relativePath)) {
    throw new Error('文件名为系统保留名称')
  }
  return { operationId: input.operationId, relativePath: input.relativePath, content: input.content }
}

async function createTemplate(workspace, input) {
  const template = validateTemplate(input)
  const actual = await fs.realpath(workspace)
  if (actual !== workspace || !(await fs.stat(actual)).isDirectory()) {
    throw new Error('授权目录已变化，请重新选择')
  }
  await fs.writeFile(path.join(actual, template.relativePath), template.content, { flag: 'wx' })
  return { status: 'created', relativePath: template.relativePath }
}

module.exports = { validateTemplate, createTemplate }
