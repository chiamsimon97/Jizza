import { ArrowLeftRight, Shield, Sparkles, Target, TrendingUp, Users, Wallet } from 'lucide-react'
import { financeApi } from '@/api/finance'
import type { IntroSlide } from '@/components/intro/AreaIntro'
import type { FinProfileView } from '@/types/finance'
import { AmountField, parseAmount } from './components/Fields'

/** Whether the Portfolio has nothing in it yet, so the intro opens by itself. */
export function portfolioIsEmpty(profile: FinProfileView): boolean {
  return profile.setupProgress.quickStart === 'not_started' && profile.setupProgress.peopleManaged === 0
    && Object.keys(profile.settings.setupMarks ?? {}).length === 0
}

/** Kai's first-run slides: one per part of the Portfolio, with take-home pay on the money slide. */
export function portfolioIntroSlides(agentName: string, profile: FinProfileView): IntroSlide[] {
  const self = profile.people.find(p => p.kind === 'self')
  return [
    {
      key: 'welcome', icon: Wallet, title: 'Your money, planned around your goals',
      text: `${agentName} tracks what you earn, owe, hold and need, and flags what to look at next. Here is a quick look at what it can hold.`,
    },
    {
      key: 'money', icon: ArrowLeftRight, title: 'Money in and out',
      text: 'Income and spending sorted into needs, wants and savings, your loans, and what you are worth today.',
      parts: ['Cash flow', 'Loans', 'Net worth'],
      form: self ? {
        initial: { takeHome: '' },
        render: (v, set) => (
          <AmountField label="Monthly take-home pay" value={parseAmount(v.takeHome)} placeholder="85000"
            onChange={x => set('takeHome', x == null ? '' : String(x))} />
        ),
        save: v => {
          const amount = parseAmount(v.takeHome)
          return amount ? financeApi.saveQuickStart('income', { incomes: [{ personId: self.id, takeHomeMonthly: amount }] }) : null
        },
      } : undefined,
    },
    {
      key: 'goals', icon: Target, title: 'Goals and your plan',
      text: 'What you are saving for and by when, and one monthly plan that says where each rupee goes.',
      parts: ['Goals', 'Plan builder', 'Actions'],
    },
    {
      key: 'investments', icon: TrendingUp, title: 'Investments',
      text: 'Funds and shares from your statements, each unit tied to a goal, with the mix checked against your plan.',
      parts: ['Holdings', 'Allocation', 'Asset tree', 'Lists'],
    },
    {
      key: 'protection', icon: Shield, title: 'Cover and tax',
      text: 'Whether your life and health cover is enough, and the tax view for each person.',
      parts: ['Protection', 'Tax'],
    },
    {
      key: 'people', icon: Users, title: 'People and statements',
      text: 'The family whose money you look after, and bank or investment files you bring in.',
      parts: ['People', 'Connect', 'Settings'],
    },
    {
      key: 'ready', icon: Sparkles, title: 'Ready when you are',
      text: `Quick start asks eight short questions, and the Setup guide takes you step by step. You can open this tour again from “What’s here”.`,
    },
  ]
}
