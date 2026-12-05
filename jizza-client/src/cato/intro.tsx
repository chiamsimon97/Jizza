import { BriefcaseBusiness, FolderOpen, Rocket, Search, Sparkles, UserRound } from 'lucide-react'
import { catoApi } from '@/api/cato'
import type { IntroSlide } from '@/components/intro/AreaIntro'
import type { CatoHome } from '@/api/cato'
import { TextField } from '@/portfolio/components/Fields'

/** Whether the Work record has nothing in it yet, so the intro opens by itself. */
export function workIsEmpty(home: CatoHome): boolean {
  const p = home.profile as Record<string, unknown>
  return Object.values(home.counts).every(n => n === 0) && !p.headline && !p.summary && !home.setup.hidden
}

/** Cato's first-run slides: one per part of the Work page, with the current job on the first. */
export function workIntroSlides(agentName: string): IntroSlide[] {
  return [
    {
      key: 'welcome', icon: BriefcaseBusiness, title: 'Your work record',
      text: `${agentName} keeps your career in one place, so CVs, appraisals and job searches start from it. Here is a quick look at what it can hold.`,
    },
    {
      key: 'profile', icon: UserRound, title: 'Profile and experience',
      text: 'Your headline, the jobs you have held with their pay, and your education.',
      parts: ['Profile', 'Experience', 'Education'],
      form: {
        initial: { title: '', employer: '' },
        render: (v, set) => (
          <div className="grid gap-3 sm:grid-cols-2">
            <TextField label="Current job title" value={v.title} maxLength={160} placeholder="Senior Engineer" onChange={x => set('title', x)} />
            <TextField label="Employer" value={v.employer} maxLength={160} placeholder="Zoho" onChange={x => set('employer', x)} />
          </div>
        ),
        save: v => (v.title.trim() && v.employer.trim()
          ? catoApi.create('positions', { title: v.title.trim(), employer: v.employer.trim() })
          : null),
      },
    },
    {
      key: 'skills', icon: Sparkles, title: 'Skills and certifications',
      text: 'What you are good at, pinned top skills, and certificates with a nudge before they run out.',
      parts: ['Skills', 'Certifications'],
    },
    {
      key: 'growth', icon: Rocket, title: 'Wins and growth',
      text: 'Projects and wins as they happen, goals and courses, and feedback, gathered into an appraisal pack.',
      parts: ['Projects and wins', 'Goals and learning', 'Reviews and feedback', 'Appraisal pack'],
    },
    {
      key: 'search', icon: Search, title: 'Job search and people',
      text: 'Applications and their next step, CVs made for each role, and the people and meetings around your work.',
      parts: ['Job search', 'CVs', 'People', 'Meetings'],
    },
    {
      key: 'files', icon: FolderOpen, title: 'Documents and import',
      text: 'Offer letters and payslips kept safe, and a CV or profile export to fill the record in one go.',
      parts: ['Documents', 'Import and export', 'Settings'],
    },
    {
      key: 'ready', icon: Sparkles, title: 'Ready when you are',
      text: `Add things as they come, or just tell ${agentName} in chat, such as “I work at Zoho as a Senior Engineer since 2022.” You can open this tour again from “What’s here”.`,
    },
  ]
}
