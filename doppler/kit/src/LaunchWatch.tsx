import type { LaunchState } from '../../core/types.js';
import { num, usd } from './format.js';

/** Launch watch for creators: where the launch stands and what just traded in its Doppler pool. */
export function LaunchWatch({ data, explorer }: { data: LaunchState; explorer?: string }) {
  const p = data.progress;
  return (
    <div className="lb-launch">
      <div className="lb-row">
        {data.token.image && <img className="lb-logo" src={data.token.image} alt="" />}
        <strong>{data.token.name}</strong><span className="lb-muted">${data.token.symbol}</span>
        <span className="lb-chip">{data.stage === 'live' ? 'Live on Doppler' : data.stage === 'graduated' ? 'Graduated' : data.stage === 'migrated' ? 'Migrated' : 'Checking'}</span>
      </div>
      <div className="lb-grid">
        <div><div className="lb-muted lb-small">Market cap</div><div className="lb-big">{usd(data.marketCapUsd)}</div></div>
        <div><div className="lb-muted lb-small">Price</div><div className="lb-big">{usd(data.priceUsd)}</div></div>
        <div><div className="lb-muted lb-small">Buys / sells ({data.window.minutes}m)</div><div className="lb-big">{data.window.buys} / {data.window.sells}</div></div>
        <div><div className="lb-muted lb-small">Volume ({data.window.minutes}m)</div><div className="lb-big">{data.window.volumeUsd != null ? usd(data.window.volumeUsd) : num(data.window.volumeNumeraire)}</div></div>
      </div>
      {p != null && (
        <div>
          <div className="lb-row lb-small"><span>To the end of the curve</span><span className="lb-gold-text">{(p * 100).toFixed(1)}%</span></div>
          <div className="lb-progress"><span style={{ width: `${p * 100}%` }} /></div>
          <div className="lb-small lb-muted">Curve ends at about {usd(data.graduationMarketCapUsd)} market cap</div>
        </div>
      )}
      <ul className="lb-trades">
        {data.recent.length === 0 && <li className="lb-muted lb-empty">No trades in the last {data.window.minutes} minutes.</li>}
        {data.recent.slice(0, 12).map((t) => (
          <li key={t.tx + t.side + t.amountNumeraire}>
            <span className={t.side === 'buy' ? 'lb-up' : 'lb-down'}>{t.side === 'buy' ? 'Buy' : 'Sell'}</span>
            <span>{num(t.amountNumeraire)}</span>
            {explorer ? <a href={`${explorer}/tx/${t.tx}`} target="_blank" rel="noreferrer">tx</a> : <span />}
          </li>
        ))}
      </ul>
    </div>
  );
}
