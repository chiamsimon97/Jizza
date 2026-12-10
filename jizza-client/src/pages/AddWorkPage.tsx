import { type FormEvent, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import { BriefcaseBusiness, Check } from 'lucide-react'
import { appReachApi, METHOD_LABEL, type ReachApp } from '@/api/appReach'
import { PageHeader } from '@/components/ui/PageHeader'
import { Card } from '@/components/ui/Card'
import { Button } from '@/components/ui/Button'
import { useAssistantStore } from '@/jizza/assistantStore'
import { APP_REACH_KEY } from '@/pages/settings/AppReachPage'

const HOW_OFTEN = ['Not sure', 'Once', 'Every day', 'Every week', 'Every month', 'When something happens'] as const

const EXAMPLES = [
  'Send the weekly sales report to my manager every Monday',
  'Add new leads from my website form to Zoho CRM',
  'Book train tickets when I travel for work',
]

/** The message the Add work page sends; the server adds how Jizza should plan it. */
export function addWorkMessage(work: string, apps: string[], often: string): string {
  const parts = [`Add this work to my agents: ${work.trim()}`]
  if (apps.length) parts.push(`Apps it uses: ${apps.join(', ')}.`)
  if (often && often !== 'Not sure') parts.push(`How often: ${often.toLowerCase()}.`)
  return parts.join('\n')
}

/**
 * Add a kind of work (Organization mode, phase 2): the person says what work they do, which apps it
 * uses and how often, and Jizza plans it in the chat beside the page: which agent does it (one on the
 * team or a new one), a routine of built-in steps, and how it reaches each app. Everything comes back
 * as cards to create or save; nothing is switched on from here.
 */
export function AddWorkPage() {
  const [work, setWork] = useState('')
  const [apps, setApps] = useState<string[]>([])
  const [other, setOther] = useState('')
  const [often, setOften] = useState<string>('Not sure')
  const [sent, setSent] = useState(false)
  const { data } = useQuery({ queryKey: APP_REACH_KEY, queryFn: appReachApi.list })

  const toggle = (name: string) =>
    setApps(a => (a.includes(name) ? a.filter(x => x !== name) : [...a, name]))

  const submit = (e: FormEvent) => {
    e.preventDefault()
    if (!work.trim()) return
    const typed = other.split(',').map(s => s.trim()).filter(Boolean)
    const store = useAssistantStore.getState()
    store.newConversation()
    store.setDockOpen(true)
    void store.send(addWorkMessage(work, [...apps, ...typed], often))
    setSent(true)
  }

  return (
    <div className="page">
      <PageHeader icon={BriefcaseBusiness} title="Add a kind of work"
        description="Tell Jizza about work you do. It picks the agent for it, drafts a routine and checks how it reaches each app. Nothing starts until you say so." />
      <div className="grid max-w-3xl grid-cols-[minmax(0,1fr)] gap-4">
        <Card padding="lg">
          <form onSubmit={submit} className="space-y-4">
            <label className="block">
              <span className="text-sm font-medium text-gray-800 dark:text-gray-200">What is the work?</span>
              <textarea
                className="mt-1 block w-full rounded-md border border-gray-300 bg-white px-3 py-2 text-sm dark:border-gray-600 dark:bg-gray-800"
                rows={3} value={work} onChange={e => setWork(e.target.value)}
                placeholder="For example: send the weekly sales report to my manager every Monday" />
            </label>
            <div className="flex flex-wrap gap-2 text-xs">
              {EXAMPLES.map(x => (
                <button key={x} type="button" onClick={() => setWork(x)}
                  className="rounded-full border border-gray-200 px-2 py-1 text-gray-600 hover:bg-gray-50 dark:border-gray-700 dark:text-gray-400 dark:hover:bg-gray-800">
                  {x}
                </button>
              ))}
            </div>

            <fieldset>
              <legend className="text-sm font-medium text-gray-800 dark:text-gray-200">Which apps does it use?</legend>
              {data && data.apps.length > 0 && (
                <div className="mt-2 flex flex-wrap gap-2">
                  {data.apps.map(a => <AppChip key={a.key} app={a} on={apps.includes(a.name)} onToggle={() => toggle(a.name)} />)}
                </div>
              )}
              <input
                className="mt-2 block w-full rounded-md border border-gray-300 bg-white px-3 py-2 text-sm dark:border-gray-600 dark:bg-gray-800"
                value={other} onChange={e => setOther(e.target.value)} aria-label="Other apps"
                placeholder="Other apps, separated by commas (Tally, IRCTC, …)" />
              <p className="mt-1 text-xs text-gray-500">An app Jizza can't reach yet is fine: it will say how to connect it or record it.</p>
            </fieldset>

            <label className="flex flex-wrap items-center gap-2 text-sm">
              <span className="font-medium text-gray-800 dark:text-gray-200">How often?</span>
              <select value={often} onChange={e => setOften(e.target.value)} aria-label="How often"
                className="rounded-md border border-gray-300 bg-white px-2 py-1 text-sm dark:border-gray-600 dark:bg-gray-800">
                {HOW_OFTEN.map(o => <option key={o} value={o}>{o}</option>)}
              </select>
            </label>

            <div className="flex items-center gap-3">
              <Button type="submit" disabled={!work.trim()}>Plan it with Jizza</Button>
              {sent && <span className="text-sm text-gray-600 dark:text-gray-400">Jizza is planning it in the chat panel.</span>}
            </div>
          </form>
        </Card>

        <Card padding="lg">
          <h2 className="font-semibold text-gray-900 dark:text-gray-100">What happens next</h2>
          <ol className="mt-2 list-decimal space-y-1 pl-5 text-sm text-gray-700 dark:text-gray-300">
            <li>Jizza checks how it reaches each app: an MCP connector first, then an API connector, then an RPA agent replaying a recording.</li>
            <li>It picks the agent that does this work, or offers a new one for you to create.</li>
            <li>If the work repeats, it drafts a routine for you to save and switch on.</li>
          </ol>
          <p className="mt-2 text-xs text-gray-500">
            See every app's ways in at <Link className="text-brand-600 hover:underline" to="/settings/apps">Settings › Ways into apps</Link>.
          </p>
        </Card>
      </div>
    </div>
  )
}

function AppChip({ app, on, onToggle }: { app: ReachApp; on: boolean; onToggle: () => void }) {
  const how = app.chosen ? `via ${METHOD_LABEL[app.chosen]}` : 'not ready'
  return (
    <button type="button" onClick={onToggle} aria-pressed={on}
      className={`inline-flex items-center gap-1 rounded-full border px-2 py-1 text-xs ${on
        ? 'border-brand-500 bg-brand-50 text-brand-700 dark:bg-brand-900/30 dark:text-brand-300'
        : 'border-gray-200 text-gray-700 hover:bg-gray-50 dark:border-gray-700 dark:text-gray-300 dark:hover:bg-gray-800'}`}>
      {on && <Check className="h-3 w-3" aria-hidden />}
      {app.name} <span className="text-gray-400">({how})</span>
    </button>
  )
}
