import { cleanSignup } from '../lib/validate.js';
import { saveSignup } from '../lib/store.js';
import { json } from '../lib/admin.js';

const DUPLICATE = {
  address: 'This Solana address is already signed up.',
  x: 'This X username is already signed up.',
  telegram: 'This Telegram username is already signed up.',
};

export async function POST(request) {
  const raw = await request.text();
  if (raw.length > 2000) return json(413, { error: 'Too much data.' });
  let body;
  try {
    body = JSON.parse(raw);
  } catch {
    return json(400, { error: 'Bad request.' });
  }
  // Honeypot: real people never see or fill this field.
  if (body && typeof body.website === 'string' && body.website.trim() !== '') return json(200, { ok: true });

  const cleaned = cleanSignup(body);
  if (cleaned.errors) return json(400, { error: 'Check the highlighted fields.', fields: cleaned.errors });

  try {
    const result = await saveSignup(cleaned.value);
    if (result.duplicate) {
      return json(409, { error: DUPLICATE[result.duplicate], fields: { [result.duplicate]: DUPLICATE[result.duplicate] } });
    }
    return json(201, { ok: true });
  } catch (err) {
    console.error('signup failed', err);
    return json(500, { error: 'Something went wrong on our side. Please try again in a minute.' });
  }
}
