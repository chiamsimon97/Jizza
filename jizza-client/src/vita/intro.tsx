import { Activity, HeartPulse, IdCard, NotebookPen, Sparkles, Stethoscope, Users } from 'lucide-react'
import { vitaApi } from '@/api/vita'
import type { IntroSlide } from '@/components/intro/AreaIntro'
import { SelectField, TextField } from '@/portfolio/components/Fields'
import type { BloodGroup, HomeView } from '@/types/vita'
import { BLOOD_GROUPS } from './labels'

/** Vita's first-run slides: one per part of the Health tab, with blood group and height on the first. */
export function vitaIntroSlides(agentName: string, personId: string): IntroSlide[] {
  return [
    {
      key: 'welcome', icon: HeartPulse, title: 'Your health record, in one place',
      text: `${agentName} keeps the health record for you and the people you look after, and reminds you when something is due. Here is a quick look at what it can hold.`,
    },
    {
      key: 'profile', icon: IdCard, title: 'Profile and emergency card',
      text: 'The basics a hospital needs in the first minutes: blood group, allergies and who to call.',
      parts: ['Profile', 'Allergies', 'Emergency card'],
      form: {
        initial: { bloodGroup: '', heightCm: '' },
        render: (v, set) => (
          <div className="grid gap-3 sm:grid-cols-2">
            <SelectField label="Blood group" value={v.bloodGroup} onChange={x => set('bloodGroup', x)}
              options={[{ value: '', label: 'Choose…' }, ...(Object.keys(BLOOD_GROUPS) as BloodGroup[]).map(k => ({ value: k, label: BLOOD_GROUPS[k] }))]} />
            <TextField label="Height (cm)" type="number" value={v.heightCm} maxLength={3} placeholder="165" onChange={x => set('heightCm', x)} />
          </div>
        ),
        save: v => {
          const body: { bloodGroup?: BloodGroup; heightCm?: number } = {}
          if (v.bloodGroup) body.bloodGroup = v.bloodGroup as BloodGroup
          const h = Number(v.heightCm)
          if (v.heightCm.trim() && Number.isFinite(h)) body.heightCm = h
          return Object.keys(body).length ? vitaApi.saveProfile(personId, body) : null
        },
      },
    },
    {
      key: 'conditions', icon: HeartPulse, title: 'Conditions and medicines',
      text: 'Each long-term condition gets its own page. Medicines carry their times and stock, with reminders on your phone.',
      parts: ['Conditions', 'Medicines'],
    },
    {
      key: 'readings', icon: Activity, title: 'Readings',
      text: 'Blood pressure, sugar, weight and pulse, charted against your targets. Steps and sleep can come from a phone or watch.',
      parts: ['Vitals', 'Activity and sleep'],
    },
    {
      key: 'doctors', icon: Stethoscope, title: 'Doctors, reports and history',
      text: 'Your doctors and the targets they set, lab reports read for you, and papers kept safe.',
      parts: ['Doctors and visits', 'Lab results', 'Documents', 'Vaccinations', 'Surgeries and stays'],
    },
    {
      key: 'everyday', icon: NotebookPen, title: 'Journal and goals',
      text: 'A quick daily check-in and goals with a weekly plan. A weekly note sums up what changed.',
      parts: ['Journal', 'Goals', 'Weekly note'],
    },
    {
      key: 'family', icon: Users, title: 'Family, insurance and connect',
      text: 'Share parts of a record with your Family, keep health policies and claims, and bring reports in from your mailbox.',
      parts: ['Sharing', 'Insurance', 'Connect'],
    },
    {
      key: 'ready', icon: Sparkles, title: 'Ready when you are',
      text: `Start with Quick start on Home, add things as they come, or just tell ${agentName} in chat. You can open this tour again from “What’s here”.`,
    },
  ]
}

/** Whether one's own record has nothing in it yet, so the intro opens by itself. */
export function vitaIsEmpty(home: HomeView): boolean {
  const qs = home.quickStart
  return (!qs || qs.completed.length + qs.skipped.length === 0) && !home.latest.length && !home.conditions.length
    && !home.slots.length && !home.nextVisit && !home.lastLabReport
}
