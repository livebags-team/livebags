import { allSignups } from '../../lib/store.js';
import { isAdmin, json } from '../../lib/admin.js';
import { csvCell } from '../../lib/validate.js';

// GET /api/admin/export            -> JSON list of sign-ups
// GET /api/admin/export?format=csv -> CSV download
// Needs "Authorization: Bearer <BETA_ADMIN_KEY>".
export async function GET(request) {
  if (!isAdmin(request)) return json(401, { error: 'Wrong or missing admin key.' });
  const signups = await allSignups();
  const format = new URL(request.url).searchParams.get('format');
  if (format !== 'csv') return json(200, { count: signups.length, signups });

  const rows = [['signed_up_at', 'x_username', 'telegram_username', 'solana_address']];
  for (const s of signups) rows.push([s.signedUpAt, '@' + s.x, '@' + s.telegram, s.address]);
  const csv = rows.map((r) => r.map(csvCell).join(',')).join('\r\n') + '\r\n';
  const day = new Date().toISOString().slice(0, 10);
  return new Response(csv, {
    headers: {
      'content-type': 'text/csv; charset=utf-8',
      'content-disposition': `attachment; filename="livebags-beta-testers-${day}.csv"`,
      'cache-control': 'no-store',
    },
  });
}
