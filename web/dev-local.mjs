import { spawn } from 'node:child_process'
import { createRequire } from 'node:module'
import { mkdir } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'
import { createServer } from 'vite'

const web = fileURLToPath(new URL('./', import.meta.url))
const agent = fileURLToPath(new URL('../agent/', import.meta.url))
const data = new URL('../.pathless-dev/', import.meta.url)
const profile = fileURLToPath(new URL('profile', data))
const electron = createRequire(new URL('../agent/package.json', import.meta.url))('electron')
process.env.PATHLESS_AGENT_PORT ||= '17832'
await mkdir(profile, { recursive: true })
const server = await createServer({ root: web, configFile: fileURLToPath(new URL('vite.config.ts', import.meta.url)) })
await server.listen()
server.printUrls()
const url = server.resolvedUrls.local[0]
const child = spawn(electron, ['.'], {
  cwd: agent, stdio: 'inherit', env: {
    ...process.env,
    WORKBENCH_ORIGIN: url,
    PATHLESS_DEV_PROFILE: profile,
    PATHLESS_DEV_WORKSPACE: fileURLToPath(new URL('materials', data)),
  },
})
process.once('SIGINT', () => child.kill())
process.once('SIGTERM', () => child.kill())
child.once('error', async error => { console.error(error.message); await server.close(); process.exitCode = 1 })
child.once('exit', async code => { await server.close(); process.exitCode = code ?? 0 })
