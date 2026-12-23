// Bộ đệm webhook: nhận tin từ nền tảng (hiện có Telegram), ghi vào D1 rồi mới trả "đã nhận", sau đó chuyển về hub.
// VPS tắt thì tin nằm chờ ở D1 và được chuyển lại mỗi phút. Hub chống trùng theo mã tin nên chuyển lại không nhân đôi.
// CHỈ nhận tin chữ trong cuộc trò chuyện riêng. Không gửi gì cho khách. Không ghi nội dung tin, tên hay mã người vào log.

const BATCH = 50;
const MAX_BODY = 256 * 1024;
const MAX_TEXT = 10000;
const ACCOUNT_RE = /^telegram-[a-z0-9-]{1,40}$/;

const reply = (status, text) => new Response(text, { status });
const hex = (buf) => [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, '0')).join('');

/** So sánh không lộ độ dài khớp qua thời gian: so hai mã băm. */
async function same(a, b) {
  const h = async (s) => new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(s)));
  const [x, y] = [await h(a), await h(b)];
  let diff = 0;
  for (let i = 0; i < x.length; i++) diff |= x[i] ^ y[i];
  return diff === 0;
}

/** TELEGRAM_BOTS là JSON {"telegram-1": "<secret_token đã đặt cho webhook>"}. Sai khuôn thì coi như chưa có bot nào. */
function bots(env) {
  try {
    const o = JSON.parse(env.TELEGRAM_BOTS || '{}');
    return o && typeof o === 'object' ? o : {};
  } catch {
    return {};
  }
}

/** Đổi một update của Telegram sang khuôn tin của hub; null là loại tin không nhận. */
export function fromTelegram(update) {
  const m = update?.message;
  if (!m || m.chat?.type !== 'private' || !m.from || m.from.is_bot || typeof m.text !== 'string' || m.text.trim() === '') return null;
  if (!Number.isSafeInteger(m.message_id) || !Number.isSafeInteger(m.chat.id) || !Number.isSafeInteger(m.date)) return null;
  const name = [m.from.first_name, m.from.last_name].filter((s) => typeof s === 'string' && s.trim()).join(' ').trim();
  return {
    externalId: `${m.chat.id}:${m.message_id}`, // số tin của Telegram chỉ duy nhất trong một cuộc trò chuyện
    from: { externalId: String(m.chat.id), ...(name ? { name } : {}) },
    direction: 'in',
    kind: 'text',
    text: m.text.replaceAll('\0', '').slice(0, MAX_TEXT), // Postgres không nhận ký tự rỗng
    sentAt: new Date(m.date * 1000).toISOString(),
  };
}

export async function handleRequest(request, env, ctx) {
  const { pathname } = new URL(request.url);
  const account = /^\/telegram\/([^/]+)$/.exec(pathname)?.[1];
  if (request.method !== 'POST' || !account || !ACCOUNT_RE.test(account)) return reply(404, 'not found');
  const known = bots(env);
  const secret = Object.hasOwn(known, account) ? known[account] : null;
  const given = request.headers.get('x-telegram-bot-api-secret-token') || '';
  if (typeof secret !== 'string' || secret.length < 24 || !(await same(given, secret))) return reply(401, 'unauthorized');

  const raw = await request.arrayBuffer();
  if (raw.byteLength > MAX_BODY) return reply(200, 'ignored'); // trả lỗi thì Telegram gửi lại mãi và chặn các tin sau
  let message = null;
  try {
    message = fromTelegram(JSON.parse(new TextDecoder().decode(raw)));
  } catch {
    return reply(200, 'ignored');
  }
  if (!message) return reply(200, 'ignored');
  // Ghi hỏng thì lỗi này ném ra ngoài thành 500 và Telegram tự gửi lại: không báo "đã nhận" khi chưa lưu.
  await env.DB.prepare('INSERT INTO pending (account, external_id, message, created_at) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING')
    .bind(account, message.externalId, JSON.stringify(message), Date.now()).run();
  ctx.waitUntil(flush(env));
  return reply(200, 'ok');
}

/** Gửi một lô tin của một tài khoản về hub, ký như bộ nối Zalo. Trả mã HTTP, hoặc 0 khi không kết nối được. */
async function deliver(env, account, rows, fetchFn, now) {
  const body = `{"account":${JSON.stringify({ platform: 'telegram', key: account })},"messages":[${rows.map((r) => r.message).join(',')}]}`;
  const ts = String(Math.floor(now / 1000));
  const enc = new TextEncoder();
  const key = await crypto.subtle.importKey('raw', enc.encode(env.HUB_INGEST_SECRET), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  const signature = hex(await crypto.subtle.sign('HMAC', key, enc.encode(`${ts}.${body}`)));
  try {
    const res = await fetchFn(`${env.HUB_URL}/api/ingest/messages`, {
      method: 'POST',
      headers: { 'content-type': 'application/json', 'x-hub-timestamp': ts, 'x-hub-signature': signature },
      body,
      redirect: 'manual',
      signal: AbortSignal.timeout(10000),
    });
    await res.body?.cancel();
    return res.status;
  } catch {
    return 0;
  }
}

/** Chuyển tin đang chờ về hub, cũ trước. Hub chưa nhận thì giữ nguyên cho lần sau. */
export async function flush(env, { fetchFn = fetch, now = Date.now() } = {}) {
  if (!env.HUB_INGEST_SECRET || !env.HUB_URL) return;
  const remove = (rows) => env.DB.batch(rows.map((r) => env.DB.prepare('DELETE FROM pending WHERE id = ?').bind(r.id)));
  const { results: accounts } = await env.DB.prepare('SELECT DISTINCT account FROM pending').all();
  for (const { account } of accounts) {
    const { results: rows } = await env.DB.prepare('SELECT id, message FROM pending WHERE account = ? ORDER BY id LIMIT ?').bind(account, BATCH).all();
    const status = await deliver(env, account, rows, fetchFn, now);
    if (status === 200) {
      await remove(rows);
    } else if (status === 400 || status === 413) {
      // Hub chê nội dung: gửi từng tin để một tin hỏng không chặn các tin khác; tin nào vẫn bị chê thì bỏ.
      for (const row of rows) {
        const one = await deliver(env, account, [row], fetchFn, now);
        if (one === 200 || one === 400 || one === 413) await remove([row]);
        else break;
        if (one !== 200) console.log(`${account}: bỏ một tin hub không nhận (${one})`);
      }
    } else {
      console.log(`${account}: hub chưa nhận (${status}), giữ lại ${rows.length} tin`);
    }
  }
}

/** Mỗi phút: xóa tin quá hạn rồi chuyển phần còn lại. */
export async function tick(env, opts = {}) {
  const now = opts.now ?? Date.now();
  const ttl = Math.max(1, Number(env.TTL_DAYS) || 7) * 86400e3;
  const old = await env.DB.prepare('DELETE FROM pending WHERE created_at < ?').bind(now - ttl).run();
  if (old.meta?.changes > 0) console.log(`bỏ ${old.meta.changes} tin quá hạn chưa chuyển được`);
  await flush(env, { ...opts, now });
}

export default {
  fetch: handleRequest,
  scheduled: (_event, env, ctx) => { ctx.waitUntil(tick(env)); },
};
