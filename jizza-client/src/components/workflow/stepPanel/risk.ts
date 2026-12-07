import type { ActionType } from '@/types'
import type { CanvasNode } from '../canvasModel'

/**
 * What a step can do to the world, as your guardrails see it. Device and web steps take it from the
 * action catalog, MCP tools from the tool (a tool that doesn't say counts as moving money, as the
 * engine treats it), web addresses from the method. Agents and jobs are decided by your guardrails
 * at run time; modules do what their own steps do. Steps that only work inside Jizza have none.
 */
export type Risk = ActionType | 'GUARD' | 'CHILD'

export const RISKS: Record<Risk, { label: string; className: string; hint: string }> = {
  READ: { label: 'Reads only', className: 'bg-gray-100 text-gray-700 dark:bg-gray-800 dark:text-gray-300', hint: 'Looks at things without changing them.' },
  DRAFT: { label: 'Drafts', className: 'bg-gray-100 text-gray-700 dark:bg-gray-800 dark:text-gray-300', hint: 'Prepares something without sending it.' },
  CREATE: { label: 'Creates', className: 'bg-blue-50 text-blue-800 dark:bg-blue-500/15 dark:text-blue-200', hint: 'Adds something new.' },
  UPDATE: { label: 'Updates', className: 'bg-amber-50 text-amber-800 dark:bg-amber-500/15 dark:text-amber-200', hint: 'Changes something that exists.' },
  DELETE: { label: 'Deletes', className: 'bg-red-50 text-red-800 dark:bg-red-500/15 dark:text-red-200', hint: 'Removes something.' },
  SEND: { label: 'Sends', className: 'bg-orange-50 text-orange-800 dark:bg-orange-500/15 dark:text-orange-200', hint: 'Sends something to someone else.' },
  MONEY: { label: 'Moves money', className: 'bg-red-700 text-white', hint: 'Pays, transfers or buys.' },
  GUARD: { label: 'Guardrails decide', className: 'bg-violet-50 text-violet-800 dark:bg-violet-500/15 dark:text-violet-200', hint: 'Each thing it does is checked against your guardrails when it runs.' },
  CHILD: { label: 'As its workflow does', className: 'bg-violet-50 text-violet-800 dark:bg-violet-500/15 dark:text-violet-200', hint: 'Its own steps carry their own risk.' },
}

const METHOD_RISK: Record<string, ActionType> = { GET: 'READ', POST: 'CREATE', PUT: 'UPDATE', PATCH: 'UPDATE', DELETE: 'DELETE' }

export function riskOf(node: Pick<CanvasNode, 'type' | 'config'>, known: { actionType?: ActionType | null; toolTyped?: boolean } = {}): Risk | undefined {
  switch (node.type) {
    case 'DEVICE_ACTION': return known.actionType ?? undefined
    case 'MCP_TOOL': return node.config.tool ? (known.actionType ?? (known.toolTyped === false ? 'MONEY' : undefined)) : undefined
    case 'CONNECTOR_TOOL': return known.actionType ?? undefined
    case 'HTTP_REQUEST': return METHOD_RISK[typeof node.config.method === 'string' ? node.config.method : 'POST'] ?? 'SEND'
    case 'NOTIFY': return 'SEND'
    case 'AGENT_STEP': case 'ORG_JOB': return 'GUARD'
    case 'SUB_WORKFLOW': case 'FOR_EACH': return 'CHILD'
    default: return undefined
  }
}
