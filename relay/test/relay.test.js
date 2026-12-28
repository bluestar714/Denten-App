import { test, beforeEach } from 'node:test'
import assert from 'node:assert/strict'
import relay from '../src/index.js'

const TOKEN = 'SECRET-TOKEN'
let calls, store, respond, env
beforeEach(() => {
  calls = []; store = new Map(); respond = () => new Response('[{"a":1}]')
  env = { ODPT_TOKEN: TOKEN, ODPT_UNTIL: '2999-01-01' }
  globalThis.fetch = async (u) => { calls.push(String(u)); return respond() }
  globalThis.caches = { default: { match: async (k) => store.get(k.url)?.clone(), put: async (k, v) => void store.set(k.url, v) } }
})
const get = async (path, init) => {
  const waits = []
  const r = await relay.fetch(new Request('https://relay.example' + path, init), env, { waitUntil: (p) => waits.push(p) })
  await Promise.all(waits)
  const text = await r.text()
  assert.ok(!text.includes(TOKEN) && ![...r.headers.values()].join().includes(TOKEN))
  return { status: r.status, text, headers: r.headers }
}
const TT = '/v1/timetable?station=odpt.Station:JR-East.A.Kita&direction=odpt.RailDirection:Southbound'

test('決まった問い合わせを中継し、2回目は保存した応答を返す', async () => {
  for (const p of ['/v1/railways', '/v1/stations', '/v1/info', '/v1/trains?railway=odpt.Railway:JR-East.A', TT]) {
    calls = []
    assert.deepEqual([(await get(p)).status, (await get(p)).text, calls.length], [200, '[{"a":1}]', 1], p)
    assert.ok(calls[0].startsWith('https://api-challenge.odpt.org/api/v4/odpt:') && calls[0].endsWith(TOKEN))
  }
  assert.ok([...store.keys()].every((k) => !k.includes(TOKEN)))
})
test('同時の問い合わせは1回にまとめる', async () => {
  await Promise.all([get(TT), get(TT), get(TT)])
  assert.equal(calls.length, 1)
})
test('それ以外は中継しない', async () => {
  const bad = ['/v1/trains', '/v1/trains?railway=odpt.Railway:Other.A', '/v1/trains?railway=odpt.Railway:JR-East.A%26acl:consumerKey=x',
    '/v1/trains?railway=odpt.Railway:JR-East.A%0A', '/v1/timetable?station=odpt.Station:JR-East.A.Kita']
  for (const p of bad) assert.equal((await get(p)).status, 400, p)
  for (const p of ['/', '/v1/toString', '/toString', '/v1/railways/']) assert.equal((await get(p)).status, 404, p)
  assert.equal((await get('/v1/info', { method: 'POST' })).status, 405)
  assert.equal(calls.length, 0)
})
test('失敗した応答は保存せず、中身も見せない', async () => {
  for (const f of [() => new Response(`bad ${TOKEN}`, { status: 403 }), () => new Response(`Invalid ${TOKEN}`), () => { throw new Error(TOKEN) }]) {
    respond = f
    assert.equal((await get('/v1/info')).status, 502)
  }
  assert.equal(store.size, 0)
})
test('期限切れ・未設定・使いすぎ', async () => {
  env.LIMIT = { limit: async () => ({ success: false }) }
  assert.equal((await get('/v1/info')).status, 429)
  env.ODPT_UNTIL = '2020-01-01'
  assert.equal((await get('/v1/info')).status, 410)
  env.ODPT_TOKEN = ''
  assert.equal((await get('/v1/info')).status, 503)
  assert.equal(calls.length, 0)
})
