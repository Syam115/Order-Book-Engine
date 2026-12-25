import { SYMBOLS } from '../constants/markets.js';
import { formatPrice } from '../utils/formatters.js';

export default function MarketOverview({ symbol, onSelectSymbol, book, latestTrade, isConnected }) {
  return (
    <section className="mb-6 flex flex-col gap-6 xl:flex-row xl:items-end xl:justify-between">
      <div>
        <div className="eyebrow mb-3">EXCHANGE <span className="mx-1 text-[#4a5a5b]">/</span> SPOT MARKETS</div>
        <div className="flex flex-col items-start gap-3 sm:flex-row sm:items-center sm:gap-6">
          <div>
            <h1 className="m-0 font-display text-2xl font-extrabold tracking-tight text-[#f0f5f4]">
              {symbol}<span className="text-lg font-medium tracking-normal text-[#809091]"> / INR</span>
            </h1>
            <p className="mt-1 flex items-center gap-3 text-[11px] text-muted">
              Spot market
              <span className="inline-flex items-center gap-1.5 text-[10px] text-[#a7b3b1]">
                <i className="h-[5px] w-[5px] rounded-full bg-mint shadow-[0_0_10px_rgba(101,217,180,.48)]" />
                {isConnected ? 'Market open' : 'Waiting for feed'}
              </span>
            </p>
          </div>
          <div className="flex items-center gap-1 rounded-[9px] border border-line bg-[#0e1718]/80 p-1" aria-label="Select market">
            {SYMBOLS.map((item) => (
              <button
                key={item}
                type="button"
                aria-pressed={symbol === item}
                className={`rounded-md px-2.5 py-2 font-mono text-[10px] transition-colors ${symbol === item ? 'bg-[#1c302c] text-mint' : 'text-[#8d9c9d] hover:text-foreground'}`}
                onClick={() => onSelectSymbol(item)}
              >
                {item}<span className={`ml-1 ${symbol === item ? 'text-[#86b5a5]' : 'text-[#687879]'}`}>/ INR</span>
              </button>
            ))}
          </div>
        </div>
      </div>
      <div className="flex flex-wrap items-center gap-x-0 gap-y-4 xl:gap-x-7">
        <div className="flex min-w-[50%] flex-col gap-1.5 sm:min-w-[146px]">
          <span className="eyebrow">LAST TRADE PRICE</span>
          <strong className="mono text-[21px] font-medium tracking-tight text-[#f1f5f4] sm:text-2xl">{formatPrice(latestTrade?.price)}</strong>
          <span className="text-[10px] text-[#647576]">INR per unit</span>
        </div>
        <div className="flex min-w-[25%] flex-col gap-1.5 border-l border-line pl-2.5 sm:min-w-20 sm:pl-5">
          <span className="eyebrow">BEST BID</span>
          <strong className="mono bid-price text-xs font-medium">{formatPrice(book.bestBid)}</strong>
        </div>
        <div className="flex min-w-[25%] flex-col gap-1.5 border-l border-line pl-2.5 sm:min-w-20 sm:pl-5">
          <span className="eyebrow">BEST ASK</span>
          <strong className="mono ask-price text-xs font-medium">{formatPrice(book.bestAsk)}</strong>
        </div>
        <div className="flex min-w-[25%] flex-col gap-1.5 border-l border-line pl-2.5 sm:min-w-20 sm:pl-5">
          <span className="eyebrow">SPREAD</span>
          <strong className="mono text-xs font-medium text-[#d7e0df]">{book.spread > 0 ? formatPrice(book.spread) : '—'}</strong>
        </div>
      </div>
    </section>
  );
}
