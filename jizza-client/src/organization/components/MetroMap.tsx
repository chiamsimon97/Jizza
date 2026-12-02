import { useEffect, useMemo, useRef, useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import { FlaskConical, Lock, Square } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { Button } from '@/components/ui/Button'
import type { DryRunResult } from '@/organization/blueprintTypes'
import {
  CLOCK_GLYPH, CLOCK_WORDS, dotLabel, layoutMap, METRO, SENT_BACK_GLYPH, stationRows, tally, trailOfSteps, type PlacedDot,
} from '@/organization/model/metro'
import type { DotClock, PanelLine } from '@/organization/panelTypes'
import { errorText } from '@/organization/useOrgActions'

const DOT_FILL: Record<DotClock, string> = {
  on_track: 'fill-green-600 dark:fill-green-500',
  due_soon: 'fill-amber-500 dark:fill-amber-400',
  past_due: 'fill-red-600 dark:fill-red-500',
  none: 'fill-gray-500 dark:fill-gray-400',
}
const DOT_SWATCH: Record<DotClock, string> = {
  on_track: 'bg-green-600 dark:bg-green-500', due_soon: 'bg-amber-500 dark:bg-amber-400', past_due: 'bg-red-600 dark:bg-red-500', none: 'bg-gray-500 dark:bg-gray-400',
}
const LINE_STROKE = ['stroke-brand-500', 'stroke-teal-500', 'stroke-violet-500', 'stroke-sky-500', 'stroke-rose-500']
const STATES: DotClock[] = ['on_track', 'due_soon', 'past_due', 'none']
const STEP_MS = 900

/** Icon and words, never colour alone (spec 7.4). */
export function MetroLegend({ lines }: { lines: PanelLine[] }) {
  const t = tally(lines)
  return (
    <ul aria-label="What the dots mean" className="mb-2 flex flex-wrap gap-x-4 gap-y-1 text-xs text-gray-700 dark:text-gray-300">
      {STATES.map(s => (
        <li key={s} className="inline-flex items-center gap-1.5">
          <span aria-hidden="true" className={`inline-flex h-4 w-4 items-center justify-center rounded-full text-[10px] font-bold text-white ${DOT_SWATCH[s]}`}>{CLOCK_GLYPH[s]}</span>
          {CLOCK_WORDS[s]} <span className="font-mono text-gray-500 dark:text-gray-400">{t[s]}</span>
        </li>
      ))}
      <li className="inline-flex items-center gap-1.5">
        <span aria-hidden="true" className="inline-flex h-4 w-4 items-center justify-center rounded-full border-2 border-dashed border-amber-600 text-[10px] font-bold text-amber-700 dark:text-amber-300">{SENT_BACK_GLYPH}</span>
        Sent back <span className="font-mono text-gray-500 dark:text-gray-400">{t.sentBack}</span>
      </li>
    </ul>
  )
}

function DotMark({ d, onFocus, onOpen }: { d: PlacedDot; onFocus: (d: PlacedDot | null) => void; onOpen: (d: PlacedDot) => void }) {
  return (
    <g role="button" tabIndex={0} aria-label={dotLabel(d)} className="cursor-pointer outline-none [&:focus-visible>circle.focus-ring]:stroke-brand-500 [&:focus-visible>circle.focus-ring]:opacity-100"
      onMouseEnter={() => onFocus(d)} onMouseLeave={() => onFocus(null)} onFocus={() => onFocus(d)} onBlur={() => onFocus(null)}
      onClick={() => onOpen(d)} onKeyDown={e => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); onOpen(d) } }}>
      <circle className="focus-ring fill-none stroke-transparent opacity-0" cx={d.cx} cy={d.cy} r={17} strokeWidth={3} />
      {d.sentBack && <circle cx={d.cx} cy={d.cy} r={14} className="fill-none stroke-amber-600 dark:stroke-amber-400" strokeWidth={2} strokeDasharray="3 3" />}
      <circle cx={d.cx} cy={d.cy} r={10} className={`${DOT_FILL[d.clock]} stroke-white dark:stroke-gray-900`} strokeWidth={2} />
      <text x={d.cx} y={d.cy + 4} textAnchor="middle" className="pointer-events-none fill-white text-[12px] font-bold">{d.sentBack ? SENT_BACK_GLYPH : CLOCK_GLYPH[d.clock]}</text>
      {d.confidential && <Lock x={d.cx + 5} y={d.cy - 17} width={10} height={10} aria-hidden="true" className="pointer-events-none text-gray-900 dark:text-gray-100" />}
    </g>
  )
}

/** The pretend job going along one line: which station it is at and what the dry run said about it. */
interface Pretend { blueprintId: string; trail: string[]; at: number; result: DryRunResult }

/**
 * The metro map (spec 7.4): each published blueprint is a line, its stages are stations, and open jobs are dots at
 * their stations, marked by clock and by a ring when sent back. Hover or focus shows the job; Enter opens it. At phone
 * width, and for anyone who prefers it, the same jobs are a list of stations with counts. "Run a pretend job" plays a
 * dry run along a line; it writes nothing and sends nothing.
 */
export function MetroMap({ lines, canDryRun = true, jobPath = id => `/work/jobs/${id}`, onOpenJob }: {
  lines: PanelLine[]
  canDryRun?: boolean
  jobPath?: (jobId: string) => string
  onOpenJob?: (jobId: string) => void
}) {
  const map = useMemo(() => layoutMap(lines), [lines])
  const [pointed, setPointed] = useState<PlacedDot | null>(null)
  const [pretend, setPretend] = useState<Pretend | null>(null)
  const [playing, setPlaying] = useState(false)
  const timer = useRef<number>()
  const run = useMutation({ mutationFn: (blueprintId: string) => organizationApi.dryRun(blueprintId, { version: 'published' }).then(result => ({ blueprintId, result })) })

  useEffect(() => {
    if (!playing || !pretend) return
    timer.current = window.setTimeout(() => {
      if (pretend.at + 1 < pretend.trail.length) setPretend({ ...pretend, at: pretend.at + 1 })
      else setPlaying(false)
    }, STEP_MS)
    return () => window.clearTimeout(timer.current)
  }, [playing, pretend])

  const start = (blueprintId: string) => run.mutate(blueprintId, {
    onSuccess: ({ result }) => {
      const trail = trailOfSteps(result.steps)
      setPretend({ blueprintId, trail, at: 0, result })
      setPlaying(trail.length > 1)
    },
  })
  const stop = () => { setPlaying(false); setPretend(null) }
  const stepNow = pretend ? pretend.result.steps.filter(s => s.nodeId === pretend.trail[pretend.at]).at(-1) : undefined
  const open = (d: { jobId: string }) => onOpenJob?.(d.jobId)

  if (lines.length === 0) return null
  return (
    <div>
      <MetroLegend lines={lines} />
      <div className="hidden overflow-x-auto md:block">
        <svg role="group" aria-label="Metro map of live jobs" viewBox={`0 0 ${map.width} ${map.height}`} width={map.width} height={map.height} preserveAspectRatio="xMinYMin meet" className="block max-w-none">
          {map.lines.map((l, i) => {
            const stroke = LINE_STROKE[i % LINE_STROKE.length]
            const here = pretend?.blueprintId === l.blueprintId ? pretend.trail[pretend.at] : null
            return (
              <g key={l.blueprintId} role="group" aria-label={`${l.name}, ${l.jobs} open ${l.jobs === 1 ? 'job' : 'jobs'}`}>
                <text x={10} y={l.y + 4} className="fill-gray-900 text-[12px] font-semibold dark:fill-gray-100">{l.name.length > 24 ? `${l.name.slice(0, 23)}…` : l.name}</text>
                {l.version !== null && <text x={10} y={l.y + 18} className="fill-gray-500 text-[10px] dark:fill-gray-400">version {l.version}</text>}
                {l.track && <path d={l.track} className={`${stroke} fill-none`} strokeWidth={6} strokeLinecap="round" />}
                {l.links.map(k => <path key={`${k.from}>${k.to}`} d={k.d} className={`${stroke} fill-none`} strokeWidth={6} strokeLinecap="round" strokeLinejoin="round" />)}
                {l.stations.map(s => (
                  <g key={s.id} role="group" aria-label={`${s.label}, ${s.count} ${s.count === 1 ? 'job' : 'jobs'}${s.older ? ', a step of an older version' : ''}`}>
                    <circle cx={s.x} cy={s.y} r={here === s.id ? 11 : 7} className={`${here === s.id ? 'fill-brand-500 stroke-brand-700 dark:stroke-brand-300' : 'fill-white stroke-gray-600 dark:fill-gray-900 dark:stroke-gray-300'}`} strokeWidth={2} />
                    {s.kind === 'gate' && <rect x={s.x - 3} y={s.y - 3} width={6} height={6} className="fill-gray-600 dark:fill-gray-300" transform={`rotate(45 ${s.x} ${s.y})`} aria-hidden="true" />}
                    {s.text.map((t, j) => <text key={j} x={s.x} y={s.y + 24 + j * 12} textAnchor="middle" className="fill-gray-700 text-[11px] dark:fill-gray-300">{t}</text>)}
                    {s.dots.map(d => <DotMark key={d.runId} d={d} onFocus={setPointed} onOpen={open} />)}
                    {s.hidden > 0 && <text x={s.x} y={s.y - 26 - 2 * METRO.DOT_STEP} textAnchor="middle" className="fill-gray-700 text-[11px] font-semibold dark:fill-gray-300">+{s.hidden} more</text>}
                  </g>
                ))}
              </g>
            )
          })}
        </svg>
      </div>

      <div aria-live="polite" className="mt-2 hidden min-h-[2.5rem] rounded-lg bg-gray-50 px-3 py-2 text-sm text-gray-700 dark:bg-gray-800/60 dark:text-gray-300 md:block">
        {pointed ? dotLabel(pointed) : pretend && stepNow
          ? `Pretend job, step ${pretend.at + 1} of ${pretend.trail.length}: ${stepNow.name} → ${stepNow.assignee}. ${stepNow.why ?? ''}`
          : 'Point at a dot, or tab to one, to see the job number, title, holder and time left. Press Enter to open it.'}
      </div>

      {canDryRun && (
        <div className="mt-2 hidden flex-wrap items-center gap-2 md:flex">
          <span className="text-xs text-gray-600 dark:text-gray-400">Run a pretend job along a line (nothing is saved or sent):</span>
          {lines.filter(l => l.version !== null).map(l => (
            <Button key={l.blueprintId} size="sm" variant="secondary" loading={run.isPending && run.variables === l.blueprintId} onClick={() => start(l.blueprintId)}>
              <FlaskConical className="h-4 w-4" />{l.name}
            </Button>
          ))}
          {pretend && <Button size="sm" variant="ghost" onClick={stop}><Square className="h-4 w-4" />Stop</Button>}
          {run.isError && <span role="alert" className="text-xs text-red-600 dark:text-red-400">{errorText(run.error)}</span>}
        </div>
      )}

      <div className="space-y-4 md:hidden" aria-label="Stations by blueprint">
        {lines.map(l => (
          <section key={l.blueprintId} aria-label={l.name}>
            <h3 className="font-semibold text-gray-900 dark:text-gray-100">{l.name}</h3>
            <ul className="mt-1 space-y-1.5">
              {stationRows(l).map(({ station, dots }) => (
                <li key={station.id} className="rounded-lg border border-gray-200 p-2 text-sm dark:border-gray-800">
                  <p className="font-medium text-gray-900 dark:text-gray-100">{station.label} <span className="font-mono text-xs font-normal text-gray-500 dark:text-gray-400">· {dots.length} {dots.length === 1 ? 'job' : 'jobs'}</span></p>
                  {dots.length > 0 && (
                    <ul className="mt-1 space-y-1">
                      {dots.map(d => (
                        <li key={d.runId}>
                          <Link to={jobPath(d.jobId)} className="inline-flex flex-wrap items-center gap-1.5 text-brand-700 hover:underline dark:text-brand-300">
                            <span className={`inline-flex h-4 w-4 items-center justify-center rounded-full text-[10px] font-bold text-white ${DOT_SWATCH[d.clock]}`} aria-hidden="true">{d.sentBack ? SENT_BACK_GLYPH : CLOCK_GLYPH[d.clock]}</span>
                            <span className="font-mono">{d.number}</span>
                            <span className="text-xs text-gray-600 dark:text-gray-400">{d.confidential ? 'Confidential, ' : ''}{d.confidential ? CLOCK_WORDS[d.clock].toLowerCase() : CLOCK_WORDS[d.clock]}{d.sentBack ? ', sent back' : ''}</span>
                          </Link>
                        </li>
                      ))}
                    </ul>
                  )}
                </li>
              ))}
            </ul>
          </section>
        ))}
      </div>
    </div>
  )
}
