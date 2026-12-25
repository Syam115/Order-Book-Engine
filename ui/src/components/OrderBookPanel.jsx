import { useMemo } from 'react';
import SectionHeading from './SectionHeading.jsx';
import { formatPrice } from '../utils/formatters.js';

export default function OrderBookPanel({ book }) {
  const maxDepthQty = useMemo(() => {
    const quantities = [...(book.bids || []), ...(book.asks || [])].map((level) => level.totalQuantity);
    return Math.max(1, ...quantities);
  }, [book]);
  const asksDisplay = [...(book.asks || [])].reverse();

  return (
    <section className="panel">
      <SectionHeading
        eyebrow="MARKET DEPTH"
        title="Order book"
        action={<span className="inline-flex min-h-[21px] items-center rounded border border-[#283738] px-2 font-mono text-[9px] text-[#869596]">10 levels</span>}
      />
      <div className="grid min-h-[29px] grid-cols-[minmax(85px,1fr)_minmax(54px,.74fr)_minmax(34px,.48fr)] items-center border-b border-line/60 px-2 text-[9px] text-muted">
        <span>Price <small className="text-[8px] text-[#5f7070]">(INR)</small></span>
        <span className="text-right">Amount</span>
        <span className="text-right">Orders</span>
      </div>
      <div className="min-h-[209px]">
        {asksDisplay.length ? asksDisplay.map((level) => (
          <div className="relative grid min-h-5 grid-cols-[minmax(85px,1fr)_minmax(54px,.74fr)_minmax(34px,.48fr)] items-center overflow-hidden rounded-sm px-2 py-px font-mono text-[10px] tabular-nums text-[#c3cecd]" key={`ask-${level.price}`}>
            <div className="depth-bar ask absolute inset-y-0 right-0 z-0" style={{ width: `${(level.totalQuantity / maxDepthQty) * 100}%` }} />
            <span className="ask-price relative z-[1] font-medium">{formatPrice(level.price)}</span>
            <span className="relative z-[1] text-right">{level.totalQuantity}</span>
            <span className="relative z-[1] text-right text-[#788787]">{level.orderCount}</span>
          </div>
        )) : <div className="grid min-h-[206px] place-items-center text-[10px] text-[#647475]">No sell orders</div>}
      </div>
      <div className="my-1 flex min-h-[35px] items-center justify-between border-y border-[#253435] px-2 text-[9px] text-[#859494]">
        <span>Market spread</span>
        <strong className="mono font-medium text-[#d4dfdc]">{book.spread > 0 ? formatPrice(book.spread) : '—'}</strong>
      </div>
      <div className="min-h-[209px]">
        {(book.bids || []).length ? book.bids.map((level) => (
          <div className="relative grid min-h-5 grid-cols-[minmax(85px,1fr)_minmax(54px,.74fr)_minmax(34px,.48fr)] items-center overflow-hidden rounded-sm px-2 py-px font-mono text-[10px] tabular-nums text-[#c3cecd]" key={`bid-${level.price}`}>
            <div className="depth-bar bid absolute inset-y-0 right-0 z-0" style={{ width: `${(level.totalQuantity / maxDepthQty) * 100}%` }} />
            <span className="bid-price relative z-[1] font-medium">{formatPrice(level.price)}</span>
            <span className="relative z-[1] text-right">{level.totalQuantity}</span>
            <span className="relative z-[1] text-right text-[#788787]">{level.orderCount}</span>
          </div>
        )) : <div className="grid min-h-[206px] place-items-center text-[10px] text-[#647475]">No buy orders</div>}
      </div>
      <div className="mt-2.5 flex justify-end gap-3 text-[9px] text-[#748484]">
        <span className="inline-flex items-center gap-1.5"><i className="h-1.5 w-1.5 rounded-sm bg-bid" /> Bids</span>
        <span className="inline-flex items-center gap-1.5"><i className="h-1.5 w-1.5 rounded-sm bg-ask" /> Asks</span>
      </div>
    </section>
  );
}
