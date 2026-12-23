import type { VercelRequest, VercelResponse } from '@vercel/node';
import { erc20Abi, type Hex } from 'viem';
import { buildTrade, clientFor, getTokenState } from '../core/evm.js';
import { chainByKey } from '../core/chains.js';
import { bigintParam, cors, isAddress, q, run, slippage } from './_lib.js';

// One function for the LiveBags phone app (Android and iPhone), so the project stays inside Vercel's
// function limit. The phone keeps its own key and signs every transaction itself; this route only reads
// the chain, builds unsigned Doppler pool trades and relays already-signed transactions.
//
// GET  /api/phone?op=prices&chain=base&tokens=0x…,0x…        prices for pinned bags (one call per refresh)
// GET  /api/phone?op=holdings&chain=base&wallet=0x…&tokens=…  ETH and token balances
// POST /api/phone?op=trade   { chain, address, side, amount, wallet, recipient?, eth?, slippageBps? }
// POST /api/phone?op=prepare { chain, from, to, data, value }  nonce, gas and EIP-1559 fees to sign with
// POST /api/phone?op=send    { chain, raw }                    relays a signed transaction
// GET  /api/phone?op=receipt&chain=base&hash=0x…               pending, success or reverted
export default async function handler(req: VercelRequest, res: VercelResponse) {
  if (cors(req, res)) return;
  const op = q(req, 'op');
  const body = () => ((typeof req.body === 'string' ? JSON.parse(req.body) : req.body) ?? {}) as Record<string, unknown>;
  const needPost = () => { if (req.method !== 'POST') throw new Error('POST only'); };
  const chainKey = () => String(q(req, 'chain') ?? (req.method === 'POST' ? body().chain : undefined) ?? 'base');

  if (op === 'prices') {
    return run(res, async () => {
      const list = String(q(req, 'tokens') ?? '').split(',').filter(isAddress).slice(0, 12) as Hex[];
      const out = await Promise.all(list.map((a) => getTokenState(chainKey(), a).then((s) => ({
        address: a, symbol: s.token.symbol, name: s.token.name, decimals: s.token.decimals, image: s.token.image ?? null,
        priceUsd: s.priceUsd, priceNumeraire: s.priceNumeraire, numeraire: s.numeraire.symbol, numeraireUsd: s.numeraire.usd,
        marketCapUsd: s.marketCapUsd, stage: s.stage, updatedAt: s.updatedAt,
      })).catch((e) => ({ address: a, error: String((e as Error).message).split('\n')[0] }))));
      return { tokens: out, at: Date.now() };
    }, 3);
  }

  if (op === 'holdings') {
    return run(res, async () => {
      const wallet = q(req, 'wallet');
      if (!isAddress(wallet)) throw new Error('wallet must be a 0x address');
      const chain = chainByKey(chainKey());
      const client = clientFor(chain);
      const list = String(q(req, 'tokens') ?? '').split(',').filter(isAddress).slice(0, 30) as Hex[];
      const [eth, ...bals] = await Promise.all([
        client.getBalance({ address: wallet }),
        ...list.map((t) => client.readContract({ address: t, abi: erc20Abi, functionName: 'balanceOf', args: [wallet] }).catch(() => 0n)),
      ]);
      return { wallet, eth: eth.toString(), tokens: list.map((t, i) => ({ address: t, balance: (bals[i] as bigint).toString() })) };
    });
  }

  if (op === 'trade') {
    return run(res, async () => {
      needPost();
      const b = body();
      if (!isAddress(b.address)) throw new Error('address must be a 0x token address');
      if (!isAddress(b.wallet)) throw new Error('wallet must be a 0x address');
      if (b.recipient != null && !isAddress(b.recipient)) throw new Error('recipient must be a 0x address');
      const side = b.side === 'buy' ? 'buy' : 'sell';
      return buildTrade(chainKey(), b.address, side, bigintParam(String(b.amount ?? ''), 'amount'), b.wallet, {
        eth: b.eth !== false, recipient: (b.recipient as Hex | undefined) ?? undefined, slippageBps: slippage(b.slippageBps as string | undefined),
      });
    });
  }

  if (op === 'prepare') {
    return run(res, async () => {
      needPost();
      const b = body();
      if (!isAddress(b.from) || !isAddress(b.to)) throw new Error('from and to must be 0x addresses');
      const data = typeof b.data === 'string' && /^0x[0-9a-fA-F]*$/.test(b.data) ? (b.data as Hex) : '0x';
      const value = BigInt(String(b.value ?? '0'));
      const chain = chainByKey(chainKey());
      const client = clientFor(chain);
      const [nonce, fees, gas] = await Promise.all([
        client.getTransactionCount({ address: b.from, blockTag: 'pending' }),
        client.estimateFeesPerGas(),
        client.estimateGas({ account: b.from, to: b.to, data, value }),
      ]);
      // 25% headroom on gas: Doppler hooks can use a little more once the price moves.
      const gasLimit = (gas * 125n) / 100n;
      const maxFeePerGas = fees.maxFeePerGas ?? 0n;
      return {
        chainId: chain.id, nonce, gasLimit: gasLimit.toString(),
        maxFeePerGas: maxFeePerGas.toString(), maxPriorityFeePerGas: (fees.maxPriorityFeePerGas ?? 0n).toString(),
        maxGasCostWei: (gasLimit * maxFeePerGas).toString(),
      };
    });
  }

  if (op === 'send') {
    return run(res, async () => {
      needPost();
      const raw = body().raw;
      if (typeof raw !== 'string' || !/^0x02[0-9a-fA-F]+$/.test(raw)) throw new Error('raw must be a signed EIP-1559 transaction');
      const hash = await clientFor(chainByKey(chainKey())).sendRawTransaction({ serializedTransaction: raw as Hex });
      return { hash };
    });
  }

  if (op === 'receipt') {
    return run(res, async () => {
      const hash = q(req, 'hash');
      if (typeof hash !== 'string' || !/^0x[0-9a-fA-F]{64}$/.test(hash)) throw new Error('hash must be a transaction hash');
      const client = clientFor(chainByKey(chainKey()));
      const r = await client.getTransactionReceipt({ hash: hash as Hex }).catch(() => null);
      if (!r) return { status: 'pending' };
      return { status: r.status, block: r.blockNumber.toString(), gasUsed: r.gasUsed.toString(), feeWei: (r.gasUsed * r.effectiveGasPrice).toString() };
    });
  }

  res.status(400).json({ error: 'op must be prices, holdings, trade, prepare, send or receipt' });
}
