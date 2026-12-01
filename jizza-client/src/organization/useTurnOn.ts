import { useNavigate } from 'react-router-dom'
import { useAuthorization } from '@/auth/useAuthorization'
import { PERMISSIONS } from '@/lib/permissions'
import { useOrgActions } from './useOrgActions'

/** Where a person who may install packs goes once Blueprints is on: the fastest start is a template (spec 1, principle 8). */
export const TEMPLATES_PATH = '/blueprints/templates'

/**
 * Turns Blueprints on for the active account. Someone whose role may install template packs (Owner,
 * Admin) is then taken to Templates, so a new organization or family starts from a pack instead of an
 * empty chart; anyone else stays where they are.
 */
export function useTurnOn() {
  const navigate = useNavigate()
  const { data: snapshot } = useAuthorization()
  const { enable } = useOrgActions()
  const toTemplates = snapshot?.permissions.includes(PERMISSIONS.ORG_TEMPLATES_INSTALL) ?? false
  return {
    turnOn: () => enable.mutate(undefined, { onSuccess: () => { if (toTemplates) navigate(TEMPLATES_PATH) } }),
    enabling: enable.isPending,
    error: enable.error,
    canEnable: snapshot?.permissions.includes(PERMISSIONS.ORG_SETTINGS_MANAGE) ?? false,
  }
}
