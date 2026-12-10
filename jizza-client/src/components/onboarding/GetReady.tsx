import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { ArrowRight, Check, Sparkles, X } from 'lucide-react'
import { authApi } from '@/api/auth'
import { aiModelsApi } from '@/api/aiModels'
import { connectorHubApi } from '@/api/connectorHub'
import { useAuthorization } from '@/auth/useAuthorization'
import { Button } from '@/components/ui/Button'

/**
 * "Get Jizza ready": a short first-run checklist. A new account used to land straight in Chat, which
 * may not answer until an AI model is connected, with no hint of what to set up. Every step links to
 * the page that already does it; nothing here changes any setting by itself.
 */
interface Step { key: string; title: string; text: string; to: string; action: string; done?: boolean; optional?: boolean }

export function useGetReadySteps() {
  const { data: snapshot } = useAuthorization()
  const models = useQuery({ queryKey: ['ai-models'], queryFn: aiModelsApi.overview })
  const security = useQuery({ queryKey: ['auth', 'me'], queryFn: authApi.me })
  const apps = useQuery({ queryKey: ['connector-hub'], queryFn: connectorHubApi.list })
  const ownsFamily = !!snapshot?.workspaces.some(w => w.type === 'FAMILY')

  const steps: Step[] = [
    {
      key: 'model', title: 'Choose how Jizza thinks',
      text: models.data && models.data.models.some(m => !m.ownKey)
        ? 'This server already has an AI model, so you can chat now. You can add your own key for OpenAI, Gemini, OpenRouter, Ollama or Anthropic later.'
        : 'Jizza needs an AI model to answer. Connect OpenAI, Gemini, OpenRouter, Ollama or your own Anthropic key.',
      to: '/settings/ai-models', action: 'Choose a model', done: (models.data?.models.length ?? 0) > 0,
    },
    {
      key: 'twostep', title: 'Protect your account',
      text: 'Add a code from your phone to every sign-in. Jizza holds your memory and the keys to your apps, so a password alone is not enough.',
      to: '/settings/security', action: 'Turn on two-step sign-in', done: security.data?.mfaEnabled,
    },
    {
      key: 'work', title: 'Add the work you do',
      text: 'Say what work you do and which apps it uses. Jizza picks the agent for it, drafts a routine and checks how it reaches each app.',
      to: '/add-work', action: 'Add a kind of work', optional: true,
    },
    {
      key: 'about', title: 'Tell Jizza about yourself',
      text: 'A few lines about you, your family and your work. Jizza keeps it in Memory and asks before using anything sensitive.',
      to: '/chat', action: 'Start a chat', optional: true,
    },
    {
      key: 'apps', title: 'Connect the apps you use',
      text: 'Gmail, Google Calendar, Zoho and more. Agents only use an app you connect, and only as their permissions allow.',
      to: '/connectors', action: 'Connect an app', done: (apps.data?.length ?? 0) > 0,
    },
    {
      key: 'family', title: 'Bring your family in',
      text: 'Create a Family to share health records with parents and siblings. Everyone keeps their own private account.',
      to: '/settings/general', action: 'Create a Family', done: ownsFamily, optional: true,
    },
  ]
  return { steps, loading: models.isLoading || security.isLoading || apps.isLoading }
}

export function GetReadyPage() {
  const { steps } = useGetReadySteps()
  const done = steps.filter(s => s.done).length
  return (
    <div className="page max-w-2xl">
      <p className="text-xs font-semibold uppercase tracking-wider text-brand-600 dark:text-brand-400">Getting started</p>
      <h1 className="mt-1 text-2xl font-semibold tracking-tight text-gray-900 dark:text-gray-100">Get Jizza ready</h1>
      <p className="mt-1.5 text-sm text-gray-500 dark:text-gray-400">
        Six short steps. Only the first is needed to start chatting; do the rest whenever you like.
      </p>
      <div className="mt-5 flex gap-1" role="progressbar" aria-label="Steps done" aria-valuemin={0} aria-valuemax={steps.length} aria-valuenow={done}>
        {steps.map((s, i) => <span key={s.key} className={`h-1 flex-1 rounded-full ${i < done ? 'bg-brand-500' : 'bg-gray-200 dark:bg-gray-800'}`} />)}
      </div>
      <ol className="mt-5 divide-y divide-gray-200 overflow-hidden rounded-panel border border-gray-200 bg-white shadow-card dark:divide-gray-800 dark:border-gray-800 dark:bg-gray-900">
        {steps.map((s, i) => (
          <li key={s.key} className="flex items-start gap-4 px-4 py-4">
            <span className={`grid h-7 w-7 shrink-0 place-items-center rounded-full text-xs font-semibold ${s.done ? 'bg-ok-soft text-ok' : 'bg-gray-100 text-gray-600 dark:bg-gray-800 dark:text-gray-300'}`}>
              {s.done ? <Check className="h-4 w-4" aria-label="Done" /> : i + 1}
            </span>
            <div className="min-w-0 flex-1">
              <p className="font-semibold text-gray-900 dark:text-gray-100">
                {s.title}{s.optional && <span className="ml-2 text-xs font-normal text-gray-400">Optional</span>}
              </p>
              <p className="mt-0.5 text-sm text-gray-600 dark:text-gray-400">{s.text}</p>
            </div>
            {s.done
              ? <span className="shrink-0 rounded-full bg-ok-soft px-2 py-0.5 text-xs font-medium text-ok">Done</span>
              : <Link to={s.to} className="shrink-0 rounded-control border border-gray-300 px-3 py-1.5 text-sm font-medium text-gray-700 hover:bg-gray-50 dark:border-gray-700 dark:text-gray-200 dark:hover:bg-gray-800">{s.action}</Link>}
          </li>
        ))}
      </ol>
      <div className="mt-5 flex justify-end">
        <Link to="/chat"><Button>Go to Jizza <ArrowRight className="h-4 w-4" /></Button></Link>
      </div>
    </div>
  )
}

const DISMISSED_KEY = 'jizza-get-ready-dismissed'

function readDismissed() {
  try { return localStorage.getItem(DISMISSED_KEY) === '1' } catch { return false }
}

/**
 * A quiet line under the chat greeting that opens the checklist. It makes no requests of its own and
 * stays hidden once dismissed (per browser).
 */
export function GetReadyCard() {
  const [dismissed, setDismissed] = useState(readDismissed)
  if (dismissed) return null
  const dismiss = () => {
    try { localStorage.setItem(DISMISSED_KEY, '1') } catch { /* private window: hide for now only */ }
    setDismissed(true)
  }
  return (
    <div className="flex w-full max-w-xl items-center gap-3 rounded-panel border border-dashed border-brand-300 bg-brand-50/60 px-4 py-2.5 text-left text-sm dark:border-brand-800 dark:bg-brand-950/40">
      <Sparkles className="h-4 w-4 shrink-0 text-brand-500" />
      <span className="flex-1 text-gray-700 dark:text-gray-300">New here? Get Jizza ready in six short steps.</span>
      <Link to="/welcome" className="font-medium text-brand-600 hover:underline dark:text-brand-300">Get Jizza ready</Link>
      <button type="button" onClick={dismiss} aria-label="Hide the getting-started tip"
        className="grid h-6 w-6 place-items-center rounded-md text-gray-400 hover:bg-white hover:text-gray-700 dark:hover:bg-gray-800 dark:hover:text-gray-200">
        <X className="h-3.5 w-3.5" />
      </button>
    </div>
  )
}
