import { Plus, X } from 'lucide-react'
import { fieldClass } from '@/components/ui/SlideOver'
import type {
  BlueprintCase, BlueprintField, BlueprintSummary, BlueprintTarget, BpGraph, BpNode, CheckProblem, RuleKind,
} from '@/organization/blueprintTypes'
import {
  RULES, STEP_META, casesOf, excludeChoices, fieldsBefore, fieldsBeside, allFields, gateFields, isHuman, notifyTargetsOf, ruleFor, sendBackChoices,
  setCases, setConfig, targetOf, updateStep, unitRule, type KnownField,
} from '@/organization/model/blueprint'
import { Check, FieldsEditor } from './FieldsEditor'
import { TargetEditor, type OrgChoices } from './TargetEditor'

interface Props {
  node: BpNode
  graph: BpGraph
  startForm: BlueprintField[]
  handBack: BlueprintField[]
  org: OrgChoices
  /** Published team blueprints, for a stage that opens one. */
  teamBlueprints: BlueprintSummary[]
  problems?: CheckProblem[]
  readOnly?: boolean
  /** A change to the route, as one undo step; a key joins changes made in a row. */
  onEdit: (next: BpGraph, key?: string) => void
  onStartForm: (fields: BlueprintField[]) => void
  onHandBack: (fields: BlueprintField[]) => void
}

const strings = (v: unknown): string[] => (Array.isArray(v) ? v.filter((x): x is string => typeof x === 'string') : [])

/**
 * The side panel of the step that is selected: who it is for and how it is given out, what it needs and
 * returns, where it can send back to. Start holds the start form and Hand back the hand-back contract.
 */
export function StepPanel({ node, graph, startForm, handBack, org, teamBlueprints, problems, readOnly, onEdit, onStartForm, onHandBack }: Props) {
  const meta = STEP_META[node.kind]
  const cfg = (patch: Record<string, unknown>, key?: string) => onEdit(setConfig(graph, node.id, patch), key ?? `cfg:${node.id}:${Object.keys(patch).join(',')}`)
  const known = allFields(graph, startForm)
  const humans = graph.nodes.filter(n => isHuman(n.kind)).map(n => ({ id: n.id, label: n.label || n.id }))
  const errors = problems?.filter(p => p.severity === 'ERROR') ?? []

  return (
    <aside aria-label={`Settings of ${node.label}`} className="space-y-4 rounded-xl border border-gray-200 bg-white p-4 dark:border-gray-800 dark:bg-gray-900">
      <header>
        <p className="text-[11px] font-bold uppercase tracking-wider text-gray-500 dark:text-gray-400">{meta.label}</p>
        <p className="text-xs text-gray-500 dark:text-gray-400">{meta.desc}</p>
      </header>

      {errors.length > 0 && (
        <ul role="alert" aria-label="Things to fix in this step" className="space-y-1 rounded-lg bg-red-50 p-2.5 text-xs text-red-700 dark:bg-red-950/40 dark:text-red-300">
          {errors.map((p, i) => <li key={i}>{p.message}</li>)}
        </ul>
      )}

      {node.kind !== 'start' && (
        <label className="flex flex-col gap-1 text-sm font-medium text-gray-700 dark:text-gray-300">Name of this step
          <input className={fieldClass} value={node.label} disabled={readOnly} maxLength={80}
            onChange={e => onEdit(updateStep(graph, node.id, { label: e.target.value }), `label:${node.id}`)} />
        </label>
      )}

      {node.kind === 'start' && (
        <Section title="Start form" hint="The fields the poster fills in. Steps can ask for them.">
          <FieldsEditor label="Start form" fields={startForm} onChange={onStartForm} readOnly={readOnly} steps={humans} />
        </Section>
      )}

      {node.kind === 'hand_back' && (
        <Section title="Hand-back contract" hint="The fields the poster receives at the end. Every Hand back step shares this list.">
          <FieldsEditor label="Hand-back contract" fields={handBack} onChange={onHandBack} readOnly={readOnly} steps={humans} />
        </Section>
      )}

      {isHuman(node.kind) && (
        <Who node={node} org={org} fields={known} readOnly={readOnly}
          onTarget={t => cfg({ target: t, rule: ruleFor(t.kind, node.config.rule as string | undefined) }, `cfg:${node.id}:target`)}
          onRule={r => cfg({ rule: r })}
          onPositions={ids => cfg({ positions: ids.length ? ids : undefined })} />
      )}

      {node.kind === 'stage' && (
        <>
          <Section title="Not the person who held" hint="Keeps a review away from whoever did an earlier step. If nobody else qualifies, it goes to the head with a note.">
            <PickList options={excludeChoices(graph, node.id)} chosen={strings(node.config.exclude)} readOnly={readOnly}
              empty="There is no other step yet." onChange={v => cfg({ exclude: v.length ? v : undefined })} label="Not the person who held" />
          </Section>
          <Needs node={node} graph={graph} startForm={startForm} readOnly={readOnly} onChange={cfg} />
          <Section title="Returns" hint="What this step must hand back. Hand back stays off until every required field is filled.">
            <FieldsEditor label="Returns" fields={Array.isArray(node.config.returns) ? node.config.returns as BlueprintField[] : []}
              onChange={fields => cfg({ returns: fields }, `cfg:${node.id}:returns`)} readOnly={readOnly} steps={humans} addLabel="Add a field to return" />
          </Section>
          <Section title="Checklist" hint="Things the holder ticks before handing back.">
            <TextList label="Checklist" items={strings(node.config.checklist)} readOnly={readOnly} placeholder="A thing to check"
              onChange={items => cfg({ checklist: items })} />
          </Section>
        </>
      )}

      {node.kind === 'gate' && (
        <Section title="What it hands back" hint="A decision and a comment. Nobody decides an approval step on a job they posted or that is about them.">
          <ul className="space-y-0.5 font-mono text-xs text-gray-600 dark:text-gray-400">
            {gateFields(node.id).map(f => <li key={f.key}>{f.key} <span className="text-gray-400">({f.label})</span></li>)}
          </ul>
        </Section>
      )}

      {isHuman(node.kind) && (
        <>
          <Section title="Can send back to" hint="Earlier steps on its own path, or Start. A send back needs a reason; every step between is opened again.">
            <PickList options={sendBackChoices(graph, node.id)} chosen={strings(node.config.sendBackTo)} readOnly={readOnly}
              empty="Nothing comes before this step yet." onChange={v => cfg({ sendBackTo: v })} label="Can send back to" />
          </Section>
          <Section title="Attempt limit" hint="At the limit, send back is refused and the head of the blueprint’s team is told.">
            <input type="number" min={1} max={50} aria-label="Attempt limit" className={`${fieldClass} w-28`} disabled={readOnly}
              placeholder="5" value={typeof node.config.maxAttempts === 'number' ? node.config.maxAttempts : ''}
              onChange={e => cfg({ maxAttempts: e.target.value ? Math.max(1, Math.min(50, Number(e.target.value))) : undefined })} />
            {typeof node.config.maxAttempts !== 'number' && <span className="text-xs text-gray-500 dark:text-gray-400"> 5 is Jizza’s default.</span>}
          </Section>
        </>
      )}

      {node.kind === 'stage' && (
        <TeamBlueprint node={node} teamBlueprints={teamBlueprints} readOnly={readOnly} onChange={id => cfg({ teamBlueprintId: id })} />
      )}

      {node.kind === 'choose_path' && (
        <Section title="Cases" hint="The first case that holds is taken; otherwise the default path. A condition may read only start.<key>, record.<key> and job.priority.">
          <CasesEditor cases={casesOf(node)} readOnly={readOnly} onChange={cases => onEdit(setCases(graph, node.id, cases), `cases:${node.id}`)} />
        </Section>
      )}

      {node.kind === 'notify' && (
        <Section title="Whom to tell" hint="Seats or teams. It tells them once and carries on at once.">
          <NotifyEditor node={node} org={org} fields={known} readOnly={readOnly} onChange={to => cfg({ to })} />
        </Section>
      )}

      {node.kind === 'side_by_side' && <p className="text-xs text-gray-500 dark:text-gray-400">Wire each exit to a step; a new exit appears as you use the last one. Every path must reach a Wait for all or a Hand back.</p>}
      {node.kind === 'wait_for_all' && <p className="text-xs text-gray-500 dark:text-gray-400">Waits for ever: every path that leads here must finish. A path a Choose path did not take counts as finished.</p>}
    </aside>
  )
}

function Section({ title, hint, children }: { title: string; hint?: string; children: React.ReactNode }) {
  return (
    <section className="space-y-1.5" aria-label={title}>
      <h3 className="text-sm font-semibold text-gray-900 dark:text-gray-100">{title}</h3>
      {hint && <p className="text-xs text-gray-500 dark:text-gray-400">{hint}</p>}
      {children}
    </section>
  )
}

/** A target, the rule that picks the person, and the positions that may claim from a queue. */
function Who({ node, org, fields, readOnly, onTarget, onRule, onPositions }: {
  node: BpNode; org: OrgChoices; fields: KnownField[]; readOnly?: boolean
  onTarget: (t: BlueprintTarget) => void; onRule: (r: RuleKind) => void; onPositions: (ids: string[]) => void
}) {
  const target = targetOf(node)
  const rule = node.config.rule as string | undefined
  const seatKind = target && ['seat', 'poster_manager', 'person_in_field', 'manager_of_person_in_field'].includes(target.kind)
  const rules = RULES.filter(r => (target?.kind === 'routing_table' ? true : seatKind ? r.value === 'seat_holder' : target ? r.value !== 'seat_holder' : true))
  const active = org.positions.filter(p => p.status === 'active')
  const queue = rule === 'team_queue'
  return (
    <>
      <Section title="Who it is for" hint="A seat, a team, the poster’s manager, a field of the job, or a routing table.">
        <TargetEditor value={target} onChange={onTarget} org={org} fields={fields} readOnly={readOnly} />
      </Section>
      <Section title="How it is given out">
        <select aria-label="Assignment rule" className={fieldClass} disabled={readOnly || !target} value={unitRule(rule) || rule === 'seat_holder' ? rule : ''}
          onChange={e => onRule(e.target.value as RuleKind)}>
          {!rule && <option value="">Choose a rule</option>}
          {rules.map(r => <option key={r.value} value={r.value}>{r.label}</option>)}
        </select>
        {rule && <p className="text-xs text-gray-500 dark:text-gray-400">{RULES.find(r => r.value === rule)?.help}</p>}
        {queue && (
          <div className="mt-1">
            <p className="mb-1 text-xs font-medium text-gray-600 dark:text-gray-400">Job titles that may claim it</p>
            <PickList options={active.map(p => ({ id: p.id, label: p.name }))} chosen={strings(node.config.positions)} readOnly={readOnly}
              empty="There are no job titles yet." onChange={onPositions} label="Job titles that may claim it" />
          </div>
        )}
      </Section>
    </>
  )
}

/** The required fields that come before the step, to need; and fields from steps beside it, to look at as a draft. */
function Needs({ node, graph, startForm, readOnly, onChange }: {
  node: BpNode; graph: BpGraph; startForm: BlueprintField[]; readOnly?: boolean; onChange: (patch: Record<string, unknown>) => void
}) {
  const before = fieldsBefore(graph, startForm, node.id).filter(k => k.field.required)
  const beside = fieldsBeside(graph, startForm, node.id)
  const needs = strings(node.config.needs)
  const hints = strings(node.config.draftHints)
  const label = (k: KnownField) => `${k.field.label || k.field.key} (${k.from})`
  return (
    <Section title="Needs" hint="Required fields from the start form or an earlier step. Only required fields can be needs.">
      <PickList options={before.map(k => ({ id: k.field.key, label: label(k) }))} chosen={needs} readOnly={readOnly}
        empty="No required field comes before this step yet." onChange={v => onChange({ needs: v })} label="Needs" />
      {beside.length > 0 && (
        <div className="mt-2">
          <p className="mb-1 text-xs font-medium text-gray-600 dark:text-gray-400">Look at a draft from a step beside it</p>
          <PickList options={beside.map(k => ({ id: k.field.key, label: label(k) }))} chosen={hints} readOnly={readOnly}
            empty="" onChange={v => onChange({ draftHints: v.length ? v : undefined })} label="Draft from a step beside it" />
        </div>
      )}
    </Section>
  )
}

/** Tick any of a list. A chosen id that is no longer on offer is still shown, so it can be unticked. */
export function PickList({ options, chosen, onChange, readOnly, empty, label }: {
  options: { id: string; label: string }[]; chosen: string[]; onChange: (v: string[]) => void; readOnly?: boolean; empty: string; label: string
}) {
  const stale = chosen.filter(c => !options.some(o => o.id === c))
  const all = [...options, ...stale.map(id => ({ id, label: `${id} (not available)` }))]
  if (all.length === 0) return empty ? <p className="text-xs text-gray-500 dark:text-gray-400">{empty}</p> : null
  return (
    <div role="group" aria-label={label} className="flex flex-col gap-1 text-xs text-gray-700 dark:text-gray-300">
      {all.map(o => (
        <Check key={o.id} label={o.label} checked={chosen.includes(o.id)} disabled={readOnly}
          onChange={v => onChange(v ? [...chosen, o.id] : chosen.filter(c => c !== o.id))} />
      ))}
    </div>
  )
}

export function TextList({ label, items, onChange, readOnly, placeholder }: {
  label: string; items: string[]; onChange: (items: string[]) => void; readOnly?: boolean; placeholder: string
}) {
  return (
    <div role="group" aria-label={label} className="space-y-1.5">
      {items.map((t, i) => (
        <div key={i} className="flex items-center gap-1.5">
          <input aria-label={`${label} ${i + 1}`} className={fieldClass} value={t} disabled={readOnly} maxLength={200} placeholder={placeholder}
            onChange={e => onChange(items.map((x, j) => (j === i ? e.target.value : x)))} />
          {!readOnly && (
            <button type="button" aria-label={`Remove ${label.toLowerCase()} ${i + 1}`} onClick={() => onChange(items.filter((_, j) => j !== i))}
              className="text-gray-400 hover:text-red-600"><X className="h-4 w-4" /></button>
          )}
        </div>
      ))}
      {!readOnly && (
        <button type="button" onClick={() => onChange([...items, ''])}
          className="inline-flex items-center gap-1.5 text-xs font-medium text-gray-700 hover:text-brand-700 dark:text-gray-300">
          <Plus className="h-3.5 w-3.5" />Add a line
        </button>
      )}
    </div>
  )
}

/** The cases of a Choose path: a label and a condition each. A case keeps its id when its label changes. */
export function CasesEditor({ cases, onChange, readOnly }: { cases: BlueprintCase[]; onChange: (c: BlueprintCase[]) => void; readOnly?: boolean }) {
  const add = () => {
    const taken = new Set(cases.map(c => c.id))
    let n = cases.length + 1
    while (taken.has(`case${n}`)) n++
    onChange([...cases, { id: `case${n}`, label: `Case ${n}`, condition: '' }])
  }
  return (
    <div className="space-y-2" role="group" aria-label="Cases">
      {cases.map((c, i) => (
        <div key={c.id} className="space-y-1.5 rounded-lg border border-gray-200 p-2.5 dark:border-gray-700" role="group" aria-label={`Case ${i + 1}`}>
          <div className="flex items-center gap-1.5">
            <input aria-label={`Case ${i + 1} name`} className={fieldClass} value={c.label} disabled={readOnly} maxLength={60}
              onChange={e => onChange(cases.map((x, j) => (j === i ? { ...x, label: e.target.value } : x)))} />
            {!readOnly && cases.length > 1 && (
              <button type="button" aria-label={`Remove case ${i + 1}`} onClick={() => onChange(cases.filter((_, j) => j !== i))}
                className="text-gray-400 hover:text-red-600"><X className="h-4 w-4" /></button>
            )}
          </div>
          <input aria-label={`Case ${i + 1} condition`} className={`${fieldClass} font-mono`} value={c.condition} disabled={readOnly}
            placeholder="record.needs_backend == 'yes'"
            onChange={e => onChange(cases.map((x, j) => (j === i ? { ...x, condition: e.target.value } : x)))} />
        </div>
      ))}
      <p className="text-xs text-gray-500 dark:text-gray-400">Everything else takes the otherwise path.</p>
      {!readOnly && (
        <button type="button" onClick={add}
          className="inline-flex items-center gap-1.5 text-xs font-medium text-gray-700 hover:text-brand-700 dark:text-gray-300">
          <Plus className="h-3.5 w-3.5" />Add a case
        </button>
      )}
    </div>
  )
}

/** The seats and units a Notify step tells. */
function NotifyEditor({ node, org, fields, readOnly, onChange }: {
  node: BpNode; org: OrgChoices; fields: KnownField[]; readOnly?: boolean; onChange: (to: BlueprintTarget[]) => void
}) {
  const to = notifyTargetsOf(node)
  return (
    <div className="space-y-2" role="group" aria-label="Whom to tell">
      {to.map((t, i) => (
        <div key={i} className="flex items-start gap-1.5">
          <div className="min-w-0 flex-1">
            <TargetEditor label={`Tell ${i + 1}`} value={t} kinds={['seat', 'unit']} headOption org={org} fields={fields} readOnly={readOnly}
              onChange={next => onChange(to.map((x, j) => (j === i ? next : x)))} />
          </div>
          {!readOnly && (
            <button type="button" aria-label={`Remove tell ${i + 1}`} onClick={() => onChange(to.filter((_, j) => j !== i))}
              className="mt-2 text-gray-400 hover:text-red-600"><X className="h-4 w-4" /></button>
          )}
        </div>
      ))}
      {!readOnly && (
        <button type="button" onClick={() => onChange([...to, { kind: 'unit' }])}
          className="inline-flex items-center gap-1.5 text-xs font-medium text-gray-700 hover:text-brand-700 dark:text-gray-300">
          <Plus className="h-3.5 w-3.5" />Add a seat or team
        </button>
      )}
    </div>
  )
}

/** Only published team blueprints of the stage's target unit can be opened by it. */
function TeamBlueprint({ node, teamBlueprints, readOnly, onChange }: {
  node: BpNode; teamBlueprints: BlueprintSummary[]; readOnly?: boolean; onChange: (id: string | undefined) => void
}) {
  const target = targetOf(node)
  const unitId = target?.kind === 'unit' ? target.unitId : undefined
  const current = typeof node.config.teamBlueprintId === 'string' ? node.config.teamBlueprintId : ''
  const options = teamBlueprints.filter(b => b.kind === 'team' && b.status === 'published' && b.ownerUnitId === unitId)
  const missing = !!current && !options.some(o => o.id === current)
  return (
    <Section title="Team blueprint" hint="The step starts a sub-job on that team’s own blueprint. What this step needs goes in; that blueprint’s result comes back as this step’s result.">
      {!unitId && !current
        ? <p className="text-xs text-gray-500 dark:text-gray-400">Choose a team as the target first. Only that team’s published team blueprints can be opened.</p>
        : (
          <select aria-label="Team blueprint" className={fieldClass} disabled={readOnly} value={current}
            onChange={e => onChange(e.target.value || undefined)}>
            <option value="">None, the team does the work itself</option>
            {options.map(b => <option key={b.id} value={b.id}>{b.name} (v{b.currentVersion})</option>)}
            {missing && <option value={current}>A team blueprint that is not available</option>}
          </select>
        )}
      {missing && <p role="alert" className="text-xs text-red-600 dark:text-red-400">That team blueprint is not published for this team. Choose another, or none.</p>}
      {unitId && options.length === 0 && !missing && <p className="text-xs text-gray-500 dark:text-gray-400">This team has no published team blueprint yet.</p>}
    </Section>
  )
}
