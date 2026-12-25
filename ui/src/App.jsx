import React, { useEffect, useMemo, useRef, useState } from 'react';

const SYMBOLS = ['ABC', 'XYZ', 'INFY'];
const API_BASE = (import.meta.env.VITE_API_URL || '').replace(/\/$/, '');
const WS_BASE = API_BASE
  ? API_BASE.replace(/^http/, 'ws')
  : `${window.location.protocol === 'https:' ? 'wss' : 'ws'}://${window.location.host}`;

function formatPrice(paise) {
  if (!paise) return '—';
  return `₹${(paise / 100).toFixed(2)}`;
}

function PriceChart({ trades }) {
  const points = useMemo(() => {
    const ordered = [...trades].reverse();
    if (ordered.length < 2) return null;
    const prices = ordered.map((t) => t.price);
    const min = Math.min(...prices);
    const max = Math.max(...prices);
    const range = Math.max(1, max - min);
    const w = 360;
    const h = 96;
    const coords = ordered
      .map((t, i) => {
        const x = (i / (ordered.length - 1)) * w;
        const y = h - ((t.price - min) / range) * h;
        return `${x.toFixed(1)},${y.toFixed(1)}`;
      })
      .join(' ');
    return { coords, min, max };
  }, [trades]);

  if (!points) {
    return (
      <div className="chart-wrap" style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', color: '#6b7280', fontSize: '0.8rem' }}>
        Waiting for trades to plot price chart...
      </div>
    );
  }

  return (
    <div className="chart-wrap">
      <svg viewBox="0 0 360 100" width="100%" height="100%" preserveAspectRatio="none">
        <polyline fill="none" stroke="#3b82f6" strokeWidth="2" points={points.coords} />
      </svg>
    </div>
  );
}

export default function App() {
  const [symbol, setSymbol] = useState('ABC');
  const [book, setBook] = useState({ bids: [], asks: [], bestBid: 0, bestAsk: 0, spread: 0 });
  const [trades, setTrades] = useState([]);
  const [openOrders, setOpenOrders] = useState([]);
  const [stats, setStats] = useState({ throughputCmdsPerSec: 0, p99Nanos: 0, tradesExecuted: 0 });
  const [wsLive, setWsLive] = useState(false);

  const [side, setSide] = useState('BUY');
  const [type, setType] = useState('LIMIT');
  const [price, setPrice] = useState('10000');
  const [quantity, setQuantity] = useState('25');
  const [statusMsg, setStatusMsg] = useState('');
  const orderSeqRef = useRef(1);

  const loadSymbolData = async (sym) => {
    try {
      const [bRes, tRes, oRes] = await Promise.all([
        fetch(`${API_BASE}/api/book/${sym}?depth=10`),
        fetch(`${API_BASE}/api/trades/${sym}?limit=40`),
        fetch(`${API_BASE}/api/orders?symbol=${sym}`)
      ]);
      if (bRes.ok) setBook(await bRes.json());
      if (tRes.ok) setTrades(await tRes.json());
      if (oRes.ok) setOpenOrders(await oRes.json());
    } catch {
      // Server may be starting up
    }
  };

  useEffect(() => {
    loadSymbolData(symbol);
    const ws = new WebSocket(`${WS_BASE}/ws/market/${symbol}`);

    ws.onopen = () => setWsLive(true);
    ws.onclose = () => setWsLive(false);
    ws.onmessage = (ev) => {
      try {
        const msg = JSON.parse(ev.data);
        if (msg.type === 'book') {
          setBook(msg.data);
        } else if (msg.type === 'trade') {
          setTrades((prev) => [msg.data, ...prev].slice(0, 40));
        }
      } catch {
        // ignore malformed frame
      }
    };

    const pollTimer = setInterval(async () => {
      try {
        const [sRes, oRes] = await Promise.all([
          fetch(`${API_BASE}/api/stats`),
          fetch(`${API_BASE}/api/orders?symbol=${symbol}`)
        ]);
        if (sRes.ok) setStats(await sRes.json());
        if (oRes.ok) setOpenOrders(await oRes.json());
      } catch {
        // ignore transient error
      }
    }, 1000);

    return () => {
      clearInterval(pollTimer);
      ws.close();
    };
  }, [symbol]);

  const submitOrder = async (e) => {
    e.preventDefault();
    const clientOrderId = `ui-${Date.now()}-${orderSeqRef.current++}`;
    const payload = {
      clientOrderId,
      symbol,
      side,
      type,
      price: type === 'MARKET' ? 0 : Number(price),
      quantity: Number(quantity)
    };
    const res = await fetch(`${API_BASE}/api/orders`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    });
    const body = await res.json();
    if (res.ok && body.accepted) {
      setStatusMsg(`Accepted #${body.orderId} (seq ${body.seq}, trades: ${body.tradeCount})`);
      loadSymbolData(symbol);
    } else {
      setStatusMsg(`Rejected: ${body.rejectReason || res.statusText}`);
    }
  };

  const cancelOrder = async (orderId) => {
    const res = await fetch(`${API_BASE}/api/orders/${orderId}?symbol=${symbol}`, { method: 'DELETE' });
    if (res.ok) {
      setStatusMsg(`Cancelled #${orderId}`);
      loadSymbolData(symbol);
    }
  };

  const simulateMarket = async () => {
    const res = await fetch(`${API_BASE}/api/simulate?symbol=${symbol}&count=20`, { method: 'POST' });
    if (res.status === 429) {
      setStatusMsg('Rate limited — wait a moment before simulating again.');
      return;
    }
    if (res.ok) {
      setStatusMsg(`Submitted 20 random orders on ${symbol}`);
      setTimeout(() => loadSymbolData(symbol), 150);
    }
  };

  const maxDepthQty = useMemo(() => {
    const all = [...(book.bids || []), ...(book.asks || [])].map((l) => l.totalQuantity);
    return Math.max(1, ...all);
  }, [book]);

  const asksDisplay = [...(book.asks || [])].reverse();

  return (
    <div className="app">
      <header className="topbar">
        <div className="brand">
          <div className={`status-dot ${wsLive ? 'live' : ''}`} title={wsLive ? 'WebSocket live' : 'Disconnected'} />
          <h1>OrderBook Exchange</h1>
          <div className="symbols">
            {SYMBOLS.map((s) => (
              <button key={s} className={`sym-btn ${symbol === s ? 'active' : ''}`} onClick={() => setSymbol(s)}>
                {s}
              </button>
            ))}
          </div>
        </div>
        <div className="metrics mono">
          <div className="metric-item"><span>TPS:</span>{stats.throughputCmdsPerSec}</div>
          <div className="metric-item"><span>Engine p99:</span>{(stats.p99Nanos / 1000).toFixed(1)} µs</div>
          <div className="metric-item"><span>Trades:</span>{stats.tradesExecuted}</div>
          <button className="sim-btn" onClick={simulateMarket}>Simulate market</button>
        </div>
      </header>

      <div className="how-it-works">
        <strong>How it works:</strong> Orders enter a bounded queue and are matched on a single lock-free thread using strict price-time priority (best price first, earliest order first). Every accepted command is appended to a binary journal for deterministic recovery before being applied. Trades and book snapshots stream live over WebSocket and optionally persist to PostgreSQL via Kafka.
      </div>

      <main className="grid">
        <section className="card">
          <h2>Order Book — {symbol}</h2>
          <div className="ladder-header">
            <span>Price</span>
            <span style={{ textAlign: 'right' }}>Quantity</span>
            <span style={{ textAlign: 'right' }}>Orders</span>
          </div>
          {asksDisplay.map((lvl) => (
            <div className="ladder-row mono" key={`ask-${lvl.price}`}>
              <div className="depth-bar ask" style={{ width: `${(lvl.totalQuantity / maxDepthQty) * 100}%` }} />
              <span className="ask-price">{formatPrice(lvl.price)}</span>
              <span style={{ textAlign: 'right' }}>{lvl.totalQuantity}</span>
              <span style={{ textAlign: 'right', color: '#9ca3af' }}>{lvl.orderCount}</span>
            </div>
          ))}
          <div className="spread-row mono">
            Spread: {book.spread > 0 ? formatPrice(book.spread) : '—'}
          </div>
          {(book.bids || []).map((lvl) => (
            <div className="ladder-row mono" key={`bid-${lvl.price}`}>
              <div className="depth-bar bid" style={{ width: `${(lvl.totalQuantity / maxDepthQty) * 100}%` }} />
              <span className="bid-price">{formatPrice(lvl.price)}</span>
              <span style={{ textAlign: 'right' }}>{lvl.totalQuantity}</span>
              <span style={{ textAlign: 'right', color: '#9ca3af' }}>{lvl.orderCount}</span>
            </div>
          ))}
        </section>

        <section className="card">
          <h2>Price Chart & Recent Trades</h2>
          <PriceChart trades={trades} />
          <div className="scroll-list">
            <table className="table mono">
              <thead>
                <tr>
                  <th>Price</th>
                  <th>Qty</th>
                  <th>Maker → Taker</th>
                </tr>
              </thead>
              <tbody>
                {trades.map((t) => (
                  <tr key={t.tradeId}>
                    <td style={{ color: '#60a5fa' }}>{formatPrice(t.price)}</td>
                    <td>{t.quantity}</td>
                    <td style={{ color: '#9ca3af' }}>#{t.makerOrderId} → #{t.takerOrderId}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>

        <section className="card">
          <h2>Place Order</h2>
          <form className="order-form" onSubmit={submitOrder}>
            <div className="side-toggle">
              <button type="button" className={side === 'BUY' ? 'buy-active' : ''} onClick={() => setSide('BUY')}>BUY</button>
              <button type="button" className={side === 'SELL' ? 'sell-active' : ''} onClick={() => setSide('SELL')}>SELL</button>
            </div>
            <label>
              Order Type
              <select value={type} onChange={(e) => setType(e.target.value)}>
                <option value="LIMIT">LIMIT</option>
                <option value="MARKET">MARKET</option>
                <option value="IOC">IOC</option>
                <option value="FOK">FOK</option>
              </select>
            </label>
            {type !== 'MARKET' && (
              <label>
                Price (paise, e.g. 10000 = ₹100.00)
                <input className="mono" type="number" min="1" value={price} onChange={(e) => setPrice(e.target.value)} required />
              </label>
            )}
            <label>
              Quantity
              <input className="mono" type="number" min="1" value={quantity} onChange={(e) => setQuantity(e.target.value)} required />
            </label>
            <button type="submit" className={`submit-btn ${side === 'BUY' ? 'buy' : 'sell'}`}>
              {side} {symbol}
            </button>
            <div className="msg mono">{statusMsg}</div>
          </form>

          <h2>Open Orders ({openOrders.length})</h2>
          <div className="scroll-list">
            <table className="table mono">
              <thead>
                <tr>
                  <th>ID</th>
                  <th>Side</th>
                  <th>Price</th>
                  <th>Qty</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {openOrders.slice(0, 25).map((o) => (
                  <tr key={o.orderId}>
                    <td>#{o.orderId}</td>
                    <td className={o.side === 'BUY' ? 'bid-price' : 'ask-price'}>{o.side}</td>
                    <td>{formatPrice(o.price)}</td>
                    <td>{o.remainingQuantity}</td>
                    <td style={{ textAlign: 'right' }}>
                      <button className="cancel-btn" onClick={() => cancelOrder(o.orderId)}>Cancel</button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      </main>
    </div>
  );
}
