import { useEffect, useState } from 'react';
import { connect, injected } from '../../kit/src/wallet';

export function useWallet() {
  const [address, setAddress] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    const p = injected() as any;
    if (!p) return;
    p.request({ method: 'eth_accounts' }).then((a: string[]) => a?.[0] && setAddress(a[0])).catch(() => {});
    const on = (a: string[]) => setAddress(a?.[0] ?? null);
    p.on?.('accountsChanged', on);
    return () => p.removeListener?.('accountsChanged', on);
  }, []);
  const doConnect = async () => {
    setError(null);
    const p = injected();
    if (!p) { setError('No wallet found in this browser. Open LiveBags in your wallet app\'s browser (MetaMask, Coinbase Wallet, Rabby) to trade.'); return; }
    try { setAddress(await connect(p)); } catch (e) { setError((e as Error).message); }
  };
  return { address, connect: doConnect, error, provider: injected() };
}
