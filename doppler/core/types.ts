// Shared types for LiveBags for Doppler. Used by the API, the web app and the kit.

export type Hex = `0x${string}`;

export type ChainKey = 'base' | 'robinhood' | 'ink' | 'unichain' | 'arbitrum' | 'ethereum';

export interface PoolKey {
  currency0: Hex;
  currency1: Hex;
  fee: number;
  tickSpacing: number;
  hooks: Hex;
}

export type PoolKind = 'multicurve' | 'dynamic-auction';
export type LaunchStage = 'live' | 'graduated' | 'migrated' | 'unknown';

export interface TokenInfo {
  address: Hex;
  name: string;
  symbol: string;
  decimals: number;
  image?: string;
}

export interface NumeraireInfo {
  address: Hex; // 0x000…0 for native ETH
  symbol: string;
  decimals: number;
  usd: number | null;
}

/** Everything a bag needs to know about a Doppler token right now. */
export interface TokenState {
  chain: ChainKey;
  token: TokenInfo;
  numeraire: NumeraireInfo;
  kind: PoolKind;
  stage: LaunchStage;
  poolKey: PoolKey;
  poolId: Hex;
  /** Numeraire received for selling one whole token through the Doppler pool (fees included). */
  priceNumeraire: number;
  priceUsd: number | null;
  totalSupply: string; // base units
  marketCapUsd: number | null;
  /** Front end that launched the token through Doppler's Airlock. */
  integrator: Hex;
  updatedAt: number;
  source: 'doppler';
}

export interface Quote {
  side: 'buy' | 'sell';
  amountIn: string; // base units
  amountOut: string; // base units
  minAmountOut: string; // after slippage
  slippageBps: number;
}

/** One wallet transaction, in the order the wallet should send them. */
export interface TxStep {
  label: string;
  to: Hex;
  data: Hex;
  value: string; // wei, decimal string
  kind: 'approve-permit2' | 'permit2-allow' | 'swap';
}

export interface LaunchState {
  chain: ChainKey;
  token: TokenInfo;
  kind: PoolKind;
  stage: LaunchStage;
  priceUsd: number | null;
  marketCapUsd: number | null;
  /** Market cap at which the pool reaches the end of its curve (multicurve far tick). */
  graduationMarketCapUsd: number | null;
  /** 0..1, current market cap against the graduation market cap. */
  progress: number | null;
  window: {
    minutes: number;
    buys: number;
    sells: number;
    volumeNumeraire: number;
    volumeUsd: number | null;
  };
  recent: Array<{ side: 'buy' | 'sell'; amountNumeraire: number; tx: Hex; block: string }>;
  updatedAt: number;
}
