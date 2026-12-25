import PriceChart from './PriceChart.jsx';
import SectionHeading from './SectionHeading.jsx';
import { formatPrice } from '../utils/formatters.js';

export default function MarketActivityPanel({ trades }) {
  return (
    <section className="panel">
      <SectionHeading
        eyebrow="PRICE ACTIVITY"
        title="Recent market activity"
        action={
          <span className="inline-flex items-center gap-1.5 rounded border border-mint/15 px-2 py-1 font-mono text-[8px] tracking-wide text-[#8dd9bc]">
            <i className="h-[5px] w-[5px] rounded-full bg-mint shadow-[0_0_8px_rgba(101,217,180,.48)]" /> LIVE
          </span>
        }
      />
      <PriceChart trades={trades} />
      <div className="mb-2 flex items-center justify-between">
        <div><span className="eyebrow">LATEST EXECUTIONS</span><h3 className="mt-1 font-display text-xs font-bold text-[#e1e9e7]">Recent trades</h3></div>
        <span className="inline-flex min-h-[21px] items-center rounded border border-[#283738] px-2 font-mono text-[9px] text-[#869596]">{trades.length} trades</span>
      </div>
      <div className="table-scroll max-h-[217px]">
        <table className="data-table mono">
          <thead>
            <tr><th>Price (INR)</th><th>Quantity</th><th>Maker → Taker</th></tr>
          </thead>
          <tbody>
            {trades.length ? trades.map((trade) => (
              <tr key={trade.tradeId}>
                <td className="text-[#80dfbd]">{formatPrice(trade.price)}</td>
                <td>{trade.quantity}</td>
                <td className="text-[#849292]">#{trade.makerOrderId} <span className="px-1 text-[#617172]">→</span> #{trade.takerOrderId}</td>
              </tr>
            )) : <tr><td className="h-16 whitespace-normal text-center font-sans text-[#748484]" colSpan="3">Trades will appear here as orders are matched.</td></tr>}
          </tbody>
        </table>
      </div>
    </section>
  );
}
