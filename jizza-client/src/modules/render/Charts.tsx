import { useMemo, useState } from 'react'
import { compactNumber } from '../logic'

export interface Point { label: string; value: number }

interface ChartProps {
  points: Point[]
  colours: string[]
  format: (n: number) => string
  /** Clicking a bar, a dot or a slice; the page narrows to that label. */
  onPick?: (label: string) => void
  active?: string | null
  height?: number
}

function Tip({ x, y, label, value }: { x: string; y: string; label: string; value: string }) {
  return (
    <div className="pointer-events-none absolute z-10 whitespace-nowrap -translate-x-1/2 -translate-y-full rounded-md bg-gray-900 px-2 py-1 text-xs text-white shadow-lg animate-fade-in"
      style={{ left: x, top: `calc(${y} - 6px)` }}>
      <span className="text-gray-300">{label}</span> <span className="font-semibold">{value}</span>
    </div>
  )
}

/** Upright bars, one per label. */
export function Bars({ points, colours, format, onPick, active, height = 180 }: ChartProps) {
  const [hover, setHover] = useState<number | null>(null)
  const max = Math.max(1, ...points.map(p => p.value))
  const min = Math.min(0, ...points.map(p => p.value))
  const span = max - min || 1
  const W = 100 / Math.max(points.length, 1)
  return (
    <div className="relative" style={{ height }}>
      <div className="absolute inset-x-0 bottom-6 top-0 flex items-end gap-[3%]">
        {points.map((p, i) => {
          const h = (Math.abs(p.value) / span) * 100
          const dim = active != null && active !== p.label
          return (
            <button key={p.label} type="button" aria-label={`${p.label}: ${format(p.value)}`}
              onMouseEnter={() => setHover(i)} onMouseLeave={() => setHover(null)} onFocus={() => setHover(i)} onBlur={() => setHover(null)}
              onClick={() => onPick?.(p.label)}
              className="group relative flex h-full flex-1 items-end focus:outline-none" style={{ maxWidth: `${W}%` }}>
              <span className={`block w-full rounded-t-[min(6px,var(--mb-radius))] transition-all duration-500 ease-out group-hover:brightness-110 group-focus-visible:ring-2 group-focus-visible:ring-offset-1 ${dim ? 'opacity-30' : ''}`}
                style={{ height: `${Math.max(h, 1.5)}%`, background: colours[i % colours.length] }} />
              {hover === i && <Tip x="50%" y={`${100 - Math.max(h, 1.5)}%`} label={p.label} value={format(p.value)} />}
            </button>
          )
        })}
      </div>
      <div className="absolute inset-x-0 bottom-0 flex gap-[3%] text-[10px] text-gray-500 dark:text-gray-400">
        {points.map(p => <span key={p.label} className="flex-1 truncate text-center" title={p.label}>{p.label}</span>)}
      </div>
    </div>
  )
}

/** Sideways bars: long labels stay readable. */
export function SideBars({ points, colours, format, onPick, active }: ChartProps) {
  const max = Math.max(1, ...points.map(p => Math.abs(p.value)))
  return (
    <ul className="space-y-2">
      {points.map((p, i) => (
        <li key={p.label}>
          <button type="button" onClick={() => onPick?.(p.label)}
            className={`group block w-full text-left transition-opacity ${active != null && active !== p.label ? 'opacity-40' : ''}`}>
            <div className="mb-0.5 flex justify-between text-xs">
              <span className="truncate text-gray-700 dark:text-gray-300">{p.label}</span>
              <span className="font-medium tabular-nums text-gray-900 dark:text-gray-100">{format(p.value)}</span>
            </div>
            <div className="h-2.5 overflow-hidden rounded-full bg-gray-100 dark:bg-gray-800">
              <div className="h-full rounded-full transition-all duration-700 ease-out group-hover:brightness-110"
                style={{ width: `${(Math.abs(p.value) / max) * 100}%`, background: colours[i % colours.length] }} />
            </div>
          </button>
        </li>
      ))}
    </ul>
  )
}

/** A level across labels, as a line or a filled area; hover shows each point. */
export function Line({ points, colours, format, onPick, height = 180, area }: ChartProps & { area?: boolean }) {
  const [hover, setHover] = useState<number | null>(null)
  const W = 320, H = height, PAD = { l: 36, r: 8, t: 10, b: 20 }
  const { xs, ys, ticks } = useMemo(() => {
    const vals = points.map(p => p.value)
    const max = Math.max(...vals, 0), min = Math.min(...vals, 0)
    const span = max - min || 1
    const x = (i: number) => PAD.l + (points.length <= 1 ? (W - PAD.l - PAD.r) / 2 : (i / (points.length - 1)) * (W - PAD.l - PAD.r))
    const y = (v: number) => PAD.t + (1 - (v - min) / span) * (H - PAD.t - PAD.b)
    return { xs: points.map((_, i) => x(i)), ys: points.map(p => y(p.value)), ticks: [min, min + span / 2, max].map(v => ({ v, y: y(v) })) }
  }, [points, H, PAD.l, PAD.r, PAD.t, PAD.b])
  const colour = colours[0]
  const d = xs.map((x, i) => `${i ? 'L' : 'M'}${x.toFixed(1)},${ys[i].toFixed(1)}`).join(' ')
  const fill = xs.length ? `${d} L${xs[xs.length - 1]},${H - PAD.b} L${xs[0]},${H - PAD.b} Z` : ''
  return (
    <div className="relative">
      <svg viewBox={`0 0 ${W} ${H}`} className="w-full overflow-visible" role="img" aria-label="Line chart"
        onMouseLeave={() => setHover(null)}
        onMouseMove={e => {
          const r = (e.currentTarget as SVGSVGElement).getBoundingClientRect()
          const px = ((e.clientX - r.left) / r.width) * W
          let best = 0
          xs.forEach((x, i) => { if (Math.abs(x - px) < Math.abs(xs[best] - px)) best = i })
          setHover(xs.length ? best : null)
        }}
        onClick={() => hover != null && onPick?.(points[hover].label)}>
        {ticks.map(t => (
          <g key={t.y}>
            <line x1={PAD.l} x2={W - PAD.r} y1={t.y} y2={t.y} className="stroke-gray-200 dark:stroke-gray-800" strokeDasharray="2 3" />
            <text x={PAD.l - 4} y={t.y + 3} textAnchor="end" className="fill-gray-400 text-[9px]">{compactNumber(t.v)}</text>
          </g>
        ))}
        {area && <path d={fill} fill={colour} opacity={0.15} />}
        <path d={d} fill="none" stroke={colour} strokeWidth={2} strokeLinejoin="round" strokeLinecap="round"
          className="[stroke-dasharray:1200] [stroke-dashoffset:1200] animate-[draw_1s_ease-out_forwards]" />
        {xs.map((x, i) => (
          <circle key={i} cx={x} cy={ys[i]} r={hover === i ? 4.5 : 2.5} fill={colour}
            className="transition-all" stroke="white" strokeWidth={hover === i ? 2 : 0} />
        ))}
        {hover != null && <line x1={xs[hover]} x2={xs[hover]} y1={PAD.t} y2={H - PAD.b} stroke={colour} opacity={0.3} />}
        {points.map((p, i) => (points.length <= 8 || i % Math.ceil(points.length / 8) === 0) && (
          <text key={p.label} x={xs[i]} y={H - 4} textAnchor="middle" className="fill-gray-500 text-[9px]">{p.label.slice(0, 10)}</text>
        ))}
      </svg>
      {hover != null && points[hover] && (
        <Tip x={`${(xs[hover] / W) * 100}%`} y={`${(ys[hover] / H) * 100}%`} label={points[hover].label} value={format(points[hover].value)} />
      )}
      <style>{'@keyframes draw{to{stroke-dashoffset:0}}'}</style>
    </div>
  )
}

/** Parts of a whole; hovering a slice or its legend lifts it. */
export function Donut({ points, colours, format, onPick, active }: ChartProps) {
  const [hover, setHover] = useState<number | null>(null)
  const parts = points.filter(p => p.value > 0)
  const total = parts.reduce((a, p) => a + p.value, 0) || 1
  const R = 42, C = 2 * Math.PI * R
  let offset = 0
  const shown = hover != null ? parts[hover] : null
  return (
    <div className="flex flex-wrap items-center gap-4">
      <div className="relative h-36 w-36 shrink-0">
        <svg viewBox="0 0 100 100" className="h-full w-full -rotate-90">
          <circle cx={50} cy={50} r={R} fill="none" className="stroke-gray-100 dark:stroke-gray-800" strokeWidth={12} />
          {parts.map((p, i) => {
            const len = (p.value / total) * C
            const el = (
              <circle key={p.label} cx={50} cy={50} r={R} fill="none" stroke={colours[i % colours.length]}
                strokeWidth={hover === i ? 16 : 12} strokeDasharray={`${len} ${C - len}`} strokeDashoffset={-offset}
                className={`cursor-pointer transition-all duration-300 ${active != null && active !== p.label ? 'opacity-30' : ''}`}
                onMouseEnter={() => setHover(i)} onMouseLeave={() => setHover(null)} onClick={() => onPick?.(p.label)} />
            )
            offset += len
            return el
          })}
        </svg>
        <div className="pointer-events-none absolute inset-0 grid place-items-center text-center">
          <div>
            <p className="text-lg font-semibold tabular-nums text-gray-900 dark:text-gray-100">{format(shown ? shown.value : total)}</p>
            <p className="max-w-[6rem] truncate text-[10px] text-gray-500">{shown ? `${shown.label} · ${Math.round((shown.value / total) * 100)}%` : 'Total'}</p>
          </div>
        </div>
      </div>
      <ul className="min-w-[8rem] flex-1 space-y-1 text-xs">
        {parts.slice(0, 8).map((p, i) => (
          <li key={p.label}>
            <button type="button" onMouseEnter={() => setHover(i)} onMouseLeave={() => setHover(null)} onClick={() => onPick?.(p.label)}
              className={`flex w-full items-center gap-2 rounded px-1 py-0.5 text-left hover:bg-gray-50 dark:hover:bg-gray-800 ${active === p.label ? 'font-semibold' : ''}`}>
              <span className="h-2.5 w-2.5 shrink-0 rounded-sm" style={{ background: colours[i % colours.length] }} />
              <span className="flex-1 truncate text-gray-700 dark:text-gray-300">{p.label}</span>
              <span className="tabular-nums text-gray-500">{Math.round((p.value / total) * 100)}%</span>
            </button>
          </li>
        ))}
      </ul>
    </div>
  )
}
