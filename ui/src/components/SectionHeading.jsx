export default function SectionHeading({ eyebrow, title, action }) {
  return (
    <div className="mb-4 flex min-h-9 items-start justify-between gap-2.5">
      <div>
        {eyebrow && <span className="eyebrow">{eyebrow}</span>}
        <h2 className="mt-1.5 font-display text-sm font-bold tracking-tight text-[#e1e9e7]">{title}</h2>
      </div>
      {action}
    </div>
  );
}
