import type { CanvasNode } from '../canvasModel'

/** The family a step belongs to; it sets the colour of the step's header tile. */
export type Category = 'start' | 'web' | 'apps' | 'ai' | 'logic' | 'data' | 'people' | 'devices' | 'reuse'

export const CATEGORIES: Record<Category, { label: string; tile: string; text: string; soft: string }> = {
  start: { label: 'Start', tile: 'bg-gray-900 text-white dark:bg-gray-100 dark:text-gray-900', text: 'text-gray-900 dark:text-gray-100', soft: 'bg-gray-50 dark:bg-gray-800/40' },
  web: { label: 'Web automation', tile: 'bg-blue-600 text-white', text: 'text-blue-700 dark:text-blue-300', soft: 'bg-blue-50/70 dark:bg-blue-500/10' },
  apps: { label: 'Apps & services', tile: 'bg-teal-700 text-white', text: 'text-teal-700 dark:text-teal-300', soft: 'bg-teal-50/70 dark:bg-teal-500/10' },
  ai: { label: 'AI', tile: 'bg-violet-600 text-white', text: 'text-violet-700 dark:text-violet-300', soft: 'bg-violet-50/70 dark:bg-violet-500/10' },
  logic: { label: 'Logic', tile: 'bg-green-700 text-white', text: 'text-green-700 dark:text-green-300', soft: 'bg-green-50/70 dark:bg-green-500/10' },
  data: { label: 'Data', tile: 'bg-amber-700 text-white', text: 'text-amber-800 dark:text-amber-300', soft: 'bg-amber-50/70 dark:bg-amber-500/10' },
  people: { label: 'People', tile: 'bg-pink-700 text-white', text: 'text-pink-700 dark:text-pink-300', soft: 'bg-pink-50/70 dark:bg-pink-500/10' },
  devices: { label: 'Devices', tile: 'bg-slate-600 text-white', text: 'text-slate-700 dark:text-slate-300', soft: 'bg-slate-50/70 dark:bg-slate-500/10' },
  reuse: { label: 'Reuse', tile: 'bg-indigo-700 text-white', text: 'text-indigo-700 dark:text-indigo-300', soft: 'bg-indigo-50/70 dark:bg-indigo-500/10' },
}

export function categoryOf(node: Pick<CanvasNode, 'type' | 'config'>): Category {
  switch (node.type) {
    case 'TRIGGER': return 'start'
    case 'DEVICE_ACTION': return node.config.preset === 'web' ? 'web' : 'devices'
    case 'CONNECTOR_TOOL': case 'MCP_TOOL': case 'HTTP_REQUEST': return 'apps'
    case 'AGENT_STEP': case 'ORG_JOB': return 'ai'
    case 'TRANSFORM': case 'SET_VARIABLE': case 'STORAGE': case 'SCRIPT': return 'data'
    case 'APPROVAL': case 'HUMAN_INTERVENTION': case 'NOTIFY': return 'people'
    case 'SUB_WORKFLOW': case 'FOR_EACH': return 'reuse'
    default: return 'logic'
  }
}
