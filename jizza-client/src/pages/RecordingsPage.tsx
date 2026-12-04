import { useEffect, useRef, useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { Circle, Download, FileUp, Pencil, Play, Sparkles, Trash2, Video } from 'lucide-react'
import { MAX_RECORDING_FILE, recordWithJizzaApi, recordingFileName, webApi, type Recording } from '@/api/web'
import { statusText } from '@/components/web/jizzaReview'
import { workflowsApi } from '@/api/workflows'
import { RecordFlow } from '@/components/web/RecordFlow'
import { EditRecordingStart } from '@/components/web/EditRecording'
import type { WorkflowDto } from '@/types'
import { DeleteWorkflowButton } from '@/components/workflow/DeleteWorkflowButton'
import { Button } from '@/components/ui/Button'
import { Card } from '@/components/ui/Card'
import { Badge } from '@/components/ui/Badge'
import { PageHeader } from '@/components/ui/PageHeader'
import { Spinner } from '@/components/ui/Spinner'
import { EmptyState, LoadError } from '@/components/ui/EmptyState'
import { confirmAction } from '@/components/ui/confirm'

/**
 * Tasks recorded in Chrome or in Windows apps: the saved modules, and recordings still being made
 * or reviewed. Windows recordings start on the PC with the agent's hotkey (Ctrl+Alt+R).
 */
export function RecordingsPage() {
  const navigate = useNavigate()
  const [params, setParams] = useSearchParams()
  // ?review=<id>: chat's "Open review" lands straight on that recording's review.
  const [resume, setResume] = useState<string | undefined>(() => params.get('review') ?? undefined)
  const [recording, setRecording] = useState(() => params.has('review'))
  // Record with Jizza: offered only where this Jizza has it turned on.
  const [withJizza, setWithJizza] = useState(false)
  const rwj = useQuery({ queryKey: ['rwj-status'], queryFn: recordWithJizzaApi.status, staleTime: 5 * 60_000 })
  useEffect(() => {
    if (params.has('review')) setParams(p => { p.delete('review'); return p }, { replace: true })
  }, [params, setParams])
  const drafts = useQuery({ queryKey: ['web-recordings', 'drafts'], queryFn: () => webApi.listRecordings(['recording', 'review']) })
  const modules = useQuery({ queryKey: ['workflows'], queryFn: () => workflowsApi.list() })
  const saved = (modules.data ?? []).filter(w => w.origin === 'RECORDED')
  // Run now opens the run, so the person sees its steps and any question it asks.
  const run = useMutation({
    mutationFn: (id: string) => workflowsApi.run(id),
    onSuccess: started => { if (started?.id) navigate(`/runs?run=${started.id}`) },
  })
  // A draft is only notes until it is saved, so it goes with one confirm, no dialog.
  const discard = useMutation({
    mutationFn: (id: string) => webApi.discardRecording(id),
    onSuccess: () => void drafts.refetch(),
  })
  // Edit recording: the saved recording whose browser and test values are being chosen.
  const [editing, setEditing] = useState<WorkflowDto | null>(null)
  // Import: a recording file (Jizza's own, or one from Chrome DevTools Recorder) becomes a draft,
  // reviewed like one just recorded. No browser is needed for it.
  const fileInput = useRef<HTMLInputElement>(null)
  const [fileError, setFileError] = useState<string | null>(null)
  const importFile = useMutation({
    mutationFn: (file: File) => webApi.importRecording(file),
    onSuccess: r => { setFileError(null); void drafts.refetch(); setResume(r.id); setRecording(true) },
    onError: e => setFileError(`That file could not be imported: ${e instanceof Error ? e.message : 'try again'}`),
  })
  const chooseFile = (file: File | undefined) => {
    if (!file) return
    if (file.size > MAX_RECORDING_FILE) { setFileError('That file could not be imported: a recording file can be at most 1 MB.'); return }
    importFile.mutate(file)
  }
  // Export: the saved recording as a file, with nothing personal in it.
  const exportFile = useMutation({
    mutationFn: (w: WorkflowDto) => webApi.exportRecording(w.id),
    onSuccess: (blob, w) => {
      setFileError(null)
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = recordingFileName(w.name)
      a.click()
      setTimeout(() => URL.revokeObjectURL(url), 1000)
    },
    onError: e => setFileError(`That recording could not be exported: ${e instanceof Error ? e.message : 'try again'}`),
  })
  const loading = drafts.isLoading || modules.isLoading
  // Record with Jizza drafts open on their suggestions; a suggested workflow on its walkthrough.
  const openDraft = (d: Recording) => {
    if (d.status === 'review' && d.source === 'jizza' && d.jizza && !['waiting', 'steps_only', 'discarded'].includes(d.jizza)) {
      navigate(`/recordings/jizza/${d.id}`); return
    }
    if (d.source === 'jizza-suggestion' && d.imported?.recordingId) {
      navigate(`/recordings/jizza/${d.imported.recordingId}?s=${d.imported.suggestionId}`); return
    }
    setResume(d.id); setRecording(true)
  }

  return (
    <div className="page">
      <RecordFlow key={(resume ?? 'new') + (withJizza ? '-jizza' : '')} open={recording} mode="module" recordingId={resume} withJizza={withJizza}
        onClose={() => { setRecording(false); setResume(undefined); setWithJizza(false); void drafts.refetch() }}
        onSaved={id => navigate(`/workflows?open=${id}`)} />
      {editing && <EditRecordingStart workflow={editing} onClose={() => setEditing(null)}
        onStarted={id => { setEditing(null); setResume(id); setRecording(true); void drafts.refetch() }} />}
      <PageHeader icon={Video} title="Recordings" description={`Tasks you did once in Chrome or a Windows app, kept as modules. On a PC with the Jizza Windows agent, press Ctrl+Alt+R to record.${rwj.data?.enabled ? ' Record with Jizza also takes a video and suggests the workflows for you.' : ''}`}
        actions={(
          <div className="flex items-center gap-2">
            <input ref={fileInput} type="file" accept=".json,application/json" className="hidden" aria-label="Recording file"
              onChange={e => { chooseFile(e.target.files?.[0]); e.target.value = '' }} />
            <Button size="sm" variant="secondary" loading={importFile.isPending} onClick={() => fileInput.current?.click()}
              title="A recording file exported from Jizza, or a Chrome DevTools Recorder recording (JSON)"><FileUp className="h-4 w-4" />Import</Button>
            <Button size="sm" variant={rwj.data?.enabled ? 'secondary' : 'primary'} onClick={() => setRecording(true)}><Circle className="h-4 w-4 fill-current" />Record</Button>
            {rwj.data?.enabled && <Button size="sm" onClick={() => { setWithJizza(true); setRecording(true) }} title={`Records the steps and a video of the tab (up to ${rwj.data.maxMinutes} minutes), then suggests workflows`}><Sparkles className="h-4 w-4" />Record with Jizza</Button>}
          </div>
        )} />
      {fileError && <p role="alert" className="mb-3 rounded-lg bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-300">{fileError}</p>}
      {loading && <div className="grid place-items-center py-16"><Spinner /></div>}
      {(drafts.isError || modules.isError) && <LoadError what="recordings" onRetry={() => { void drafts.refetch(); void modules.refetch() }} />}
      {!loading && !drafts.isError && !modules.isError && (
        <div className="space-y-6">
          {(drafts.data ?? []).length > 0 && (
            <section aria-label="Drafts" className="space-y-2">
              <h2 className="text-sm font-semibold text-gray-700 dark:text-gray-300">Drafts</h2>
              {drafts.data!.map(d => (
                <Card key={d.id} className="flex items-center gap-3 p-3">
                  <div className="min-w-0 flex-1"><p className="truncate text-sm font-medium">{d.name}</p><p className="truncate text-xs text-gray-500">{d.kind === 'desktop' ? `${d.app ?? 'Windows apps'} on ${d.deviceName ?? 'your PC'}` : d.startUrl}, {d.stepCount} steps</p></div>
                  {d.sourceWorkflowId && <Badge>Edit of a saved recording</Badge>}
                  {d.imported && d.imported.from !== 'jizza-suggestion' && <Badge>{d.imported.from === 'devtools' ? 'Imported from DevTools' : 'Imported'}</Badge>}
                  {d.source === 'jizza' && <Badge variant="info">Record with Jizza</Badge>}
                  {d.source === 'jizza-suggestion' && <Badge variant="info">Suggested by Jizza</Badge>}
                  <Badge>{d.source === 'jizza' && d.status === 'review' && d.jizza ? statusText(d.jizza) : d.status === 'recording' ? (d.sourceWorkflowId ? 'Editing' : 'Recording') : 'Ready to review'}</Badge>
                  <Button size="sm" variant="secondary" onClick={() => openDraft(d)}>{d.status === 'recording' ? 'Open' : 'Review'}</Button>
                  <Button size="sm" variant="ghost" aria-label={`Discard ${d.name}`} title="Discard draft"
                    className="text-red-600 hover:bg-red-50 hover:text-red-700 dark:text-red-400 dark:hover:bg-red-950/40"
                    loading={discard.isPending && discard.variables === d.id}
                    onClick={() => { void confirmAction(`Discard the draft "${d.name}"? Its recorded steps are thrown away.`, { confirmLabel: 'Discard', danger: true }).then(ok => { if (ok) discard.mutate(d.id) }) }}>
                    <Trash2 className="h-4 w-4" />Discard
                  </Button>
                </Card>
              ))}
            </section>
          )}
          <section aria-label="Saved recordings" className="space-y-2">
            <h2 className="text-sm font-semibold text-gray-700 dark:text-gray-300">Saved</h2>
            {run.isError && <p role="alert" className="rounded-lg bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-300">That recording could not be started: {run.error instanceof Error ? run.error.message : 'try again'}.</p>}
            {saved.length === 0
              ? <EmptyState icon={Video} title="No recordings yet" description="Press Record and do a task in Chrome, or press Ctrl+Alt+R on a Windows PC, then save it as a module." />
              : saved.map(w => (
                <Card key={w.id} className="flex items-center gap-3 p-3">
                  <div className="min-w-0 flex-1"><p className="truncate text-sm font-medium">{w.name}</p><p className="truncate text-xs text-gray-500">{w.description}</p></div>
                  <Button size="sm" variant="secondary" loading={run.isPending && run.variables === w.id} onClick={() => run.mutate(w.id)}><Play className="h-4 w-4" />Run now</Button>
                  <Button size="sm" variant="secondary" onClick={() => setEditing(w)} title="Step through it in your browser and change it"><Pencil className="h-4 w-4" />Edit</Button>
                  <Button size="sm" variant="ghost" aria-label={`Export ${w.name}`} title="Download it as a file to share: its steps, without your values or saved logins"
                    loading={exportFile.isPending && exportFile.variables?.id === w.id} onClick={() => exportFile.mutate(w)}><Download className="h-4 w-4" />Export</Button>
                  <Link to={`/workflows?open=${w.id}`} className="text-sm font-medium text-brand-600 hover:underline">Open in builder</Link>
                  <DeleteWorkflowButton workflowId={w.id} name={w.name} what="recording" />
                </Card>
              ))}
          </section>
        </div>
      )}
    </div>
  )
}
