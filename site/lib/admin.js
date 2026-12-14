import { timingSafeEqual, createHash } from 'node:crypto';

const digest = (text) => createHash('sha256').update(String(text)).digest();

/** True when the request carries "Authorization: Bearer <BETA_ADMIN_KEY>". */
export function isAdmin(request) {
  const expected = process.env.BETA_ADMIN_KEY;
  if (!expected || expected.length < 16) return false;
  const header = request.headers.get('authorization') || '';
  const given = header.startsWith('Bearer ') ? header.slice(7).trim() : '';
  if (!given) return false;
  return timingSafeEqual(digest(given), digest(expected));
}

export const json = (status, body) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' },
  });
