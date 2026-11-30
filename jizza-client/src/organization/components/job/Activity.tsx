import { useState } from 'react'
import { FileText, MessageSquare, Send } from 'lucide-react'
import { Button } from '@/components/ui/Button'
import { FileValueInput } from '@/components/ui/FileValueInput'
import { fieldClass } from '@/components/ui/SlideOver'
import type { JobView } from '@/organization/jobTypes'
import { eventText, whenText } from '@/organization/model/job'
import { errorText } from '@/organization/useOrgActions'
import type { useJobMutations } from '@/organization/useJobMutations'
import { SectionCard } from './parts'

type Mutations = ReturnType<typeof useJobMutations>

function Comments({ view, canComment, m }: { view: JobView; canComment: boolean; m: Mutations }) {
  const [body, setBody] = useState('')
  const [mention, setMention] = useState('')
  const named = view.participants.find(p => p.userId === mention)
  const send = () => {
    const text = body.trim()
    if (!text) return
    const full = named && !text.includes(`@${named.name}`) ? `@${named.name} ${text}` : text
    m.comment.mutate({ body: full, mentions: named ? [named.userId] : [] }, { onSuccess: () => { setBody(''); setMention('') } })
  }
  return (
    <div>
      <h3 className="mb-2 flex items-center gap-1.5 text-sm font-semibold text-gray-900 dark:text-gray-100"><MessageSquare className="h-4 w-4" aria-hidden="true" />Comments</h3>
      {view.comments.length === 0
        ? <p className="text-sm text-gray-500 dark:text-gray-400">No comments yet.</p>
        : (
          <ul className="space-y-2">
            {view.comments.map(c => (
              <li key={c.id} className="rounded-lg bg-gray-50 px-3 py-2 dark:bg-gray-800/60">
                <p className="text-xs text-gray-500 dark:text-gray-400"><span className="font-medium text-gray-800 dark:text-gray-200">{c.authorName}</span> · {whenText(c.createdAt)}</p>
                <p className="whitespace-pre-wrap text-sm text-gray-800 dark:text-gray-200">{c.body}</p>
              </li>
            ))}
          </ul>
        )}
      {canComment && (
        <form className="mt-3 space-y-2" onSubmit={e => { e.preventDefault(); send() }}>
          <label htmlFor="job-comment" className="text-sm font-medium text-gray-700 dark:text-gray-300">Add a comment</label>
          <textarea id="job-comment" rows={2} className={fieldClass} value={body} onChange={e => setBody(e.target.value)} />
          {view.participants.length > 0 && (
            <div className="flex flex-col gap-1">
              <label htmlFor="job-mention" className="text-xs text-gray-600 dark:text-gray-400">Name a participant (optional)</label>
              <select id="job-mention" className={fieldClass} value={mention} onChange={e => setMention(e.target.value)}>
                <option value="">Nobody</option>
                {view.participants.map(p => <option key={p.userId} value={p.userId}>{p.name}</option>)}
              </select>
            </div>
          )}
          <Button type="submit" size="sm" disabled={body.trim() === ''} loading={m.comment.isPending}><Send className="h-4 w-4" />Comment</Button>
          {m.comment.error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{errorText(m.comment.error)}</p>}
        </form>
      )}
    </div>
  )
}

function Files({ view, canAdd, m }: { view: JobView; canAdd: boolean; m: Mutations }) {
  return (
    <div>
      <h3 className="mb-2 flex items-center gap-1.5 text-sm font-semibold text-gray-900 dark:text-gray-100"><FileText className="h-4 w-4" aria-hidden="true" />Files</h3>
      {view.files.length === 0
        ? <p className="text-sm text-gray-500 dark:text-gray-400">No files.</p>
        : (
          <ul className="space-y-1">
            {view.files.map(f => (
              <li key={f.id} className="text-sm text-gray-800 dark:text-gray-200">
                {f.filename} <span className="text-xs text-gray-500 dark:text-gray-400">· added by {f.addedByName}, {whenText(f.addedAt)}</span>
              </li>
            ))}
          </ul>
        )}
      {canAdd && (
        <div className="mt-2">
          <FileValueInput label="Add a file to this job" value="" onChange={id => { if (id) m.attach.mutate(id) }} />
          {m.attach.error && <p role="alert" className="mt-1 text-sm text-red-600 dark:text-red-400">{errorText(m.attach.error)}</p>}
        </div>
      )}
    </div>
  )
}

/** Activity (spec 7.6): comments and files, then what happened, newest first. Only a Full view has any of it. */
export function ActivitySection({ view, m }: { view: JobView; m: Mutations }) {
  const canComment = view.jobActions.includes('comment')
  const events = [...view.events].reverse()
  return (
    <SectionCard title="Activity">
      <div className="space-y-5">
        <Comments view={view} canComment={canComment} m={m} />
        <Files view={view} canAdd={canComment} m={m} />
        <div>
          <h3 className="mb-2 text-sm font-semibold text-gray-900 dark:text-gray-100">What happened</h3>
          {events.length === 0 ? <p className="text-sm text-gray-500 dark:text-gray-400">Nothing has happened yet.</p> : (
            <ol className="space-y-1.5">
              {events.map((e, i) => (
                <li key={`${e.at}-${i}`} className="text-sm text-gray-800 dark:text-gray-200">
                  <span className="font-mono text-xs text-gray-500 dark:text-gray-400">{whenText(e.at)}</span> · <span className="font-medium">{e.actorName}</span> · {eventText(e)}
                </li>
              ))}
            </ol>
          )}
        </div>
      </div>
    </SectionCard>
  )
}
