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

import { encodeV4Route } from '../core/router.js';

test('route with nothing extra is the plain route', () => {
  const a = encodeV4ExactInSingle({ poolKey, zeroForOne: false, amountIn: 5n, minAmountOut: 3n, deadline: 9n, urVersion: '2.0' });
  const b = encodeV4Route({ poolKey, zeroForOne: false, amountIn: 5n, minAmountOut: 3n, deadline: 9n, urVersion: '2.0' });
  assert.equal(a, b);
});

test('sell paid to the main wallet: TAKE with recipient and open delta', () => {
  const main = '0x3333333333333333333333333333333333333333';
  const data = encodeV4Route({ poolKey, zeroForOne: false, amountIn: 5n, minAmountOut: 3n, deadline: 9n, urVersion: '2.0', recipient: main });
  const { args } = decodeFunctionData({ abi: universalRouterAbi, data });
  assert.equal(args[0], '0x10');
  const [actions, params] = decodeAbiParameters(parseAbiParameters('bytes, bytes[]'), args[1][0]);
  assert.equal(actions, '0x060c0e');
  const take = decodeAbiParameters(parseAbiParameters('address, address, uint256'), params[2]);
  assert.equal(take[0].toLowerCase(), poolKey.currency0);
  assert.equal(take[1].toLowerCase(), main);
  assert.equal(take[2], 0n);
});

test('WETH pool: buy wraps ETH, sell unwraps to the main wallet', () => {
  const weth = '0x4200000000000000000000000000000000000006';
  const wk = { ...poolKey, currency0: weth } as const;
  const main = '0x3333333333333333333333333333333333333333';
  const buy = decodeFunctionData({ abi: universalRouterAbi, data: encodeV4Route({ poolKey: wk, zeroForOne: true, amountIn: 7n, minAmountOut: 1n, deadline: 9n, urVersion: '2.0', wrapEthIn: true }) });
  assert.equal(buy.args[0], '0x0b10');
  const wrap = decodeAbiParameters(parseAbiParameters('address, uint256'), buy.args[1][0]);
  assert.equal(wrap[0], '0x0000000000000000000000000000000000000002');
  assert.equal(wrap[1], 7n);
  const [bActions] = decodeAbiParameters(parseAbiParameters('bytes, bytes[]'), buy.args[1][1]);
  assert.equal(bActions, '0x060b0f');
  const sell = decodeFunctionData({ abi: universalRouterAbi, data: encodeV4Route({ poolKey: wk, zeroForOne: false, amountIn: 7n, minAmountOut: 4n, deadline: 9n, urVersion: '2.0', unwrapOut: true, recipient: main }) });
  assert.equal(sell.args[0], '0x100c');
  const [sActions, sParams] = decodeAbiParameters(parseAbiParameters('bytes, bytes[]'), sell.args[1][0]);
  assert.equal(sActions, '0x060c0e');
  const take = decodeAbiParameters(parseAbiParameters('address, address, uint256'), sParams[2]);
  assert.equal(take[1], '0x0000000000000000000000000000000000000002');
  const unwrap = decodeAbiParameters(parseAbiParameters('address, uint256'), sell.args[1][1]);
  assert.equal(unwrap[0].toLowerCase(), main);
  assert.equal(unwrap[1], 4n);
});
