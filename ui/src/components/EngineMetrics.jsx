export default function EngineMetrics({ stats, onSimulate }) {
  return (
    <section className="mb-4 flex flex-wrap items-center gap-x-5 gap-y-4 rounded-xl border border-line bg-panel-raised px-3 py-3 sm:gap-x-8 sm:px-5" aria-label="Exchange engine metrics">
      <div className="flex items-center gap-2 border-r border-[#2a393a] pr-4 text-[9px] font-bold tracking-[.9px] text-[#819292] sm:pr-6">
        <span className="grid h-[23px] w-[23px] place-items-center rounded-md border border-mint/25 font-display text-xs font-extrabold text-mint">N</span>
        <span>ENGINE STATUS</span>
      </div>
      <div className="flex min-w-[85px] flex-col gap-1">
        <span className="text-[10px] text-[#819091]">Throughput</span>
        <strong className="mono text-xs font-medium text-[#dce5e3]">{Number(stats.throughputCmdsPerSec).toLocaleString()} <small className="font-sans text-[9px] text-[#7f9090]">cmd/s</small></strong>
      </div>
      <div className="flex min-w-[85px] flex-col gap-1">
        <span className="text-[10px] text-[#819091]">Engine p99</span>
        <strong className="mono text-xs font-medium text-[#dce5e3]">{(stats.p99Nanos / 1000).toFixed(1)} <small className="font-sans text-[9px] text-[#7f9090]">µs</small></strong>
      </div>
      <div className="flex min-w-[85px] flex-col gap-1">
        <span className="text-[10px] text-[#819091]">Trades executed</span>
        <strong className="mono text-xs font-medium text-[#dce5e3]">{Number(stats.tradesExecuted).toLocaleString()}</strong>
      </div>
      <button
        className="ml-auto rounded-md border border-mint/25 bg-mint/10 px-3 py-2 text-[10px] font-semibold text-[#8be4c1] transition hover:border-mint/50 hover:bg-mint/20"
        onClick={onSimulate}
      >
        <span aria-hidden="true" className="mr-1">＋</span> Simulate market
      </button>
    </section>
  );
}
