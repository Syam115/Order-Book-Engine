import SectionHeading from './SectionHeading.jsx';
import { formatPrice } from '../utils/formatters.js';

export default function TradingPanel({
  symbol,
  side,
  onChangeSide,
  orderType,
  onChangeOrderType,
  price,
  onChangePrice,
  quantity,
  onChangeQuantity,
  statusMessage,
  openOrders,
  onSubmitOrder,
  onCancelOrder
}) {
  return (
    <aside className="panel flex flex-col lg:col-span-2 lg:grid lg:grid-cols-[minmax(230px,.8fr)_minmax(360px,1.2fr)] lg:items-start lg:gap-x-5 xl:col-span-1 xl:flex">
      <div className="lg:col-start-1 lg:row-start-1">
        <SectionHeading eyebrow="ORDER ENTRY" title="Place an order" />
      </div>
      <form className="flex flex-col gap-3 lg:col-start-1 lg:row-start-2" onSubmit={onSubmitOrder}>
        <div className="grid grid-cols-2 gap-1 rounded-lg border border-[#263637] bg-[#0d1516] p-1">
          <button
            type="button"
            className={`min-h-[31px] rounded-md border text-[10px] font-bold transition ${side === 'BUY' ? 'border-bid/15 bg-bid/15 text-[#78e1b5]' : 'border-transparent text-[#849292] hover:text-foreground'}`}
            onClick={() => onChangeSide('BUY')}
          >
            Buy
          </button>
          <button
            type="button"
            className={`min-h-[31px] rounded-md border text-[10px] font-bold transition ${side === 'SELL' ? 'border-ask/15 bg-ask/15 text-[#f28a8f]' : 'border-transparent text-[#849292] hover:text-foreground'}`}
            onClick={() => onChangeSide('SELL')}
          >
            Sell
          </button>
        </div>
        <label className="flex flex-wrap items-center justify-between gap-1.5 text-[10px] text-[#9aa7a7]">
          <span>Order type</span>
          <select className="min-h-9 w-full cursor-pointer rounded-md border border-[#2a3a3b] bg-[#0d1517] px-2.5 text-[10px] text-[#d8e1df] focus:border-mint/50 focus:outline-none" value={orderType} onChange={(event) => onChangeOrderType(event.target.value)}>
            <option value="LIMIT">Limit</option>
            <option value="MARKET">Market</option>
            <option value="IOC">Immediate or cancel (IOC)</option>
            <option value="FOK">Fill or kill (FOK)</option>
          </select>
        </label>
        {orderType !== 'MARKET' && (
          <label className="flex flex-wrap items-center justify-between gap-1.5 text-[10px] text-[#9aa7a7]">
            <span>Limit price</span><span className="ml-auto text-[8px] tracking-wide text-[#617171]">INR</span>
            <div className="flex min-h-9 w-full items-center gap-2 rounded-md border border-[#2a3a3b] bg-[#0d1517] px-2.5 focus-within:border-mint/50 focus-within:ring-2 focus-within:ring-mint/10">
              <span className="font-mono text-[10px] text-[#829191]">₹</span>
              <input className="mono w-full min-w-0 border-0 bg-transparent text-[11px] text-[#e5ecea] outline-none" type="number" min="1" value={price} onChange={(event) => onChangePrice(event.target.value)} required />
            </div>
            <span className="w-full text-[8px] text-[#667676]">Enter price in paise · 10000 = ₹100.00</span>
          </label>
        )}
        <label className="flex flex-wrap items-center justify-between gap-1.5 text-[10px] text-[#9aa7a7]">
          <span>Quantity</span><span className="ml-auto text-[8px] tracking-wide text-[#617171]">UNITS</span>
          <div className="flex min-h-9 w-full items-center gap-2 rounded-md border border-[#2a3a3b] bg-[#0d1517] px-2.5 focus-within:border-mint/50 focus-within:ring-2 focus-within:ring-mint/10">
            <input className="mono w-full min-w-0 border-0 bg-transparent text-[11px] text-[#e5ecea] outline-none" type="number" min="1" value={quantity} onChange={(event) => onChangeQuantity(event.target.value)} required />
            <span className="font-mono text-[10px] text-[#829191]">Units</span>
          </div>
        </label>
        <button type="submit" className={`flex min-h-[37px] items-center justify-center gap-2 rounded-md text-[11px] font-bold text-[#08130f] transition hover:brightness-110 active:translate-y-px ${side === 'BUY' ? 'bg-[#65d9ae]' : 'bg-[#ed7d83] text-[#1b0b0c]'}`}>
          {side === 'BUY' ? 'Buy' : 'Sell'} {symbol}<span className="text-base font-normal">→</span>
        </button>
        <div className="min-h-[25px] pt-0.5 text-[9px] leading-relaxed text-[#819091]" role="status" aria-live="polite">
          {statusMessage || 'Orders are matched by price-time priority.'}
        </div>
      </form>

      <div className="mb-2 mt-4 flex items-center justify-between border-t border-[#263536] pt-3 lg:col-start-2 lg:row-start-1 lg:mt-0 lg:border-0 lg:pt-0 xl:mt-4 xl:border-t xl:pt-3">
        <div><span className="eyebrow">YOUR ACTIVITY</span><h3 className="mt-1 font-display text-xs font-bold text-[#e1e9e7]">Open orders</h3></div>
        <span className="inline-flex min-h-[21px] min-w-[22px] items-center justify-center rounded border border-[#283738] px-1.5 font-mono text-[9px] text-[#94a4a3]">{openOrders.length}</span>
      </div>
      <div className="table-scroll max-h-[196px] lg:col-start-2 lg:row-start-2">
        <table className="data-table mono">
          <thead>
            <tr><th className="px-1.5 py-[7px]">Side / ID</th><th className="px-1.5 py-[7px]">Price</th><th className="px-1.5 py-[7px]">Qty</th><th className="px-1.5 py-[7px]" /></tr>
          </thead>
          <tbody>
            {openOrders.slice(0, 25).map((order) => (
              <tr key={order.orderId}>
                <td className="px-1.5 py-[7px]"><span className={order.side === 'BUY' ? 'bid-price' : 'ask-price'}>{order.side}</span><small className="mt-0.5 block text-[8px] text-[#708080]">#{order.orderId}</small></td>
                <td className="px-1.5 py-[7px]">{formatPrice(order.price)}</td>
                <td className="px-1.5 py-[7px]">{order.remainingQuantity}</td>
                <td className="px-1.5 py-[7px] text-right">
                  <button className="rounded border border-ask/20 bg-ask/5 px-1.5 py-1 font-sans text-[8px] text-[#e9878b] transition hover:border-ask/50 hover:bg-ask/15" onClick={() => onCancelOrder(order.orderId)}>Cancel</button>
                </td>
              </tr>
            ))}
            {!openOrders.length && <tr><td className="h-16 whitespace-normal text-center font-sans text-[#748484]" colSpan="4">No open orders for {symbol}.</td></tr>}
          </tbody>
        </table>
      </div>
    </aside>
  );
}
