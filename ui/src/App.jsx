import { useEffect, useRef, useState } from 'react';
import BrandHeader from './components/BrandHeader.jsx';
import EngineMetrics from './components/EngineMetrics.jsx';
import MarketActivityPanel from './components/MarketActivityPanel.jsx';
import MarketOverview from './components/MarketOverview.jsx';
import OrderBookPanel from './components/OrderBookPanel.jsx';
import TradingPanel from './components/TradingPanel.jsx';
import { EMPTY_BOOK, EMPTY_STATS } from './constants/markets.js';

const API_BASE = (import.meta.env.VITE_API_URL || '').replace(/\/$/, '');
const WS_BASE = API_BASE
  ? API_BASE.replace(/^http/, 'ws')
  : `${window.location.protocol === 'https:' ? 'wss' : 'ws'}://${window.location.host}`;

export default function App() {
  const [symbol, setSymbol] = useState('ABC');
  const [book, setBook] = useState(EMPTY_BOOK);
  const [trades, setTrades] = useState([]);
  const [openOrders, setOpenOrders] = useState([]);
  const [stats, setStats] = useState(EMPTY_STATS);
  const [isConnected, setIsConnected] = useState(false);

  const [side, setSide] = useState('BUY');
  const [orderType, setOrderType] = useState('LIMIT');
  const [price, setPrice] = useState('10000');
  const [quantity, setQuantity] = useState('25');
  const [statusMessage, setStatusMessage] = useState('');
  const orderSeqRef = useRef(1);

  const loadSymbolData = async (marketSymbol) => {
    try {
      const [bookResponse, tradesResponse, ordersResponse] = await Promise.all([
        fetch(`${API_BASE}/api/book/${marketSymbol}?depth=10`),
        fetch(`${API_BASE}/api/trades/${marketSymbol}?limit=40`),
        fetch(`${API_BASE}/api/orders?symbol=${marketSymbol}`)
      ]);
      if (bookResponse.ok) setBook(await bookResponse.json());
      if (tradesResponse.ok) setTrades(await tradesResponse.json());
      if (ordersResponse.ok) setOpenOrders(await ordersResponse.json());
    } catch {
      // Server may be starting up.
    }
  };

  useEffect(() => {
    loadSymbolData(symbol);
    const socket = new WebSocket(`${WS_BASE}/ws/market/${symbol}`);

    socket.onopen = () => setIsConnected(true);
    socket.onclose = () => setIsConnected(false);
    socket.onmessage = (event) => {
      try {
        const message = JSON.parse(event.data);
        if (message.type === 'book') {
          setBook(message.data);
        } else if (message.type === 'trade') {
          setTrades((previousTrades) => [message.data, ...previousTrades].slice(0, 40));
        }
      } catch {
        // Ignore malformed frames.
      }
    };

    const pollTimer = setInterval(async () => {
      try {
        const [statsResponse, ordersResponse] = await Promise.all([
          fetch(`${API_BASE}/api/stats`),
          fetch(`${API_BASE}/api/orders?symbol=${symbol}`)
        ]);
        if (statsResponse.ok) setStats(await statsResponse.json());
        if (ordersResponse.ok) setOpenOrders(await ordersResponse.json());
      } catch {
        // Ignore transient polling errors.
      }
    }, 1000);

    return () => {
      clearInterval(pollTimer);
      socket.close();
    };
  }, [symbol]);

  const submitOrder = async (event) => {
    event.preventDefault();
    const clientOrderId = `ui-${Date.now()}-${orderSeqRef.current++}`;
    const payload = {
      clientOrderId,
      symbol,
      side,
      type: orderType,
      price: orderType === 'MARKET' ? 0 : Number(price),
      quantity: Number(quantity)
    };
    const response = await fetch(`${API_BASE}/api/orders`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    });
    const body = await response.json();
    if (response.ok && body.accepted) {
      setStatusMessage(`Accepted #${body.orderId} (seq ${body.seq}, trades: ${body.tradeCount})`);
      loadSymbolData(symbol);
    } else {
      setStatusMessage(`Rejected: ${body.rejectReason || response.statusText}`);
    }
  };

  const cancelOrder = async (orderId) => {
    const response = await fetch(`${API_BASE}/api/orders/${orderId}?symbol=${symbol}`, { method: 'DELETE' });
    if (response.ok) {
      setStatusMessage(`Cancelled #${orderId}`);
      loadSymbolData(symbol);
    }
  };

  const simulateMarket = async () => {
    const response = await fetch(`${API_BASE}/api/simulate?symbol=${symbol}&count=20`, { method: 'POST' });
    if (response.status === 429) {
      setStatusMessage('Rate limited — wait a moment before simulating again.');
      return;
    }
    if (response.ok) {
      setStatusMessage(`Submitted 20 random orders on ${symbol}`);
      setTimeout(() => loadSymbolData(symbol), 150);
    }
  };

  return (
    <div className="min-h-screen text-foreground">
      <BrandHeader isConnected={isConnected} />
      <main className="mx-auto w-full max-w-[1500px] px-3 py-6 sm:px-5 lg:px-7">
        <MarketOverview
          symbol={symbol}
          onSelectSymbol={setSymbol}
          book={book}
          latestTrade={trades[0]}
          isConnected={isConnected}
        />
        <EngineMetrics stats={stats} onSimulate={simulateMarket} />
        <div className="grid grid-cols-1 gap-3 lg:grid-cols-2 xl:grid-cols-[minmax(255px,.87fr)_minmax(390px,1.42fr)_minmax(290px,.96fr)]">
          <OrderBookPanel book={book} />
          <MarketActivityPanel trades={trades} />
          <TradingPanel
            symbol={symbol}
            side={side}
            onChangeSide={setSide}
            orderType={orderType}
            onChangeOrderType={setOrderType}
            price={price}
            onChangePrice={setPrice}
            quantity={quantity}
            onChangeQuantity={setQuantity}
            statusMessage={statusMessage}
            openOrders={openOrders}
            onSubmitOrder={submitOrder}
            onCancelOrder={cancelOrder}
          />
        </div>
        <footer className="flex justify-between gap-3 px-1 pt-4 text-[9px] text-muted-dim">
          <span className="font-semibold text-muted">Northstar Markets</span>
          <span>Matching engine metrics update in real time</span>
        </footer>
      </main>
    </div>
  );
}
