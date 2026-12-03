import type { AuthorizationSnapshot } from '@/types'

export function isOrganization(snapshot: AuthorizationSnapshot | undefined): boolean {
  return snapshot?.activeWorkspace.type === 'ORGANIZATION'
}

/** A Family account: members only, with no Chat, no Agents and no organization pages. */
export function isFamily(snapshot: AuthorizationSnapshot | undefined): boolean {
  return snapshot?.activeWorkspace.type === 'FAMILY'
}

/** Whether the account has members, roles and invitations: an Organization or a Family. */
export function hasMembers(snapshot: AuthorizationSnapshot | undefined): boolean {
  return isOrganization(snapshot) || isFamily(snapshot)
}

/**
 * Whether the account menu offers to create an Organization or a Family. A person owns at most one
 * of each; the server says so in the snapshot, and an older server is read from the account list.
 */
export function canCreateAccount(snapshot: AuthorizationSnapshot | undefined, kind: 'organization' | 'family'): boolean {
  if (!snapshot) return false
  const flag = kind === 'organization' ? snapshot.canCreateOrganization : snapshot.canCreateFamily
  if (flag !== undefined) return flag
  const type = kind === 'organization' ? 'ORGANIZATION' : 'FAMILY'
  return !snapshot.workspaces.some(w => w.type === type && w.role === 'OWNER')
}

/** Where an account opens: Chat for Individual, the Family home for a Family, Members (or the Inbox) for an Organization. */
export function accountHome(snapshot: AuthorizationSnapshot | undefined): string {
  if (!snapshot || !hasMembers(snapshot)) return '/chat'
  if (isFamily(snapshot)) return '/family'
  return snapshot.permissions.includes('members_view') ? '/members' : '/notifications'
}
