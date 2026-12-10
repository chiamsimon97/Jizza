import { useRef, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { FileUp } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Button } from '@/components/ui/Button'
import { Card } from '@/components/ui/Card'
import { importSummary, MAX_IMPORT_BYTES, progressPercent, progressText } from '@/organization/model/templates'
import { orgKeys } from '@/organization/queryKeys'
import type { ImportResult, InviteProgress } from '@/organization/templateTypes'
import { errorText } from '@/organization/useOrgActions'

const readText = (file: Blob) => new Promise<string>((resolve, reject) => {
  const reader = new FileReader()
  reader.onload = () => resolve(String(reader.result ?? ''))
  reader.onerror = () => reject(reader.error)
  reader.readAsText(file)
})

const COLUMNS = 'unit_path, unit_kind, seat_title, job title, reports_to_email, holder_name, holder_email'

/**
 * Bring your people from a file (spec 5.9, 7.10): choose it, see what it would change, apply, then ask the planned people to join.
 * Applying sends nothing; the invitations are a separate step that needs a fresh password.
 */
export function ImportCard() {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const qc = useQueryClient()
  const input = useRef<HTMLInputElement>(null)
  const [csv, setCsv] = useState<string | null>(null)
  const [fileName, setFileName] = useState('')
  const [fileError, setFileError] = useState('')
  const [result, setResult] = useState<ImportResult | null>(null)

  const refresh = () => qc.invalidateQueries({ queryKey: ['organization', ws ?? 'none'] })
  const run = useMutation({
    mutationFn: (apply: boolean) => organizationApi.importPeople(csv ?? '', apply),
    onSuccess: (r, apply) => { setResult(r); if (apply) void refresh() },
  })
  const progress = useQuery({
    queryKey: orgKeys.invitePlanned(ws), queryFn: organizationApi.invitePlannedProgress, retry: false,
    refetchInterval: q => (q.state.data && (q.state.data.state === 'running' || q.state.data.state === 'waiting') ? 3000 : false),
  })
  const invite = useMutation({
    mutationFn: organizationApi.invitePlanned,
    onSuccess: p => qc.setQueryData<InviteProgress>(orgKeys.invitePlanned(ws), p),
  })

  const choose = async (file: File | undefined) => {
    setResult(null); run.reset(); setFileError('')
    if (!file) return
    if (file.size > MAX_IMPORT_BYTES) { setCsv(null); setFileName(''); setFileError('That file is too large. Split it into smaller files.'); return }
    setCsv(await readText(file)); setFileName(file.name)
  }

  const p = progress.data
  const active = p?.state === 'running' || p?.state === 'waiting'

  return (
    <Card padding="lg" className="flex flex-col gap-3">
      <h2 className="font-semibold text-gray-900 dark:text-gray-100">Bring your people from a file</h2>
      <p className="text-sm text-gray-600 dark:text-gray-300">
        A CSV file with the columns <span className="font-mono text-xs">{COLUMNS}</span>. Nothing is changed until you apply it, and applying does not invite anyone.
        Running the same file again changes nothing.
      </p>
      <div className="flex items-center gap-2">
        <input ref={input} type="file" accept=".csv,text/csv" className="sr-only" aria-label="People file" onChange={e => void choose(e.target.files?.[0])} />
        <Button size="sm" variant="secondary" onClick={() => input.current?.click()}><FileUp className="h-4 w-4" />Choose a file</Button>
        <span className="text-sm text-gray-600 dark:text-gray-300">{fileName || 'No file chosen'}</span>
      </div>
      {fileError && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{fileError}</p>}
      {csv !== null && !result?.applied && <div><Button size="sm" loading={run.isPending && run.variables === false} onClick={() => run.mutate(false)}>Preview</Button></div>}
      {run.error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{errorText(run.error)}</p>}

      {result && (
        <div className="space-y-2" role="status">
          <p className="text-sm text-gray-800 dark:text-gray-200">{importSummary(result)}</p>
          {result.errors.length > 0 && (
            <div>
              <p className="text-sm font-medium text-gray-900 dark:text-gray-100">{result.errors.length} row{result.errors.length === 1 ? '' : 's'} left out</p>
              <ul aria-label="Rows left out" className="max-h-48 overflow-y-auto text-xs text-red-700 dark:text-red-400">
                {result.errors.map((e, i) => <li key={i}>Line {e.line}{e.column ? `, ${e.column}` : ''}: {e.message}</li>)}
              </ul>
            </div>
          )}
          {result.notes.length > 0 && (
            <ul aria-label="Notes" className="max-h-32 overflow-y-auto text-xs text-gray-600 dark:text-gray-400">
              {result.notes.map((e, i) => <li key={i}>Line {e.line}: {e.message}</li>)}
            </ul>
          )}
          {!result.applied && (
            <Button size="sm" loading={run.isPending && run.variables === true} onClick={() => run.mutate(true)}
              disabled={result.seatsToCreate + result.seatsToFill + result.unitsToCreate === 0}>Apply this file</Button>
          )}
        </div>
      )}

      <div className="border-t border-gray-100 pt-3 dark:border-gray-800">
        <h3 className="text-sm font-semibold text-gray-900 dark:text-gray-100">Invite everyone planned</h3>
        <p className="text-xs text-gray-600 dark:text-gray-400">Asks each planned person to join their role. Invitations go out a few at a time, within the hourly limit.</p>
        {p && p.state !== 'none' && (
          <div className="mt-2 space-y-1">
            <div className="h-2 overflow-hidden rounded-full bg-gray-100 dark:bg-gray-800">
              <div role="progressbar" aria-label="Invitations sent" aria-valuemin={0} aria-valuemax={100} aria-valuenow={progressPercent(p)}
                className="h-full bg-brand-500" style={{ width: `${progressPercent(p)}%` }} />
            </div>
            <p className="text-sm text-gray-800 dark:text-gray-200">{progressText(p)}
              {p.state === 'waiting' && <span className="ml-2 rounded-full bg-amber-100 px-2 py-0.5 text-xs text-amber-800 dark:bg-amber-900/30 dark:text-amber-300">The rest are still being sent, within the hourly limit</span>}
            </p>
          </div>
        )}
        {invite.error && <p role="alert" className="mt-1 text-sm text-red-600 dark:text-red-400">{errorText(invite.error)}</p>}
        <div className="mt-2">
          <Button size="sm" variant="secondary" loading={invite.isPending} disabled={active} onClick={() => invite.mutate()}>
            {p?.state === 'done' || p?.state === 'waiting' ? 'Send the rest' : 'Invite everyone planned'}
          </Button>
        </div>
      </div>
    </Card>
  )
}
