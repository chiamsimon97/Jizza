import { type FormEvent, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { KeyRound, LogOut, Send, UserPlus, Users } from 'lucide-react'
import { workspacesApi } from '@/api/workspaces'
import { listingApi } from '@/api/listings'
import { isFamily, useAuthorization } from '@/auth/useAuthorization'
import { usePermission } from '@/auth/usePermission'
import { applySnapshot } from '@/auth/useSwitchAccount'
import { Can } from '@/auth/Can'
import { PERMISSIONS, ROLE_LABELS } from '@/lib/permissions'
import { PageHeader } from '@/components/ui/PageHeader'
import { Card } from '@/components/ui/Card'
import { Badge } from '@/components/ui/Badge'
import { Button } from '@/components/ui/Button'
import { Input } from '@/components/ui/Input'
import { Spinner } from '@/components/ui/Spinner'
import { Dialog } from '@/components/ui/Dialog'
import { Field, fieldClass } from '@/components/ui/SlideOver'
import { BlueprintsSetupCard } from '@/organization/components/BlueprintsSetupCard'
import type { Invitation, InvitationStatus, JoinRequest, Member, WorkspaceRole } from '@/types'
import { confirmAction } from '@/components/ui/confirm'

const MEMBERS_KEY = ['workspace', 'members']
const INVITATIONS_KEY = ['workspace', 'invitations']
const JOIN_REQUESTS_KEY = ['organization', 'join-requests']

function errorText(err: unknown) {
  return err instanceof Error ? err.message : 'That did not work'
}

function formatDate(value: string) {
  return new Date(value).toLocaleDateString()
}

/**
 * A role's name in this account. A Family has Owner, Admin and Member: its User role reads as
 * "Member", and it has no Developer role (the server never offers it there).
 */
function useRoleLabel(): (role: WorkspaceRole) => string {
  const { data: snapshot } = useAuthorization()
  const family = isFamily(snapshot)
  return role => (family && role === 'USER' ? 'Member' : ROLE_LABELS[role])
}

/** Roles a Family can hold: never Developer, even if an answer lists it. */
function forAccount(roles: WorkspaceRole[], family: boolean): WorkspaceRole[] {
  return family ? roles.filter(r => r !== 'DEVELOPER') : roles
}

const STATUS_BADGE: Record<InvitationStatus, { label: string; variant: 'default' | 'success' | 'warning' | 'danger' | 'info' }> = {
  PENDING:  { label: 'Pending',  variant: 'info' },
  ACCEPTED: { label: 'Accepted', variant: 'success' },
  DECLINED: { label: 'Declined', variant: 'danger' },
  REVOKED:  { label: 'Revoked',  variant: 'default' },
  EXPIRED:  { label: 'Expired',  variant: 'warning' },
}

/** The active organization's or Family's members and membership requests (flow B). */
export function MembersPage() {
  const qc = useQueryClient()
  const navigate = useNavigate()
  const { data: snapshot } = useAuthorization()
  const [adding, setAdding] = useState(false)
  const [notice, setNotice] = useState('')

  const leave = useMutation({
    mutationFn: () => workspacesApi.leave(),
    onSuccess: personal => {
      applySnapshot(qc, personal)
      navigate('/chat', { replace: true })
    },
  })

  const family = isFamily(snapshot)
  const kind = family ? 'Family' : 'organization'
  const orgName = snapshot?.activeWorkspace.name ?? `this ${kind}`
  const isOwner = snapshot?.role === 'OWNER'

  return (
    <div className="page">
      <PageHeader icon={Users} title="Members"
        description={family
          ? `Who is in ${orgName}, their roles, and the requests sent to join. Health sharing is done from the Health tab of Vita in each person's own account.`
          : `Who belongs to ${orgName}, their roles, and the requests sent to join.`}
        actions={
          <Can permission={PERMISSIONS.MEMBERS_INVITE}>
            <Button size="sm" onClick={() => { setNotice(''); setAdding(true) }}><UserPlus className="h-4 w-4" />Invite someone</Button>
          </Can>
        } />

      {notice && (
        <p className="mb-4 rounded-lg bg-green-50 px-3 py-2 text-sm text-green-700 dark:bg-green-950/40 dark:text-green-300">{notice}</p>
      )}

      <BlueprintsSetupCard family={family} />

      <div className="grid max-w-5xl grid-cols-[minmax(0,1fr)] gap-6">
        <MembersTable kind={kind} />
        <RequestsSection onSent={setNotice} />
        {!family && (
          <Can permission={PERMISSIONS.MEMBERS_INVITE}>
            <JoinRequestsSection onAnswered={setNotice} />
          </Can>
        )}

        {snapshot && isOwner && (
          <OwnerLeaveCard kind={kind} orgName={orgName} family={family} onTransferred={setNotice} />
        )}
        {snapshot && !isOwner && (
          <Card padding="lg">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div>
                <h2 className="font-semibold text-gray-900 dark:text-gray-100">Leave {family ? 'the Family' : 'organization'}</h2>
                <p className="text-sm text-gray-500 dark:text-gray-400">You will lose access to {orgName} until someone adds you again.</p>
              </div>
              <Button size="sm" variant="danger" loading={leave.isPending} onClick={() => {
                void confirmAction(`Leave ${orgName}?`, { confirmLabel: 'Leave', danger: true }).then(ok => { if (ok) leave.mutate() })
              }}><LogOut className="h-4 w-4" />Leave {family ? 'the Family' : 'organization'}</Button>
            </div>
            {leave.error && <p className="mt-3 text-sm text-red-500">{errorText(leave.error)}</p>}
          </Card>
        )}
      </div>

      <AddMemberDialog open={adding} onClose={() => setAdding(false)}
        onSent={email => { setAdding(false); setNotice(`Request sent to ${email}.`) }} />
    </div>
  )
}

/**
 * What the Owner sees instead of Leave: they can't leave until they hand the account to an Admin,
 * after which they are an Admin themselves and Leave appears.
 */
function OwnerLeaveCard({ kind, orgName, family, onTransferred }: {
  kind: string; orgName: string; family: boolean; onTransferred: (notice: string) => void
}) {
  const [open, setOpen] = useState(false)
  const what = family ? 'the Family' : 'organization'
  return (
    <Card padding="lg">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="max-w-xl">
          <h2 className="font-semibold text-gray-900 dark:text-gray-100">Leave {what}</h2>
          <p className="text-sm text-gray-500 dark:text-gray-400">
            You're the Owner of {orgName}, so you can't leave yet: it always needs an Owner. Transfer
            ownership to one of its Admins first. You'll become an Admin, and then you can leave.
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          <Can permission={PERMISSIONS.MEMBERS_TRANSFER_OWNERSHIP} mode="disable">
            <Button size="sm" variant="secondary" onClick={() => setOpen(true)}>
              <KeyRound className="h-4 w-4" />Transfer ownership
            </Button>
          </Can>
          <Button size="sm" variant="danger" disabled title="Transfer ownership first">
            <LogOut className="h-4 w-4" />Leave {what}
          </Button>
        </div>
      </div>
      <TransferOwnershipDialog open={open} orgName={orgName} kind={kind}
        onClose={() => setOpen(false)}
        onDone={email => {
          setOpen(false)
          onTransferred(`${email} is now the Owner of ${orgName}. You're an Admin and can leave whenever you like.`)
        }} />
    </Card>
  )
}

/** Choose which Admin becomes the Owner. Only Admins are offered; with none, says to make one first. */
function TransferOwnershipDialog({ open, orgName, kind, onClose, onDone }: {
  open: boolean; orgName: string; kind: string; onClose: () => void; onDone: (email: string) => void
}) {
  const qc = useQueryClient()
  const { data: members, isLoading } = useQuery({ queryKey: MEMBERS_KEY, queryFn: workspacesApi.members, enabled: open })
  const admins = (members ?? []).filter(m => m.role === 'ADMIN' && m.status === 'ACTIVE' && !m.you)
  const [chosen, setChosen] = useState<string | null>(null)
  const transfer = useMutation({
    mutationFn: (admin: Member) => workspacesApi.transferOwnership(admin.id),
    onSuccess: (snapshot, admin) => {
      // Said first: the new snapshot makes the caller an Admin, which takes this dialog away.
      setChosen(null)
      onDone(admin.email)
      applySnapshot(qc, snapshot)
    },
  })

  function close() {
    setChosen(null)
    transfer.reset()
    onClose()
  }

  function submit(e: FormEvent) {
    e.preventDefault()
    const admin = admins.find(a => a.id === chosen)
    if (!admin) return
    transfer.mutate(admin)
  }

  return (
    <Dialog open={open} onClose={close} title="Transfer ownership" size="lg"
      description={`Choose the Admin who becomes the Owner of ${orgName}. You'll become an Admin. Only the new Owner can give it back.`}>
      {isLoading ? (
        <div className="flex justify-center py-6"><Spinner /></div>
      ) : admins.length === 0 ? (
        <div className="flex flex-col gap-4">
          <p className="text-sm text-gray-600 dark:text-gray-300">
            There's no Admin in {orgName} yet. Ownership can only go to an Admin, so first make someone an Admin
            in People on this page, then come back to transfer ownership.
          </p>
          <div className="flex justify-end"><Button type="button" variant="ghost" onClick={close}>Close</Button></div>
        </div>
      ) : (
        <form onSubmit={submit} className="flex flex-col gap-3">
          <fieldset>
            <legend className="mb-2 text-sm font-medium text-gray-700 dark:text-gray-200">Admins of this {kind}</legend>
            <div className="flex flex-col gap-1.5">
              {admins.map(a => (
                <label key={a.id} className="flex cursor-pointer items-center gap-2.5 rounded-lg border border-gray-200 px-3 py-2 text-sm hover:bg-gray-50 dark:border-gray-800 dark:hover:bg-gray-800/60">
                  <input type="radio" name="new-owner" value={a.id} checked={chosen === a.id}
                    onChange={() => setChosen(a.id)} />
                  <span className="text-gray-900 dark:text-gray-100">{a.email}</span>
                </label>
              ))}
            </div>
          </fieldset>
          {transfer.error && <p className="text-sm text-red-500">{errorText(transfer.error)}</p>}
          <div className="mt-1 flex justify-end gap-2">
            <Button type="button" variant="ghost" onClick={close}>Cancel</Button>
            <Button type="submit" loading={transfer.isPending} disabled={!chosen}>Make Owner</Button>
          </div>
        </form>
      )}
    </Dialog>
  )
}

function MembersTable({ kind }: { kind: string }) {
  const qc = useQueryClient()
  const { data: snapshot } = useAuthorization()
  const roleLabel = useRoleLabel()
  const { data: members, isLoading, error } = useQuery({ queryKey: MEMBERS_KEY, queryFn: workspacesApi.members })
  const canModify = usePermission(PERMISSIONS.MEMBERS_MODIFY)
  const canRemove = usePermission(PERMISSIONS.MEMBERS_REMOVE)
  const assignable = forAccount(snapshot?.assignableRoles ?? [], isFamily(snapshot))

  const changeRole = useMutation({
    mutationFn: ({ id, role }: { id: string; role: WorkspaceRole }) => workspacesApi.changeRole(id, role),
    onSettled: () => qc.invalidateQueries({ queryKey: MEMBERS_KEY }),
  })
  const remove = useMutation({
    mutationFn: (id: string) => workspacesApi.removeMember(id),
    onSettled: () => qc.invalidateQueries({ queryKey: MEMBERS_KEY }),
  })

  /** Whether this role could act on the member at all: never the Owner or yourself. */
  const actionable = (m: Member) => m.role !== 'OWNER' && !m.you
  /** A role that holds the permission still can't act on a member above what it may assign. */
  const outranks = (m: Member) => assignable.includes(m.role)

  return (
    <section>
      <h2 className="mb-3 text-lg font-semibold text-gray-900 dark:text-gray-100">People</h2>
      {isLoading && <div className="flex justify-center py-10"><Spinner /></div>}
      {error && <p className="text-sm text-red-500">{errorText(error)}</p>}
      {members && (
        <div className="overflow-x-auto rounded-xl border border-gray-200 dark:border-gray-800">
          <table className="w-full min-w-[640px] text-left text-sm">
            <thead className="bg-gray-50 text-xs uppercase tracking-wider text-gray-500 dark:bg-gray-900 dark:text-gray-400">
              <tr>
                <th className="px-4 py-2.5 font-medium">Email</th>
                <th className="px-4 py-2.5 font-medium">Role</th>
                <th className="px-4 py-2.5 font-medium">Status</th>
                <th className="px-4 py-2.5 font-medium">Joined</th>
                <th className="px-4 py-2.5 font-medium"><span className="sr-only">Actions</span></th>
              </tr>
            </thead>
            <tbody className="divide-y divide-gray-100 bg-white dark:divide-gray-800 dark:bg-gray-950">
              {members.map(m => {
                const showRoleSelect = actionable(m) && (!canModify || outranks(m))
                const showRemove = actionable(m) && (!canRemove || outranks(m))
                const roles = Array.from(new Set<WorkspaceRole>([m.role, ...assignable]))
                return (
                  <tr key={m.id}>
                    <td className="px-4 py-3">
                      <span className="font-medium text-gray-900 dark:text-gray-100">{m.email}</span>
                      {m.you && <Badge variant="info" className="ml-2">You</Badge>}
                    </td>
                    <td className="px-4 py-3">
                      {m.role === 'OWNER' ? (
                        <Badge variant="success">Owner</Badge>
                      ) : showRoleSelect ? (
                        <Can permission={PERMISSIONS.MEMBERS_MODIFY} mode="disable">
                          <select className={`${fieldClass} w-36 py-1.5 disabled:cursor-not-allowed disabled:opacity-60`}
                            aria-label={`Role for ${m.email}`} value={m.role}
                            disabled={changeRole.isPending && changeRole.variables?.id === m.id}
                            onChange={e => changeRole.mutate({ id: m.id, role: e.target.value as WorkspaceRole })}>
                            {roles.map(r => <option key={r} value={r}>{roleLabel(r)}</option>)}
                          </select>
                        </Can>
                      ) : (
                        <span className="text-gray-700 dark:text-gray-300">{roleLabel(m.role)}</span>
                      )}
                    </td>
                    <td className="px-4 py-3">
                      <Badge variant={m.status === 'ACTIVE' ? 'success' : 'warning'}>{m.status === 'ACTIVE' ? 'Active' : 'Suspended'}</Badge>
                    </td>
                    <td className="px-4 py-3 text-gray-500 dark:text-gray-400">{formatDate(m.joinedAt)}</td>
                    <td className="px-4 py-3 text-right">
                      {showRemove && (
                        <Can permission={PERMISSIONS.MEMBERS_REMOVE} mode="disable">
                          <Button size="sm" variant="ghost" loading={remove.isPending && remove.variables === m.id}
                            onClick={() => { void confirmAction(`Remove ${m.email} from the ${kind}?`, { confirmLabel: 'Remove', danger: true }).then(ok => { if (ok) remove.mutate(m.id) }) }}>
                            Remove
                          </Button>
                        </Can>
                      )}
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      )}
      {changeRole.error && <p className="mt-2 text-sm text-red-500">{errorText(changeRole.error)}</p>}
      {remove.error && <p className="mt-2 text-sm text-red-500">{errorText(remove.error)}</p>}
    </section>
  )
}

/** Requests still open, or ones that can be sent again. Accepted ones are members now. */
const SHOWN: InvitationStatus[] = ['PENDING', 'DECLINED', 'EXPIRED']

function RequestsSection({ onSent }: { onSent: (notice: string) => void }) {
  const qc = useQueryClient()
  const roleLabel = useRoleLabel()
  const { data, isLoading, error } = useQuery({ queryKey: INVITATIONS_KEY, queryFn: workspacesApi.invitations })
  const revoke = useMutation({
    mutationFn: (id: string) => workspacesApi.revokeInvitation(id),
    onSettled: () => qc.invalidateQueries({ queryKey: INVITATIONS_KEY }),
  })
  const resend = useMutation({
    mutationFn: (inv: Invitation) => workspacesApi.invite(inv.email, inv.role),
    onSuccess: (_, inv) => onSent(`Request sent to ${inv.email}.`),
    onSettled: () => qc.invalidateQueries({ queryKey: INVITATIONS_KEY }),
  })

  const requests = (data ?? []).filter(i => SHOWN.includes(i.status))
  const pendingEmails = new Set(requests.filter(i => i.status === 'PENDING').map(i => i.email.toLowerCase()))

  return (
    <section>
      <h2 className="mb-3 text-lg font-semibold text-gray-900 dark:text-gray-100">Requests</h2>
      {isLoading && <div className="flex justify-center py-10"><Spinner /></div>}
      {error && <p className="text-sm text-red-500">{errorText(error)}</p>}
      {data && requests.length === 0 && (
        <p className="rounded-xl border border-dashed border-gray-200 p-6 text-center text-sm text-gray-500 dark:border-gray-800 dark:text-gray-400">
          No open requests.
        </p>
      )}
      {requests.length > 0 && (
        <ul className="divide-y divide-gray-100 overflow-hidden rounded-xl border border-gray-200 bg-white dark:divide-gray-800 dark:border-gray-800 dark:bg-gray-950">
          {requests.map(inv => (
            <li key={inv.id} className="flex flex-wrap items-center gap-3 px-4 py-3">
              <div className="min-w-0 flex-1">
                <p className="flex flex-wrap items-center gap-2 text-sm font-medium text-gray-900 dark:text-gray-100">
                  <span className="truncate">{inv.email}</span>
                  <Badge>{roleLabel(inv.role)}</Badge>
                  <Badge variant={STATUS_BADGE[inv.status].variant}>{STATUS_BADGE[inv.status].label}</Badge>
                </p>
                <p className="text-xs text-gray-500 dark:text-gray-400">
                  Invited by {inv.invitedByEmail} · sent {formatDate(inv.createdAt)} · {inv.status === 'EXPIRED' ? 'expired' : 'expires'} {formatDate(inv.expiresAt)}
                </p>
              </div>
              {inv.status === 'PENDING' && (
                <Can permission={PERMISSIONS.MEMBERS_INVITE} mode="disable">
                  <Button size="sm" variant="ghost" loading={revoke.isPending && revoke.variables === inv.id}
                    onClick={() => { void confirmAction(`Revoke the request to ${inv.email}?`, { confirmLabel: 'Revoke', danger: true }).then(ok => { if (ok) revoke.mutate(inv.id) }) }}>
                    Revoke
                  </Button>
                </Can>
              )}
              {inv.status !== 'PENDING' && !pendingEmails.has(inv.email.toLowerCase()) && (
                <Can permission={PERMISSIONS.MEMBERS_INVITE} mode="disable">
                  <Button size="sm" variant="secondary" loading={resend.isPending && resend.variables?.id === inv.id}
                    onClick={() => resend.mutate(inv)}>
                    <Send className="h-3.5 w-3.5" />Send again
                  </Button>
                </Can>
              )}
            </li>
          ))}
        </ul>
      )}
      {revoke.error && <p className="mt-2 text-sm text-red-500">{errorText(revoke.error)}</p>}
      {resend.error && <p className="mt-2 text-sm text-red-500">{errorText(resend.error)}</p>}
    </section>
  )
}

/** People who found the organization on Discover and asked to join. Accepting adds them as Users. */
function JoinRequestsSection({ onAnswered }: { onAnswered: (notice: string) => void }) {
  const qc = useQueryClient()
  const { data, isLoading, error } = useQuery({ queryKey: JOIN_REQUESTS_KEY, queryFn: listingApi.joinRequests })
  const answered = (verb: string) => (r: JoinRequest) => {
    qc.invalidateQueries({ queryKey: JOIN_REQUESTS_KEY })
    qc.invalidateQueries({ queryKey: MEMBERS_KEY })
    onAnswered(`${r.email} ${verb}.`)
  }
  const accept = useMutation({ mutationFn: listingApi.accept, onSuccess: answered('joined as a User') })
  const decline = useMutation({ mutationFn: listingApi.decline, onSuccess: answered('was declined') })
  const pending = (data ?? []).filter(r => r.status === 'PENDING')

  return (
    <section>
      <h2 className="mb-1 text-lg font-semibold text-gray-900 dark:text-gray-100">Join requests</h2>
      <p className="mb-3 text-sm text-gray-500 dark:text-gray-400">People who found the organization on Discover. Accepting adds them with the User role.</p>
      {isLoading && <div className="flex justify-center py-10"><Spinner /></div>}
      {error && <p className="text-sm text-red-500">{errorText(error)}</p>}
      {data && pending.length === 0 && (
        <p className="rounded-xl border border-dashed border-gray-200 p-6 text-center text-sm text-gray-500 dark:border-gray-800 dark:text-gray-400">
          No one is waiting to join.
        </p>
      )}
      {pending.length > 0 && (
        <ul className="divide-y divide-gray-100 overflow-hidden rounded-xl border border-gray-200 bg-white dark:divide-gray-800 dark:border-gray-800 dark:bg-gray-950">
          {pending.map(r => (
            <li key={r.id} className="flex flex-wrap items-center gap-3 px-4 py-3">
              <div className="min-w-0 flex-1">
                <p className="truncate text-sm font-medium text-gray-900 dark:text-gray-100">{r.email}</p>
                {r.message && <p className="mt-0.5 whitespace-pre-line text-sm text-gray-600 dark:text-gray-300">{r.message}</p>}
                <p className="text-xs text-gray-500 dark:text-gray-400">Asked {formatDate(r.createdAt)}</p>
              </div>
              <Button size="sm" loading={accept.isPending && accept.variables === r.id}
                disabled={accept.isPending || decline.isPending} onClick={() => accept.mutate(r.id)}>Accept</Button>
              <Button size="sm" variant="ghost" loading={decline.isPending && decline.variables === r.id}
                disabled={accept.isPending || decline.isPending} onClick={() => decline.mutate(r.id)}>Decline</Button>
            </li>
          ))}
        </ul>
      )}
      {accept.error && <p className="mt-2 text-sm text-red-500">{errorText(accept.error)}</p>}
      {decline.error && <p className="mt-2 text-sm text-red-500">{errorText(decline.error)}</p>}
    </section>
  )
}

function AddMemberDialog({ open, onClose, onSent }: { open: boolean; onClose: () => void; onSent: (email: string) => void }) {
  const qc = useQueryClient()
  const { data: snapshot } = useAuthorization()
  const roleLabel = useRoleLabel()
  const roles = forAccount(snapshot?.assignableRoles ?? [], isFamily(snapshot))
  const [email, setEmail] = useState('')
  const [role, setRole] = useState<WorkspaceRole | ''>('')
  const chosenRole: WorkspaceRole | undefined = role || (roles.includes('USER') ? 'USER' : roles[0])

  const invite = useMutation({
    mutationFn: () => workspacesApi.invite(email.trim(), chosenRole!),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: INVITATIONS_KEY })
      const sentTo = email.trim()
      setEmail('')
      setRole('')
      onSent(sentTo)
    },
  })

  function close() {
    invite.reset()
    onClose()
  }

  function submit(e: FormEvent) {
    e.preventDefault()
    if (!chosenRole) return
    invite.mutate()
  }

  return (
    <Dialog open={open} onClose={close} title="Invite someone"
      description="They'll see the request the next time they sign in, and can accept or decline it.">
      <form onSubmit={submit} className="flex flex-col gap-3">
        <Input label="Email" type="email" required autoFocus autoComplete="off"
          value={email} onChange={e => setEmail(e.target.value)} />
        <Field label="Role">
          <select className={fieldClass} value={chosenRole ?? ''} onChange={e => setRole(e.target.value as WorkspaceRole)}>
            {roles.map(r => <option key={r} value={r}>{roleLabel(r)}</option>)}
          </select>
        </Field>
        {roles.length === 0 && <p className="text-sm text-gray-500 dark:text-gray-400">Your role can't assign any roles.</p>}
        {invite.error && <p className="text-sm text-red-500">{errorText(invite.error)}</p>}
        <div className="mt-1 flex justify-end gap-2">
          <Button type="button" variant="ghost" onClick={close}>Cancel</Button>
          <Button type="submit" loading={invite.isPending} disabled={!chosenRole}>Send request</Button>
        </div>
      </form>
    </Dialog>
  )
}
