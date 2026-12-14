// Sign-ups live in a private Vercel Blob store (token: BLOB_READ_WRITE_TOKEN, set by Vercel when
// the store is connected to the project).
//   signups/<address>.json      one record per tester (unique by Solana address)
//   claims/x/<handle>           marks an X handle as taken (lower case)
//   claims/tg/<handle>          marks a Telegram handle as taken (lower case)
import { put, head, get, list, del, BlobNotFoundError } from '@vercel/blob';

const ACCESS = { access: 'private' };

const recordPath = (address) => `signups/${address}.json`;
const xClaim = (handle) => `claims/x/${handle.toLowerCase()}`;
const tgClaim = (handle) => `claims/tg/${handle.toLowerCase()}`;

async function exists(pathname) {
  try {
    await head(pathname);
    return true;
  } catch (err) {
    if (err instanceof BlobNotFoundError) return false;
    throw err;
  }
}

async function claim(pathname, owner) {
  try {
    await put(pathname, owner, { ...ACCESS, addRandomSuffix: false, allowOverwrite: false, contentType: 'text/plain' });
    return true;
  } catch (err) {
    // Someone took it between our check and this write.
    if (await exists(pathname)) return false;
    throw err;
  }
}

/**
 * Saves a sign-up. Returns { ok: true } or { duplicate: 'address' | 'x' | 'telegram' }.
 */
export async function saveSignup({ x, telegram, address }) {
  if (await exists(recordPath(address))) return { duplicate: 'address' };
  if (await exists(xClaim(x))) return { duplicate: 'x' };
  if (await exists(tgClaim(telegram))) return { duplicate: 'telegram' };

  const taken = [];
  try {
    if (!(await claim(xClaim(x), address))) return { duplicate: 'x' };
    taken.push(xClaim(x));
    if (!(await claim(tgClaim(telegram), address))) {
      await del(taken);
      return { duplicate: 'telegram' };
    }
    taken.push(tgClaim(telegram));
    const record = { x, telegram, address, signedUpAt: new Date().toISOString() };
    if (!(await claim(recordPath(address), JSON.stringify(record)))) {
      await del(taken);
      return { duplicate: 'address' };
    }
    return { ok: true };
  } catch (err) {
    if (taken.length) await del(taken).catch(() => {});
    throw err;
  }
}

async function readJson(pathname) {
  const result = await get(pathname, { ...ACCESS, useCache: false });
  if (!result || result.statusCode !== 200) return null;
  return JSON.parse(await new Response(result.stream).text());
}

/** Every sign-up, oldest first. */
export async function allSignups() {
  const paths = [];
  let cursor;
  do {
    const page = await list({ prefix: 'signups/', cursor, limit: 1000 });
    for (const blob of page.blobs) paths.push(blob.pathname);
    cursor = page.hasMore ? page.cursor : undefined;
  } while (cursor);

  const records = [];
  for (let i = 0; i < paths.length; i += 25) {
    const batch = await Promise.all(paths.slice(i, i + 25).map((p) => readJson(p).catch(() => null)));
    records.push(...batch.filter(Boolean));
  }
  return records.sort((a, b) => String(a.signedUpAt).localeCompare(String(b.signedUpAt)));
}

/** Removes one sign-up and its handle claims. Returns false if there was none. */
export async function deleteSignup(address) {
  const record = await readJson(recordPath(address)).catch((err) => {
    if (err instanceof BlobNotFoundError) return null;
    throw err;
  });
  if (!record) return false;
  await del([recordPath(address), xClaim(record.x), tgClaim(record.telegram)]);
  return true;
}
