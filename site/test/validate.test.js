import { test } from 'node:test';
import assert from 'node:assert/strict';
import { cleanSignup, cleanXHandle, cleanTelegramHandle, cleanSolanaAddress, base58Decode, csvCell } from '../lib/validate.js';

const ADDR = 'So11111111111111111111111111111111111111112'; // wrapped SOL mint, 32 bytes

test('Solana addresses must decode to 32 bytes', () => {
  assert.equal(cleanSolanaAddress(`  ${ADDR} `).value, ADDR);
  assert.equal(cleanSolanaAddress('11111111111111111111111111111111').value, '11111111111111111111111111111111');
  assert.equal(base58Decode('11111111111111111111111111111111').length, 32);
  assert.ok(cleanSolanaAddress('0x52908400098527886E0F7030069857D2E4169EE7').error); // EVM address
  assert.ok(cleanSolanaAddress(ADDR.slice(0, -1) + 'O').error); // O isn't base58
  assert.ok(cleanSolanaAddress('abc').error);
  assert.ok(cleanSolanaAddress(ADDR + 'z').error);
});

test('X handles are tidied', () => {
  assert.equal(cleanXHandle('@LiveBags').value, 'LiveBags');
  assert.equal(cleanXHandle('https://x.com/castle_dev?s=21').value, 'castle_dev');
  assert.equal(cleanXHandle('twitter.com/abc').value, 'abc');
  assert.ok(cleanXHandle('this_handle_is_too_long').error);
  assert.ok(cleanXHandle('bad-handle').error);
  assert.ok(cleanXHandle('').error);
});

test('Telegram handles are tidied', () => {
  assert.equal(cleanTelegramHandle('@castle_dev').value, 'castle_dev');
  assert.equal(cleanTelegramHandle('https://t.me/livebags').value, 'livebags');
  assert.ok(cleanTelegramHandle('abc').error); // too short
  assert.ok(cleanTelegramHandle('1abcde').error); // must start with a letter
  assert.ok(cleanTelegramHandle('abcde_').error); // can't end with _
});

test('cleanSignup reports every bad field', () => {
  const bad = cleanSignup({ x: '', telegram: 'ab', address: 'nope' });
  assert.deepEqual(Object.keys(bad.errors).sort(), ['address', 'telegram', 'x']);
  const good = cleanSignup({ x: '@a_b', telegram: '@abcde', address: ADDR });
  assert.deepEqual(good.value, { x: 'a_b', telegram: 'abcde', address: ADDR });
});

test('CSV cells are escaped', () => {
  assert.equal(csvCell('a,b'), '"a,b"');
  assert.equal(csvCell('=SUM(1)'), "'=SUM(1)");
  assert.equal(csvCell('@handle'), '@handle'); // handles are validated, so @ is safe to keep
});
