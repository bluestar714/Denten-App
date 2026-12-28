// 公共交通オープンデータセンターへの中継。トークンをアプリに入れないために使う。
// 受け取るのは路線・駅・方向の ID だけで、利用者の位置は受け取らない。
const BASE = 'https://api-challenge.odpt.org/api/v4/'
const DAY = 6 * 3600

const ID = {
  station: /^odpt\.Station:JR-East\.[A-Za-z0-9.-]{1,80}$/,
  railway: /^odpt\.Railway:JR-East\.[A-Za-z0-9.-]{1,80}$/,
  direction: /^odpt\.RailDirection:[A-Za-z0-9.-]{1,80}$/,
}
const ok = (name, v) => v !== null && ID[name].test(v)

// 決まった問い合わせだけを通す。[種類, 絞り込み, 保存する秒数]
const ROUTES = {
  '/v1/railways': () => ['odpt:Railway', { 'odpt:operator': 'odpt.Operator:JR-East' }, DAY],
  '/v1/stations': () => ['odpt:Station', { 'odpt:operator': 'odpt.Operator:JR-East' }, DAY],
  '/v1/info': () => ['odpt:TrainInformation', { 'odpt:operator': 'odpt.Operator:jre-is' }, 60],
  '/v1/trains': (q) => ok('railway', q.get('railway')) && ['odpt:Train', { 'odpt:railway': q.get('railway') }, 20],
  '/v1/timetable': (q) => ok('station', q.get('station')) && ok('direction', q.get('direction')) &&
    ['odpt:StationTimetable', { 'odpt:station': q.get('station'), 'odpt:railDirection': q.get('direction') }, DAY],
}

const reply = (status, message) => new Response(JSON.stringify({ error: message }), {
  status, headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' },
})

const jstDay = (ms) => new Date(ms + 9 * 3600e3).toISOString().slice(0, 10)

// 同時に来た同じ問い合わせを1回にまとめる
const pending = new Map()

async function upstream(url, ttl) {
  let r
  try {
    r = await fetch(url, { signal: AbortSignal.timeout(15000) })
  } catch {
    return null // 例外の文言には URL(=トークン)が入り得るので、使わない
  }
  if (r.status !== 200) return null
  const text = await r.text()
  return text.trimStart().startsWith('[') ? { text, ttl } : null
}

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url)
    if (request.method !== 'GET') return reply(405, 'GET only')
    const route = Object.hasOwn(ROUTES, url.pathname) ? ROUTES[url.pathname] : null
    if (!route) return reply(404, 'not found')
    if (!env.ODPT_TOKEN || !env.ODPT_UNTIL) return reply(503, 'not configured')
    if (jstDay(Date.now()) > env.ODPT_UNTIL) return reply(410, 'expired')
    const target = route(url.searchParams)
    if (!target) return reply(400, 'bad request')
    if (env.LIMIT) {
      const { success } = await env.LIMIT.limit({ key: request.headers.get('cf-connecting-ip') ?? 'unknown' })
      if (!success) return reply(429, 'too many requests')
    }

    const [type, filter, ttl] = target
    const query = Object.entries(filter).map(([k, v]) => `${k}=${v}`).join('&')
    const key = new Request(`${url.origin}/cache/${encodeURIComponent(type)}?${query}`) // トークンは含めない
    const hit = await caches.default.match(key)
    if (hit) return hit

    const name = key.url
    if (!pending.has(name)) {
      pending.set(name, upstream(`${BASE}${type}?${query}&acl:consumerKey=${env.ODPT_TOKEN}`, ttl).finally(() => pending.delete(name)))
    }
    const got = await pending.get(name)
    if (!got) return reply(502, 'upstream error')
    const response = new Response(got.text, {
      headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': `public, max-age=${ttl}` },
    })
    ctx.waitUntil(caches.default.put(key, response.clone()))
    return response
  },
}
