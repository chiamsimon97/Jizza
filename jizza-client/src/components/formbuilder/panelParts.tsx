import { useId, type ReactNode } from 'react'
import {
  AlertCircle, ChevronDown, ChevronRight, ClipboardList, FileText, List, MessageCircle, Quote, Send, ShieldCheck, Sparkles, X,
  type LucideIcon,
} from 'lucide-react'
import { Attention, useFold } from '@/components/workflow/MoreOptions'
import { SECTIONS as STEP_SECTIONS, type SectionMeta } from '@/components/workflow/stepPanel/sections'
import type { FieldGroup } from './formModel'
import type { Tone } from './summary'

/**
 * The pieces the field and form panels are made of. They use the step panel's own section cards,
 * colours and folding, so a field reads like a workflow step: header and summary, a banner when
 * something needs a decision, a card that says where the answer goes, the sections in a fixed
 * order, and a footer with the status in words.
 */
export type FormSectionId = 'question' | 'answer' | 'rules' | 'out' | 'more' | 'about' | 'after' | 'starts'

const step = (id: keyof typeof STEP_SECTIONS, title: string, kicker: string, icon?: LucideIcon): SectionMeta =>
  ({ ...STEP_SECTIONS[id], title, kicker, icon: icon ?? STEP_SECTIONS[id].icon })

export const FORM_SECTIONS: Record<FormSectionId, SectionMeta> = {
  question: step('do', 'Question', 'What people see', MessageCircle),
  answer: step('target', 'Answer', 'What they can give, or how it is worked out', List),
  rules: step('inputs', 'Rules', 'What counts as a good answer', ShieldCheck),
  out: step('out', 'Gives back', 'How workflows read the answer'),
  more: step('more', 'More', 'Field type, ID, duplicate, remove'),
  about: step('do', 'About this form', 'The title and intro people see', FileText),
  after: { ...step('out', 'After sending', 'The button and the thank-you', Send), folds: false },
  starts: step('paths', 'Starts workflows', 'Where the answers go next'),
}

/** The family colours, written out in full so the build keeps them. */
export const FAMILIES: Record<FieldGroup | 'form' | 'suggested', { label: string; tile: string; soft: string; text: string }> = {
  text: { label: 'Text', tile: 'bg-indigo-600 text-white', soft: 'bg-indigo-50/70 dark:bg-indigo-500/10', text: 'text-indigo-700 dark:text-indigo-300' },
  choice: { label: 'Choices', tile: 'bg-teal-700 text-white', soft: 'bg-teal-50/70 dark:bg-teal-500/10', text: 'text-teal-800 dark:text-teal-300' },
  number: { label: 'Numbers & money', tile: 'bg-amber-700 text-white', soft: 'bg-amber-50/70 dark:bg-amber-500/10', text: 'text-amber-800 dark:text-amber-300' },
  date: { label: 'Dates & times', tile: 'bg-pink-700 text-white', soft: 'bg-pink-50/70 dark:bg-pink-500/10', text: 'text-pink-800 dark:text-pink-300' },
  file: { label: 'Files & signatures', tile: 'bg-violet-600 text-white', soft: 'bg-violet-50/70 dark:bg-violet-500/10', text: 'text-violet-700 dark:text-violet-300' },
  computed: { label: 'Worked out by Jizza', tile: 'bg-green-700 text-white', soft: 'bg-green-50/70 dark:bg-green-500/10', text: 'text-green-800 dark:text-green-300' },
  layout: { label: 'Layout', tile: 'bg-slate-600 text-white', soft: 'bg-slate-50 dark:bg-slate-500/10', text: 'text-slate-700 dark:text-slate-300' },
  form: { label: 'Form', tile: 'bg-gray-900 text-white dark:bg-gray-100 dark:text-gray-900', soft: 'bg-gray-50 dark:bg-gray-800/60', text: 'text-gray-700 dark:text-gray-300' },
  suggested: { label: 'From a workflow step', tile: 'bg-amber-600 text-white', soft: 'bg-amber-50/70 dark:bg-amber-500/10', text: 'text-amber-800 dark:text-amber-300' },
}

/** The palette's text colour for each group, for its heading and icons. */
export const GROUP_TEXT: Record<FieldGroup, string> = {
  text: 'text-indigo-600 dark:text-indigo-300', choice: 'text-teal-700 dark:text-teal-300', number: 'text-amber-700 dark:text-amber-300',
  date: 'text-pink-700 dark:text-pink-300', file: 'text-violet-600 dark:text-violet-300', computed: 'text-green-700 dark:text-green-300',
  layout: 'text-slate-600 dark:text-slate-300',
}

export function PanelHeader({ family, icon: Icon, typeLabel, title, summary, onClose, closeLabel }: {
  family: keyof typeof FAMILIES; icon: LucideIcon; typeLabel: string; title: string; summary: string
  onClose?: () => void; closeLabel: string
}) {
  const fam = FAMILIES[family]
  return (
    <header className={`flex flex-col gap-2 rounded-xl border border-gray-200 p-3 dark:border-gray-800 ${fam.soft}`}>
      <div className="flex min-w-0 items-start gap-3">
        <span className={`grid h-10 w-10 shrink-0 place-items-center rounded-xl shadow-sm ${fam.tile}`} aria-hidden><Icon className="h-5 w-5" /></span>
        <div className="flex min-w-0 flex-1 flex-col gap-0.5">
          <span className={`truncate text-[11px] font-semibold uppercase tracking-wide ${fam.text}`}>
            {fam.label}{fam.label !== typeLabel && <span className="font-medium normal-case tracking-normal text-gray-500"> · {typeLabel}</span>}
          </span>
          <h2 className="truncate text-base font-semibold text-gray-900 dark:text-gray-100" data-testid="panel-title">{title || 'Untitled'}</h2>
        </div>
        {onClose && (
          <button type="button" onClick={onClose} aria-label={closeLabel}
            className="grid h-7 w-7 shrink-0 place-items-center rounded-md text-gray-500 hover:bg-white/80 dark:hover:bg-gray-800"><X className="h-4 w-4" /></button>
        )}
      </div>
      <div className="flex min-w-0 items-start gap-2">
        <Quote className={`mt-0.5 h-3.5 w-3.5 shrink-0 opacity-70 ${fam.text}`} aria-hidden />
        <p className="min-w-0 flex-1 text-[13px] leading-snug text-gray-800 dark:text-gray-200" data-testid="panel-summary">{summary}</p>
      </div>
    </header>
  )
}

/** A decision or a problem, right under the header. */
export function Banner({ tone, title, children }: { tone: 'warn' | 'bad'; title: string; children: ReactNode }) {
  const Icon = tone === 'bad' ? AlertCircle : Sparkles
  return (
    <div role={tone === 'bad' ? 'alert' : 'status'}
      className={`flex flex-col gap-2 rounded-xl border px-3 py-2.5 text-[13px] ${tone === 'bad'
        ? 'border-red-200 bg-red-50 text-red-900 dark:border-red-500/30 dark:bg-red-500/10 dark:text-red-200'
        : 'border-amber-200 bg-amber-50 text-amber-900 dark:border-amber-500/30 dark:bg-amber-500/10 dark:text-amber-200'}`}>
      <span className="flex items-center gap-2 font-semibold"><Icon className="h-4 w-4 shrink-0" aria-hidden />{title}</span>
      {children}
    </div>
  )
}

/** The dark card, like a step's Runs on: where the answer goes, or where the form is shared. */
export function Destination({ kicker, icon: Icon, title, sub, live, action }: {
  kicker: string; icon: LucideIcon; title: string; sub: string; live?: boolean; action?: ReactNode
}) {
  return (
    <section aria-label={kicker} className="flex min-w-0 items-center gap-2.5 rounded-xl bg-slate-800 px-3 py-2.5 text-white dark:bg-slate-950">
      <span className="grid h-7 w-7 shrink-0 place-items-center rounded-lg bg-white/15" aria-hidden><Icon className="h-3.5 w-3.5" /></span>
      <span className="flex min-w-0 flex-1 flex-col">
        <span className="text-[10px] font-semibold uppercase tracking-wider text-slate-300">{kicker}</span>
        <span className="truncate text-[13px] font-semibold" data-testid="destination">{title}</span>
        <span className="flex items-center gap-1.5 truncate text-[11px] text-slate-300">
          <span className={`h-1.5 w-1.5 shrink-0 rounded-full ${live ? 'bg-emerald-400' : 'bg-slate-400'}`} aria-hidden />{sub}
        </span>
      </span>
      {action}
    </section>
  )
}

/** One section card. Folding sections show a one-line summary while folded; content stays mounted. */
export function FoldCard({ id, summary, attention, children }: {
  id: FormSectionId; summary?: string; attention?: boolean; children: ReactNode
}) {
  const meta = FORM_SECTIONS[id]
  const [open, setOpen] = useFold(attention, !meta.folds)
  const bodyId = useId()
  const Icon = meta.icon
  const Chevron = open ? ChevronDown : ChevronRight
  const heading = <>
    <span className={`grid h-7 w-7 shrink-0 place-items-center rounded-lg ${meta.tile}`} aria-hidden><Icon className="h-3.5 w-3.5" /></span>
    <span className="flex min-w-0 flex-1 flex-col text-left">
      <span className="text-[13px] font-semibold text-gray-900 dark:text-gray-100">{meta.title}</span>
      <span className={`truncate text-[11px] ${!open && summary ? 'text-gray-600 dark:text-gray-300' : meta.kickerText}`}>{!open && summary ? summary : meta.kicker}</span>
    </span>
  </>
  return (
    <section aria-label={meta.title} data-section={id} className={`min-w-0 overflow-hidden rounded-xl border bg-white dark:bg-gray-900 ${attention ? 'border-red-300 dark:border-red-500/40' : meta.card}`}>
      {meta.folds
        ? <button type="button" aria-expanded={open} aria-controls={bodyId} onClick={() => setOpen(v => !v)}
            className={`flex w-full min-w-0 items-center gap-2.5 px-3 py-2 ${meta.head}`}>
            {heading}
            {!open && attention && <Attention />}
            <Chevron className="h-4 w-4 shrink-0 text-gray-400" aria-hidden />
          </button>
        : <div className={`flex min-w-0 items-center gap-2.5 px-3 py-2 ${meta.head}`}>{heading}</div>}
      <div id={bodyId} className={open ? 'flex min-w-0 flex-col gap-3 p-3' : 'hidden'}>{children}</div>
    </section>
  )
}

const TONE: Record<Tone, { dot: string; text: string }> = {
  ok: { dot: 'bg-emerald-500', text: 'text-emerald-800 dark:text-emerald-300' },
  warn: { dot: 'bg-amber-500', text: 'text-amber-800 dark:text-amber-300' },
  bad: { dot: 'bg-red-500', text: 'text-red-700 dark:text-red-300' },
}

export function StatusText({ text, tone }: { text: string; tone: Tone }) {
  return (
    <span className={`inline-flex min-w-0 items-center gap-1.5 text-xs font-medium ${TONE[tone].text}`} data-testid="panel-status">
      <span className={`h-2 w-2 shrink-0 rounded-full ${TONE[tone].dot}`} aria-hidden /><span className="truncate">{text}</span>
    </span>
  )
}

export function PanelFooter({ status, children }: { status: { text: string; tone: Tone }; children?: ReactNode }) {
  return (
    <footer className="flex flex-wrap items-center gap-2 border-t border-gray-200 pt-3 dark:border-gray-800">
      <span className="min-w-0 flex-1"><StatusText {...status} /></span>
      {children}
    </footer>
  )
}

/** A labelled box in a section. */
export function Row({ label, hint, children }: { label: string; hint?: ReactNode; children: ReactNode }) {
  return (
    <label className="flex flex-col gap-1">
      <span className="text-xs font-medium text-gray-700 dark:text-gray-300">{label}</span>
      {children}
      {hint && <span className="text-[11px] text-gray-500">{hint}</span>}
    </label>
  )
}

/** A label and a read-only value, for Gives back and More. */
export function Fact({ label, children, mono }: { label: string; children: ReactNode; mono?: boolean }) {
  return (
    <div className="flex items-baseline gap-2 text-xs">
      <span className="w-28 shrink-0 text-gray-500">{label}</span>
      <span className={`min-w-0 break-words text-gray-900 dark:text-gray-100 ${mono ? 'font-mono' : ''}`}>{children}</span>
    </div>
  )
}

export const FormIcon = ClipboardList
