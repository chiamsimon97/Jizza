import { useEffect, useMemo, useRef, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Archive, ArchiveRestore, CalendarClock, Download, Loader2, MessageCircleQuestion, MoreHorizontal, Pencil, Pin, PinOff, Plus, Search, Split, Trash2 } from 'lucide-react'
import { conversationsApi } from '@/api/conversations'
import { agentsApi } from '@/api/agents'
import { AgentLogo } from '@/components/brand/AgentLogo'
import type { ConversationSummary } from '@/types'
import { resumeConversation, useAssistantStore } from '../assistantStore'
import { RailFilterMenu, RailSectionPicker } from './RailFilterMenu'
import {
  RECENTS_ID, applyFilters, changedCount, groupRows, labelOf, loadSections, saveSections, stageOf,
  type RailFilters, type RailSections,
} from './railFilters'

/**
 * The left column of the chat workspace: every conversation, searchable, with pin, rename,
 * archive and delete. Pinned conversations stay on top; the rest are grouped by when they last
 * moved, unless the filter menu beside the section name says otherwise. That menu filters by
 * status, state, last activity, lead and scheduled runs, groups and sorts, and saves a set of
 * choices as a section of its own; sections and their choices are kept in this browser.
 *
 * Threads are not listed: like replies in a thread, they are reached from the chat they were
 * opened in. A search finds them too. While a thread is open its chat stays highlighted.
 */
export function ConversationRail({ onPicked, highlight }: { onPicked?: () => void; highlight?: string }) {
  const { conversationId, conversationsVersion, newConversation, incognito } = useAssistantStore()
  const current = incognito ? undefined : highlight ?? conversationId
  const [query, setQuery] = useState('')
  const [debounced, setDebounced] = useState('')
  const [sections, setSections] = useState<RailSections>(loadSections)
  const section = sections.sections.find(s => s.id === sections.activeId) ?? sections.sections[0]
  const filters = section.filters
  const showArchived = filters.status === 'archived'
  const withThreads = filters.ledBy !== 'jizza'
  const qc = useQueryClient()

  const update = (next: RailSections) => { setSections(next); saveSections(next) }
  const setFilters = (f: RailFilters) => update({
    ...sections, sections: sections.sections.map(s => (s.id === section.id ? { ...s, filters: f } : s)),
  })
  const addSection = (name: string) => {
    const id = `s-${Date.now().toString(36)}`
    update({ activeId: id, sections: [...sections.sections, { id, name, filters: { ...filters } }] })
  }
  const removeSection = (id: string) => update({
    activeId: sections.activeId === id ? RECENTS_ID : sections.activeId,
    sections: sections.sections.filter(s => s.id !== id),
  })

  useEffect(() => {
    const t = setTimeout(() => setDebounced(query.trim()), 250)
    return () => clearTimeout(t)
  }, [query])

  const { data, isLoading } = useQuery({
    queryKey: ['conversations', debounced, filters.status, withThreads],
    queryFn: async () => {
      const q = debounced || undefined
      if (filters.status !== 'all') return conversationsApi.list({ q, archived: showArchived, threads: withThreads })
      const [active, archived] = await Promise.all([
        conversationsApi.list({ q, threads: withThreads }),
        conversationsApi.list({ q, archived: true, threads: withThreads }),
      ])
      return [...active, ...archived]
    },
    // A conversation that is working changes state on its own; look again until it settles.
    refetchInterval: q => ((q.state.data as ConversationSummary[] | undefined)?.some(c => c.stage === 'working') ? 5_000 : false),
  })

  const { data: agents } = useQuery({
    queryKey: ['agents'], queryFn: () => agentsApi.list(), staleTime: 300_000, enabled: !incognito,
  })
  const leads = useMemo(
    () => (Array.isArray(agents) ? agents : []).filter(a => !a.orchestrator && a.status !== 'archived').map(a => ({ key: a.key, name: a.name })),
    [agents],
  )

  // A sent message, a finished job or a new title moves the list.
  useEffect(() => { void qc.invalidateQueries({ queryKey: ['conversations'] }) }, [conversationsVersion, qc])

  const patch = useMutation({
    mutationFn: ({ id, ...body }: { id: string; title?: string; pinned?: boolean; archived?: boolean }) =>
      conversationsApi.update(id, body),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['conversations'] }),
  })
  const remove = useMutation({
    mutationFn: (id: string) => conversationsApi.remove(id),
    onSuccess: (_, id) => {
      if (id === useAssistantStore.getState().conversationId) newConversation()
      void qc.invalidateQueries({ queryKey: ['conversations'] })
    },
  })

  const loaded = data ?? []
  const shown = applyFilters(loaded, filters, !!debounced)
  const groups = groupRows(shown, filters)
  const filtering = changedCount({ ...filters, groupBy: 'date', sortBy: 'activity' }) > 0

  return (
    <div className="flex h-full min-h-0 flex-col">
      <div className="flex flex-col gap-2 p-3">
        <div className="flex gap-1.5">
          <button
            type="button"
            onClick={() => { newConversation(); onPicked?.() }}
            className="flex min-w-0 flex-1 items-center gap-2 rounded-lg border border-gray-200 bg-white px-3 py-2 text-sm font-medium text-gray-800 shadow-sm transition-colors hover:border-brand-300 hover:text-brand-700 dark:border-gray-800 dark:bg-gray-900 dark:text-gray-200 dark:hover:border-brand-700 dark:hover:text-brand-300"
          >
            <Plus className="h-4 w-4" />
            New conversation
          </button>
          {!incognito && (
            <button
              type="button"
              onClick={() => { newConversation(true); onPicked?.() }}
              aria-label="New conversation with threads"
              title="New conversation with threads: Jizza moves each topic into a thread led by its specialist"
              className="flex shrink-0 items-center rounded-lg border border-gray-200 bg-white px-2.5 py-2 text-gray-600 shadow-sm transition-colors hover:border-brand-300 hover:text-brand-700 dark:border-gray-800 dark:bg-gray-900 dark:text-gray-300 dark:hover:border-brand-700 dark:hover:text-brand-300"
            >
              <Split className="h-4 w-4" />
            </button>
          )}
        </div>
        <div className="flex items-center justify-between gap-1 pt-1">
          <RailSectionPicker sections={sections.sections} activeId={section.id}
            onPick={id => update({ ...sections, activeId: id })} onRemove={removeSection} />
          <RailFilterMenu filters={filters} onChange={setFilters} onNewSection={addSection}
            leads={leads} compact={!!onPicked} />
        </div>
        <label className="flex items-center gap-2 rounded-lg bg-gray-100 px-2.5 py-1.5 text-sm dark:bg-gray-900">
          <Search className="h-3.5 w-3.5 shrink-0 text-gray-400" />
          <input
            value={query}
            onChange={e => setQuery(e.target.value)}
            placeholder="Search conversations"
            className="min-w-0 flex-1 bg-transparent text-gray-900 placeholder-gray-400 focus:outline-none dark:text-gray-100"
          />
        </label>
      </div>

      <div className="min-h-0 flex-1 overflow-y-auto px-2 pb-3">
        {isLoading && <p className="px-2 py-3 text-xs text-gray-400">Loading…</p>}
        {!isLoading && shown.length === 0 && (
          <div className="px-2 py-3 text-xs text-gray-500 dark:text-gray-400">
            <p>
              {debounced ? 'Nothing matches that.'
                : filtering && loaded.length > 0 ? 'No conversations match these filters.'
                  : showArchived ? 'No archived conversations.' : 'Your conversations will appear here.'}
            </p>
            {filtering && (
              <button type="button" onClick={() => setFilters({ ...filters, status: 'active', state: 'any', activity: 'all', ledBy: 'jizza', scheduled: 'shown' })}
                className="mt-1.5 font-medium text-brand-700 hover:underline dark:text-brand-300">
                Clear filters
              </button>
            )}
          </div>
        )}
        {groups.map(g => (
          <Group key={g.key} label={g.label}>
            {g.rows.map(c => (
              <Row key={c.id} c={c} active={c.id === current}
                onPicked={onPicked} patch={patch.mutate} remove={remove.mutate} />
            ))}
          </Group>
        ))}
      </div>

      <button
        type="button"
        onClick={() => setFilters({ ...filters, status: showArchived ? 'active' : 'archived' })}
        className="flex items-center gap-2 border-t border-gray-200 px-4 py-2.5 text-xs font-medium text-gray-500 hover:text-gray-900 dark:border-gray-800 dark:text-gray-400 dark:hover:text-gray-100"
      >
        {showArchived ? <ArchiveRestore className="h-3.5 w-3.5" /> : <Archive className="h-3.5 w-3.5" />}
        {showArchived ? 'Back to conversations' : 'Archived'}
      </button>
    </div>
  )
}

function Group({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="mb-2">
      {label && <p className="px-2 pb-1 pt-2 text-[11px] font-semibold uppercase tracking-wider text-gray-400 dark:text-gray-500">{label}</p>}
      <ul className="flex flex-col gap-0.5">{children}</ul>
    </div>
  )
}

type Patch = (v: { id: string; title?: string; pinned?: boolean; archived?: boolean }) => void

function Row({ c, active, onPicked, patch, remove }: {
  c: ConversationSummary; active: boolean; onPicked?: () => void; patch: Patch; remove: (id: string) => void
}) {
  const [menu, setMenu] = useState(false)
  const [renaming, setRenaming] = useState(false)
  const [confirming, setConfirming] = useState(false)
  const [title, setTitle] = useState(c.title ?? '')
  const ref = useRef<HTMLLIElement>(null)

  useEffect(() => {
    if (!menu) return
    const close = (e: MouseEvent) => { if (!ref.current?.contains(e.target as Node)) { setMenu(false); setConfirming(false) } }
    document.addEventListener('mousedown', close)
    return () => document.removeEventListener('mousedown', close)
  }, [menu])

  const label = labelOf(c)
  const stage = stageOf(c)

  if (renaming) {
    return (
      <li className="px-1">
        <input
          autoFocus
          value={title}
          onChange={e => setTitle(e.target.value)}
          onBlur={() => setRenaming(false)}
          onKeyDown={e => {
            if (e.key === 'Enter' && title.trim()) { patch({ id: c.id, title: title.trim() }); setRenaming(false) }
            if (e.key === 'Escape') setRenaming(false)
          }}
          maxLength={120}
          className="w-full rounded-md border border-brand-400 bg-white px-2 py-1.5 text-sm text-gray-900 focus:outline-none dark:bg-gray-900 dark:text-gray-100"
        />
      </li>
    )
  }

  return (
    <li ref={ref} className="group relative">
      <button
        type="button"
        onClick={() => { if (useAssistantStore.getState().conversationId !== c.id) resumeConversation(c.id); onPicked?.() }}
        title={label}
        className={`flex w-full items-center gap-2 rounded-md px-2 py-1.5 pr-8 text-left text-sm transition-colors ${
          active
            ? 'bg-brand-50 font-medium text-brand-800 dark:bg-brand-500/15 dark:text-brand-200'
            : 'text-gray-700 hover:bg-gray-100 dark:text-gray-300 dark:hover:bg-gray-800/70'
        }`}
      >
        {c.pinned && <Pin className="h-3 w-3 shrink-0 text-gray-400" />}
        {c.kind === 'thread' && (
          <span className="shrink-0" title={c.lead ? `Led by ${c.lead.name}` : 'Thread'}>
            <AgentLogo agentKey={c.lead?.key ?? 'jizza'} size={16} />
          </span>
        )}
        <span className="truncate">{label}</span>
        {(stage === 'working' || stage === 'waiting' || c.scheduled) && (
          <span className="ml-auto flex shrink-0 items-center gap-1" aria-hidden>
            {c.scheduled && <span title="Has scheduled runs"><CalendarClock className="h-3 w-3 text-gray-400" /></span>}
            {stage === 'working' && <span title="In process"><Loader2 className="h-3 w-3 animate-spin text-brand-500" /></span>}
            {stage === 'waiting' && <span title="Waiting on you"><MessageCircleQuestion className="h-3 w-3 text-amber-500" /></span>}
          </span>
        )}
      </button>
      <button
        type="button"
        onClick={() => setMenu(!menu)}
        aria-label={`Options for ${label}`}
        className={`absolute right-1 top-1/2 grid h-6 w-6 -translate-y-1/2 place-items-center rounded text-gray-500 hover:bg-gray-200 dark:hover:bg-gray-700 ${menu ? 'opacity-100' : 'opacity-0 group-hover:opacity-100 focus:opacity-100'}`}
      >
        <MoreHorizontal className="h-4 w-4" />
      </button>
      {menu && (
        <div className="absolute right-1 top-full z-20 mt-1 w-44 overflow-hidden rounded-lg border border-gray-200 bg-white py-1 text-sm shadow-lg dark:border-gray-700 dark:bg-gray-900">
          <MenuItem icon={c.pinned ? PinOff : Pin} label={c.pinned ? 'Unpin' : 'Pin'} onClick={() => { patch({ id: c.id, pinned: !c.pinned }); setMenu(false) }} />
          <MenuItem icon={Pencil} label="Rename" onClick={() => { setTitle(c.title ?? ''); setRenaming(true); setMenu(false) }} />
          <MenuItem icon={Download} label="Download" onClick={() => { void conversationsApi.download(c.id, c.title, 'md'); setMenu(false) }} />
          <MenuItem icon={c.archived ? ArchiveRestore : Archive} label={c.archived ? 'Unarchive' : 'Archive'} onClick={() => { patch({ id: c.id, archived: !c.archived }); setMenu(false) }} />
          {confirming
            ? <MenuItem icon={Trash2} label="Delete for good" danger onClick={() => { remove(c.id); setMenu(false) }} />
            : <MenuItem icon={Trash2} label="Delete" danger onClick={() => setConfirming(true)} />}
        </div>
      )}
    </li>
  )
}

function MenuItem({ icon: Icon, label, onClick, danger }: { icon: typeof Pin; label: string; onClick: () => void; danger?: boolean }) {
  return (
    <button
      type="button"
      onClick={onClick}
      className={`flex w-full items-center gap-2 px-3 py-1.5 text-left hover:bg-gray-100 dark:hover:bg-gray-800 ${danger ? 'text-red-600 dark:text-red-400' : 'text-gray-700 dark:text-gray-200'}`}
    >
      <Icon className="h-3.5 w-3.5" />
      {label}
    </button>
  )
}
