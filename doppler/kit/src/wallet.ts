// Minimal EIP-1193 wallet helper. Works with any injected wallet (MetaMask, Coinbase Wallet, Rabby, in-app
// browsers) and with a provider the host app passes in. The user's wallet signs every transaction.
import type { TxStep } from '../../core/types.js';

export interface Eip1193 { request(args: { method: string; params?: unknown[] }): Promise<any> }

export function injected(): Eip1193 | null {
  const w = typeof window !== 'undefined' ? (window as any) : null;
  return w?.ethereum ?? null;
}

export async function connect(p: Eip1193): Promise<`0x${string}`> {
  const accts: string[] = await p.request({ method: 'eth_requestAccounts' });
  if (!accts?.[0]) throw new Error('No account was shared by the wallet.');
  return accts[0] as `0x${string}`;
}

export async function ensureChain(p: Eip1193, chainId: number) {
  const hex = `0x${chainId.toString(16)}`;
  const current: string = await p.request({ method: 'eth_chainId' });
  if (current?.toLowerCase() === hex) return;
  await p.request({ method: 'wallet_switchEthereumChain', params: [{ chainId: hex }] });
}

export async function waitForReceipt(p: Eip1193, hash: string, timeoutMs = 120_000): Promise<{ status: string }> {
  const until = Date.now() + timeoutMs;
  while (Date.now() < until) {
    const r = await p.request({ method: 'eth_getTransactionReceipt', params: [hash] });
    if (r) return r;
    await new Promise((res) => setTimeout(res, 1500));
  }
  throw new Error('Still confirming. Check your wallet activity.');
}

/** Sends each step in order, waiting for one to confirm before the next (no nonce clashes). */
export async function sendSteps(p: Eip1193, from: string, steps: TxStep[], onStep?: (i: number, s: TxStep, phase: 'sign' | 'confirm' | 'done', hash?: string) => void): Promise<string> {
  let last = '';
  for (let i = 0; i < steps.length; i++) {
    const s = steps[i];
    onStep?.(i, s, 'sign');
    const hash: string = await p.request({
      method: 'eth_sendTransaction',
      params: [{ from, to: s.to, data: s.data, value: `0x${BigInt(s.value).toString(16)}` }],
    });
    onStep?.(i, s, 'confirm', hash);
    const rc = await waitForReceipt(p, hash);
    if (rc.status !== '0x1' && rc.status !== 'success') throw new Error(`${s.label} failed on chain.`);
    onStep?.(i, s, 'done', hash);
    last = hash;
  }
  return last;
}
