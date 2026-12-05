import { useState, type ReactNode } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, ArrowRight, Check, X, type LucideIcon } from 'lucide-react'
import { introsApi, type IntroArea, type IntroMark } from '@/api/intros'
import { Button } from '@/components/ui/Button'

export type IntroValues = Record<string, string>

/** A few optional fields on a slide, saved with Next. Nothing is required. */
export interface IntroForm {
  initial: IntroValues
  render: (values: IntroValues, set: (name: string, value: string) => void) => ReactNode
  /** Saves what was typed; returns null when every field is blank, so nothing is sent. */
  save: (values: IntroValues) => Promise<unknown> | null
}

export interface IntroSlide {
  key: string
  icon: LucideIcon
  title: string
  /** One or two short lines on what this part keeps. */
  text: string
  /** The parts under it, as names only. */
  parts?: string[]
  form?: IntroForm
}

export const introKeys = { marks: ['intros'] as const }

/**
 * Whether the person has finished or skipped an area's intro. While the marks are loading, or if
 * they cannot be read, `ready` stays false and the intro does not open by itself.
 */
export function useAreaIntro(area: IntroArea) {
  const qc = useQueryClient()
  const marks = useQuery({ queryKey: introKeys.marks, queryFn: introsApi.marks, staleTime: 5 * 60_000, retry: false })
  const save = useMutation({
    mutationFn: (status: IntroMark) => introsApi.mark(area, status),
    // Closes at once; the server's answer then replaces the guess.
    onMutate: status => qc.setQueryData(introKeys.marks, (old: Partial<Record<IntroArea, IntroMark>> | undefined) => ({ ...old, [area]: status })),
    onSuccess: data => qc.setQueryData(introKeys.marks, data),
  })
  return { ready: marks.isSuccess, mark: marks.data?.[area] ?? null, finish: (status: IntroMark) => save.mutate(status) }
}

/**
 * When an area's intro shows: by itself while the area is empty and the person has neither
 * finished nor skipped it, or when they open it again with "What's here".
 */
export function useIntroTour(area: IntroArea, empty: boolean) {
  const intro = useAreaIntro(area)
  const [opened, setOpened] = useState(false)
  return {
    show: opened || (intro.ready && !intro.mark && empty),
    reopen: () => setOpened(true),
    finish: (status: IntroMark) => {
      setOpened(false)
      // Closing a tour opened again keeps an earlier "done".
      if (!(status === 'skipped' && intro.mark)) intro.finish(status)
    },
  }
}

/**
 * First-run slides for an agent area: one slide per part of the area, each with a line or two and
 * a few optional fields. Next (saving any fields), Skip for now, and Done on the last slide.
 */
export function AreaIntro({ area, agentName, heading, slides, onFinish }: {
  area: IntroArea
  agentName: string
  /** What the area is called, such as "Health". */
  heading: string
  slides: IntroSlide[]
  onFinish: (status: IntroMark) => void
}) {
  const [index, setIndex] = useState(0)
  const [values, setValues] = useState<Record<string, IntroValues>>({})
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const slide = slides[index]
  const last = index === slides.length - 1
  const current = values[slide.key] ?? slide.form?.initial ?? {}
  const accent = `rgb(var(--agent-${area}))`
  const Icon = slide.icon

  const move = (to: number) => { setError(null); setIndex(to) }
  const advance = () => (last ? onFinish('done') : move(index + 1))
  const next = async () => {
    const pending = slide.form?.save(current)
    if (!pending) return advance()
    setSaving(true)
    try {
      await pending
      advance()
    } catch {
      setError('Could not save that. Try again, or skip it for now.')
    } finally {
      setSaving(false)
    }
  }

  return (
    <section aria-label={`${heading}: what's here`} aria-roledescription="carousel"
      className="relative mx-auto flex w-full max-w-xl flex-col gap-5 overflow-hidden rounded-3xl border border-gray-200 bg-white p-6 shadow-sm motion-safe:animate-fade-in-up dark:border-gray-800 dark:bg-gray-900 sm:p-8">
      <div aria-hidden className="pointer-events-none absolute -right-16 -top-16 h-48 w-48 rounded-full opacity-15 blur-3xl" style={{ background: accent }} />
      <div className="flex items-center gap-2">
        <span className="text-xs font-medium uppercase tracking-wide" style={{ color: accent }}>{heading} with {agentName}</span>
        <span className="ml-auto text-xs text-gray-500 dark:text-gray-400">{index + 1} of {slides.length}</span>
        <button type="button" onClick={() => onFinish('skipped')} aria-label="Close the intro"
          className="rounded p-1 text-gray-400 hover:bg-gray-100 hover:text-gray-700 dark:hover:bg-gray-800 dark:hover:text-gray-200">
          <X className="h-4 w-4" aria-hidden />
        </button>
      </div>

      <div key={slide.key} role="group" aria-roledescription="slide" aria-label={`${index + 1} of ${slides.length}: ${slide.title}`}
        className="flex flex-col gap-3 motion-safe:animate-fade-in">
        <span className="flex h-12 w-12 items-center justify-center rounded-2xl text-white shadow-sm" style={{ background: accent }} aria-hidden>
          <Icon className="h-6 w-6" />
        </span>
        <h2 className="text-xl font-semibold text-gray-900 dark:text-gray-100">{slide.title}</h2>
        <p className="text-sm text-gray-600 dark:text-gray-300">{slide.text}</p>
        {slide.parts && slide.parts.length > 0 && (
          <ul className="flex flex-wrap gap-1.5" aria-label="Parts">
            {slide.parts.map(p => (
              <li key={p} className="rounded-full bg-gray-100 px-2.5 py-0.5 text-xs text-gray-700 dark:bg-gray-800 dark:text-gray-200">{p}</li>
            ))}
          </ul>
        )}
        {slide.form && (
          <form className="flex flex-col gap-3 rounded-2xl bg-gray-50 p-3 dark:bg-gray-800/60" onSubmit={e => { e.preventDefault(); void next() }}>
            {slide.form.render(current, (name, value) => setValues(v => ({ ...v, [slide.key]: { ...current, [name]: value } })))}
            <p className="text-xs text-gray-500 dark:text-gray-400">Optional. You can add or change this later.</p>
          </form>
        )}
        {error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{error}</p>}
      </div>

      <div className="flex items-center justify-center gap-1.5" aria-hidden>
        {slides.map((s, i) => (
          <span key={s.key} className={`h-1.5 rounded-full transition-all ${i === index ? 'w-5' : 'w-1.5 bg-gray-300 dark:bg-gray-700'}`}
            style={i === index ? { background: accent } : undefined} />
        ))}
      </div>

      <div className="flex flex-wrap items-center gap-2">
        {index > 0 && (
          <Button variant="ghost" size="sm" onClick={() => move(index - 1)}><ArrowLeft className="h-4 w-4" aria-hidden />Back</Button>
        )}
        <span className="ml-auto flex items-center gap-2">
          {!last && <Button variant="ghost" size="sm" onClick={() => move(index + 1)} disabled={saving}>Skip for now</Button>}
          <Button size="sm" onClick={() => void next()} loading={saving}>
            {last ? <><Check className="h-4 w-4" aria-hidden />Done</> : <>Next<ArrowRight className="h-4 w-4" aria-hidden /></>}
          </Button>
        </span>
      </div>
    </section>
  )
}

/** The small button that opens an area's intro again. */
export function IntroButton({ onClick, icon: Icon }: { onClick: () => void; icon: LucideIcon }) {
  return (
    <button type="button" onClick={onClick}
      className="inline-flex items-center gap-1 rounded-lg px-2 py-1 text-xs text-gray-600 hover:bg-gray-100 dark:text-gray-300 dark:hover:bg-gray-800">
      <Icon className="h-3.5 w-3.5" aria-hidden /> What’s here
    </button>
  )
}
