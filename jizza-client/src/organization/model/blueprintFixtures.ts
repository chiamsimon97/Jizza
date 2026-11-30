import type {
  BlueprintDetail, BlueprintField, BlueprintSummary, BlueprintVersion, BpEdge, BpNode, CheckProblem,
} from '@/organization/blueprintTypes'

/** Feature idea and Engineering delivery of Appendix A, drawn against the units of {@link acmeTree}. */

export const field = (key: string, type: BlueprintField['type'] = 'text', required = true, extra: Partial<BlueprintField> = {}): BlueprintField =>
  ({ key, label: key.replace(/_/g, ' '), type, required, ...extra })

export const node = (id: string, kind: BpNode['kind'], label: string, config: Record<string, unknown> = {}): BpNode => ({ id, kind, label, config })
export const edge = (from: string, to: string, branch: string | null = null): BpEdge => ({ from, to, branch })

export const stage = (id: string, label: string, unitId: string, rule: string, extra: Record<string, unknown> = {}): BpNode =>
  node(id, 'stage', label, { target: { kind: 'unit', unitId }, rule, needs: [], returns: [], checklist: [], sendBackTo: [], ...extra })

export const FEATURE_START: BlueprintField[] = [field('what'), field('why', 'long_text'), field('product')]
export const FEATURE_HAND_BACK: BlueprintField[] = [
  field('priority', 'choice', true, { choices: ['P1', 'P2', 'P3'] }), field('user_stories', 'number'), field('build_link', 'link'),
  field('release_version'), field('known_limits', 'long_text', false),
]

/** Start, PM, Side by side (BA and UI), Wait for all, Engineering, Hand back. Side by side's paths arrive unnamed, as the server sends them. */
export function featureGraph() {
  return {
    nodes: [
      node('start', 'start', 'Start'),
      stage('pm', 'PM', 'u-eng', 'team_queue', { needs: ['what', 'why'], returns: [field('priority', 'choice', true, { choices: ['P1', 'P2', 'P3'] })], sendBackTo: ['start'], positions: ['p-lead'] }),
      node('s1', 'side_by_side', 'Side by side'),
      stage('ba', 'BA', 'u-back', 'least_busy', { needs: ['what'], returns: [field('user_stories', 'number')], sendBackTo: ['pm'] }),
      stage('ui', 'UI', 'u-back', 'round_robin', { needs: ['what'], returns: [field('screens', 'number')], sendBackTo: ['pm'] }),
      node('w1', 'wait_for_all', 'Wait for all'),
      stage('eng', 'Engineering', 'u-eng', 'head_of_unit', {
        needs: ['user_stories', 'screens'], returns: [field('build_link', 'link'), field('release_version')], sendBackTo: ['ba', 'ui'],
      }),
      node('done', 'hand_back', 'Hand back'),
    ],
    edges: [edge('start', 'pm'), edge('pm', 's1'), edge('s1', 'ba'), edge('s1', 'ui'), edge('ba', 'w1'), edge('ui', 'w1'), edge('w1', 'eng'), edge('eng', 'done')],
  }
}

export const summary = (extra: Partial<BlueprintSummary> = {}): BlueprintSummary => ({
  id: 'bp-feature', name: 'Feature idea', description: 'From a product idea to a shipped build.', kind: 'company', status: 'published',
  currentVersion: 4, ownerUnitId: 'u-root', ownerUnitName: 'Acme Soft', numberPrefix: 'JOB', allowConfidential: false,
  hasDraft: false, canEdit: true, canPublish: true, canStart: true, updatedAt: '2026-11-20T10:00:00Z', ...extra,
})

export const version = (n: number, extra: Partial<BlueprintVersion> = {}): BlueprintVersion => ({
  version: n, graph: featureGraph(), startForm: FEATURE_START, handBack: FEATURE_HAND_BACK, defaults: {},
  publishedAt: '2026-11-20T10:00:00Z', publishedByName: 'Asha Rao', checkReport: { problems: [] }, ...extra,
})

export const detail = (extra: Partial<BlueprintDetail> = {}): BlueprintDetail => ({
  summary: summary(), startRule: { positions: [], units: [], everyoneInScope: true }, draft: null, published: version(4), ...extra,
})

export const problem = (extra: Partial<CheckProblem> = {}): CheckProblem => ({
  severity: 'ERROR', code: 'hand_back_missing', node: 'done', field: 'release_version',
  path: ['Start', 'PM', 'Side by side', 'Wait for all', 'Engineering', 'Hand back'],
  message: 'The hand-back promises \'release_version\', but no path fills it.', ...extra,
})
