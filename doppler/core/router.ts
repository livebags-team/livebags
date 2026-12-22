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
