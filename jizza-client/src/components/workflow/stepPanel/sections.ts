import { AlertTriangle, Clock, Crosshair, GitBranch, ListChecks, LogIn, LogOut, MoreHorizontal, type LucideIcon } from 'lucide-react'

/**
 * The sections every step's settings panel is made of, in the order they always appear. A step
 * shows only the sections it has something for; the order never changes, so a person who learnt
 * one step's panel knows where to look in every other.
 */
export type SectionId = 'do' | 'target' | 'inputs' | 'out' | 'timing' | 'fail' | 'paths' | 'more'

export const SECTION_ORDER: SectionId[] = ['do', 'target', 'inputs', 'out', 'timing', 'fail', 'paths', 'more']

export interface SectionMeta {
  title: string
  /** The small line under the title that says what the section is for. */
  kicker: string
  icon: LucideIcon
  /** Folded until opened: details the person rarely changes. Their summary shows while folded. */
  folds: boolean
  /** Tailwind classes, written out in full so the build keeps them. */
  card: string
  head: string
  tile: string
  kickerText: string
}

export const SECTIONS: Record<SectionId, SectionMeta> = {
  do: {
    title: 'What to do', kicker: 'The essentials', icon: ListChecks, folds: false,
    card: 'border-violet-200 dark:border-violet-500/25', head: 'bg-violet-50 dark:bg-violet-500/10',
    tile: 'bg-violet-600 text-white', kickerText: 'text-violet-700 dark:text-violet-300',
  },
  target: {
    title: 'Target', kicker: 'Where on the page', icon: Crosshair, folds: false,
    card: 'border-blue-200 dark:border-blue-500/25', head: 'bg-blue-50 dark:bg-blue-500/10',
    tile: 'bg-blue-600 text-white', kickerText: 'text-blue-700 dark:text-blue-300',
  },
  inputs: {
    title: 'Inputs', kicker: 'Values it uses, typed or from earlier steps', icon: LogIn, folds: false,
    card: 'border-cyan-200 dark:border-cyan-500/25', head: 'bg-cyan-50 dark:bg-cyan-500/10',
    tile: 'bg-cyan-700 text-white', kickerText: 'text-cyan-800 dark:text-cyan-300',
  },
  out: {
    title: 'Gives back', kicker: 'Goes out to later steps', icon: LogOut, folds: true,
    card: 'border-green-200 dark:border-green-500/25', head: 'bg-green-50 dark:bg-green-500/10',
    tile: 'bg-green-700 text-white', kickerText: 'text-green-800 dark:text-green-300',
  },
  timing: {
    title: 'Timing & reliability', kicker: 'Time limits and tries', icon: Clock, folds: true,
    card: 'border-amber-200 dark:border-amber-500/25', head: 'bg-amber-50 dark:bg-amber-500/10',
    tile: 'bg-amber-600 text-white', kickerText: 'text-amber-800 dark:text-amber-300',
  },
  fail: {
    title: 'If it fails', kicker: 'When something goes wrong', icon: AlertTriangle, folds: true,
    card: 'border-orange-200 dark:border-orange-500/25', head: 'bg-orange-50 dark:bg-orange-500/10',
    tile: 'bg-orange-600 text-white', kickerText: 'text-orange-800 dark:text-orange-300',
  },
  paths: {
    title: 'Paths out', kicker: 'Where the run goes next', icon: GitBranch, folds: false,
    card: 'border-pink-200 dark:border-pink-500/25', head: 'bg-pink-50 dark:bg-pink-500/10',
    tile: 'bg-pink-600 text-white', kickerText: 'text-pink-800 dark:text-pink-300',
  },
  more: {
    title: 'More', kicker: 'Notes, going back, step ID', icon: MoreHorizontal, folds: true,
    card: 'border-gray-200 dark:border-gray-700', head: 'bg-gray-50 dark:bg-gray-800/60',
    tile: 'bg-gray-500 text-white', kickerText: 'text-gray-500 dark:text-gray-400',
  },
}
