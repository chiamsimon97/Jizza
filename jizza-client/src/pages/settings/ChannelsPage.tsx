import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { MessageCircle, Plane, Trash2 } from 'lucide-react'
import { Card } from '@/components/ui/Card'
import { PageHeader } from '@/components/ui/PageHeader'
import { Button } from '@/components/ui/Button'
import { channelsApi, CHOICE_LABEL, type ChannelChoice, type ChannelPending } from '@/api/channels'
import { safeHref } from '@/lib/safeHref'

const input = 'rounded-md border border-gray-300 bg-white px-2 py-1 text-sm dark:border-gray-700 dark:bg-gray-900'
const toLocal = (iso?: string | null) => {
  if (!iso) return ''
  const d = new Date(iso)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`
}

/** Settings › Channels: reach Jizza from a chat app (G36, G38), choose what comes there, and Away mode (G40). */
export function ChannelsPage() {
  const qc = useQueryClient()
  const status = useQuery({ queryKey: ['channels', 'status'], queryFn: () => channelsApi.status() })
  const links = useQuery({ queryKey: ['channels'], queryFn: () => channelsApi.list() })
  const [pending, setPending] = useState<ChannelPending | null>(null)
  const refresh = () => void qc.invalidateQueries({ queryKey: ['channels'] })
  const start = useMutation({ mutationFn: () => channelsApi.start('telegram'), onSuccess: p => { setPending(p); refresh() } })
  const choose = useMutation({ mutationFn: (v: { id: string; choice: ChannelChoice }) => channelsApi.choose(v.id, v.choice), onSuccess: refresh })
  const unlink = useMutation({ mutationFn: (id: string) => channelsApi.unlink(id), onSuccess: refresh })
  const telegram = status.data?.find(s => s.kind === 'telegram')
  const linked = (links.data ?? []).filter(l => l.verified)

  return (
    <div className="page max-w-3xl">
      <PageHeader title="Channels" description="Talk to Jizza from a chat app, choose what each chat gets, and tell Jizza when you are away." />
      <div className="space-y-4">
      <Card padding="lg">
        <div className="flex items-start gap-3">
          <MessageCircle className="mt-0.5 h-5 w-5 text-brand-600" aria-hidden />
          <div className="min-w-0 flex-1">
            <h2 className="text-sm font-semibold text-gray-900 dark:text-gray-100">Telegram</h2>
            <p className="text-sm text-gray-500 dark:text-gray-400">Message Jizza from Telegram with the same memory and chats, and answer its questions with a tap. Only chats you link here are heard.</p>
          </div>
        </div>
        {telegram && !telegram.configured && (
          <p role="status" className="mt-3 rounded-lg bg-amber-50 p-3 text-sm text-amber-800 dark:bg-amber-500/10 dark:text-amber-200">
            Telegram isn't turned on for this Jizza yet. Ask whoever runs your Jizza server to connect a Telegram bot.
          </p>
        )}
        {telegram?.configured && (
          <div className="mt-3 space-y-3">
            {pending ? (
              <div className="rounded-lg border border-brand-200 bg-brand-50 p-3 text-sm dark:border-brand-800 dark:bg-brand-500/10">
                <p>Send this code to <strong>@{telegram.botName ?? 'the Jizza bot'}</strong> from the Telegram account you want to link:</p>
                <p className="my-2 font-mono text-lg tracking-widest" aria-label="Link code">/start {pending.code}</p>
                {safeHref(pending.openLink) && <a className="text-brand-700 underline dark:text-brand-300" href={safeHref(pending.openLink)} target="_blank" rel="noreferrer">Open Telegram with the code filled in</a>}
                <p className="mt-1 text-xs text-gray-500">The code works for 15 minutes. This page shows the chat once it's linked.</p>
                <Button size="sm" variant="secondary" className="mt-2" onClick={() => { setPending(null); refresh() }}>I sent it</Button>
              </div>
            ) : (
              <Button size="sm" loading={start.isPending} onClick={() => start.mutate()}>Link a Telegram chat</Button>
            )}
            {start.error && <p role="alert" className="text-sm text-red-600">{(start.error as Error).message}</p>}
          </div>
        )}
        {linked.length > 0 && (
          <ul className="mt-4 divide-y divide-gray-100 dark:divide-gray-800">
            {linked.map(l => (
              <li key={l.id} className="flex flex-wrap items-center gap-3 py-2 text-sm">
                <span className="min-w-0 flex-1 font-medium text-gray-900 dark:text-gray-100">{l.displayName ?? 'Telegram chat'}</span>
                <label className="flex items-center gap-2 text-gray-600 dark:text-gray-300">Send here
                  <select aria-label={`What ${l.displayName ?? 'this chat'} gets`} className={input} value={l.choice}
                    onChange={e => choose.mutate({ id: l.id, choice: e.target.value as ChannelChoice })}>
                    {(Object.keys(CHOICE_LABEL) as ChannelChoice[]).map(c => <option key={c} value={c}>{CHOICE_LABEL[c]}</option>)}
                  </select>
                </label>
                <Button size="sm" variant="ghost" aria-label={`Unlink ${l.displayName ?? 'chat'}`} onClick={() => unlink.mutate(l.id)}><Trash2 className="h-4 w-4" /></Button>
              </li>
            ))}
          </ul>
        )}
      </Card>
      <AwayCard />
      </div>
    </div>
  )
}

function AwayCard() {
  const qc = useQueryClient()
  const { data } = useQuery({ queryKey: ['away'], queryFn: () => channelsApi.away() })
  const [from, setFrom] = useState<string | null>(null)
  const [until, setUntil] = useState<string | null>(null)
  const save = useMutation({
    mutationFn: (v: { from: string | null; until: string | null }) => channelsApi.setAway(v.from, v.until),
    onSuccess: a => { qc.setQueryData(['away'], a); setFrom(null); setUntil(null) },
  })
  if (!data) return null
  const f = from ?? toLocal(data.from)
  const u = until ?? toLocal(data.until)
  const iso = (v: string) => (v ? new Date(v).toISOString() : null)
  return (
    <Card padding="lg">
      <div className="flex items-start gap-3">
        <Plane className="mt-0.5 h-5 w-5 text-brand-600" aria-hidden />
        <div className="min-w-0 flex-1">
          <h2 className="text-sm font-semibold text-gray-900 dark:text-gray-100">Away mode {data.on && <span className="ml-1 rounded-full bg-emerald-100 px-2 py-0.5 text-xs text-emerald-800 dark:bg-emerald-500/10 dark:text-emerald-200">On now</span>}</h2>
          <p className="text-sm text-gray-500 dark:text-gray-400">While you're away, everyday updates wait for your morning brief, and questions reach every linked chat that isn't turned off.</p>
        </div>
      </div>
      <div className="mt-3 flex flex-wrap items-center gap-3 text-sm text-gray-700 dark:text-gray-300">
        <label className="flex items-center gap-2">From <input type="datetime-local" aria-label="Away from" className={input} value={f} onChange={e => setFrom(e.target.value)} /></label>
        <label className="flex items-center gap-2">Until <input type="datetime-local" aria-label="Away until" className={input} value={u} onChange={e => setUntil(e.target.value)} /></label>
        <Button size="sm" loading={save.isPending} onClick={() => save.mutate({ from: iso(f), until: iso(u) })}>Save</Button>
        <Button size="sm" variant="secondary" onClick={() => save.mutate({ from: new Date().toISOString(), until: null })}>I'm away now</Button>
        {(data.from || data.until) && <Button size="sm" variant="ghost" onClick={() => save.mutate({ from: null, until: null })}>Turn off</Button>}
      </div>
      {save.error && <p role="alert" className="mt-2 text-sm text-red-600">{(save.error as Error).message}</p>}
    </Card>
  )
}
