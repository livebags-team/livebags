import { deleteSignup } from '../../lib/store.js';
import { isAdmin, json } from '../../lib/admin.js';
import { cleanSolanaAddress } from '../../lib/validate.js';

// POST /api/admin/delete  {"address": "<solana address>"}
// Needs "Authorization: Bearer <BETA_ADMIN_KEY>".
export async function POST(request) {
  if (!isAdmin(request)) return json(401, { error: 'Wrong or missing admin key.' });
  let body;
  try {
    body = await request.json();
  } catch {
    return json(400, { error: 'Bad request.' });
  }
  const address = cleanSolanaAddress(body?.address);
  if (address.error) return json(400, { error: address.error });
  const removed = await deleteSignup(address.value);
  return json(removed ? 200 : 404, { removed });
}
