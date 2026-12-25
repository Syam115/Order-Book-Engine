export default function BrandHeader({ isConnected }) {
  return (
    <header className="sticky top-0 z-20 flex h-16 items-center gap-5 border-b border-line/80 bg-canvas/90 px-3 backdrop-blur-xl sm:gap-8 sm:px-7">
      <a className="flex shrink-0 items-center gap-2.5 whitespace-nowrap text-foreground no-underline" href="/" aria-label="OrderBook home">
        <span className="flex h-[29px] w-[29px] items-center justify-center gap-[3px] rounded-lg border border-mint/25 bg-mint/10" aria-hidden="true">
          <i className="h-2 w-[3px] rounded-full bg-mint/60" />
          <i className="h-3.5 w-[3px] rounded-full bg-mint" />
          <i className="h-2.5 w-[3px] rounded-full bg-mint/80" />
        </span>
        <span className="font-display text-sm font-extrabold tracking-tight">Northstar<span className="ml-1 text-[#93a2a3] font-medium">Markets</span></span>
      </a>
      <nav className="flex h-full items-stretch gap-4 sm:gap-7" aria-label="Main navigation">
        <span className="relative flex items-center text-[10px] font-medium text-foreground after:absolute after:inset-x-0 after:-bottom-px after:h-0.5 after:bg-mint sm:text-xs">Markets</span>
        <span className="flex items-center text-[10px] font-medium text-muted sm:text-xs">Trading</span>
        <span className="flex items-center text-[10px] font-medium text-muted sm:text-xs">Activity</span>
      </nav>
      <div className="ml-auto flex items-center gap-2 text-[0px] text-[#9aa8a9] sm:text-[11px]">
        <span className={`inline-block h-2 w-2 rounded-full ${isConnected ? 'bg-mint shadow-[0_0_10px_rgba(101,217,180,.48)]' : 'bg-[#8d9999]'}`} />
        <span>{isConnected ? 'Live connection' : 'Connecting'}</span>
      </div>
    </header>
  );
}
