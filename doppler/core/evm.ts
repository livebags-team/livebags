// Server-side Doppler reads and swap building on EVM chains. Every price and every trade goes
// through the token's own Doppler pool (doppler-sdk + Doppler's Universal Router), never an aggregator.
import { createPublicClient, http, fallback, erc20Abi, parseAbi, encodeAbiParameters, keccak256, parseAbiParameters, type PublicClient, type Hex } from 'viem';
import {
  DopplerSDK, getAddresses, airlockAbi, computePoolId, normalizePoolKey, tickToPrice,
} from '@whetstone-research/doppler-sdk/evm';
import { CHAINS, NATIVE, chainByKey, type ChainConfig } from './chains.js';
import { applySlippage } from './bag.js';
import { encodeV4ExactInSingle, encodeV4Route, permit2Abi, MAX_UINT160, MAX_UINT256 } from './router.js';
import { numeraireUsd } from './prices.js';
import type { ChainKey, LaunchState, PoolKey, Quote, TokenInfo, TokenState, TxStep } from './types.js';

const clients = new Map<ChainKey, PublicClient>();
export function clientFor(chain: ChainConfig): PublicClient {
  const hit = clients.get(chain.key);
  if (hit) return hit;
  const rpc = process.env[chain.rpcEnv] || chain.defaultRpc;
  if (!rpc) throw new Error(`${chain.name} needs ${chain.rpcEnv} set on the API.`);
  const urls = [rpc, ...(process.env[chain.rpcEnv] ? [] : chain.fallbackRpcs ?? [])];
  const c = createPublicClient({ transport: fallback(urls.map((u) => http(u, { batch: true, retryCount: 1, timeout: 10_000 }))) }) as PublicClient;
  clients.set(chain.key, c);
  return c;
}

function sdkFor(chain: ChainConfig) {
  return new DopplerSDK({ publicClient: clientFor(chain) as never, chainId: chain.id });
}

const nameAbi = parseAbi(['function name() view returns (string)', 'function symbol() view returns (string)', 'function decimals() view returns (uint8)', 'function tokenURI() view returns (string)']);

async function readToken(client: PublicClient, address: Hex): Promise<TokenInfo> {
  const [name, symbol, decimals] = await Promise.all([
    client.readContract({ address, abi: nameAbi, functionName: 'name' }).catch(() => 'Unknown'),
    client.readContract({ address, abi: nameAbi, functionName: 'symbol' }).catch(() => '???'),
    client.readContract({ address, abi: nameAbi, functionName: 'decimals' }).catch(() => 18),
  ]);
  const image = await client
    .readContract({ address, abi: nameAbi, functionName: 'tokenURI' })
    .then((u) => resolveImage(String(u)))
    .catch(() => undefined);
  return { address, name: String(name), symbol: String(symbol), decimals: Number(decimals), image: image ?? (await geckoImage(client, address)) };
}

/** Token logo from GeckoTerminal when the token's own metadata has none. */
async function geckoImage(client: PublicClient, address: Hex): Promise<string | undefined> {
  const id = await client.getChainId().catch(() => 0);
  const net = Object.values(CHAINS).find((c) => c.id === id)?.geckoNetwork;
  if (!net) return undefined;
  try {
    const r = await fetch(`https://api.geckoterminal.com/api/v2/networks/${net}/tokens/${address.toLowerCase()}`, { headers: { accept: 'application/json' }, signal: AbortSignal.timeout(4000) });
    if (!r.ok) return undefined;
    const j = (await r.json()) as { data?: { attributes?: { image_url?: string } } };
    const u = j.data?.attributes?.image_url;
    return u && u.startsWith('https://') && !u.includes('missing') ? u : undefined;
  } catch { return undefined; }
}

/** Doppler tokens carry a tokenURI with JSON metadata (name, image). Keep only an https or ipfs image. */
async function resolveImage(uri: string): Promise<string | undefined> {
  const gateways = ['https://ipfs.filebase.io/ipfs/', 'https://magic.decentralized-content.com/ipfs/', 'https://4everland.io/ipfs/'];
  const viaGateway = (u: string, g = gateways[0]) => (u.startsWith('ipfs://') ? g + u.slice(7).replace(/^ipfs\//, '') : u);
  const getJson = async (u: string) => {
    if (!u.startsWith('ipfs://')) {
      const r = await fetch(u, { signal: AbortSignal.timeout(4000) });
      return r.ok ? r.json() : undefined;
    }
    // Race the public gateways; the first good answer wins.
    return Promise.any(gateways.map(async (g) => {
      const r = await fetch(viaGateway(u, g), { signal: AbortSignal.timeout(5000) });
      if (!r.ok) throw new Error(String(r.status));
      return r.json();
    })).catch(() => undefined);
  };
  try {
    let meta: { image?: string } | undefined;
    if (uri.startsWith('data:application/json')) {
      const body = uri.includes('base64,') ? Buffer.from(uri.split('base64,')[1], 'base64').toString() : decodeURIComponent(uri.split(',')[1]);
      meta = JSON.parse(body);
    } else if (/^(https|ipfs):\/\//.test(uri)) {
      meta = await getJson(uri);
    }
    const img = meta?.image ? viaGateway(meta.image) : undefined;
    return img && img.startsWith('https://') ? img : undefined;
  } catch {
    return undefined;
  }
}

async function readNumeraire(chain: ChainConfig, client: PublicClient, address: Hex) {
  if (address.toLowerCase() === NATIVE) return { address, symbol: 'ETH', decimals: 18, usd: await numeraireUsd(chain, chain.wrappedNative) };
  const [symbol, decimals] = await Promise.all([
    client.readContract({ address, abi: erc20Abi, functionName: 'symbol' }).catch(() => '???'),
    client.readContract({ address, abi: erc20Abi, functionName: 'decimals' }).catch(() => 18),
  ]);
  return { address, symbol: String(symbol), decimals: Number(decimals), usd: await numeraireUsd(chain, address) };
}

interface ResolvedPool {
  kind: TokenState['kind'];
  stage: TokenState['stage'];
  poolKey: PoolKey;
  numeraire: Hex;
  farTick?: number;
  integrator: Hex;
  totalSupply: bigint;
}

/** Finds the Doppler v4 pool for an asset through the Airlock: multicurve pools first, then dynamic auctions. */
export async function resolvePool(chain: ChainConfig, asset: Hex): Promise<ResolvedPool> {
  const client = clientFor(chain);
  const addrs = getAddresses(chain.id);
  const data = (await client.readContract({ address: addrs.airlock, abi: airlockAbi, functionName: 'getAssetData', args: [asset] })) as unknown as readonly unknown[];
  // getAssetData: numeraire, timelock, governance, liquidityMigrator, poolInitializer, pool, migrationPool, numTokensToSell, totalSupply, integrator
  const [numeraire, , , , poolInitializer, poolOrHook, migrationPool, , totalSupply, integrator] = data as [Hex, Hex, Hex, Hex, Hex, Hex, Hex, bigint, bigint, Hex];
  if (!poolInitializer || /^0x0+$/.test(poolInitializer)) throw new Error('This token was not launched through Doppler on this chain.');
  const migrated = migrationPool && !/^0x0+$/.test(migrationPool);
  const sdk = sdkFor(chain);

  const multicurveInits = [addrs.v4MulticurveInitializer, addrs.v4ScheduledMulticurveInitializer, addrs.v4DecayMulticurveInitializer, addrs.dopplerHookInitializer, addrs.rehypeDopplerHookInitializer]
    .filter(Boolean).map((a) => String(a).toLowerCase());
  if (multicurveInits.includes(poolInitializer.toLowerCase())) {
    const state = await (await sdk.getMulticurvePool(asset)).getState();
    // Pool status from the initializer. DopplerHookInitializer: 1 Initialized, 2 Locked, 3 Graduated, 4 Exited.
    // Other multicurve initializers: 1 Initialized, 2 Locked, 3 Exited.
    const st = Number(state.status);
    const hookInit = [addrs.dopplerHookInitializer, addrs.rehypeDopplerHookInitializer].filter(Boolean).map((a) => String(a).toLowerCase()).includes(poolInitializer.toLowerCase());
    const stage: TokenState['stage'] = st <= 2 ? 'live' : hookInit ? (st === 3 ? 'graduated' : 'migrated') : 'migrated';
    return { kind: 'multicurve', stage, poolKey: state.poolKey as PoolKey, numeraire, farTick: state.farTick, integrator, totalSupply };
  }
  if (addrs.v4Initializer && poolInitializer.toLowerCase() === String(addrs.v4Initializer).toLowerCase()) {
    const auction = await sdk.getDynamicAuction(poolOrHook);
    const info = (await auction.getHookInfo()) as unknown as { poolKey?: unknown };
    const poolKey = normalizePoolKey(info.poolKey as never) as PoolKey;
    const graduated = await auction.hasGraduated().catch(() => false);
    return { kind: 'dynamic-auction', stage: migrated ? 'migrated' : graduated ? 'graduated' : 'live', poolKey, numeraire, integrator, totalSupply };
  }
  throw new Error('This Doppler pool type is not supported yet (older v3 pools).');
}

const extsloadAbi = parseAbi(['function extsload(bytes32 slot) view returns (bytes32)']);
const POOLS_SLOT = 6n; // StateLibrary.POOLS_SLOT in Uniswap v4

/** Numeraire per whole asset token at the pool's current sqrtPrice. */
export async function spotPrice(chain: ChainConfig, poolId: Hex, poolKey: PoolKey, asset: Hex, assetDecimals: number, numDecimals: number): Promise<number> {
  const slot = keccak256(encodeAbiParameters(parseAbiParameters('bytes32, uint256'), [poolId, POOLS_SLOT]));
  const word = await clientFor(chain).readContract({ address: getAddresses(chain.id).poolManager as Hex, abi: extsloadAbi, functionName: 'extsload', args: [slot] });
  const sqrtPriceX96 = BigInt(word) & ((1n << 160n) - 1n);
  if (sqrtPriceX96 === 0n) return 0;
  const assetIs0 = poolKey.currency0.toLowerCase() === asset.toLowerCase();
  const d0 = assetIs0 ? assetDecimals : numDecimals;
  const d1 = assetIs0 ? numDecimals : assetDecimals;
  const s = Number(sqrtPriceX96) / 2 ** 96;
  const p1per0 = s * s * 10 ** (d0 - d1); // whole token1 per whole token0
  return assetIs0 ? p1per0 : 1 / p1per0;
}

function direction(poolKey: PoolKey, asset: Hex, side: 'buy' | 'sell') {
  const assetIs0 = poolKey.currency0.toLowerCase() === asset.toLowerCase();
  if (!assetIs0 && poolKey.currency1.toLowerCase() !== asset.toLowerCase()) throw new Error('Pool does not hold this token.');
  // Selling the asset: input is the asset. Buying: input is the numeraire.
  return side === 'sell' ? assetIs0 : !assetIs0;
}

export async function getTokenState(chainKey: string, asset: Hex): Promise<TokenState> {
  const chain = chainByKey(chainKey);
  const client = clientFor(chain);
  const pool = await resolvePool(chain, asset);
  const [token, numeraire] = await Promise.all([readToken(client, asset), readNumeraire(chain, client, pool.numeraire)]);
  const poolId = computePoolId(pool.poolKey as never) as Hex;
  // Mid price straight from the pool's slot0 in Uniswap v4's PoolManager. A fresh Doppler curve may have no
  // numeraire to sell into yet, so a sell quote can fail while the pool still has a price.
  let priceNumeraire = await spotPrice(chain, poolId, pool.poolKey, asset, token.decimals, numeraire.decimals).catch(() => 0);
  if (!(priceNumeraire > 0)) {
    try {
      const q = await sdkFor(chain).quoter.quoteExactInputV4({ poolKey: pool.poolKey, zeroForOne: direction(pool.poolKey, asset, 'sell'), exactAmount: 10n ** BigInt(token.decimals), hookData: '0x' });
      priceNumeraire = Number(q.amountOut) / 10 ** numeraire.decimals;
    } catch { priceNumeraire = 0; }
  }
  const priceUsd = numeraire.usd != null ? priceNumeraire * numeraire.usd : null;
  const supply = Number(pool.totalSupply) / 10 ** token.decimals;
  return {
    chain: chain.key, token, numeraire, kind: pool.kind, stage: pool.stage, poolKey: pool.poolKey,
    poolId, priceNumeraire, priceUsd,
    totalSupply: pool.totalSupply.toString(), marketCapUsd: priceUsd != null ? priceUsd * supply : null,
    integrator: pool.integrator, updatedAt: Date.now(), source: 'doppler',
  };
}

export async function quote(chainKey: string, asset: Hex, side: 'buy' | 'sell', amountIn: bigint, slippageBps = 300): Promise<Quote> {
  const chain = chainByKey(chainKey);
  const pool = await resolvePool(chain, asset);
  const q = await sdkFor(chain).quoter.quoteExactInputV4({ poolKey: pool.poolKey, zeroForOne: direction(pool.poolKey, asset, side), exactAmount: amountIn, hookData: '0x' });
  return { side, amountIn: amountIn.toString(), amountOut: q.amountOut.toString(), minAmountOut: applySlippage(q.amountOut, slippageBps).toString(), slippageBps };
}

/**
 * Wallet transactions for a buy or sell through the token's Doppler pool, in order:
 * ERC-20 approval to Permit2 and a Permit2 allowance to Doppler's Universal Router when needed, then the swap.
 * Native ETH input needs no approvals.
 */
export async function buildSwap(chainKey: string, asset: Hex, side: 'buy' | 'sell', amountIn: bigint, wallet: Hex, slippageBps = 300): Promise<{ quote: Quote; steps: TxStep[] }> {
  const chain = chainByKey(chainKey);
  const client = clientFor(chain);
  const addrs = getAddresses(chain.id);
  const router = addrs.universalRouter as Hex;
  const permit2 = addrs.permit2 as Hex;
  const pool = await resolvePool(chain, asset);
  const zeroForOne = direction(pool.poolKey, asset, side);
  const currencyIn = zeroForOne ? pool.poolKey.currency0 : pool.poolKey.currency1;
  const q = await quote(chainKey, asset, side, amountIn, slippageBps);
  const steps: TxStep[] = [];
  const nativeIn = currencyIn.toLowerCase() === NATIVE;

  if (!nativeIn) {
    const erc20Allowance = await client.readContract({ address: currencyIn, abi: erc20Abi, functionName: 'allowance', args: [wallet, permit2] });
    if (erc20Allowance < amountIn) {
      steps.push({ kind: 'approve-permit2', label: 'Allow Permit2 to move this token', to: currencyIn, value: '0',
        data: encodeApprove(permit2, MAX_UINT256) });
    }
    const [p2Amount, p2Exp] = (await client.readContract({ address: permit2, abi: permit2Abi, functionName: 'allowance', args: [wallet, currencyIn, router] })) as readonly [bigint, number, number];
    const now = Math.floor(Date.now() / 1000);
    if (p2Amount < amountIn || Number(p2Exp) < now + 300) {
      const { encodeFunctionData } = await import('viem');
      steps.push({ kind: 'permit2-allow', label: "Allow Doppler's router to swap it", to: permit2, value: '0',
        data: encodeFunctionData({ abi: permit2Abi, functionName: 'approve', args: [currencyIn, router, MAX_UINT160, now + 30 * 24 * 3600] }) });
    }
  }
  const deadline = BigInt(Math.floor(Date.now() / 1000) + 20 * 60);
  steps.push({
    kind: 'swap', label: side === 'sell' ? 'Zip the bag (sell)' : 'Open the bag (buy)', to: router,
    value: nativeIn ? amountIn.toString() : '0',
    data: encodeV4ExactInSingle({ poolKey: pool.poolKey, zeroForOne, amountIn, minAmountOut: BigInt(q.minAmountOut), deadline, urVersion: chain.urVersion }),
  });
  return { quote: q, steps };
}

/** Options for trades signed by the LiveBags phone wallet. */
export interface TradeOptions {
  /** Pay buys in plain ETH when the pool's numeraire is WETH (the router wraps it), and pay sells out in ETH. */
  eth?: boolean;
  /** Where the sale's proceeds (or the bought tokens) go. Omitted: the wallet itself. */
  recipient?: Hex;
  slippageBps?: number;
}

/**
 * Like buildSwap, for the phone wallet: buys can be paid in plain ETH (no approvals), sells can pay out
 * in ETH straight to the user's main wallet. Steps are unsigned; the phone signs them.
 */
export async function buildTrade(chainKey: string, asset: Hex, side: 'buy' | 'sell', amountIn: bigint, wallet: Hex, o: TradeOptions = {}): Promise<{ quote: Quote; steps: TxStep[]; currencyIn: Hex; currencyOut: Hex; ethIn: boolean; ethOut: boolean }> {
  const chain = chainByKey(chainKey);
  const client = clientFor(chain);
  const addrs = getAddresses(chain.id);
  const router = addrs.universalRouter as Hex;
  const permit2 = addrs.permit2 as Hex;
  const pool = await resolvePool(chain, asset);
  const zeroForOne = direction(pool.poolKey, asset, side);
  const currencyIn = zeroForOne ? pool.poolKey.currency0 : pool.poolKey.currency1;
  const currencyOut = zeroForOne ? pool.poolKey.currency1 : pool.poolKey.currency0;
  const weth = chain.wrappedNative.toLowerCase();
  const nativeIn = currencyIn.toLowerCase() === NATIVE;
  const wrapEthIn = Boolean(o.eth) && side === 'buy' && currencyIn.toLowerCase() === weth;
  const unwrapOut = Boolean(o.eth) && side === 'sell' && currencyOut.toLowerCase() === weth;
  const q = await quote(chainKey, asset, side, amountIn, o.slippageBps ?? 300);
  const steps: TxStep[] = [];
  if (!nativeIn && !wrapEthIn) {
    const erc20Allowance = await client.readContract({ address: currencyIn, abi: erc20Abi, functionName: 'allowance', args: [wallet, permit2] });
    if (erc20Allowance < amountIn) {
      steps.push({ kind: 'approve-permit2', label: 'Allow Permit2 to move this token', to: currencyIn, value: '0', data: encodeApprove(permit2, MAX_UINT256) });
    }
    const [p2Amount, p2Exp] = (await client.readContract({ address: permit2, abi: permit2Abi, functionName: 'allowance', args: [wallet, currencyIn, router] })) as readonly [bigint, number, number];
    const now = Math.floor(Date.now() / 1000);
    if (p2Amount < amountIn || Number(p2Exp) < now + 300) {
      const { encodeFunctionData } = await import('viem');
      steps.push({ kind: 'permit2-allow', label: "Allow Doppler's router to swap it", to: permit2, value: '0',
        data: encodeFunctionData({ abi: permit2Abi, functionName: 'approve', args: [currencyIn, router, MAX_UINT160, now + 30 * 24 * 3600] }) });
    }
  }
  const deadline = BigInt(Math.floor(Date.now() / 1000) + 20 * 60);
  // Lower-case so viem accepts any spelling the user typed (checksum or not).
  const recipient = o.recipient && o.recipient.toLowerCase() !== wallet.toLowerCase() ? (o.recipient.toLowerCase() as Hex) : undefined;
  steps.push({
    kind: 'swap', label: side === 'sell' ? 'Zip the bag (sell)' : 'Open the bag (buy)', to: router,
    value: nativeIn || wrapEthIn ? amountIn.toString() : '0',
    data: encodeV4Route({ poolKey: pool.poolKey, zeroForOne, amountIn, minAmountOut: BigInt(q.minAmountOut), deadline, urVersion: chain.urVersion, wrapEthIn, unwrapOut, recipient }),
  });
  return { quote: q, steps, currencyIn, currencyOut, ethIn: nativeIn || wrapEthIn, ethOut: unwrapOut || currencyOut.toLowerCase() === NATIVE };
}

function encodeApprove(spender: Hex, amount: bigint): Hex {
  // approve(address,uint256)
  return ('0x095ea7b3' + spender.slice(2).toLowerCase().padStart(64, '0') + amount.toString(16).padStart(64, '0')) as Hex;
}

export async function balanceOf(chainKey: string, token: Hex, wallet: Hex): Promise<bigint> {
  const chain = chainByKey(chainKey);
  const client = clientFor(chain);
  if (token.toLowerCase() === NATIVE) return client.getBalance({ address: wallet });
  return client.readContract({ address: token, abi: erc20Abi, functionName: 'balanceOf', args: [wallet] });
}

// Uniswap v4 PoolManager Swap event (id is the indexed pool id).
const swapEvent = parseAbi([
  'event Swap(bytes32 indexed id, address indexed sender, int128 amount0, int128 amount1, uint160 sqrtPriceX96, uint128 liquidity, int24 tick, uint24 fee)',
])[0];

/** Launch watch for creators: where the launch stands and the last window of trading in its Doppler pool. */
export async function getLaunch(chainKey: string, asset: Hex, minutes = 60): Promise<LaunchState> {
  const chain = chainByKey(chainKey);
  const client = clientFor(chain);
  const state = await getTokenState(chainKey, asset);
  const pool = await resolvePool(chain, asset);
  const addrs = getAddresses(chain.id);
  const assetIs0 = state.poolKey.currency0.toLowerCase() === asset.toLowerCase();

  let graduationMarketCapUsd: number | null = null;
  if (pool.farTick != null && state.numeraire.usd != null) {
    const d0 = assetIs0 ? state.token.decimals : state.numeraire.decimals;
    const d1 = assetIs0 ? state.numeraire.decimals : state.token.decimals;
    // tickToPrice gives token1 per token0. We want numeraire per asset.
    const p = tickToPrice(pool.farTick, d0, d1);
    const numPerAsset = assetIs0 ? p : 1 / p;
    if (Number.isFinite(numPerAsset) && numPerAsset > 0) {
      graduationMarketCapUsd = numPerAsset * state.numeraire.usd * (Number(state.totalSupply) / 10 ** state.token.decimals);
    }
  }
  const progress = graduationMarketCapUsd && state.marketCapUsd != null ? Math.max(0, Math.min(1, state.marketCapUsd / graduationMarketCapUsd)) : null;

  const latest = await client.getBlockNumber();
  const blockTime = chain.key === 'ethereum' ? 12 : chain.key === 'arbitrum' ? 0.25 : 2;
  const span = BigInt(Math.min(Math.ceil((minutes * 60) / blockTime), 9_000));
  const logs = await client
    .getLogs({ address: addrs.poolManager as Hex, event: swapEvent, args: { id: state.poolId }, fromBlock: latest - span, toBlock: latest })
    .catch(() => []);
  const recent: LaunchState['recent'] = [];
  let buys = 0, sells = 0, vol = 0;
  for (const l of logs) {
    const a0 = l.args.amount0 as bigint, a1 = l.args.amount1 as bigint;
    // v4 deltas are from the swapper's view: negative = paid in, positive = received.
    const assetDelta = assetIs0 ? a0 : a1;
    const numDelta = assetIs0 ? a1 : a0;
    const side: 'buy' | 'sell' = assetDelta > 0n ? 'buy' : 'sell';
    const amt = Math.abs(Number(numDelta)) / 10 ** state.numeraire.decimals;
    vol += amt;
    if (side === 'buy') buys++; else sells++;
    recent.push({ side, amountNumeraire: amt, tx: l.transactionHash as Hex, block: String(l.blockNumber) });
  }
  return {
    chain: chain.key, token: state.token, kind: state.kind, stage: state.stage, priceUsd: state.priceUsd,
    marketCapUsd: state.marketCapUsd, graduationMarketCapUsd, progress,
    window: { minutes, buys, sells, volumeNumeraire: vol, volumeUsd: state.numeraire.usd != null ? vol * state.numeraire.usd : null },
    recent: recent.slice(-25).reverse(), updatedAt: Date.now(),
  };
}

export { CHAINS };

const createEvent = parseAbi(['event Create(address asset, address indexed numeraire, address initializer, address poolOrHook)'])[0];

/** Newest launches through Doppler's Airlock on a chain, newest first. */
export async function recentLaunches(chainKey: string, limit = 12): Promise<Array<TokenInfo & { block: string }>> {
  const chain = chainByKey(chainKey);
  const client = clientFor(chain);
  const airlock = getAddresses(chain.id).airlock as Hex;
  const latest = await client.getBlockNumber();
  const found: Array<{ asset: Hex; block: bigint }> = [];
  let lastError: unknown = null, okWindows = 0;
  // Walk back in 5,000-block windows (about 3 hours on Base), four at a time: public RPCs cap getLogs ranges.
  const W = 5000n;
  for (let batch = 0; batch < 4 && found.length < limit; batch++) {
    const windows = [0, 1, 2, 3].map((j) => BigInt(batch * 4 + j));
    const results = await Promise.all(windows.map(async (i) => {
      const to = latest - i * W;
      try {
        const logs = await client.getLogs({ address: airlock, event: createEvent, fromBlock: to - W + 1n, toBlock: to });
        okWindows++;
        return logs.reverse().map((l) => ({ asset: l.args.asset as Hex, block: l.blockNumber as bigint }));
      } catch (e) { lastError = e; return []; }
    }));
    for (const r of results) found.push(...r);
  }
  if (okWindows === 0 && lastError) throw new Error(`Could not read Doppler launches: ${String((lastError as { details?: string }).details ?? (lastError as Error).message).split('\n')[0]}`);
  const top = found.slice(0, limit);
  const tokens = await Promise.all(top.map((f) => readToken(client, f.asset).then((t) => ({ ...t, block: f.block.toString() })).catch(() => null)));
  return tokens.filter((t): t is TokenInfo & { block: string } => t != null);
}
