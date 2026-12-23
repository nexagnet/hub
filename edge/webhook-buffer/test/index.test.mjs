import test from 'node:test';
import assert from 'node:assert/strict';
import { createHmac } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { DatabaseSync } from 'node:sqlite';
import { flush, fromTelegram, handleRequest, tick } from '../src/index.mjs';

const BOT = 'bi-mat-gia-chi-de-chay-thu-0123';
const HUB = 'khoa-gia-chi-de-chay-thu-0123456789';
const T0 = Date.UTC(2026, 11, 23, 9);

/** D1 giả trên SQLite thật. */
function d1() {
  const db = new DatabaseSync(':memory:');
  db.exec(readFileSync(new URL('../migrations/0001_pending.sql', import.meta.url), 'utf8'));
  const stmt = (sql, args = []) => ({
    bind: (...a) => stmt(sql, a),
    run: async () => ({ meta: { changes: Number(db.prepare(sql).run(...args).changes) } }),
    all: async () => ({ results: db.prepare(sql).all(...args) }),
  });
  return { prepare: (sql) => stmt(sql), batch: (list) => Promise.all(list.map((s) => s.run())), count: () => db.prepare('SELECT count(*) AS n FROM pending').get().n };
}
const setup = () => ({ DB: d1(), HUB_URL: 'https://hub.example', HUB_INGEST_SECRET: '', TELEGRAM_BOTS: JSON.stringify({ 'telegram-1': BOT }), TTL_DAYS: '7' });
const update = (id, text = 'còn áo không shop', extra = {}) => ({
  update_id: id, message: { message_id: id, date: T0 / 1000, text, chat: { id: 777, type: 'private' }, from: { id: 777, is_bot: false, first_name: 'An', last_name: 'Lê' }, ...extra },
});
async function post(env, body, { path = '/telegram/telegram-1', secret = BOT } = {}) {
  const waits = [];
  const res = await handleRequest(new Request(`https://edge.example${path}`, {
    method: 'POST', headers: secret ? { 'x-telegram-bot-api-secret-token': secret } : {}, body: typeof body === 'string' ? body : JSON.stringify(body),
  }), env, { waitUntil: (p) => waits.push(p) });
  await Promise.all(waits);
  return res.status;
}
function hub(codes) {
  const calls = [];
  return { calls, fetchFn: async (url, o) => {
    calls.push({ url, ...o, json: JSON.parse(o.body) });
    const c = codes.length ? codes.shift() : 200;
    if (c === 'NET') throw new TypeError('đứt mạng');
    return new Response(null, { status: typeof c === 'function' ? c(calls.at(-1).json) : c });
  } };
}

test('sai hoặc thiếu khóa, sai đường, bot chưa khai báo thì từ chối và không lưu', async () => {
  const env = setup();
  assert.equal(await post(env, update(1), { secret: 'sai' }), 401);
  assert.equal(await post(env, update(1), { secret: null }), 401);
  assert.equal(await post(env, update(1), { path: '/telegram/telegram-2' }), 401);
  assert.equal(await post(env, update(1), { path: '/telegram/zalo-1' }), 404);
  assert.equal(await post({ ...env, TELEGRAM_BOTS: 'hỏng' }, update(1)), 401);
  assert.equal(await post({ ...env, TELEGRAM_BOTS: '{"telegram-1":""}' }, update(1), { secret: '' }), 401);
  assert.equal(env.DB.count(), 0);
});

test('chỉ nhận tin chữ riêng của người thật; loại khác vẫn trả 200 để Telegram không gửi lại', async () => {
  const env = setup();
  const bad = [
    update(1, undefined, { chat: { id: -5, type: 'group' } }), update(2, '  '), update(3, undefined, { text: undefined, photo: [{}] }),
    update(4, undefined, { from: { id: 1, is_bot: true } }), { update_id: 5, edited_message: update(5).message }, 'không phải json', 'null',
  ];
  for (const b of bad) assert.equal(await post(env, b), 200);
  assert.equal(env.DB.count(), 0);
  assert.deepEqual(fromTelegram(update(9)), {
    externalId: '777:9', from: { externalId: '777', name: 'An Lê' }, direction: 'in', kind: 'text', text: 'còn áo không shop', sentAt: '2026-12-23T09:00:00.000Z',
  });
});

test('lưu trước rồi chuyển đúng khuôn, đúng chữ ký; hub nhận xong thì xóa', async () => {
  const env = setup();
  assert.equal(await post(env, update(1)), 200);
  assert.equal(await post(env, update(1)), 200, 'Telegram gửi lại');
  assert.equal(await post(env, update(2, 'tin hai')), 200);
  assert.equal(env.DB.count(), 2, 'chưa có khóa hub thì tin nằm chờ');
  env.HUB_INGEST_SECRET = HUB;
  const h = hub([]);
  await flush(env, { fetchFn: h.fetchFn, now: T0 });
  assert.equal(h.calls.length, 1);
  const c = h.calls[0];
  assert.equal(c.url, 'https://hub.example/api/ingest/messages');
  assert.equal(c.headers['x-hub-signature'], createHmac('sha256', HUB).update(`${c.headers['x-hub-timestamp']}.${c.body}`).digest('hex'));
  assert.deepEqual(c.json.account, { platform: 'telegram', key: 'telegram-1' });
  assert.deepEqual(c.json.messages.map((m) => m.text), ['còn áo không shop', 'tin hai']);
  assert.equal(env.DB.count(), 0);
});

test('VPS tắt, hub lỗi hay chưa khai báo tài khoản thì giữ tin, lần sau chuyển tiếp', async () => {
  const env = setup();
  await post(env, update(1));
  env.HUB_INGEST_SECRET = HUB;
  for (const code of ['NET', 502, 401, 404, 302]) {
    await flush(env, { fetchFn: hub([code]).fetchFn, now: T0 });
    assert.equal(env.DB.count(), 1, String(code));
  }
  await flush(env, { fetchFn: hub([200]).fetchFn, now: T0 });
  assert.equal(env.DB.count(), 0);
});

test('một tin hub chê chỉ bỏ riêng tin đó', async () => {
  const env = setup();
  for (const [i, t] of ['một', 'hỏng', 'ba'].entries()) await post(env, update(i + 1, t));
  env.HUB_INGEST_SECRET = HUB;
  const judge = (j) => (j.messages.some((m) => m.text === 'hỏng') ? 400 : 200);
  const h = hub([judge, judge, judge, judge]);
  await flush(env, { fetchFn: h.fetchFn, now: T0 });
  assert.equal(h.calls.length, 4);
  assert.equal(env.DB.count(), 0);
});

test('tin quá hạn chưa chuyển được thì xóa', async () => {
  const env = setup();
  await post(env, update(1));
  env.HUB_INGEST_SECRET = HUB;
  await tick(env, { fetchFn: hub(['NET']).fetchFn, now: Date.now() + 6 * 86400e3 });
  assert.equal(env.DB.count(), 1);
  await tick(env, { fetchFn: hub(['NET']).fetchFn, now: Date.now() + 8 * 86400e3 });
  assert.equal(env.DB.count(), 0);
});

test('ghi D1 hỏng thì không báo đã nhận', async () => {
  const env = setup();
  env.DB = { prepare: () => ({ bind: () => ({ run: async () => { throw new Error('D1'); } }) }) };
  await assert.rejects(post(env, update(1)));
});
