// Field rules for the beta tester form. The page runs a copy of these checks for instant
// feedback; the API is the one that counts.

const B58 = '123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz';
const B58_MAP = new Map([...B58].map((c, i) => [c, i]));

/** Decodes base58 to bytes, or returns null if the text isn't base58. */
export function base58Decode(text) {
  if (typeof text !== 'string' || text.length === 0) return null;
  const bytes = [];
  for (const ch of text) {
    const value = B58_MAP.get(ch);
    if (value === undefined) return null;
    let carry = value;
    for (let i = 0; i < bytes.length; i++) {
      carry += bytes[i] * 58;
      bytes[i] = carry & 0xff;
      carry >>= 8;
    }
    while (carry > 0) {
      bytes.push(carry & 0xff);
      carry >>= 8;
    }
  }
  for (const ch of text) {
    if (ch !== '1') break;
    bytes.push(0);
  }
  return Uint8Array.from(bytes.reverse());
}

/** A Solana wallet address: base58 text that decodes to exactly 32 bytes. */
export function cleanSolanaAddress(input) {
  const text = String(input ?? '').trim();
  if (text.length < 32 || text.length > 44) return { error: 'That doesn’t look like a Solana address.' };
  const bytes = base58Decode(text);
  if (!bytes || bytes.length !== 32) return { error: 'That doesn’t look like a Solana address.' };
  return { value: text };
}

function stripHandle(input, hosts) {
  let text = String(input ?? '').trim();
  text = text.replace(/^https?:\/\//i, '').replace(/^www\./i, '');
  for (const host of hosts) {
    if (text.toLowerCase().startsWith(host + '/')) {
      text = text.slice(host.length + 1);
      break;
    }
  }
  text = text.split(/[/?#]/)[0];
  return text.replace(/^@+/, '').trim();
}

/** X (Twitter) username: 1–15 letters, numbers or underscores. */
export function cleanXHandle(input) {
  const handle = stripHandle(input, ['x.com', 'twitter.com', 'mobile.twitter.com']);
  if (!/^[A-Za-z0-9_]{1,15}$/.test(handle)) return { error: 'Enter your X username, like @livebags.' };
  return { value: handle };
}

/** Telegram username: 5–32 characters, starts with a letter, letters/numbers/underscores. */
export function cleanTelegramHandle(input) {
  const handle = stripHandle(input, ['t.me', 'telegram.me']);
  if (!/^[A-Za-z][A-Za-z0-9_]{3,30}[A-Za-z0-9]$/.test(handle)) {
    return { error: 'Enter your Telegram username, like @livebags.' };
  }
  return { value: handle };
}

/** Cleans the whole form. Returns { value } or { errors: { field: message } }. */
export function cleanSignup(body) {
  const x = cleanXHandle(body?.x);
  const tg = cleanTelegramHandle(body?.telegram);
  const address = cleanSolanaAddress(body?.address);
  const errors = {};
  if (x.error) errors.x = x.error;
  if (tg.error) errors.telegram = tg.error;
  if (address.error) errors.address = address.error;
  if (Object.keys(errors).length) return { errors };
  return { value: { x: x.value, telegram: tg.value, address: address.value } };
}

/** Makes a CSV cell safe, including against spreadsheet formula injection. */
export function csvCell(value) {
  let text = String(value ?? '');
  if (/^[=+\-\t\r]/.test(text)) text = "'" + text;
  return /[",\n\r]/.test(text) ? '"' + text.replace(/"/g, '""') + '"' : text;
}
