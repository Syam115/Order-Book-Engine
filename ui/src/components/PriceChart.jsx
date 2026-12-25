import { useMemo } from 'react';
import { formatPrice } from '../utils/formatters.js';

export default function PriceChart({ trades }) {
  const points = useMemo(() => {
    const ordered = [...trades].reverse();
    if (ordered.length < 2) return null;

    const prices = ordered.map((trade) => trade.price);
    const min = Math.min(...prices);
    const max = Math.max(...prices);
    const range = Math.max(1, max - min);
    const width = 720;
    const height = 210;
    const coords = ordered.map((trade, index) => {
      const x = (index / (ordered.length - 1)) * width;
      const y = height - ((trade.price - min) / range) * (height - 20) - 10;
      return `${x.toFixed(1)},${y.toFixed(1)}`;
    });

    return {
      line: coords.join(' '),
      area: `0,${height} ${coords.join(' ')} ${width},${height}`,
      last: coords[coords.length - 1],
      min,
      max
    };
  }, [trades]);

  const [lastX, lastY] = points?.last.split(',') || [];

  return (
    <div className="relative mb-4 h-[236px] px-1 pt-2">
      <div className="pointer-events-none absolute inset-y-2 left-0 z-[1] flex flex-col justify-between font-mono text-[8px] text-[#748383]" aria-hidden="true">
        <span>{points ? formatPrice(points.max) : 'Price'}</span>
        <span>{points ? formatPrice(points.min) : 'Live market feed'}</span>
      </div>
      <svg className="h-[207px] w-full overflow-visible" viewBox="0 0 720 230" role="img" aria-label="Recent trade price chart">
        <defs>
          <linearGradient id="chart-fill" x1="0" x2="0" y1="0" y2="1">
            <stop offset="0%" stopColor="#52d6b2" stopOpacity=".22" />
            <stop offset="100%" stopColor="#52d6b2" stopOpacity="0" />
          </linearGradient>
          <linearGradient id="chart-line" x1="0" x2="1" y1="0" y2="0">
            <stop offset="0%" stopColor="#39b992" />
            <stop offset="100%" stopColor="#8be7c4" />
          </linearGradient>
        </defs>
        {[20, 68, 116, 164, 212].map((y) => (
          <line key={y} x1="0" x2="720" y1={y} y2={y} className="chart-gridline" />
        ))}
        {points ? (
          <>
            <polygon points={points.area} fill="url(#chart-fill)" />
            <polyline points={points.line} fill="none" stroke="url(#chart-line)" strokeWidth="2.5" vectorEffect="non-scaling-stroke" />
            <circle cx={lastX} cy={lastY} r="4" className="chart-current-dot" />
          </>
        ) : (
          <text x="360" y="118" textAnchor="middle" className="chart-empty">
            Waiting for trades to plot price chart…
          </text>
        )}
      </svg>
      <div className="flex justify-between px-0.5 font-mono text-[8px] tracking-wide text-[#718181]" aria-hidden="true">
        <span>RECENT TRADES</span>
        <span>{trades.length ? `${trades.length} data points` : 'Awaiting market activity'}</span>
      </div>
    </div>
  );
}
