import { useEffect, useMemo, useState } from 'react';
import { api } from '../../kit/src/api';
import { LiveBagCard } from '../../kit/src/LiveBagCard';
import { HoldToZip } from '../../kit/src/HoldToZip';
import { PinBagButton } from '../../kit/src/PinBagButton';
import { LaunchWatch } from '../../kit/src/LaunchWatch';
import { Bagsy } from '../../kit/src/Bagsy';
import { TokenLogo } from '../../kit/src/TokenLogo';
import { useBags, useDopplerToken, useLaunch } from '../../kit/src/hooks';
import { newBagId, removeBag, upsertBag } from '../../kit/src/store';
import { ensureChain, sendSteps } from '../../kit/src/wallet';
import { closeWords, fromUnits, pnlPct, toUnits, type Bag } from '../../core/bag';
import { CHAIN_LIST, chainByKey } from '../../core/chains';
import type { TokenState } from '../../core/types';
import { pct, price, short, usd } from '../../kit/src/format';
import { askForAlerts } from './alerts';
import { useWallet } from './wallet';
import { Watcher } from './Watcher';

const ENABLED = CHAIN_LIST.filter((c) => c.defaultRpc);
const isAddr = (v: string) => /^0x[0-9a-fA-F]{40}$/.test(v.trim());

export function App() {
  const path = location.pathname;
  const params = new URLSearchParams(location.search);
  if (path.startsWith('/embed')) return <Embed chain={params.get('chain') ?? 'base'} address={params.get('address') ?? ''} />;
  return (
    <div className="app">
      <Header />
      {path.startsWith('/launch') ? <LaunchPage /> : <Home />}
      <footer className="foot lb-muted lb-small">Every price and every trade goes through the token's own Doppler pool. Your wallet signs every trade.</footer>
      <Watcher />
    </div>
  );
}

function Header() {
  const w = useWallet();
  const here = location.pathname;
  const onLaunch = here.startsWith('/launch');
  return (
    <>
      <header className="top">
        <a href="/" className="brand"><Bagsy pnl={12} size={28} /><span className="word"><span className="live">Live</span>Bags</span><span className="for">for Doppler</span></a>
        <nav className="seg">
          <a className={!onLaunch ? 'on' : ''} href="/">Bags</a>
          <a className={onLaunch ? 'on' : ''} href="/launch">Launch watch</a>
        </nav>
        <button className="ink" onClick={w.connect}>{w.address ? short(w.address) : 'Connect'}</button>
        {w.error && <div className="err wide">{w.error}</div>}
      </header>
      <nav className="bottomnav" aria-label="Pages">
        <a className={!onLaunch ? 'on' : ''} href="/"><Bagsy pnl={12} size={22} />Bags</a>
        <a className={onLaunch ? 'on' : ''} href="/launch">
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden><path d="M3 17l5-5 4 4 8-8" /><path d="M15 8h5v5" /></svg>
          Launch watch
        </a>
      </nav>
    </>
  );
}

function Home() {
  const bags = useBags();
  const [openId, setOpenId] = useState<string | null>(() => new URLSearchParams(location.search).get('bag'));
  useEffect(() => {
    // A Doppler app using the kit can hand a bag over with ?pin=…
    const raw = new URLSearchParams(location.search).get('pin');
    if (!raw) return;
    try {
      const p = JSON.parse(raw);
      if (isAddr(p.token) && typeof p.entryPrice === 'number') {
        api.token(p.chain, p.token).then((t) => {
          upsertBag({ id: newBagId(), chain: p.chain, token: p.token, symbol: t.token.symbol, mode: p.mode === 'wallet' ? 'wallet' : 'paper', amount: String(p.amount), decimals: t.token.decimals, entryPrice: p.entryPrice, stepPct: 10, openedAt: Date.now() });
          history.replaceState(null, '', '/');
        });
      }
    } catch { /* ignore bad hand-over */ }
  }, []);
  const open = bags.filter((b) => !b.closedAt);
  const closed = bags.filter((b) => b.closedAt);
  const openBag = bags.find((b) => b.id === openId) ?? null;
  return (
    <main>
      <AddToken />
      {bags.length === 0 && (
        <div className="empty">
          <Bagsy pnl={12} size={96} />
          <p>Paste a Doppler token address, or tap one under New on Doppler, to pin your first bag. It goes live here and buzzes you as it moves.</p>
        </div>
      )}
      {open.length > 0 && <h2>Live bags</h2>}
      <div className="list">{open.map((b) => <BagRow key={b.id} bag={b} onOpen={() => setOpenId(b.id)} />)}</div>
      {closed.length > 0 && <h2>Closed</h2>}
      <div className="list">{closed.map((b) => <BagRow key={b.id} bag={b} onOpen={() => setOpenId(b.id)} />)}</div>
      {openBag && <BagSheet bag={openBag} onClose={() => setOpenId(null)} />}
    </main>
  );
}

function BagRow({ bag, onOpen }: { bag: Bag; onOpen: () => void }) {
  const { data } = useDopplerToken(bag.closedAt ? undefined : bag.chain, bag.token);
  return <LiveBagCard bag={bag} token={data} onOpen={onOpen} />;
}

function AddToken() {
  const [chain, setChain] = useState('base');
  const [addr, setAddr] = useState('');
  const [fresh, setFresh] = useState<Array<{ address: string; name: string; symbol: string; image?: string }>>([]);
  useEffect(() => { setFresh([]); api.recent(chain, 8).then(setFresh).catch(() => setFresh([])); }, [chain]);
  const [token, setToken] = useState<TokenState | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const look = async (a = addr) => {
    setErr(null); setToken(null);
    if (!isAddr(a)) { setErr('Paste a 0x token address.'); return; }
    setBusy(true);
    try { setToken(await api.token(chain, a.trim())); } catch (e) { setErr((e as Error).message); } finally { setBusy(false); }
  };
  return (
    <section className="panel">
      <div className="addrow">
        <select value={chain} onChange={(e) => setChain(e.target.value)} aria-label="Chain">
          {ENABLED.map((c) => <option key={c.key} value={c.key}>{c.name}</option>)}
        </select>
        <input value={addr} onChange={(e) => setAddr(e.target.value)} placeholder="Doppler token address (0x…)" onKeyDown={(e) => e.key === 'Enter' && look()} />
        <button className="primary" onClick={() => look()} disabled={busy}>{busy ? 'Finding…' : 'Find'}</button>
      </div>
      {fresh.length > 0 && !token && (
        <div className="fresh">
          <span className="lb-small lb-muted">New on Doppler</span>
          <div className="chips">{fresh.map((f) => (
            <button key={f.address} className="pill" onClick={() => { setAddr(f.address); look(f.address); }}>
              <TokenLogo image={f.image} symbol={f.symbol} size={24} />{f.symbol}
            </button>
          ))}</div>
        </div>
      )}
      {err && <div className="err">{err}</div>}
      {token && <OpenBag token={token} onDone={() => { setToken(null); setAddr(''); }} />}
    </section>
  );
}

function OpenBag({ token, onDone }: { token: TokenState; onDone: () => void }) {
  const w = useWallet();
  const [paperAmt, setPaperAmt] = useState('100');
  const isEth = /ETH$/.test(token.numeraire.symbol);
  const usdPer = token.numeraire.usd ?? 0;
  const quick = isEth ? ['0.001', '0.005', '0.01', '0.05']
    : usdPer > 0 ? [5, 10, 25, 50].map((d) => { const n = d / usdPer; return String(Number(n.toPrecision(2))); }) : ['1', '5', '10', '50'];
  const [buyAmt, setBuyAmt] = useState(quick[0]);
  const [status, setStatus] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const p = token.priceUsd ?? token.priceNumeraire;
  const base = (mode: Bag['mode'], amount: string, entry: number): Bag => ({ id: newBagId(), chain: token.chain, token: token.token.address, symbol: token.token.symbol, mode, amount, decimals: token.token.decimals, entryPrice: entry, stepPct: 10, openedAt: Date.now() });

  const paper = async () => { upsertBag(base('paper', fromUnits(p > 0 ? (Number(paperAmt) || 0) / p : 0, token.token.decimals), p)); onDone(); void askForAlerts(); };
  const trackWallet = async () => {
    setErr(null);
    if (!w.address) { await w.connect(); return; }
    const { balance } = await api.balance(token.chain, token.token.address, w.address);
    if (BigInt(balance) === 0n) { setErr(`This wallet holds no ${token.token.symbol} on ${chainByKey(token.chain).name}.`); return; }
    upsertBag(base('wallet', balance, p)); onDone(); void askForAlerts();
  };
  const buy = async () => {
    setErr(null);
    try {
      if (!w.address || !w.provider) { await w.connect(); return; }
      const amountIn = fromUnits(Number(buyAmt) || 0, token.numeraire.decimals);
      if (amountIn === '0') throw new Error('Enter an amount to spend.');
      await ensureChain(w.provider, chainByKey(token.chain).id);
      const before = BigInt((await api.balance(token.chain, token.token.address, w.address)).balance);
      setStatus('Getting a quote from the Doppler pool…');
      const { steps } = await api.swap({ chain: token.chain, address: token.token.address, side: 'buy', amount: amountIn, wallet: w.address });
      await sendSteps(w.provider, w.address, steps, (i, s, phase) => setStatus(`${i + 1}/${steps.length} ${s.label}: ${phase === 'sign' ? 'approve in your wallet' : phase === 'confirm' ? 'confirming' : 'done'}`));
      const after = BigInt((await api.balance(token.chain, token.token.address, w.address)).balance);
      const got = after - before;
      if (got <= 0n) throw new Error('The buy confirmed but no tokens arrived yet. Pin it from your wallet in a moment.');
      const spentUsd = Number(buyAmt) * (token.numeraire.usd ?? 1);
      const entry = spentUsd / toUnits(got.toString(), token.token.decimals);
      upsertBag(base('wallet', got.toString(), entry)); onDone(); void askForAlerts();
    } catch (e) { setErr((e as Error).message); setStatus(null); }
  };
  return (
    <div className="open">
      <div className="tokenhead">
        <TokenLogo image={token.token.image} symbol={token.token.symbol} size={64} />
        <div style={{ marginRight: 'auto' }}>
          <div className="sym">${token.token.symbol}</div>
          <div className="name">{token.token.name}</div>
        </div>
        <span className="lb-chip lb-doppler">{token.kind === 'multicurve' ? 'Doppler multicurve' : 'Doppler auction'}</span>
      </div>
      <div className="stats">
        <div className="stat"><div className="k">Market cap</div><div className="v">{usd(token.marketCapUsd)}</div></div>
        <div className="stat"><div className="k">Price</div><div className="v">{price(token.priceUsd)}</div></div>
      </div>
      <div className="trade">
        <div className="lbl"><span>Buy with {token.numeraire.symbol}</span><span>Through the Doppler pool</span></div>
        <div className="amtbox">
          <input inputMode="decimal" value={buyAmt} onChange={(e) => setBuyAmt(e.target.value)} aria-label={`Amount of ${token.numeraire.symbol}`} />
          <span className="unit">{token.numeraire.symbol}</span>
        </div>
        <div className="amts">{quick.map((q) => <button key={q} className={`amt ${q === buyAmt ? 'on' : ''}`} onClick={() => setBuyAmt(q)}>{q}</button>)}</div>
        <button className="primary big" onClick={buy}>{w.address ? 'Buy & pin' : 'Connect wallet to buy'}</button>
        {status && <div className="lb-muted lb-small">{status}</div>}
      </div>
      <div className="alt">
        <div className="act">
          <label>Already holding it?</label>
          <button onClick={trackWallet}>{w.address ? 'Pin my wallet bag' : 'Connect wallet'}</button>
        </div>
        <div className="act">
          <label>Practice with a paper bag ($)</label>
          <div className="addrow"><input inputMode="decimal" value={paperAmt} onChange={(e) => setPaperAmt(e.target.value)} aria-label="Paper bag size in dollars" /><button onClick={paper}>Pin paper bag</button></div>
        </div>
      </div>
      {err && <div className="err">{err}</div>}
    </div>
  );
}

function BagSheet({ bag, onClose }: { bag: Bag; onClose: () => void }) {
  const { data } = useDopplerToken(bag.closedAt ? undefined : bag.chain, bag.token, 8000);
  const w = useWallet();
  const [tp, setTp] = useState(bag.takeProfit ? String(bag.takeProfit) : '');
  const [sl, setSl] = useState(bag.stopLoss ? String(bag.stopLoss) : '');
  const [step, setStep] = useState(String(bag.stepPct));
  const [status, setStatus] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const now = data?.priceUsd ?? data?.priceNumeraire ?? bag.entryPrice;
  const result = useMemo(() => bag.closedAt ? closeWords(bag.symbol, pnlPct(bag.entryPrice, bag.closePrice ?? 0)) : null, [bag]);

  const save = () => upsertBag({ ...bag, takeProfit: Number(tp) || undefined, stopLoss: Number(sl) || undefined, stepPct: Math.max(1, Number(step) || 10) });
  const zip = async () => {
    setErr(null);
    if (bag.mode === 'paper') { upsertBag({ ...bag, closedAt: Date.now(), closePrice: now }); return; }
    try {
      if (!w.address || !w.provider) { await w.connect(); return; }
      await ensureChain(w.provider, chainByKey(bag.chain).id);
      const held = BigInt((await api.balance(bag.chain, bag.token, w.address)).balance);
      const amount = held < BigInt(bag.amount) ? held : BigInt(bag.amount);
      if (amount === 0n) throw new Error(`This wallet holds no ${bag.symbol} to sell.`);
      setStatus('Getting the exit from the Doppler pool…');
      const { quote, steps } = await api.swap({ chain: bag.chain, address: bag.token, side: 'sell', amount: amount.toString(), wallet: w.address });
      await sendSteps(w.provider, w.address, steps, (i, s, phase) => setStatus(`${i + 1}/${steps.length} ${s.label}: ${phase === 'sign' ? 'approve in your wallet' : phase === 'confirm' ? 'confirming' : 'done'}`));
      const dec = data?.numeraire.decimals ?? 18;
      const outUsd = (Number(quote.amountOut) / 10 ** dec) * (data?.numeraire.usd ?? 1);
      upsertBag({ ...bag, amount: amount.toString(), closedAt: Date.now(), closePrice: outUsd / toUnits(amount.toString(), bag.decimals) });
      setStatus(null);
    } catch (e) { setErr((e as Error).message); setStatus(null); }
  };
  return (
    <div className="sheet" role="dialog" aria-modal="true" onClick={onClose}>
      <div className="sheet-body" onClick={(e) => e.stopPropagation()}>
        <button className="x" onClick={onClose} aria-label="Close">×</button>
        {result && <div className="result"><Bagsy pnl={pnlPct(bag.entryPrice, bag.closePrice ?? 0)} zip={1} size={110} /><h3>{result.title}</h3><p>{result.line} {pct(pnlPct(bag.entryPrice, bag.closePrice ?? 0))}</p></div>}
        <LiveBagCard bag={bag} token={data} />
        {!bag.closedAt && (
          <>
            <div className="targets">
              <label>Take-profit price<input inputMode="decimal" value={tp} onChange={(e) => setTp(e.target.value)} placeholder={price(bag.entryPrice * 2)} /></label>
              <label>Stop-loss price<input inputMode="decimal" value={sl} onChange={(e) => setSl(e.target.value)} placeholder={price(bag.entryPrice * 0.5)} /></label>
              <label>Buzz every (%)<input inputMode="decimal" value={step} onChange={(e) => setStep(e.target.value)} /></label>
              <button onClick={save}>Save</button>
            </div>
            <HoldToZip onZip={zip} label={bag.mode === 'paper' ? 'Hold to zip the bag' : 'Hold to zip & sell on Doppler'} />
          </>
        )}
        {status && <div className="lb-muted lb-small">{status}</div>}
        {err && <div className="err">{err}</div>}
        <div className="lb-row lb-small">
          <a href={`/launch?chain=${bag.chain}&address=${bag.token}`}>Launch watch</a>
          <button className="link" onClick={() => { removeBag(bag.id); onClose(); }}>Remove bag</button>
        </div>
      </div>
    </div>
  );
}

function LaunchPage() {
  const params = new URLSearchParams(location.search);
  const [chain, setChain] = useState(params.get('chain') ?? 'base');
  const [addr, setAddr] = useState(params.get('address') ?? '');
  const [watching, setWatching] = useState<string | undefined>(isAddr(addr) ? addr : undefined);
  const [minutes, setMinutes] = useState(60);
  const { data, error } = useLaunch(chain, watching, minutes);
  return (
    <main>
      <section className="panel">
        <p className="lb-muted" style={{ margin: 0 }}>Launched a token on Doppler? Watch it live: market cap, how far along its curve it is, and every buy and sell in its pool.</p>
        <div className="addrow">
          <select value={chain} onChange={(e) => setChain(e.target.value)} aria-label="Chain">{ENABLED.map((c) => <option key={c.key} value={c.key}>{c.name}</option>)}</select>
          <input value={addr} onChange={(e) => setAddr(e.target.value)} placeholder="Your Doppler token address (0x…)" />
          <button className="primary" onClick={() => { if (isAddr(addr)) { setWatching(addr.trim()); history.replaceState(null, '', `/launch?chain=${chain}&address=${addr.trim()}`); } }}>Watch</button>
        </div>
        <div className="lb-row lb-small">
          <div className="seg">{[15, 60, 240].map((m) => <button key={m} className={m === minutes ? 'on' : ''} onClick={() => setMinutes(m)}>{m < 60 ? `${m}m` : `${m / 60}h`}</button>)}</div>
          {watching && <PinBagButton chain={chain} address={watching} />}
        </div>
      </section>
      {error && <div className="err">{error}</div>}
      {data && <LaunchWatch data={data} explorer={chainByKey(chain).explorer || undefined} />}
    </main>
  );
}

/** What a Doppler app gets when it drops LiveBags in with an iframe. */
function Embed({ chain, address }: { chain: string; address: string }) {
  const { data, error } = useDopplerToken(chain, isAddr(address) ? address : undefined);
  const bag: Bag | null = data ? { id: 'embed', chain, token: data.token.address, symbol: data.token.symbol, mode: 'paper', amount: (10n ** BigInt(data.token.decimals)).toString(), decimals: data.token.decimals, entryPrice: data.priceUsd ?? data.priceNumeraire, stepPct: 10, openedAt: 0 } : null;
  return (
    <div className="embed">
      {error && <div className="err">{error}</div>}
      {bag && <LiveBagCard bag={bag} token={data} compact />}
      {data && <PinBagButton chain={chain} address={address} appUrl={location.origin} />}
    </div>
  );
}
