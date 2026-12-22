import { test } from 'node:test';
import assert from 'node:assert/strict';
import { decodeFunctionData, decodeAbiParameters, parseAbiParameters } from 'viem';
import { encodeV4ExactInSingle, universalRouterAbi } from '../core/router.js';

const poolKey = {
  currency0: '0x0000000000000000000000000000000000000000',
  currency1: '0x1111111111111111111111111111111111111111',
  fee: 10000, tickSpacing: 200, hooks: '0x2222222222222222222222222222222222222222',
} as const;

test('UR 2.0 sell: V4_SWAP with swap, settle-all and take-all', () => {
  const data = encodeV4ExactInSingle({ poolKey, zeroForOne: false, amountIn: 5n, minAmountOut: 3n, deadline: 99n, urVersion: '2.0' });
  const { functionName, args } = decodeFunctionData({ abi: universalRouterAbi, data });
  assert.equal(functionName, 'execute');
  assert.equal(args[0], '0x10');
  assert.equal(args[2], 99n);
  const [actions, params] = decodeAbiParameters(parseAbiParameters('bytes, bytes[]'), args[1][0]);
  assert.equal(actions, '0x060c0f');
  const settle = decodeAbiParameters(parseAbiParameters('address, uint256'), params[1]);
  const take = decodeAbiParameters(parseAbiParameters('address, uint256'), params[2]);
  assert.equal(settle[0].toLowerCase(), poolKey.currency1); // selling currency1
  assert.equal(settle[1], 5n);
  assert.equal(take[0].toLowerCase(), poolKey.currency0);
  assert.equal(take[1], 3n);
});

test('UR 2.1.1 adds minHopPriceX36', () => {
  const a = encodeV4ExactInSingle({ poolKey, zeroForOne: true, amountIn: 5n, minAmountOut: 3n, deadline: 1n, urVersion: '2.0' });
  const b = encodeV4ExactInSingle({ poolKey, zeroForOne: true, amountIn: 5n, minAmountOut: 3n, deadline: 1n, urVersion: '2.1.1' });
  assert.ok(b.length > a.length);
});
