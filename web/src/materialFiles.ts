import type { LocalMaterial } from './agentClient'

const fileLimit = 16 * 1024 * 1024

async function encode(blob: Blob, name: string): Promise<LocalMaterial> {
  const url = await new Promise<string>((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result))
    reader.onerror = () => reject(new Error('无法读取文件'))
    reader.readAsDataURL(blob)
  })
  return { name, encoding: 'base64', data: url.slice(url.indexOf(',') + 1) }
}

export async function downloadMaterial(source: string) {
  const link = new URL(source)
  if (!['https:', 'http:'].includes(link.protocol) || link.username || link.password) throw new Error('文件链接无效')
  const response = await fetch(link, {
    credentials: 'omit', referrerPolicy: 'no-referrer', signal: AbortSignal.timeout(20000),
  }).catch(() => { throw new Error('来源站点无法直接下载。请打开原链接下载，再添加文件。') })
  if (!response.ok || !response.body || response.headers.get('Content-Type')?.includes('text/html')) {
    throw new Error('此链接未直接返回文件。请打开原链接下载，再添加文件。')
  }
  const reader = response.body.getReader()
  const chunks: Uint8Array<ArrayBuffer>[] = []
  let length = 0
  while (true) {
    const { done, value } = await reader.read()
    if (done) break
    length += value.byteLength
    if (length > fileLimit - 8192) {
      await reader.cancel()
      throw new Error('文件超过 16 MiB')
    }
    chunks.push(new Uint8Array(value))
  }
  const target = new URL(response.url || link.href)
  const tail = target.pathname.split('/').at(-1) || '资料'
  const name = (decodeURIComponent(tail).replace(/[^\p{L}\p{N} ._-]/gu, '-').trim().replace(/[. ]+$/, '').slice(0, 100) || '资料')
  const filename = /\.[a-z\d]{1,8}$/i.test(name) ? name :
    name + (response.headers.get('Content-Type')?.includes('application/pdf') ? '.pdf' : '.bin')
  return [
    await encode(new Blob(chunks), filename),
    { name: filename + '.来源.txt', encoding: 'text' as const, data: '来源\n' + link.href + '\n' },
  ]
}
