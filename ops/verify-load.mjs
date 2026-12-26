// Runs only against a new, disposable, loopback-only stack made from local Relay images.
// --full uses the beta observation window. Default is a short smoke run.
import { execFileSync } from 'node:child_process'
import { randomUUID, randomBytes } from 'node:crypto'
import { setTimeout as sleep } from 'node:timers/promises'
import assert from 'node:assert/strict'
const docker = (...args) =>
  execFileSync('docker', args, { encoding: 'utf8', timeout: 120000 }).trim()
const scope = 'relay-load-' + randomUUID()
const full = process.argv.includes('--full')
const warm = full ? 300 : 3
const duration = full ? 1800 : 10
const env = {
  ...process.env,
  POSTGRES_PASSWORD: randomBytes(32).toString('hex'),
  RELAY_CONTENT_KEY: randomBytes(32).toString('hex'),
}
env.SPRING_DATASOURCE_PASSWORD = env.POSTGRES_PASSWORD
const containers = []
const streamAbort = new AbortController()
let failures = 0
function launch(name, ...params) {
  const id = execFileSync(
    'docker',
    ['run', '--network', scope, '--network-alias', name, '-d', '--rm', ...params],
    { encoding: 'utf8', env },
  ).trim()
  containers.push(id)
  return id
}
function endpoint(id, port) {
  const addr = docker('port', id, String(port))
  assert.match(addr, /^127\.0\.0\.1:\d+$/)
  return 'http://' + addr
}
function handle(i) {
  return 'user' + String(i).padStart(4, '0')
}
function percentile(data) {
  const values = data.toSorted((a, b) => a - b)
  return { samples: values.length, p95: Math.ceil(values[Math.ceil(values.length * 0.95) - 1]) }
}
docker('network', 'create', scope)
const keepAlive = setInterval(() => {}, 30000)
try {
  const pg = launch(
    'db',
    '--tmpfs',
    '/var/lib/postgresql/data',
    '-e',
    'POSTGRES_PASSWORD',
    '-e',
    'POSTGRES_USER=relay',
    'postgres:16-bookworm',
  )
  const sql = (query) =>
    docker('exec', pg, 'psql', '-U', 'relay', '-v', 'ON_ERROR_STOP=1', '-Atc', query)
  const updates = endpoint(launch('events', '-p', '127.0.0.1::4312', 'relay-realtime'), 4312)
  for (let i = 0; i < 40; i++) {
    try {
      docker('exec', pg, 'pg_isready', '-h', '127.0.0.1', '-U', 'relay')
      break
    } catch {
      await sleep(500)
    }
  }
  const api = endpoint(
    launch(
      'api',
      '-p',
      '127.0.0.1::4311',
      '-e',
      'RELAY_CONTENT_KEY',
      '-e',
      'RELAY_EVENTS=http://events:4312',
      '-e',
      'SPRING_DATASOURCE_PASSWORD',
      '-e',
      'SPRING_DATASOURCE_URL=jdbc:postgresql://db/relay',
      'relay-api',
    ),
    4311,
  )
  const request = async (i, path, data) => {
    const res = await fetch(api + '/api/' + path, {
      headers: {
        'X-Relay': '1',
        Cookie: 'relay_session=fixture' + i,
        'Content-Type': 'application/json',
      },
      method: data ? 'POST' : 'GET',
      body: JSON.stringify(data),
      signal: AbortSignal.timeout(8000),
    })
    if (!res.ok) throw new Error(path + ' failed ' + res.status)
    return data ? res.text() : res.json()
  }
  for (let i = 0; i < 60; i++) {
    try {
      await request(0, 'auth/info')
      break
    } catch {
      await sleep(500)
    }
  }
  sql(`insert into accounts(handle,display_name,created) select 'user'||lpad(i::text,4,'0'),'Test',0 from generate_series(0,999) i;
 insert into devices select i::text,'user'||lpad(i::text,4,'0'),encode(sha256(convert_to('fixture'||i,'utf8')),'hex'),'Test',extract(epoch from now())*1000,false from generate_series(0,99) i;
 insert into links(a,b,state) select 'user'||lpad(i::text,4,'0'),'user'||lpad((i+1)::text,4,'0'),'connected' from generate_series(0,998,2) i;`)
  const send = (i, body) =>
    request(i, 'threads/' + handle(i ^ 1) + '/messages', { requestId: randomUUID(), body })
  await send(0, 'Historical fixture')
  sql(`insert into posts(channel,author,request_id,body,sent_at)
 select a||':'||b,a,gen_random_uuid()::text,(select body from posts limit 1),0 from generate_series(1,999999) i join links on a='user'||lpad(((i%500)*2)::text,4,'0');
 insert into positions select handle, a||':'||b,1000000 from accounts join links on handle in (a,b);
 analyze posts;`)
  assert.equal(sql('select count(*) from posts'), '1000000')
  const sent = new Map(),
    received = new Set(),
    times = [],
    visible = [],
    connections = []
  async function listen(i, topic, connected) {
    const start = performance.now()
    const res = await fetch(updates + '/events/' + topic, { signal: streamAbort.signal })
    if (!res.ok) throw Error('Stream unavailable')
    connections.push(performance.now() - start)
    connected()
    for await (const chunk of res.body) {
      if (!Buffer.from(chunk).toString().includes('refresh')) continue
      const inbox = await request(i, 'inbox')
      for (const m of inbox.threads[0].messages) {
        if (m.author === handle(i) || !sent.has(m.body) || received.has(m.body)) continue
        received.add(m.body)
        visible.push(performance.now() - sent.get(m.body))
      }
    }
  }
  const ready = Array.from(
    { length: 100 },
    (_, i) =>
      new Promise((resolve, reject) => {
        request(i, 'inbox')
          .then((r) => listen(i, r.topic, resolve))
          .catch((e) => {
            if (!streamAbort.signal.aborted) {
              failures++
              reject(e)
            }
          })
      }),
  )
  await Promise.race([
    Promise.all(ready),
    sleep(30000, null, { ref: false }).then(() => {
      throw Error('Stream startup timeout')
    }),
  ])
  const start = performance.now(),
    work = []
  for (let n = 0; n < (duration + warm) * 50; n++) {
    await sleep(Math.max(0, start + n * 20 - performance.now()))
    const now = performance.now(),
      body = randomUUID(),
      measured = n >= warm * 50
    if (measured) sent.set(body, now)
    work.push(
      send(n % 100, body)
        .then(() => {
          if (measured) times.push(performance.now() - now)
        })
        .catch(() => {
          failures++
        }),
    )
  }
  await Promise.all(work)
  for (let j = 0; j < 100 && received.size < sent.size; j++) await sleep(100)
  console.log({
    warmupSeconds: warm,
    durationSeconds: duration,
    streams: connections.length,
    failed: failures,
    connectionMs: percentile(connections),
    acceptanceMs: percentile(times),
    submissionToRecipientFetchMs: percentile(visible),
  })
  assert.equal(failures, 0)
  assert.equal(received.size, sent.size)
  assert.equal(sql('select count(*) from posts'), String(1000000 + work.length))
  assert.ok(percentile(times).p95 <= 500)
  assert.ok(percentile(connections).p95 <= 2000)
} finally {
  clearInterval(keepAlive)
  streamAbort.abort()
  for (const id of containers.reverse()) docker('stop', '-t', '3', id)
  docker('network', 'rm', scope)
}
