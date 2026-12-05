import { useMemo, useState, type ReactNode } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { Check, ChevronDown, ChevronRight, Compass, MessageSquare, Pencil, Plus, Star, Trash2 } from 'lucide-react'
import { catoApi, type CatoFormDef, type CatoPath, type CatoRow } from '@/api/cato'
import { AppraisalView, GoalDetail, SettingsView, SkillsMapPanel } from './GrowthViews'
import { CvView, DocumentsView, JobsView } from './JobViews'
import { MeetingsView, PeopleView } from './PeopleViews'
import { ImportView } from './ImportView'
import { Badge } from '@/components/ui/Badge'
import { Button } from '@/components/ui/Button'
import { confirmAction } from '@/components/ui/confirm'
import { ErrorBoundary } from '@/components/ui/ErrorBoundary'
import { SlideOver, fieldClass } from '@/components/ui/SlideOver'
import { LoadFailed, Panel } from '@/portfolio/components/Panel'
import { SkeletonRows } from '@/portfolio/components/SkeletonRows'
import { setChatDraft } from '@/jizza/chatDraft'
import { useAssistantStore } from '@/jizza/assistantStore'
import { errorText } from '@/vita/data'
import type { AgentDto } from '@/types'
import { AreaIntro, IntroButton, useIntroTour } from '@/components/intro/AreaIntro'
import { CatoFields } from './CatoFields'
import { workIntroSlides, workIsEmpty } from './intro'
import { bodyOf, choiceLabel, durationLabel, missing, monthLabel, rupees, sourceLabel, spanLabel, startValues, whenLabel, type FormValues } from './form'
import { WORK_VIEWS, findWorkView, type WorkView, type WorkViewKey } from './nav'
import { catoKeys } from './queryKeys'

/**
 * Cato's Work page (spec 4.2): the user's career record. A sub-menu of views (left on a desktop, a
 * row of chips on a phone), then the view. Every list can be filled from chat ("Tell Cato"), by
 * hand, or later by an import; rows made from chat carry a badge.
 */
export function WorkTab({ agent }: { agent: AgentDto }) {
  const [params, setParams] = useSearchParams()
  const view = findWorkView(params.get('view'))
  const open = (key: WorkViewKey) => setParams(key === 'home' ? {} : { view: key }, { replace: false })
  const qc = useQueryClient()
  const home = useQuery({ queryKey: catoKeys.home, queryFn: catoApi.home })
  const tour = useIntroTour('professional', !!home.data && workIsEmpty(home.data))
  if (tour.show) {
    return (
      <AreaIntro area="professional" agentName={agent.name} heading="Work" slides={workIntroSlides(agent.name)}
        onFinish={s => { tour.finish(s); qc.invalidateQueries({ queryKey: catoKeys.all }) }} />
    )
  }
  return (
    <div className="flex flex-col gap-4 lg:flex-row">
      <nav aria-label="Work views" className="-mx-1 flex gap-1 overflow-x-auto px-1 pb-1 lg:w-48 lg:shrink-0 lg:flex-col lg:overflow-visible">
        {WORK_VIEWS.map(v => {
          const Icon = v.icon
          const active = v.key === view.key
          return (
            <button key={v.key} type="button" onClick={() => open(v.key)} aria-current={active ? 'page' : undefined}
              className={`flex shrink-0 items-center gap-2 rounded-lg px-3 py-1.5 text-sm ${active
                ? 'bg-[rgb(var(--agent-professional)/0.12)] font-medium text-[rgb(var(--agent-professional))]'
                : 'text-gray-600 hover:bg-gray-100 dark:text-gray-300 dark:hover:bg-gray-800'}`}>
              <Icon className="h-4 w-4" aria-hidden />{v.label}
            </button>
          )
        })}
        <span className="shrink-0 lg:mt-2"><IntroButton icon={Compass} onClick={tour.reopen} /></span>
      </nav>
      <div className="flex min-w-0 flex-1 flex-col gap-4">
        <ErrorBoundary>
          {view.key === 'home' && <WorkHome onOpen={open} />}
          {view.key === 'profile' && <ProfileView />}
          {view.key === 'skills' && <SkillsMapPanel />}
          {view.key === 'projects' && (
            <>
              <RecordList view={view} path="projects" />
              <RecordList view={{ ...view, label: 'Achievements', example: 'Today I cut our build time from 20 to 8 minutes.' }} path="achievements" />
            </>
          )}
          {view.key === 'goals' && (
            <>
              <RecordList view={view} path="goals" detail={g => <GoalDetail goal={g} />} />
              <RecordList view={{ ...view, label: 'Learning', example: 'I started the Kubernetes course on Udemy.' }} path="learning" />
            </>
          )}
          {view.key === 'appraisal' && <AppraisalView />}
          {view.key === 'settings' && <SettingsView />}
          {view.key === 'jobs' && <JobsView view={view} />}
          {view.key === 'cv' && <CvView view={view} />}
          {view.key === 'documents' && <DocumentsView />}
          {view.key === 'people' && <PeopleView view={view} />}
          {view.key === 'meetings' && <MeetingsView view={view} />}
          {view.key === 'import' && <ImportView />}
          {view.path && !['profile', 'projects', 'goals', 'jobs', 'cv', 'documents', 'people', 'meetings'].includes(view.key) && <RecordList view={view} path={view.path} />}
        </ErrorBoundary>
        <TellCato agentName={agent.name} view={view} />
      </div>
    </div>
  )
}

function useForms() {
  return useQuery({ queryKey: catoKeys.forms, queryFn: catoApi.forms, staleTime: Infinity })
}

/** "Tell Cato" box: the words go to a new chat addressed to Cato. */
function TellCato({ agentName, view }: { agentName: string; view: WorkView }) {
  const navigate = useNavigate()
  const [q, setQ] = useState('')
  const send = () => {
    setChatDraft(`@${agentName} ${view.ask}${q.trim()}`)
    useAssistantStore.getState().newConversation()
    navigate('/chat')
  }
  return (
    <form onSubmit={e => { e.preventDefault(); send() }}
      className="flex flex-col gap-2 rounded-2xl border border-gray-200 bg-white p-3 dark:border-gray-800 dark:bg-gray-900 sm:flex-row sm:items-center">
      <span className="flex shrink-0 items-center gap-1.5 text-xs font-medium text-[rgb(var(--agent-professional))]">
        <MessageSquare className="h-3.5 w-3.5" aria-hidden />Tell {agentName}
      </span>
      <input aria-label={`Tell ${agentName}`} className={`${fieldClass} !py-1.5`} value={q} onChange={e => setQ(e.target.value)}
        placeholder={view.example || 'A new job, a skill, a certificate: anything about your work'} />
      <Button size="sm" type="submit">Send</Button>
    </form>
  )
}

// ── Home ──────────────────────────────────────────────────────────────────────

const STEP_WORDS: Record<string, { title: string; view: WorkViewKey }> = {
  profile: { title: 'Add a headline or summary', view: 'profile' },
  experience: { title: 'Add your jobs', view: 'experience' },
  skills: { title: 'Pin your top skills', view: 'skills' },
  certifications: { title: 'Add a certification', view: 'certifications' },
}

function WorkHome({ onOpen }: { onOpen: (k: WorkViewKey) => void }) {
  const qc = useQueryClient()
  const { data, isLoading, isError, refetch } = useQuery({ queryKey: catoKeys.home, queryFn: catoApi.home })
  const hide = useMutation({
    mutationFn: () => catoApi.setupMarks({ hidden: true }),
    onSuccess: home => qc.setQueryData(catoKeys.home, home),
  })
  if (isLoading) return <SkeletonRows rows={4} />
  if (isError || !data) return <LoadFailed text="Couldn't load your Work record." onRetry={() => refetch()} />
  const profile = data.profile as CatoRow
  const todo = data.setup.steps.filter(s => !s.done)
  return (
    <div className="grid gap-4 md:grid-cols-2">
      {!data.setup.hidden && todo.length > 0 && (
        <Panel className="md:col-span-2" title="Set up your Work record"
          action={<Button size="sm" variant="ghost" loading={hide.isPending} onClick={() => hide.mutate()}>Hide</Button>}>
          <ol className="grid gap-2 sm:grid-cols-2">
            {data.setup.steps.map(s => (
              <li key={s.key}>
                <button type="button" onClick={() => onOpen(STEP_WORDS[s.key].view)} disabled={s.done}
                  className="flex w-full items-center gap-2 rounded-lg border border-gray-200 px-3 py-2 text-left text-sm hover:bg-gray-50 disabled:opacity-60 dark:border-gray-700 dark:hover:bg-gray-800">
                  <span className={`grid h-5 w-5 place-items-center rounded-full border ${s.done ? 'border-green-600 bg-green-600 text-white' : 'border-gray-300 dark:border-gray-600'}`}>
                    {s.done && <Check className="h-3 w-3" aria-hidden />}
                  </span>
                  {STEP_WORDS[s.key].title}
                </button>
              </li>
            ))}
          </ol>
          <p className="text-xs text-gray-500 dark:text-gray-400">Or just tell Cato in chat: “I work at Zoho as a Senior Engineer since 2022.” It goes straight into the right list, with Undo.</p>
        </Panel>
      )}
      <Panel title="Now">
        {data.currentJobs.length === 0
          ? <p className="text-sm text-gray-500 dark:text-gray-400">No current job on file.</p>
          : data.currentJobs.map(j => (
            <div key={j.id}>
              <p className="font-medium text-gray-900 dark:text-gray-100">{String(j.title)} <span className="font-normal text-gray-500">at</span> {String(j.employer)}</p>
              <p className="text-xs text-gray-500 dark:text-gray-400">{spanLabel(j)}</p>
            </div>
          ))}
        {typeof profile.headline === 'string' && <p className="text-sm text-gray-600 dark:text-gray-300">{profile.headline}</p>}
        <p className="text-sm text-gray-600 dark:text-gray-300">Work experience: <strong>{durationLabel(data.experienceMonths)}</strong></p>
      </Panel>
      <Panel title="Top skills" action={<Button size="sm" variant="ghost" onClick={() => onOpen('skills')}>All skills</Button>}>
        {data.topSkills.length === 0
          ? <p className="text-sm text-gray-500 dark:text-gray-400">Pin skills with the star on the Skills list.</p>
          : <div className="flex flex-wrap gap-1.5">{data.topSkills.map(s => <Badge key={s.id} variant="info">{String(s.name)}</Badge>)}</div>}
      </Panel>
      <Panel title="Certificates running out" action={<Button size="sm" variant="ghost" onClick={() => onOpen('certifications')}>All</Button>}>
        {data.expiringCertifications.length === 0
          ? <p className="text-sm text-gray-500 dark:text-gray-400">None in the next 90 days.</p>
          : data.expiringCertifications.map(c => (
            <p key={c.id} className="text-sm">
              <span className="font-medium">{String(c.name)}</span>{' '}
              <span className={c.daysLeft < 0 ? 'text-red-600 dark:text-red-400' : 'text-amber-700 dark:text-amber-400'}>
                {c.daysLeft < 0 ? `expired ${-c.daysLeft} days ago` : `expires in ${c.daysLeft} days`}
              </span>
            </p>
          ))}
      </Panel>
      {((data.nextMeetings?.length ?? 0) > 0 || Object.keys(data.openApplications ?? {}).length > 0) && (
        <Panel title="Coming up">
          {(data.nextMeetings ?? []).map(m => (
            <button key={m.id} type="button" onClick={() => onOpen('meetings')} className="block w-full rounded-lg px-2 py-1 text-left text-sm hover:bg-gray-50 dark:hover:bg-gray-800">
              <span className="text-gray-500 dark:text-gray-400">{whenLabel(m.startsAt)}</span> {m.title}
            </button>
          ))}
          {Object.keys(data.openApplications ?? {}).length > 0 && (
            <button type="button" onClick={() => onOpen('jobs')} className="block w-full rounded-lg px-2 py-1 text-left text-sm hover:bg-gray-50 dark:hover:bg-gray-800">
              Applications: {Object.entries(data.openApplications ?? {}).map(([k, n]) => `${n} ${choiceLabel(k).toLowerCase()}`).join(', ')}
            </button>
          )}
        </Panel>
      )}
      <Panel title="In your record">
        <ul className="grid grid-cols-2 gap-2 text-sm">
          {([['experience', 'Jobs', data.counts.positions], ['education', 'Education', data.counts.education],
            ['skills', 'Skills', data.counts.skills], ['certifications', 'Certifications', data.counts.certifications]] as const).map(([k, label, n]) => (
            <li key={k}>
              <button type="button" onClick={() => onOpen(k)} className="flex w-full items-baseline justify-between rounded-lg px-2 py-1 hover:bg-gray-50 dark:hover:bg-gray-800">
                <span className="text-gray-600 dark:text-gray-300">{label}</span><span className="font-semibold tabular-nums">{n}</span>
              </button>
            </li>
          ))}
        </ul>
      </Panel>
    </div>
  )
}

// ── Profile and pay ───────────────────────────────────────────────────────────

function ProfileView() {
  const qc = useQueryClient()
  const forms = useForms()
  const profile = useQuery({ queryKey: catoKeys.profile, queryFn: catoApi.profile })
  const def = forms.data?.profile
  const start = useMemo(() => (def && profile.data ? startValues(def.fields, profile.data) : null), [def, profile.data])
  const [values, setValues] = useState<FormValues | null>(null)
  const current = values ?? start
  const save = useMutation({
    mutationFn: () => catoApi.saveProfile(bodyOf(def!.fields, current!, start!)),
    onSuccess: row => {
      qc.setQueryData(catoKeys.profile, row)
      qc.invalidateQueries({ queryKey: catoKeys.home })
      setValues(null)
    },
  })
  if (forms.isLoading || profile.isLoading) return <SkeletonRows rows={4} />
  if (!def || !current || !start) return <LoadFailed text="Couldn't load your profile." onRetry={() => { forms.refetch(); profile.refetch() }} />
  const changed = JSON.stringify(current) !== JSON.stringify(start)
  return (
    <>
      <Panel title="Profile">
        <CatoFields fields={def.fields} values={current} onChange={(n, v) => setValues({ ...current, [n]: v })} />
        <div className="flex items-center gap-2">
          <Button size="sm" disabled={!changed} loading={save.isPending} onClick={() => save.mutate()}>Save profile</Button>
          {changed && <Button size="sm" variant="ghost" onClick={() => setValues(null)}>Undo changes</Button>}
        </div>
        {save.error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{errorText(save.error, 'Could not save the profile.')}</p>}
      </Panel>
      <RecordList view={{ ...findWorkView('profile'), label: 'Pay', example: 'My CTC is 24 LPA from April.' }} path="compensation" />
    </>
  )
}

// ── Lists ─────────────────────────────────────────────────────────────────────

/** The line under a row's title, per list. */
export function describeRow(path: CatoPath, r: CatoRow, jobs: CatoRow[]): { title: string; sub: string } {
  switch (path) {
    case 'positions':
      return { title: `${String(r.title)} · ${String(r.employer)}`, sub: [spanLabel(r), r.location, r.employmentType && r.employmentType !== 'full_time' ? choiceLabel(String(r.employmentType)) : ''].filter(Boolean).join(' · ') }
    case 'education':
      return { title: [r.degree, r.field].filter(Boolean).join(', ') || String(r.institute), sub: [r.degree ? r.institute : '', [r.startYear, r.endYear].filter(Boolean).join('–'), r.gradeText].filter(Boolean).join(' · ') }
    case 'skills':
      return { title: String(r.name), sub: [r.level ? choiceLabel(String(r.level)) : '', r.skillGroup && r.skillGroup !== 'other' ? choiceLabel(String(r.skillGroup)) : '', r.lastUsedMonth ? `last used ${monthLabel(r.lastUsedMonth)}` : ''].filter(Boolean).join(' · ') }
    case 'certifications':
      return { title: String(r.name), sub: [r.issuer, r.issuedOn ? `issued ${String(r.issuedOn)}` : '', r.expiresOn ? `expires ${String(r.expiresOn)}` : '', r.status && r.status !== 'active' ? choiceLabel(String(r.status)) : ''].filter(Boolean).join(' · ') }
    case 'projects':
      return { title: String(r.name), sub: [r.role, spanLabel(r), r.personal ? 'Personal' : '', r.outcome].filter(Boolean).join(' · ') }
    case 'achievements':
      return { title: String(r.title), sub: [r.onDate, r.metricText, r.fromWhom ? `praised by ${String(r.fromWhom)}` : ''].filter(Boolean).join(' · ') }
    case 'goals':
      return { title: String(r.title), sub: [r.kind ? choiceLabel(String(r.kind)) : '', r.targetDate ? `by ${String(r.targetDate)}` : '', r.status && r.status !== 'active' ? choiceLabel(String(r.status)) + (r.metOn ? ` ${String(r.metOn)}` : '') : ''].filter(Boolean).join(' · ') }
    case 'learning':
      return { title: String(r.title), sub: [r.kind ? choiceLabel(String(r.kind)) : '', r.provider, r.status ? choiceLabel(String(r.status)) : '', r.progressPct != null ? `${String(r.progressPct)}%` : ''].filter(Boolean).join(' · ') }
    case 'reviews':
      return { title: `${choiceLabel(String(r.kind ?? 'feedback_received'))}${r.personName ? ` · ${String(r.personName)}` : ''}`, sub: [r.onDate, r.ratingText, r.strengths].filter(Boolean).join(' · ') }
    case 'contacts':
      return { title: String(r.name), sub: [r.role, r.company, r.relation ? choiceLabel(String(r.relation)) : '', r.lastContactOn ? `last in touch ${String(r.lastContactOn)}` : '', r.cadenceDays ? `every ${String(r.cadenceDays)} days` : ''].filter(Boolean).join(' · ') }
    case 'applications':
      return { title: `${String(r.role)} · ${String(r.company)}`, sub: [r.stage ? choiceLabel(String(r.stage)) : '', r.channel ? `via ${choiceLabel(String(r.channel)).toLowerCase()}` : '', r.appliedOn ? `applied ${String(r.appliedOn)}` : '', r.nextAction ? `next: ${String(r.nextAction)}${r.nextActionOn ? ` on ${String(r.nextActionOn)}` : ''}` : ''].filter(Boolean).join(' · ') }
    case 'meetings':
      return { title: String(r.title), sub: [whenLabel(r.startsAt), Array.isArray(r.attendees) && r.attendees.length ? `with ${(r.attendees as { name?: string; email?: string }[]).map(a => a.name ?? a.email).join(', ')}` : '', r.calendarSource ? 'From your calendar' : ''].filter(Boolean).join(' · ') }
    case 'contact-touches':
      return { title: `${choiceLabel(String(r.kind ?? 'meeting'))} on ${String(r.onDate)}`, sub: String(r.note ?? '') }
    case 'cv-versions':
      return { title: String(r.name), sub: [r.target ? `for ${String(r.target)}` : '', r.createdBy === 'cato' ? 'built by Cato' : '', typeof r.createdAt === 'string' ? r.createdAt.slice(0, 10) : ''].filter(Boolean).join(' · ') }
    case 'compensation': {
      const job = jobs.find(j => j.id === r.positionId)
      if (r.applicationId) return { title: `${choiceLabel(String(r.kind ?? 'offer'))} ${rupees(r.amount)}`, sub: ['Offer on an application', r.note].filter(Boolean).join(' · ') }
      return { title: `${choiceLabel(String(r.kind ?? 'ctc'))} ${rupees(r.amount)}`, sub: [job ? `${String(job.title)} at ${String(job.employer)}` : '', r.effectiveFrom ? `from ${String(r.effectiveFrom)}` : '', r.note].filter(Boolean).join(' · ') }
    }
    default:
      return { title: String(r.id), sub: '' }
  }
}

export function RecordList({ view, path, detail }: { view: WorkView; path: CatoPath; detail?: (row: CatoRow) => ReactNode }) {
  const qc = useQueryClient()
  const forms = useForms()
  const rows = useQuery({ queryKey: catoKeys.list(path), queryFn: () => catoApi.list(path) })
  const jobs = useQuery({ queryKey: catoKeys.list('positions'), queryFn: () => catoApi.list('positions'), enabled: path === 'compensation' })
  const [editing, setEditing] = useState<CatoRow | 'new' | null>(null)
  const [opened, setOpened] = useState<string | null>(null)
  const refresh = () => qc.invalidateQueries({ queryKey: catoKeys.all })
  const remove = useMutation({ mutationFn: (id: string) => catoApi.remove(path, id), onSuccess: refresh })
  const star = useMutation({ mutationFn: (r: CatoRow) => catoApi.update(path, r.id, { top: !r.top }), onSuccess: refresh })
  const def = forms.data?.[path]

  if (forms.isLoading || rows.isLoading) return <SkeletonRows rows={4} />
  if (!def || !rows.data) return <LoadFailed text={`Couldn't load ${view.label.toLowerCase()}.`} onRetry={() => { forms.refetch(); rows.refetch() }} />

  // A promotion sits under the job it followed.
  const list = rows.data
  const children = (id: string) => list.filter(r => r.parentPositionId === id)
  const top = path === 'positions' ? list.filter(r => !r.parentPositionId || !list.some(p => p.id === r.parentPositionId)) : list

  const row = (r: CatoRow, child = false) => {
    const { title, sub } = describeRow(path, r, jobs.data ?? [])
    const badge = sourceLabel(r)
    return (
      <li key={r.id} className={`flex flex-wrap items-start gap-2 py-2 ${child ? 'ml-6 border-l-2 border-gray-200 pl-3 dark:border-gray-700' : ''}`}>
        {detail && (
          <button type="button" aria-expanded={opened === r.id} aria-label={`${opened === r.id ? 'Close' : 'Open'} ${title}`}
            onClick={() => setOpened(opened === r.id ? null : r.id)} className="rounded p-1 text-gray-400 hover:text-gray-700 dark:hover:text-gray-200">
            {opened === r.id ? <ChevronDown className="h-4 w-4" /> : <ChevronRight className="h-4 w-4" />}
          </button>
        )}
        <div className="min-w-0 flex-1">
          <p className="flex flex-wrap items-center gap-2 font-medium text-gray-900 dark:text-gray-100">
            {title}
            {path === 'positions' && !r.endMonth && <Badge variant="success">Current</Badge>}
            {badge && <Badge>{badge}</Badge>}
          </p>
          {sub && <p className="text-xs text-gray-500 dark:text-gray-400">{sub}</p>}
          {path === 'positions' && Array.isArray(r.bullets) && r.bullets.length > 0 && (
            <ul className="mt-1 list-disc pl-5 text-sm text-gray-600 dark:text-gray-300">{r.bullets.map((b, i) => <li key={i}>{String(b)}</li>)}</ul>
          )}
          {Array.isArray(r.skills) && r.skills.length > 0 && (
            <div className="mt-1 flex flex-wrap gap-1">{r.skills.map(s => <Badge key={String(s)}>{String(s)}</Badge>)}</div>
          )}
        </div>
        {path === 'skills' && (
          <button type="button" aria-label={r.top ? `Unpin ${title}` : `Pin ${title} as a top skill`} aria-pressed={r.top === true}
            onClick={() => star.mutate(r)} className="rounded p-1 text-gray-400 hover:text-amber-500">
            <Star className={`h-4 w-4 ${r.top ? 'fill-amber-400 text-amber-500' : ''}`} />
          </button>
        )}
        <button type="button" aria-label={`Edit ${title}`} onClick={() => setEditing(r)} className="rounded p-1 text-gray-400 hover:text-gray-700 dark:hover:text-gray-200">
          <Pencil className="h-4 w-4" />
        </button>
        <button type="button" aria-label={`Delete ${title}`} className="rounded p-1 text-gray-400 hover:text-red-600"
          onClick={async () => { if (await confirmAction(`Delete ${title}?`, { danger: true, confirmLabel: 'Delete' })) remove.mutate(r.id) }}>
          <Trash2 className="h-4 w-4" />
        </button>
        {detail && opened === r.id && <div className="basis-full pl-7">{detail(r)}</div>}
      </li>
    )
  }

  return (
    <Panel title={view.label} action={<Button size="sm" onClick={() => setEditing('new')}><Plus className="h-3.5 w-3.5" /> Add</Button>}>
      {list.length === 0 ? (
        <div className="rounded-xl border border-dashed border-gray-300 p-4 text-sm text-gray-500 dark:border-gray-700 dark:text-gray-400">
          Nothing here yet. Add one, or tell Cato: <em>“{view.example}”</em>
        </div>
      ) : (
        <ul className="divide-y divide-gray-100 dark:divide-gray-800">
          {top.map(r => [row(r), ...children(r.id).map(c => row(c, true))])}
        </ul>
      )}
      {remove.error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{errorText(remove.error, 'Could not delete it.')}</p>}
      {editing && <RowEditor def={def} path={path} row={editing === 'new' ? undefined : editing} onClose={() => setEditing(null)} onSaved={refresh} />}
    </Panel>
  )
}

function RowEditor({ def, path, row, onClose, onSaved }: { def: CatoFormDef; path: CatoPath; row?: CatoRow; onClose: () => void; onSaved: () => void }) {
  const start = useMemo(() => startValues(def.fields, row), [def, row])
  const [values, setValues] = useState<FormValues>(start)
  const save = useMutation({
    mutationFn: () => row ? catoApi.update(path, row.id, bodyOf(def.fields, values, start)) : catoApi.create(path, bodyOf(def.fields, values)),
    onSuccess: () => { onSaved(); onClose() },
  })
  const needed = missing(def.fields, values)
  return (
    <SlideOver open title={row ? `Edit ${def.noun.toLowerCase()}` : `Add ${def.noun.toLowerCase()}`} onClose={onClose}
      footer={(
        <div className="flex items-center gap-2">
          <Button loading={save.isPending} disabled={needed.length > 0} onClick={() => save.mutate()}>Save</Button>
          <Button variant="ghost" onClick={onClose}>Cancel</Button>
          {needed.length > 0 && <span className="text-xs text-gray-500 dark:text-gray-400">Still needed: {needed.join(', ')}</span>}
        </div>
      )}>
      <CatoFields fields={def.fields} values={values} onChange={(n, v) => setValues(prev => ({ ...prev, [n]: v }))} />
      {save.error && <p role="alert" className="mt-3 text-sm text-red-600 dark:text-red-400">{errorText(save.error, 'Could not save. Check the values and try again.')}</p>}
    </SlideOver>
  )
}
