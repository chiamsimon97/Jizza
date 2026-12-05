import { Award, CalendarDays, Import, FileText, Search, Users, FolderOpen, BriefcaseBusiness, ClipboardCheck, GraduationCap, Home, MessagesSquare, Rocket, Settings, Sparkles, Target, UserRound, type LucideIcon } from 'lucide-react'
import type { CatoPath } from '@/api/cato'

export type WorkViewKey = 'home' | 'profile' | 'experience' | 'education' | 'skills' | 'certifications' | 'projects' | 'goals' | 'reviews' | 'appraisal' | 'jobs' | 'cv' | 'people' | 'meetings' | 'documents' | 'import' | 'settings'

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
  { key: 'projects', label: 'Projects and wins', icon: Rocket, path: 'projects', ask: 'About my projects: ', example: 'Today I cut our build time from 20 to 8 minutes.' },
  { key: 'goals', label: 'Goals and learning', icon: Target, path: 'goals', ask: 'About my career goals: ', example: 'I want to be a staff engineer by December 2027.' },
  { key: 'reviews', label: 'Reviews and feedback', icon: MessagesSquare, path: 'reviews', ask: 'About my reviews: ', example: 'My manager said my design docs are excellent.' },
  { key: 'appraisal', label: 'Appraisal pack', icon: ClipboardCheck, ask: 'For my appraisal: ', example: '' },
  { key: 'jobs', label: 'Job search', icon: Search, path: 'applications', ask: 'About my job search: ', example: 'I applied to Freshworks for SDE-3 through a referral from Arun.' },
  { key: 'cv', label: 'CVs', icon: FileText, path: 'cv-versions', ask: 'Build me a CV for: ', example: '' },
  { key: 'people', label: 'People', icon: Users, path: 'contacts', ask: 'About people I work with: ', example: 'Priya is my manager at Zoho.' },
  { key: 'meetings', label: 'Meetings', icon: CalendarDays, path: 'meetings', ask: 'About my work meetings: ', example: 'In today\'s 1:1 with Priya we decided I move to the platform team.' },
  { key: 'documents', label: 'Documents', icon: FolderOpen, path: 'documents', ask: 'About my work documents: ', example: '' },
  { key: 'import', label: 'Import and export', icon: Import, ask: 'About importing my work record: ', example: '' },
  { key: 'settings', label: 'Settings', icon: Settings, ask: 'About Cato settings: ', example: '' },
]

export function findWorkView(key: string | null): WorkView {
  return WORK_VIEWS.find(v => v.key === key) ?? WORK_VIEWS[0]
}

/** The view that shows a list (pay is on the Profile view). */
export const VIEW_OF_PATH: Record<CatoPath, WorkViewKey> = {
  profile: 'profile', compensation: 'profile', positions: 'experience', education: 'education', skills: 'skills', certifications: 'certifications',
  projects: 'projects', achievements: 'projects', goals: 'goals', 'goal-milestones': 'goals', 'goal-checkins': 'goals', learning: 'goals', reviews: 'reviews',
  contacts: 'people', applications: 'jobs', 'application-events': 'jobs', 'cv-versions': 'cv', documents: 'documents', 'contact-touches': 'people', meetings: 'meetings',
}
