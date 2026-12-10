import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { MessageSquare, Sparkles } from 'lucide-react'
import { agentsApi } from '@/api/agents'
import { modulesApi } from '@/api/modules'
import { Dialog } from '@/components/ui/Dialog'
import { Button } from '@/components/ui/Button'
import { ApiError } from '@/lib/api'
import { KIND, STARTERS, make } from '../catalogue'
import { DescribePage } from './DescribePage'
import type { ComponentKind, PageDef } from '../types'
import { builderLink, moduleKeys } from '../hooks'

export function starterPage(kinds: ComponentKind[]): PageDef {
  const counts: Record<string, number> = {}
  const components = kinds.map(k => {
    counts[k] = (counts[k] ?? 0) + 1
    const c = make(k, `${k}${counts[k]}`)
    if (k === 'stat') { c.width = kinds.filter(x => x === 'stat').length >= 3 ? 4 : 6; c.title = ['Total', 'This month', 'Open'][counts[k] - 1] ?? 'Number' }
    if (k === 'chart') { c.width = 6; c.variant = counts[k] === 1 ? 'bar' : 'donut' }
    if (k === 'form') c.width = 4
    if (k === 'cards' && kinds.includes('form')) c.width = 8
    return c
  })
  return { components, filters: [] }
}

/**
 * Adds a page under an agent: a new group of pages, or one more page in a group the agent already
 * has. A starting layout is just a definition; everything can change in the builder.
 */
export function NewPageDialog({ open, onClose, agentId: fixedAgent, initialPrompt, initialTools, start = 'describe' }: {
  open: boolean; onClose: () => void; agentId?: string
  initialPrompt?: string; initialTools?: { serverId: string; tool: string }[]; start?: 'describe' | 'layout'
}) {
  const [how, setHow] = useState<'describe' | 'layout'>(start)
  const nav = useNavigate()
  const qc = useQueryClient()
  const agents = useQuery({ queryKey: ['agents'], queryFn: () => agentsApi.list(), enabled: open })
  const [agentId, setAgentId] = useState(fixedAgent ?? '')
  const chosenAgent = fixedAgent ?? agentId ?? ''
  const mods = useQuery({ queryKey: moduleKeys.list(chosenAgent || undefined), queryFn: () => modulesApi.list(chosenAgent || undefined), enabled: open && !!chosenAgent })
  const [title, setTitle] = useState('')
  const [group, setGroup] = useState<string>('new')
  const [groupName, setGroupName] = useState('')
  const [starter, setStarter] = useState('list')
  const [error, setError] = useState<string | null>(null)
  const mine = mods.data?.mine ?? []
  const agent = agents.data?.find(a => a.id === chosenAgent)

  const create = useMutation({
    mutationFn: async () => {
      const def = starterPage(STARTERS.find(s => s.id === starter)?.kinds ?? [])
      const name = title.trim() || 'New page'
      if (group !== 'new') {
        const p = await modulesApi.addPage(group, { title: name, draft: def })
        return { id: p.moduleId, slug: p.slug }
      }
      const m = await modulesApi.create({ agentId: chosenAgent, name: groupName.trim() || name, firstPage: name, definition: def })
      return { id: m.id, slug: m.pages[0].slug }
    },
    onSuccess: r => {
      void qc.invalidateQueries({ queryKey: moduleKeys.all })
      onClose()
      nav(builderLink(r.id, r.slug))
    },
    onError: e => setError(e instanceof ApiError ? e.message : 'Could not make the page'),
  })

  const switcher = (
    <div role="tablist" aria-label="How to start" className="mb-4 grid grid-cols-2 gap-1 rounded-xl bg-gray-100 p-1 dark:bg-gray-800">
      {([['describe', 'Describe it to Jizza'], ['layout', 'Start from a layout']] as const).map(([v, l]) => (
        <button key={v} type="button" role="tab" aria-selected={how === v} onClick={() => setHow(v)}
          className={`rounded-lg px-3 py-1.5 text-sm font-medium transition ${how === v ? 'bg-white text-brand-700 shadow-sm dark:bg-gray-900 dark:text-brand-300' : 'text-gray-500 hover:text-gray-800 dark:hover:text-gray-200'}`}>
          {v === 'describe' ? <Sparkles className="mr-1.5 inline h-3.5 w-3.5" /> : null}{l}
        </button>
      ))}
    </div>
  )

  if (how === 'describe') {
    return (
      <Dialog open={open} onClose={onClose} title="Add a page" size="lg"
        description="Say what you want and pick the tools. Jizza builds a draft for you to try, change and keep.">
        {switcher}
        <DescribePage agentId={fixedAgent} initialPrompt={initialPrompt} initialTools={initialTools} />
      </Dialog>
    )
  }

  return (
    <Dialog open={open} onClose={onClose} title="Add a page" size="lg"
      description={agent ? `A page inside ${agent.name}'s area. You pick the parts and the data; ${agent.name} keeps it.` : 'Pick the agent who looks after this data.'}>
      {switcher}
      <form className="space-y-5" onSubmit={e => { e.preventDefault(); if (chosenAgent) create.mutate() }}>
        {!fixedAgent && (
          <label className="block">
            <span className="mb-1 block text-sm font-medium">Agent</span>
            <select value={agentId} onChange={e => { setAgentId(e.target.value); setGroup('new') }} required
              className="w-full rounded-lg border-gray-300 text-sm focus:border-brand-500 focus:ring-brand-500 dark:border-gray-700 dark:bg-gray-900 border bg-white px-2.5 outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20 py-2">
              <option value="">Choose…</option>
              {agents.data?.filter(a => a.enabled !== false).map(a => <option key={a.id} value={a.id}>{a.name}</option>)}
            </select>
          </label>
        )}
        <label className="block">
          <span className="mb-1 block text-sm font-medium">Page name</span>
          <input autoFocus value={title} onChange={e => setTitle(e.target.value)} placeholder="My Zerodha holdings"
            className="w-full rounded-lg border-gray-300 text-sm focus:border-brand-500 focus:ring-brand-500 dark:border-gray-700 dark:bg-gray-900 border bg-white px-2.5 outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20 py-2" />
        </label>
        {mine.length > 0 && (
          <fieldset>
            <legend className="mb-1 text-sm font-medium">Put it in</legend>
            <div className="flex flex-wrap gap-2">
              <button type="button" onClick={() => setGroup('new')} className={`rounded-full border px-3 py-1 text-sm ${group === 'new' ? 'border-brand-500 bg-brand-50 text-brand-700 dark:bg-brand-900/30 dark:text-brand-200' : 'border-gray-200 dark:border-gray-700'}`}>A new group</button>
              {mine.map(m => (
                <button key={m.id} type="button" onClick={() => setGroup(m.id)} className={`rounded-full border px-3 py-1 text-sm ${group === m.id ? 'border-brand-500 bg-brand-50 text-brand-700 dark:bg-brand-900/30 dark:text-brand-200' : 'border-gray-200 dark:border-gray-700'}`}>{m.name}</button>
              ))}
            </div>
          </fieldset>
        )}
        {group === 'new' && mine.length > 0 && (
          <input value={groupName} onChange={e => setGroupName(e.target.value)} placeholder="Group name (optional)"
            className="w-full rounded-lg border-gray-300 text-sm focus:border-brand-500 focus:ring-brand-500 dark:border-gray-700 dark:bg-gray-900 border bg-white px-2.5 outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20 py-2" />
        )}
        <fieldset>
          <legend className="mb-2 text-sm font-medium">Start from</legend>
          <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
            {STARTERS.map(s => (
              <button key={s.id} type="button" onClick={() => setStarter(s.id)} aria-pressed={starter === s.id}
                className={`flex flex-col rounded-xl border p-3 text-left transition hover:-translate-y-0.5 hover:shadow-md ${starter === s.id ? 'border-brand-500 ring-2 ring-brand-500/20' : 'border-gray-200 dark:border-gray-700'}`}>
                <Thumb kinds={s.kinds} />
                <span className="mt-2 text-sm font-medium">{s.label}</span>
                <span className="text-xs text-gray-500">{s.about}</span>
              </button>
            ))}
          </div>
        </fieldset>
        <p className="flex items-start gap-2 rounded-lg bg-brand-50 px-3 py-2 text-xs text-brand-800 dark:bg-brand-900/20 dark:text-brand-200">
          <MessageSquare className="mt-0.5 h-3.5 w-3.5 shrink-0" />
          You can also ask in chat: "make me a page of my Zerodha holdings with a sell button". Jizza builds a draft for you to keep or change.
        </p>
        {error && <p className="text-sm text-red-600">{error}</p>}
        <div className="flex justify-end gap-2">
          <Button type="button" variant="secondary" onClick={onClose}>Cancel</Button>
          <Button type="submit" loading={create.isPending} disabled={!chosenAgent}><Sparkles className="h-4 w-4" />Open the builder</Button>
        </div>
      </form>
    </Dialog>
  )
}

/** A tiny picture of a starting layout. */
function Thumb({ kinds }: { kinds: ComponentKind[] }) {
  if (!kinds.length) return <div className="grid h-14 place-items-center rounded-md border border-dashed border-gray-300 text-[10px] text-gray-400 dark:border-gray-700">empty</div>
  return (
    <div className="grid h-14 grid-cols-12 gap-0.5 overflow-hidden rounded-md bg-gray-50 p-1 dark:bg-gray-800">
      {starterPage(kinds).components.map(c => {
        const Icon = KIND[c.kind].icon
        return <div key={c.id} style={{ gridColumn: `span ${c.width} / span ${c.width}` }} className="grid place-items-center rounded-sm bg-white text-brand-500 dark:bg-gray-900"><Icon className="h-2.5 w-2.5" /></div>
      })}
    </div>
  )
}
