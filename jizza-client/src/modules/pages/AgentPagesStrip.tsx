import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { FileStack, Plus, Sparkles } from 'lucide-react'
import { modulesApi } from '@/api/modules'
import { moduleKeys, pageLink, useModulesEnabled } from '../hooks'
import { NewPageDialog } from './NewPageDialog'

/**
 * "My pages" inside an agent's area (decision D1/D2): the agent's own screens stay as they are, and
 * the person's extra pages sit in a strip above them, with "Add a page".
 */
export function AgentPagesStrip({ agentId, agentName }: { agentId: string; agentName: string }) {
  const on = useModulesEnabled()
  const [adding, setAdding] = useState(false)
  const { data } = useQuery({ queryKey: moduleKeys.list(agentId), queryFn: () => modulesApi.list(agentId), enabled: on })
  if (!on) return null
  const pages = (data?.mine ?? []).flatMap(m => m.pages.map(p => ({ m, p })))
  return (
    <div className="mb-4 flex flex-wrap items-center gap-2" aria-label={`${agentName}'s pages`}>
      <span className="inline-flex items-center gap-1 text-xs font-medium uppercase tracking-wide text-gray-400"><FileStack className="h-3.5 w-3.5" />My pages</span>
      {pages.map(({ m, p }) => (
        <Link key={`${m.id}/${p.slug}`} to={pageLink(m.id, p.slug)}
          className="group inline-flex items-center gap-1.5 rounded-full border border-gray-200 bg-white px-3 py-1 text-sm text-gray-700 shadow-sm transition hover:-translate-y-px hover:border-brand-300 hover:text-brand-700 hover:shadow dark:border-gray-700 dark:bg-gray-900 dark:text-gray-200">
          {m.builtBy === 'jizza' && <Sparkles className="h-3 w-3 text-brand-500" />}
          {m.pages.length > 1 ? `${m.name} · ${p.title}` : p.title}
          {!p.published && <span className="rounded bg-amber-100 px-1 text-[10px] font-medium text-amber-800 dark:bg-amber-900/40 dark:text-amber-200">draft</span>}
        </Link>
      ))}
      <button type="button" onClick={() => setAdding(true)}
        className="inline-flex items-center gap-1 rounded-full border border-dashed border-gray-300 px-3 py-1 text-sm text-gray-500 transition hover:border-brand-400 hover:bg-brand-50 hover:text-brand-700 dark:border-gray-600 dark:hover:bg-brand-900/20">
        <Plus className="h-3.5 w-3.5" />Add a page
      </button>
      <NewPageDialog open={adding} onClose={() => setAdding(false)} agentId={agentId} />
    </div>
  )
}
