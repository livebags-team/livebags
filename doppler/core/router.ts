// Universal Router calldata for a single Doppler (Uniswap v4) pool swap.
// Encoding follows @uniswap/v4-sdk's V4Planner (UR 2.0 and 2.1.1 structs), done with viem so the
// web app and the API share it without ethers.
import { encodeAbiParameters, encodeFunctionData, parseAbiParameters, type Hex } from 'viem';
import type { PoolKey } from './types.js';

export const COMMAND_V4_SWAP = 0x10;
export const ACTION_SWAP_EXACT_IN_SINGLE = 0x06;
export const ACTION_SETTLE_ALL = 0x0c;
export const ACTION_TAKE_ALL = 0x0f;

const POOL_KEY = '(address currency0,address currency1,uint24 fee,int24 tickSpacing,address hooks)';
const EXACT_IN_SINGLE_V2_0 = parseAbiParameters(
  `(${POOL_KEY} poolKey,bool zeroForOne,uint128 amountIn,uint128 amountOutMinimum,bytes hookData)`,
);
const EXACT_IN_SINGLE_V2_1_1 = parseAbiParameters(
  `(${POOL_KEY} poolKey,bool zeroForOne,uint128 amountIn,uint128 amountOutMinimum,uint256 minHopPriceX36,bytes hookData)`,
);
const CURRENCY_AMOUNT = parseAbiParameters('address currency, uint256 amount');
const ACTIONS_AND_PARAMS = parseAbiParameters('bytes actions, bytes[] params');

export const universalRouterAbi = [
  {
    type: 'function', name: 'execute', stateMutability: 'payable', outputs: [],
    inputs: [
      { name: 'commands', type: 'bytes' },
      { name: 'inputs', type: 'bytes[]' },
      { name: 'deadline', type: 'uint256' },
    ],
  },
] as const;

export const permit2Abi = [
  {
    type: 'function', name: 'approve', stateMutability: 'nonpayable', outputs: [],
    inputs: [
      { name: 'token', type: 'address' },
      { name: 'spender', type: 'address' },
      { name: 'amount', type: 'uint160' },
      { name: 'expiration', type: 'uint48' },
    ],
  },
  {
    type: 'function', name: 'allowance', stateMutability: 'view',
    inputs: [
      { name: 'user', type: 'address' },
      { name: 'token', type: 'address' },
      { name: 'spender', type: 'address' },
    ],
    outputs: [
      { name: 'amount', type: 'uint160' },
      { name: 'expiration', type: 'uint48' },
      { name: 'nonce', type: 'uint48' },
    ],
  },
] as const;

export interface SwapEncodeInput {
  poolKey: PoolKey;
  zeroForOne: boolean;
  amountIn: bigint;
  minAmountOut: bigint;
  deadline: bigint;
  urVersion: '2.0' | '2.1.1';
}

const hex2 = (n: number) => n.toString(16).padStart(2, '0');

/** Returns calldata for UniversalRouter.execute(commands, inputs, deadline). */
export function encodeV4ExactInSingle(i: SwapEncodeInput): Hex {
  const currencyIn = i.zeroForOne ? i.poolKey.currency0 : i.poolKey.currency1;
  const currencyOut = i.zeroForOne ? i.poolKey.currency1 : i.poolKey.currency0;
  const key = {
    currency0: i.poolKey.currency0,
    currency1: i.poolKey.currency1,
    fee: i.poolKey.fee,
    tickSpacing: i.poolKey.tickSpacing,
    hooks: i.poolKey.hooks,
  };
  const swapParam =
    i.urVersion === '2.1.1'
      ? encodeAbiParameters(EXACT_IN_SINGLE_V2_1_1, [
          { poolKey: key, zeroForOne: i.zeroForOne, amountIn: i.amountIn, amountOutMinimum: i.minAmountOut, minHopPriceX36: 0n, hookData: '0x' },
        ])
      : encodeAbiParameters(EXACT_IN_SINGLE_V2_0, [
          { poolKey: key, zeroForOne: i.zeroForOne, amountIn: i.amountIn, amountOutMinimum: i.minAmountOut, hookData: '0x' },
        ]);
  const settle = encodeAbiParameters(CURRENCY_AMOUNT, [currencyIn, i.amountIn]);
  const take = encodeAbiParameters(CURRENCY_AMOUNT, [currencyOut, i.minAmountOut]);
  const actions = `0x${hex2(ACTION_SWAP_EXACT_IN_SINGLE)}${hex2(ACTION_SETTLE_ALL)}${hex2(ACTION_TAKE_ALL)}` as Hex;
  const v4Input = encodeAbiParameters(ACTIONS_AND_PARAMS, [actions, [swapParam, settle, take]]);
  return encodeFunctionData({
    abi: universalRouterAbi,
    functionName: 'execute',
    args: [`0x${hex2(COMMAND_V4_SWAP)}` as Hex, [v4Input], i.deadline],
  });
}

export const MAX_UINT160 = (1n << 160n) - 1n;
export const MAX_UINT256 = (1n << 256n) - 1n;

// ---- Phone-wallet routes (LiveBags app) ----
// Universal Router commands and v4 actions used to buy with plain ETH and to sell straight back to ETH,
// paid to a chosen address (the user's main wallet). Constants match Uniswap's Commands.sol / Actions.sol.
export const COMMAND_WRAP_ETH = 0x0b;
export const COMMAND_UNWRAP_WETH = 0x0c;
export const ACTION_SETTLE = 0x0b;
export const ACTION_TAKE = 0x0e;
/** ActionConstants.ADDRESS_THIS: the router itself. */
export const ADDRESS_THIS = '0x0000000000000000000000000000000000000002' as Hex;
/** ActionConstants.OPEN_DELTA: settle or take the whole open amount. */
export const OPEN_DELTA = 0n;
const SETTLE_PARAMS = parseAbiParameters('address currency, uint256 amount, bool payerIsUser');
const TAKE_PARAMS = parseAbiParameters('address currency, address recipient, uint256 amount');
const RECIPIENT_AMOUNT = parseAbiParameters('address recipient, uint256 amount');

export interface RouteInput extends SwapEncodeInput {
  /** Pay the input with native ETH that the router wraps (the pool's input currency must be WETH). */
  wrapEthIn?: boolean;
  /** Turn WETH output back into ETH before paying it out (the pool's output currency must be WETH). */
  unwrapOut?: boolean;
  /** Where the output goes. Omitted: the sender. */
  recipient?: Hex;
}

function swapParamFor(i: SwapEncodeInput): Hex {
  const key = { currency0: i.poolKey.currency0, currency1: i.poolKey.currency1, fee: i.poolKey.fee, tickSpacing: i.poolKey.tickSpacing, hooks: i.poolKey.hooks };
  return i.urVersion === '2.1.1'
    ? encodeAbiParameters(EXACT_IN_SINGLE_V2_1_1, [{ poolKey: key, zeroForOne: i.zeroForOne, amountIn: i.amountIn, amountOutMinimum: i.minAmountOut, minHopPriceX36: 0n, hookData: '0x' }])
    : encodeAbiParameters(EXACT_IN_SINGLE_V2_0, [{ poolKey: key, zeroForOne: i.zeroForOne, amountIn: i.amountIn, amountOutMinimum: i.minAmountOut, hookData: '0x' }]);
}

/**
 * A single Doppler pool swap with optional ETH wrap on the way in, ETH unwrap on the way out and a
 * payout address. Without any of the three it is byte-for-byte the plain encodeV4ExactInSingle route.
 */
export function encodeV4Route(i: RouteInput): Hex {
  if (!i.wrapEthIn && !i.unwrapOut && !i.recipient) return encodeV4ExactInSingle(i);
  const currencyIn = i.zeroForOne ? i.poolKey.currency0 : i.poolKey.currency1;
  const currencyOut = i.zeroForOne ? i.poolKey.currency1 : i.poolKey.currency0;
  const commands: number[] = [];
  const inputs: Hex[] = [];
  if (i.wrapEthIn) {
    commands.push(COMMAND_WRAP_ETH);
    inputs.push(encodeAbiParameters(RECIPIENT_AMOUNT, [ADDRESS_THIS, i.amountIn]));
  }
  const actions: number[] = [ACTION_SWAP_EXACT_IN_SINGLE];
  const params: Hex[] = [swapParamFor(i)];
  if (i.wrapEthIn) {
    actions.push(ACTION_SETTLE);
    params.push(encodeAbiParameters(SETTLE_PARAMS, [currencyIn, OPEN_DELTA, false]));
  } else {
    actions.push(ACTION_SETTLE_ALL);
    params.push(encodeAbiParameters(CURRENCY_AMOUNT, [currencyIn, i.amountIn]));
  }
  if (i.unwrapOut) {
    actions.push(ACTION_TAKE);
    params.push(encodeAbiParameters(TAKE_PARAMS, [currencyOut, ADDRESS_THIS, OPEN_DELTA]));
  } else if (i.recipient) {
    actions.push(ACTION_TAKE);
    params.push(encodeAbiParameters(TAKE_PARAMS, [currencyOut, i.recipient, OPEN_DELTA]));
  } else {
    actions.push(ACTION_TAKE_ALL);
    params.push(encodeAbiParameters(CURRENCY_AMOUNT, [currencyOut, i.minAmountOut]));
  }
  commands.push(COMMAND_V4_SWAP);
  inputs.push(encodeAbiParameters(ACTIONS_AND_PARAMS, [(`0x${actions.map(hex2).join('')}`) as Hex, params]));
  if (i.unwrapOut) {
    commands.push(COMMAND_UNWRAP_WETH);
    // UNWRAP_WETH(recipient, amountMin): the router turns all its WETH into ETH and pays it out.
    inputs.push(encodeAbiParameters(RECIPIENT_AMOUNT, [i.recipient ?? ('0x0000000000000000000000000000000000000001' as Hex), i.minAmountOut]));
  }
  return encodeFunctionData({
    abi: universalRouterAbi,
    functionName: 'execute',
    args: [(`0x${commands.map(hex2).join('')}`) as Hex, inputs, i.deadline],
  });
}
