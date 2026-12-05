import { useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Download, Upload } from 'lucide-react'
import { catoApi, type CatoImport } from '@/api/cato'
import { Badge } from '@/components/ui/Badge'
import { Button } from '@/components/ui/Button'
import { CheckField, SelectField } from '@/portfolio/components/Fields'
import { Panel } from '@/portfolio/components/Panel'
import { errorText } from '@/vita/data'
import { catoKeys } from './queryKeys'

const KINDS: { value: CatoImport['kind']; label: string; accept: string; help: string }[] = [
  { value: 'linkedin', label: 'LinkedIn data export (.zip)', accept: '.zip', help: 'On LinkedIn: Settings › Data privacy › Get a copy of your data. Upload the ZIP as LinkedIn sends it.' },
  { value: 'cv_file', label: 'CV file (PDF or Word)', accept: '.pdf,.docx', help: 'Cato copies what the CV says into rows for you to check. A scanned CV can’t be read.' },
  { value: 'json_resume', label: 'JSON Resume (.json)', accept: '.json', help: 'The open résumé format many CV builders use.' },
]

const GROUPS: Record<string, string> = {
  profile: 'Profile', position: 'Jobs', education: 'Education', skill: 'Skills', certification: 'Certifications',
  project: 'Projects', achievement: 'Achievements', contact: 'People',
}

/** Imports with a review before anything is saved (spec 6), and exports of the record. */
export function ImportView() {
  const qc = useQueryClient()
  const [kind, setKind] = useState<CatoImport['kind']>('linkedin')
  const [file, setFile] = useState<File | null>(null)
  const [connections, setConnections] = useState(false)
  const [imp, setImp] = useState<CatoImport | null>(null)
  const start = useMutation({ mutationFn: () => catoApi.startImport(kind, file!, connections), onSuccess: setImp })
  const toggle = useMutation({ mutationFn: (v: { key: string; keep: boolean }) => catoApi.importRow(imp!.id, v.key, { keep: v.keep }), onSuccess: setImp })
  const save = useMutation({
    mutationFn: () => catoApi.saveImport(imp!.id),
    onSuccess: r => { setImp(r); qc.invalidateQueries({ queryKey: catoKeys.all }) },
  })
  const discard = useMutation({ mutationFn: () => catoApi.discardImport(imp!.id), onSuccess: () => { setImp(null); setFile(null) } })
  const chosen = KINDS.find(k => k.value === kind)!
  const error = start.error ?? toggle.error ?? save.error ?? discard.error
  const kept = imp?.rows.filter(r => r.keep).length ?? 0

  return (
    <>
      {(!imp || imp.status !== 'review') && (
        <Panel title="Import">
          <SelectField label="What are you importing?" value={kind} onChange={v => setKind(v as CatoImport['kind'])}
            options={KINDS.map(k => ({ value: k.value, label: k.label }))} />
          <p className="text-xs text-gray-500 dark:text-gray-400">{chosen.help}</p>
          <label className="flex flex-col gap-1 text-sm font-medium text-gray-700 dark:text-gray-300">
            File
            <input type="file" accept={chosen.accept} onChange={e => setFile(e.target.files?.[0] ?? null)} className="text-sm" />
          </label>
          {kind === 'linkedin' && <CheckField label="Include my connections (adds them to People)" checked={connections} onChange={setConnections} />}
          <div><Button size="sm" disabled={!file} loading={start.isPending} onClick={() => start.mutate()}><Upload className="h-3.5 w-3.5" /> Read the file</Button></div>
          {imp?.status === 'saved' && imp.result && (
            <p role="status" className="text-sm">
              Saved {imp.result.saved} new, updated {imp.result.updated}, {imp.result.same} already in your record, {imp.result.skipped} skipped.
              {imp.result.problems.length > 0 && ` Not saved: ${imp.result.problems.join('; ')}`}
            </p>
          )}
        </Panel>
      )}
      {imp?.status === 'review' && (
        <Panel title={`Check what Cato found${imp.filename ? ` in ${imp.filename}` : ''}`}>
          <p className="text-xs text-gray-500 dark:text-gray-400">Nothing is saved yet. Untick what you don’t want. Rows already in your record are matched, not added twice.</p>
          {imp.notes.length > 0 && <ul className="list-disc pl-5 text-sm text-amber-700 dark:text-amber-400">{imp.notes.map(n => <li key={n}>{n}</li>)}</ul>}
          {Object.entries(GROUPS).map(([k, title]) => {
            const rows = imp.rows.filter(r => r.kind === k)
            if (rows.length === 0) return null
            return (
              <fieldset key={k} className="flex flex-col gap-1">
                <legend className="text-sm font-medium">{title} ({rows.length})</legend>
                {rows.map(r => (
                  <label key={r.key} className="flex items-center gap-2 text-sm">
                    <input type="checkbox" checked={r.keep} onChange={() => toggle.mutate({ key: r.key, keep: !r.keep })} />
                    <span className={r.keep ? '' : 'text-gray-400 line-through'}>{r.label.replace(/^[^:]+: /, '')}</span>
                    {r.inRecord && <Badge>Already in your record</Badge>}
                  </label>
                ))}
              </fieldset>
            )
          })}
          <div className="flex items-center gap-2">
            <Button size="sm" disabled={kept === 0} loading={save.isPending} onClick={() => save.mutate()}>Save {kept} rows</Button>
            <Button size="sm" variant="ghost" loading={discard.isPending} onClick={() => discard.mutate()}>Discard</Button>
          </div>
        </Panel>
      )}
      {error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{errorText(error, 'Could not import the file.')}</p>}
      <Panel title="Export">
        <p className="text-xs text-gray-500 dark:text-gray-400">Take your record with you: JSON Resume works with many CV builders; the full copy has every list as stored.</p>
        <div className="flex flex-wrap gap-2">
          <a className="inline-flex items-center gap-1 rounded-lg border border-gray-200 px-3 py-1.5 text-sm hover:bg-gray-50 dark:border-gray-700 dark:hover:bg-gray-800" href={catoApi.exportUrl('json-resume')} download="resume.json"><Download className="h-3.5 w-3.5" /> JSON Resume</a>
          <a className="inline-flex items-center gap-1 rounded-lg border border-gray-200 px-3 py-1.5 text-sm hover:bg-gray-50 dark:border-gray-700 dark:hover:bg-gray-800" href={catoApi.exportUrl('full')} download="work-record.json"><Download className="h-3.5 w-3.5" /> Full copy</a>
        </div>
      </Panel>
    </>
  )
}
