/**
 * Krikbuzz Live mark: a slanted "KB" broadcast badge with speed lines, then the wordmark and a LIVE tag.
 * Colours come from the theme (coral at Night, oxblood by Day), so the brand stays the same in both.
 */
export function LogoMark({ className = 'h-7 w-auto' }) {
  return (
    <svg viewBox="0 0 56 34" className={className} aria-hidden="true">
      <path d="M2 26h10M5 19h9M8 12h8" stroke="var(--kb-accent)" strokeWidth="2.6" strokeLinecap="round" />
      <path d="M22 2h33l-8 30H14z" fill="var(--kb-accent)" />
      <text x="34" y="25" textAnchor="middle" fontFamily="'Barlow Condensed', sans-serif" fontWeight="800"
        fontStyle="italic" fontSize="20" fill="var(--kb-on-accent)">KB</text>
    </svg>
  )
}

export default function Logo({ compact = false }) {
  return (
    <span className="inline-flex items-center gap-2 whitespace-nowrap" aria-label="Krikbuzz Live">
      <LogoMark className={compact ? 'h-6 w-auto' : 'h-7 w-auto'} />
      <span className="flex items-center gap-1.5 font-['Barlow_Condensed'] text-2xl font-extrabold italic leading-none tracking-wide text-ink" aria-hidden="true">
        KRIKBUZZ
        <span className="inline-block -skew-x-12 bg-accent px-1.5 py-0.5 text-xs text-on-accent">LIVE</span>
      </span>
    </span>
  )
}
