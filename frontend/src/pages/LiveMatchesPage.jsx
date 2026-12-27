import { useEffect, useMemo, useRef, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { ChevronRight, Search } from 'lucide-react'
import MatchCard from '../components/MatchCard.jsx'
import { AsyncBlock, Button } from '../components/ui.jsx'
import useAsync from '../hooks/useAsync.js'
import useVisibleInterval from '../hooks/useVisibleInterval.js'
import { matchApi } from '../services/api.js'

const REFRESH_INTERVAL_MS = 60_000

const FILTERS = {
  all: { label: 'All', status: undefined, sort: undefined },
  live: { label: 'Live', status: ['LIVE', 'PAUSED', 'INNINGS_BREAK'], sort: 'scheduledStart,desc' },
  upcoming: { label: 'Upcoming', status: ['SCHEDULED'], sort: 'scheduledStart,asc' },
  completed: { label: 'Results', status: ['COMPLETED', 'ABANDONED'], sort: 'scheduledStart,desc' },
}

const FORMATS = [
  { value: '', label: 'All formats' },
  { value: 'T20', label: 'T20 / T20I' },
  { value: 'ODI', label: 'ODI' },
  { value: 'TEST', label: 'Test' },
  { value: 'CUSTOM', label: 'Other' },
]

const CATEGORY_LABELS = {
  INTERNATIONAL: 'International',
  LEAGUES: 'Leagues',
  DOMESTIC: 'Domestic',
  WOMEN: 'Women',
  OTHER: 'Other',
}

const PRIMARY_TABS = ['ALL', 'INTERNATIONAL', 'LEAGUES', 'DOMESTIC', 'WOMEN']
const VALID_CATEGORIES = new Set(Object.keys(CATEGORY_LABELS))

function normalizeCategory(raw) {
  if (!raw) return 'ALL'
  const upper = raw.toUpperCase()
  return VALID_CATEGORIES.has(upper) ? upper : 'ALL'
}

/** Groups matches by series name in order of first appearance. */
function groupBySeries(matches) {
  const map = new Map()
  for (const m of matches) {
    const key = m.tournament?.name?.trim() || 'Other matches'
    if (!map.has(key)) map.set(key, [])
    map.get(key).push(m)
  }
  return [...map.entries()]
}

function AllCategoriesView({ groups, loading, error, reload, onSelectCategory }) {
  const nonEmpty = useMemo(() => (groups ?? []).filter((g) => g.total > 0 && g.matches?.length > 0), [groups])

  return (
    <AsyncBlock
      loading={loading}
      error={error}
      onRetry={reload}
      empty={!nonEmpty.length}
      emptyText="No matches match this filter."
    >
      <div className="space-y-6">
        {nonEmpty.map((g) => (
          <div key={g.category} className="space-y-3">
            <div className="flex items-center justify-between gap-2">
              <h2 className="kb-display text-xl font-bold">{CATEGORY_LABELS[g.category] ?? g.category}</h2>
              <button
                type="button"
                onClick={() => onSelectCategory(g.category)}
                className="inline-flex items-center gap-0.5 text-sm font-semibold text-accent-text hover:underline"
              >
                See all <ChevronRight className="h-4 w-4" aria-hidden="true" />
              </button>
            </div>
            <div className="grid grid-cols-1 gap-3 md:grid-cols-2 lg:grid-cols-3">
              {g.matches.map((m) => <MatchCard key={m.id} match={m} />)}
            </div>
          </div>
        ))}
      </div>
    </AsyncBlock>
  )
}

function CategoryMatchesView({ category, filter, format, source, query, page, setPage }) {
  const f = FILTERS[filter]
  const { data, loading, error, reload, refresh } = useAsync(
    () => matchApi.list({
      category,
      status: f.status,
      format: format || undefined,
      source: source || undefined,
      q: query || undefined,
      page,
      size: 18,
      ...(filter === 'all' ? { liveFirst: true } : { sort: f.sort }),
    }),
    [category, filter, format, source, query, page],
  )

  useVisibleInterval(refresh, REFRESH_INTERVAL_MS)

  const seriesGroups = useMemo(() => groupBySeries(data?.content ?? []), [data])

  return (
    <AsyncBlock
      loading={loading}
      error={error}
      onRetry={reload}
      empty={!data?.content?.length}
      emptyText="No matches match this filter."
    >
      <div className="space-y-6">
        {seriesGroups.map(([seriesName, items]) => (
          <div key={seriesName} className="space-y-3">
            <h2 className="kb-display text-lg font-bold">{seriesName}</h2>
            <div className="grid grid-cols-1 gap-3 md:grid-cols-2 lg:grid-cols-3">
              {items.map((m) => <MatchCard key={m.id} match={m} />)}
            </div>
          </div>
        ))}
      </div>
      {data?.page?.totalPages > 1 && (
        <div className="flex items-center justify-center gap-3 pt-4">
          <Button variant="ghost" disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</Button>
          <span className="text-sm text-muted">Page {page + 1} of {data.page.totalPages}</span>
          <Button variant="ghost" disabled={page + 1 >= data.page.totalPages} onClick={() => setPage(page + 1)}>Next</Button>
        </div>
      )}
    </AsyncBlock>
  )
}

export default function LiveMatchesPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const activeCategory = normalizeCategory(searchParams.get('category'))
  // Filters live in the address, so Back returns to the same list and a filtered list can be shared.
  const filter = Object.hasOwn(FILTERS, searchParams.get('show') ?? '') ? searchParams.get('show') : 'all'
  const format = FORMATS.some((f) => f.value === searchParams.get('format')) ? searchParams.get('format') : ''
  const source = ['CRICKETDATA', 'SIMULATED'].includes(searchParams.get('source')) ? searchParams.get('source') : ''
  const query = searchParams.get('q') ?? ''
  const page = Math.max(0, (Number.parseInt(searchParams.get('page'), 10) || 1) - 1)
  const [search, setSearch] = useState(query)

  // Two quick changes can both run before the router re-renders, so the second builds on the first.
  const latestParams = useRef(searchParams)
  useEffect(() => { latestParams.current = searchParams }, [searchParams])
  const update = (changes, options) => {
    const next = new URLSearchParams(latestParams.current)
    next.delete('page')
    for (const [key, value] of Object.entries(changes)) {
      if (value) next.set(key, value)
      else next.delete(key)
    }
    latestParams.current = next
    setSearchParams(next, options)
  }
  const setPage = (n) => { update({ page: n ? String(n + 1) : '' }); window.scrollTo(0, 0) }
  const activeTabRef = useRef(null)

  const perCategory = activeCategory === 'ALL' ? 6 : 0
  const byCat = useAsync(
    () => matchApi.byCategory({
      status: FILTERS[filter].status,
      format: format || undefined,
      source: source || undefined,
      q: query || undefined,
      perCategory,
    }),
    [filter, format, source, query, perCategory],
  )

  useVisibleInterval(byCat.refresh, REFRESH_INTERVAL_MS)

  const counts = useMemo(() => {
    const map = {}
    let total = 0
    for (const g of byCat.data ?? []) {
      map[g.category] = g.total
      total += g.total
    }
    map.ALL = total
    return map
  }, [byCat.data])

  const tabs = activeCategory === 'OTHER' ? [...PRIMARY_TABS, 'OTHER'] : PRIMARY_TABS

  useEffect(() => {
    activeTabRef.current?.scrollIntoView?.({ inline: 'center', block: 'nearest' })
  }, [activeCategory])

  const selectCategory = (cat) => {
    update({ category: cat === 'ALL' ? '' : cat })
    window.scrollTo(0, 0)
  }

  const onSearchSubmit = (e) => {
    e.preventDefault()
    update({ q: search.trim() }, { replace: true })
  }

  return (
    <section className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="kb-display text-2xl font-bold">Matches</h1>
        <form onSubmit={onSearchSubmit} className="flex w-full gap-2 sm:w-auto">
          <div className="relative flex-1 sm:w-64">
            <Search className="pointer-events-none absolute left-2.5 top-2 h-4 w-4 text-muted" aria-hidden="true" />
            <input
              type="search"
              value={search}
              onChange={(e) => {
                setSearch(e.target.value)
                if (!e.target.value.trim() && query) update({ q: '' }, { replace: true })
              }}
              aria-label="Search matches"
              placeholder="Search team, series, venue…"
              className="w-full rounded-lg bg-raised py-1.5 pl-8 pr-3 text-sm ring-1 ring-line-strong focus:outline-none focus:ring-accent"
            />
          </div>
          <Button type="submit" variant="ghost">Search</Button>
        </form>
      </div>

      <nav
        className="kb-scroll-x -mx-4 flex gap-1 border-b border-line px-4 md:mx-0 md:px-0"
        aria-label="Match categories"
      >
        {tabs.map((cat) => {
          const isActive = activeCategory === cat
          const label = cat === 'ALL' ? 'All' : CATEGORY_LABELS[cat]
          const count = counts[cat]
          return (
            <button
              key={cat}
              ref={isActive ? activeTabRef : null}
              type="button"
              aria-current={isActive ? 'page' : undefined}
              onClick={() => selectCategory(cat)}
              className={`inline-flex items-center gap-2 whitespace-nowrap border-b-2 px-3 py-2.5 text-sm font-semibold ${
                isActive ? 'border-accent text-ink' : 'border-transparent text-muted hover:text-ink'
              }`}
            >
              <span>{label}</span>
              {count != null && (
                <span
                  className={`rounded-full px-1.5 py-0.5 text-xs font-semibold tabular-nums leading-none ${
                    isActive ? 'bg-accent text-on-accent' : 'bg-raised-2 text-muted'
                  }`}
                >
                  {count}
                </span>
              )}
            </button>
          )
        })}
      </nav>

      <div className="flex flex-wrap items-center gap-2">
        {Object.entries(FILTERS).map(([k, f]) => (
          <button key={k} type="button" aria-pressed={filter === k} onClick={() => update({ show: k === 'all' ? '' : k }, { replace: true })}
            className={`rounded-full px-3.5 py-1 text-sm font-medium ${filter === k ? 'bg-accent text-on-accent' : 'bg-raised text-soft hover:bg-raised-2'}`}>
            {f.label}
          </button>
        ))}

        <div className="flex w-full items-center gap-2 sm:ml-auto sm:w-auto [&>select]:min-w-0 [&>select]:flex-1">
          <select aria-label="Format" value={format} onChange={(e) => update({ format: e.target.value }, { replace: true })}
            className="rounded-lg bg-raised px-3 py-1.5 text-sm ring-1 ring-line-strong">
            {FORMATS.map((f) => <option key={f.value} value={f.value}>{f.label}</option>)}
          </select>
          <select aria-label="Data source" value={source} onChange={(e) => update({ source: e.target.value }, { replace: true })}
            className="rounded-lg bg-raised px-3 py-1.5 text-sm ring-1 ring-line-strong">
            <option value="">All sources</option>
            <option value="CRICKETDATA">Real (CricketData)</option>
            <option value="SIMULATED">Simulated</option>
          </select>
        </div>
      </div>

      {activeCategory === 'ALL' ? (
        <AllCategoriesView
          groups={byCat.data}
          loading={byCat.loading}
          error={byCat.error}
          reload={byCat.reload}
          onSelectCategory={selectCategory}
        />
      ) : (
        <CategoryMatchesView
          category={activeCategory}
          filter={filter}
          format={format}
          source={source}
          query={query}
          page={page}
          setPage={setPage}
        />
      )}
    </section>
  )
}
