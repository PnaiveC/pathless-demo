import assert from 'node:assert/strict'
import { createServer as httpServer } from 'node:http'
import { once } from 'node:events'
import test from 'node:test'
import { createServer } from 'vite'

test('workbench protects the page and forwards the original browser authority', async t => {
  const api = httpServer((req, res) => res.end(JSON.stringify([req.headers.host, req.headers.origin])))
  api.listen(0, '127.0.0.1')
  await once(api, 'listening')
  t.after(() => api.close())
  const previous = process.env.PATHLESS_API_PORT
  process.env.PATHLESS_API_PORT = String(api.address().port)
  t.after(() => {
    if (previous === undefined) delete process.env.PATHLESS_API_PORT
    else process.env.PATHLESS_API_PORT = previous
  })
  const web = await createServer({ server: { port: 0, watch: null }, optimizeDeps: { noDiscovery: true } })
  t.after(() => web.close())
  await web.listen()
  const host = '127.0.0.1:' + web.httpServer.address().port
  const origin = 'http://' + host
  const page = await fetch(origin, { headers: { Origin: 'http://localhost:1234' } })
  assert.equal(page.headers.get('access-control-allow-origin'), null)
  assert.match(page.headers.get('content-security-policy'), /frame-ancestors 'none'/)
  await page.text()
  const response = await fetch(origin + '/api/v1/session', { method: 'POST', headers: { Origin: origin } })
  assert.deepEqual(await response.json(), [host, origin])
})
