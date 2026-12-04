import { Award, BriefcaseBusiness, GraduationCap, Home, Sparkles, UserRound, type LucideIcon } from 'lucide-react'
import type { CatoPath } from '@/api/cato'

export type WorkViewKey = 'home' | 'profile' | 'experience' | 'education' | 'skills' | 'certifications'

export interface WorkView {
  key: WorkViewKey
  label: string
  icon: LucideIcon
  /** The list the view shows, if it is one. */
  path?: CatoPath
  /** The start of a chat message about this view. */
  ask: string
  /** One example of what to tell Cato, shown when the list is empty. */
  example: string
}

/** The Work page's views (spec 4.2), in menu order. Later phases add theirs here. */
export const WORK_VIEWS: WorkView[] = [
  { key: 'home', label: 'Home', icon: Home, ask: 'About my work: ', example: '' },
  { key: 'profile', label: 'Profile', icon: UserRound, path: 'profile', ask: 'About my profile: ', example: 'My notice period is 60 days and I prefer hybrid work.' },
  { key: 'experience', label: 'Experience', icon: BriefcaseBusiness, path: 'positions', ask: 'About my jobs: ', example: 'I joined Zoho as Senior Software Engineer in December 2024.' },
  { key: 'education', label: 'Education', icon: GraduationCap, path: 'education', ask: 'About my education: ', example: 'I did my B.E. in Computer Science at PSG Tech, 2014 to 2018.' },
  { key: 'skills', label: 'Skills', icon: Sparkles, path: 'skills', ask: 'About my skills: ', example: 'I know Kotlin and React well.' },
  { key: 'certifications', label: 'Certifications', icon: Award, path: 'certifications', ask: 'About my certifications: ', example: 'I passed the AWS Solutions Architect Associate today, valid three years.' },
]

export function findWorkView(key: string | null): WorkView {
  return WORK_VIEWS.find(v => v.key === key) ?? WORK_VIEWS[0]
}

/** The view that shows a list (pay is on the Profile view). */
export const VIEW_OF_PATH: Record<CatoPath, WorkViewKey> = {
  profile: 'profile', compensation: 'profile', positions: 'experience', education: 'education', skills: 'skills', certifications: 'certifications',
}
