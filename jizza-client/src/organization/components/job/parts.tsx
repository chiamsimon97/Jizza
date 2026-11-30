import type { ReactNode } from 'react'
import {
  AlertTriangle, Ban, CheckCircle2, CircleDashed, Clock, Eye, Flag, Hourglass, Lock, PlayCircle, RotateCcw, SkipForward, Users,
  type LucideIcon,
} from 'lucide-react'
import type { Priority, ViewLevel } from '@/organization/jobTypes'
import { clockText, levelLabel, priorityLabel, stageStatus, type StatusIcon } from '@/organization/model/job'

const ICONS: Record<StatusIcon, LucideIcon> = {
  waiting: Hourglass, active: PlayCircle, done: CheckCircle2, back: RotateCcw, skipped: SkipForward, queue: Users, cancelled: Ban,
}

const TONES: Record<StatusIcon, string> = {
  waiting: 'bg-gray-100 text-gray-700 dark:bg-gray-800 dark:text-gray-300',
  queue: 'bg-accent-50 text-accent-800 dark:bg-accent-900/30 dark:text-accent-200',
  active: 'bg-brand-50 text-brand-700 dark:bg-brand-900/30 dark:text-brand-200',
  done: 'bg-green-100 text-green-800 dark:bg-green-900/30 dark:text-green-300',
  back: 'bg-amber-100 text-amber-800 dark:bg-amber-900/30 dark:text-amber-300',
  skipped: 'bg-gray-100 text-gray-500 dark:bg-gray-800 dark:text-gray-400',
  cancelled: 'bg-red-100 text-red-800 dark:bg-red-900/30 dark:text-red-300',
}

const chip = 'inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-xs font-medium'

/** A stage's state as an icon and words together, so it never rests on colour alone. */
export function StatusChip({ status, label }: { status: string; label?: string }) {
  const s = stageStatus(status)
  const Icon = ICONS[s.icon]
  return <span className={`${chip} ${TONES[s.icon]}`}><Icon className="h-3.5 w-3.5" aria-hidden="true" />{label ?? s.label}</span>
}

const PRIORITY_TONE: Record<Priority, string> = {
  low: 'bg-gray-100 text-gray-600 dark:bg-gray-800 dark:text-gray-400',
  normal: 'bg-gray-100 text-gray-700 dark:bg-gray-800 dark:text-gray-300',
  high: 'bg-amber-100 text-amber-800 dark:bg-amber-900/30 dark:text-amber-300',
  urgent: 'bg-red-100 text-red-800 dark:bg-red-900/30 dark:text-red-300',
}

export function PriorityChip({ priority }: { priority: string }) {
  const urgent = priority === 'urgent' || priority === 'high'
  const Icon = urgent ? AlertTriangle : Flag
  return (
    <span className={`${chip} ${PRIORITY_TONE[priority as Priority] ?? PRIORITY_TONE.normal}`}>
      <Icon className="h-3.5 w-3.5" aria-hidden="true" />Priority {priorityLabel(priority).toLowerCase()}
    </span>
  )
}

export function ConfidentialChip() {
  return (
    <span className={`${chip} bg-gray-900 text-white dark:bg-gray-100 dark:text-gray-900`}>
      <Lock className="h-3.5 w-3.5" aria-hidden="true" />Confidential
    </span>
  )
}

export function LevelChip({ level }: { level: ViewLevel }) {
  if (level === 'full') return null
  return <span className={`${chip} bg-gray-100 text-gray-700 dark:bg-gray-800 dark:text-gray-300`}><Eye className="h-3.5 w-3.5" aria-hidden="true" />{levelLabel(level)}</span>
}

/** A stage's clock. Clocks are not built yet, so a stage with no due time says nothing at all unless asked to. */
export function ClockChip({ dueAt, showEmpty }: { dueAt: string | null | undefined; showEmpty?: boolean }) {
  const text = clockText(dueAt)
  if (!text && !showEmpty) return null
  return (
    <span className={`${chip} bg-gray-100 font-mono text-gray-700 dark:bg-gray-800 dark:text-gray-300`}>
      <Clock className="h-3.5 w-3.5" aria-hidden="true" />{text ?? 'No clock'}
    </span>
  )
}

export function Callout({ tone = 'info', icon: Icon = CircleDashed, children, role }: {
  tone?: 'info' | 'warn' | 'bad'
  icon?: LucideIcon
  children: ReactNode
  role?: 'alert' | 'status' | 'note'
}) {
  const t = tone === 'bad'
    ? 'bg-red-50 text-red-800 dark:bg-red-950/40 dark:text-red-300'
    : tone === 'warn'
      ? 'bg-amber-50 text-amber-900 dark:bg-amber-950/30 dark:text-amber-200'
      : 'bg-gray-100 text-gray-700 dark:bg-gray-800 dark:text-gray-300'
  return (
    <div role={role} className={`flex items-start gap-2 rounded-lg px-3 py-2 text-sm ${t}`}>
      <Icon className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
      <div className="min-w-0 flex-1">{children}</div>
    </div>
  )
}

export function SectionCard({ title, hint, children, id }: { title: string; hint?: string; children: ReactNode; id?: string }) {
  return (
    <section id={id} aria-label={title} className="rounded-xl border border-gray-200 bg-white p-4 dark:border-gray-800 dark:bg-gray-900">
      <h2 className="font-semibold text-gray-900 dark:text-gray-100">{title}</h2>
      {hint && <p className="mb-3 text-xs text-gray-500 dark:text-gray-400">{hint}</p>}
      <div className={hint ? '' : 'mt-3'}>{children}</div>
    </section>
  )
}
