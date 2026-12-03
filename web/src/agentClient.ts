let token = ''
declare const __PATHLESS_AGENT_PORT__: number
const url = 'http://127.0.0.1:' + __PATHLESS_AGENT_PORT__
export type LocalMaterial = { name: string; encoding: 'text' | 'base64'; data: string }
export type AgentState = 'offline' | 'available' | 'paired'
const authorization = () => token ? { Authorization: 'Bearer ' + token } : undefined

async function request<T>(path: string, body: object): Promise<T> {
  const response = await fetch(url + path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...authorization() },
    body: JSON.stringify(body),
  }).catch(() => { throw new Error('无法连接本地 Agent。请从开始菜单启动 Pathless Agent，再重试。') })
  if (!response.ok) throw Object.assign(new Error(await response.text()), { status: response.status })
  return response.json() as Promise<T>
}

export async function localRequest<T>(path: string, body: object, prompt = true): Promise<T> {
  if (!token && prompt) await pairAgent()
  try {
    return await request<T>(path, body)
  } catch (error) {
    if ((error as { status?: number }).status !== 401) throw error
    token = ''
    if (!prompt) throw error
    await pairAgent()
    return request<T>(path, body)
  }
}

export async function pairAgent() { token = (await request<{ token: string }>('/pair', {})).token }

export async function agentState(): Promise<AgentState> {
  try {
    const response = await fetch(url + '/status', { headers: authorization(), signal: AbortSignal.timeout(1800) })
    if (!response.ok) return 'offline'
    return (await response.json()).paired ? 'paired' : 'available'
  } catch { return 'offline' }
}

export function clearPairing() { token = '' }
