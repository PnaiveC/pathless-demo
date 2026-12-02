let token = ''
const url = 'http://127.0.0.1:17831'

async function request<T>(path: string, body: object): Promise<T> {
  const response = await fetch(url + path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}) },
    body: JSON.stringify(body),
  }).catch(() => { throw new Error('无法连接本地 Agent。请启动 Agent，或复制模板继续。') })
  if (!response.ok) throw Object.assign(new Error(await response.text()), { status: response.status })
  return response.json() as Promise<T>
}

export async function previewTemplate(relativePath: string, content: string) {
  const body = { operationId: crypto.randomUUID(), relativePath, content }
  if (!token) token = (await request<{ token: string }>('/pair', {})).token
  try {
    return await request<{ status: string }>('/preview', body)
  } catch (error) {
    if ((error as { status?: number }).status !== 401) throw error
    token = ''
    token = (await request<{ token: string }>('/pair', {})).token
    return request<{ status: string }>('/preview', body)
  }
}

export async function agentAvailable() {
  try { return (await fetch(url + '/status', { signal: AbortSignal.timeout(1800) })).ok }
  catch { return false }
}

export function clearPairing() { token = '' }
