import { useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import { Check } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Badge } from '@/components/ui/Badge'
import { Button } from '@/components/ui/Button'
import { Card } from '@/components/ui/Card'
import { checklist, installPreview, installProblem, packFacts, planName, reportLines } from '@/organization/model/templates'
import { orgKeys } from '@/organization/queryKeys'
import type { InstallMode, InstallReport, TemplateListing, TemplatePack } from '@/organization/templateTypes'
import { errorText } from '@/organization/useOrgActions'

/** One template pack: what is in it, how to install it, and the steps to take afterwards (spec 7.10). */
export function PackCard({ pack, listing }: { pack: TemplatePack; listing: TemplateListing }) {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const qc = useQueryClient()
  const [mode, setMode] = useState<InstallMode>(listing.accountIsEmpty ? 'empty' : 'merge')
  const [report, setReport] = useState<InstallReport | null>(null)
  const install = useMutation({
    mutationFn: () => organizationApi.installTemplate(pack.key, mode),
    onSuccess: r => {
      setReport(r)
      void qc.invalidateQueries({ queryKey: ['organization', ws ?? 'none'] })
      void qc.invalidateQueries({ queryKey: orgKeys.templates(ws) })
    },
  })
  const problem = installProblem(listing, pack, mode)
  const group = `mode-${pack.key}`

  return (
    <Card padding="lg" className="flex flex-col gap-3">
      <div className="flex flex-wrap items-center gap-2">
        <h2 className="font-semibold text-gray-900 dark:text-gray-100">{pack.name}</h2>
        <Badge variant={pack.plan === 'family' ? 'info' : 'default'}>{planName(pack.plan)} plan</Badge>
        {pack.installedBefore && <Badge variant="default">Installed before</Badge>}
      </div>
      <p className="text-sm text-gray-600 dark:text-gray-300">{pack.description}</p>
      <dl className="grid grid-cols-2 gap-x-4 gap-y-1 text-sm sm:grid-cols-5">
        {packFacts(pack).map(([label, n]) => (
          <div key={label}><dt className="text-xs text-gray-500 dark:text-gray-400">{label}</dt><dd className="font-mono">{n}</dd></div>
        ))}
      </dl>

      {!report && (
        <>
          <fieldset className="space-y-1">
            <legend className="text-sm font-medium text-gray-900 dark:text-gray-100">How to install</legend>
            <label className="flex items-center gap-2 text-sm"><input type="radio" name={group} checked={mode === 'empty'} onChange={() => setMode('empty')} />Into an empty account</label>
            <label className="flex items-center gap-2 text-sm"><input type="radio" name={group} checked={mode === 'merge'} onChange={() => setMode('merge')} />Merge into what I have</label>
          </fieldset>
          <ul aria-label={`What ${pack.name} would do`} className="list-disc pl-5 text-xs text-gray-700 dark:text-gray-300">
            {installPreview(pack, mode).map(t => <li key={t}>{t}</li>)}
          </ul>
          {problem && <p role="note" className="rounded-lg bg-amber-50 px-3 py-2 text-sm text-amber-800 dark:bg-amber-900/20 dark:text-amber-300">{problem}</p>}
          {install.error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{errorText(install.error)}</p>}
          <div><Button size="sm" disabled={problem !== null} loading={install.isPending} onClick={() => install.mutate()}>Install {pack.name}</Button></div>
        </>
      )}

      {report && (
        <div role="status" className="space-y-3">
          <p className="flex items-center gap-2 text-sm font-medium text-green-700 dark:text-green-400"><Check className="h-4 w-4" aria-hidden="true" />{pack.name} is installed.</p>
          <ul aria-label="What was installed" className="list-disc pl-5 text-sm text-gray-700 dark:text-gray-300">
            {reportLines(report).map(t => <li key={t}>{t}</li>)}
          </ul>
          {report.chooseUnit.length > 0 && (
            <p className="text-sm text-gray-700 dark:text-gray-300">{report.chooseUnit.length} stage{report.chooseUnit.length === 1 ? '' : 's'} ask you to choose a unit before the blueprint can be published.</p>
          )}
          <div>
            <h3 className="text-sm font-semibold text-gray-900 dark:text-gray-100">What to do next</h3>
            <ol aria-label="Next steps" className="mt-1 list-decimal pl-5 text-sm text-gray-700 dark:text-gray-300">
              {checklist(pack.key).map(t => <li key={t}>{t}</li>)}
            </ol>
          </div>
          <div className="flex gap-2">
            <Link to="/blueprints" className="text-sm font-medium text-brand-600 hover:underline dark:text-brand-300">Open the blueprints</Link>
            <Link to="/people/chart" className="text-sm font-medium text-brand-600 hover:underline dark:text-brand-300">Open the org chart</Link>
          </div>
        </div>
      )}
    </Card>
  )
}
