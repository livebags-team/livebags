import type { ChainKey } from './types.js';

export interface ChainConfig {
  key: ChainKey;
  id: number;
  name: string;
  /** Universal Router version Doppler documents for this chain. */
  urVersion: '2.0' | '2.1.1';
  explorer: string;
  rpcEnv: string;
  defaultRpc: string;
  /** Extra public RPCs tried in order when the first one fails (some public RPCs refuse log queries). */
  fallbackRpcs?: string[];
  /** CoinGecko on-chain network id, used only to turn the numeraire into dollars. */
  geckoNetwork: string;
  wrappedNative: `0x${string}`;
}

// Chains where Doppler has deployments (doppler-sdk getAddresses). Base is first: most Doppler launches live there.
export const CHAINS: Record<ChainKey, ChainConfig> = {
  base: {
    key: 'base', id: 8453, name: 'Base', urVersion: '2.0', explorer: 'https://basescan.org',
    rpcEnv: 'BASE_RPC_URL', defaultRpc: 'https://base-rpc.publicnode.com', fallbackRpcs: ['https://base.llamarpc.com', 'https://mainnet.base.org'], geckoNetwork: 'base',
    wrappedNative: '0x4200000000000000000000000000000000000006',
  },
  robinhood: {
    key: 'robinhood', id: 4663, name: 'Robinhood Chain', urVersion: '2.1.1', explorer: '',
    // No public RPC is assumed: set ROBINHOOD_RPC_URL on the API to turn this chain on.
    rpcEnv: 'ROBINHOOD_RPC_URL', defaultRpc: '', geckoNetwork: 'robinhood',
    wrappedNative: '0x0000000000000000000000000000000000000000',
  },
  ink: {
    key: 'ink', id: 57073, name: 'Ink', urVersion: '2.0', explorer: 'https://explorer.inkonchain.com',
    rpcEnv: 'INK_RPC_URL', defaultRpc: 'https://rpc-gel.inkonchain.com', geckoNetwork: 'ink',
    wrappedNative: '0x4200000000000000000000000000000000000006',
  },
  unichain: {
    key: 'unichain', id: 130, name: 'Unichain', urVersion: '2.0', explorer: 'https://uniscan.xyz',
    rpcEnv: 'UNICHAIN_RPC_URL', defaultRpc: 'https://mainnet.unichain.org', geckoNetwork: 'unichain',
    wrappedNative: '0x4200000000000000000000000000000000000006',
  },
  arbitrum: {
    key: 'arbitrum', id: 42161, name: 'Arbitrum', urVersion: '2.0', explorer: 'https://arbiscan.io',
    rpcEnv: 'ARBITRUM_RPC_URL', defaultRpc: 'https://arb1.arbitrum.io/rpc', geckoNetwork: 'arbitrum',
    wrappedNative: '0x82aF49447D8a07e3bd95BD0d56f35241523fBab1',
  },
  ethereum: {
    key: 'ethereum', id: 1, name: 'Ethereum', urVersion: '2.0', explorer: 'https://etherscan.io',
    rpcEnv: 'ETHEREUM_RPC_URL', defaultRpc: 'https://ethereum-rpc.publicnode.com', geckoNetwork: 'eth',
    wrappedNative: '0xC02aaA39b223FE8D0A0e5C4F27eAD9083C756Cc2',
  },
};

export const CHAIN_LIST: ChainConfig[] = Object.values(CHAINS);

export function chainByKey(key: string): ChainConfig {
  const c = (CHAINS as Record<string, ChainConfig>)[key];
  if (!c) throw new Error(`Unsupported chain "${key}". Supported: ${Object.keys(CHAINS).join(', ')}`);
  return c;
}

export const NATIVE: `0x${string}` = '0x0000000000000000000000000000000000000000';
