import { useEffect, useState } from 'react'
import { toast } from 'sonner'
import type { WorkGroupJoinResponse } from '@app-types/workgroup'
import { acceptJoinRequest, declineJoinRequest, getMyPendingJoinRequests } from '@api/homeManagement/workJoinAPI'
import { Button } from '@components/shared/ui/button'

/** Invitations to groups, for the screens too narrow for the side bar that has them. */
export function GroupInvites({ onJoined }: { onJoined: () => void }) {
  const [invites, setInvites] = useState<WorkGroupJoinResponse[]>([])
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    getMyPendingJoinRequests().then(setInvites).catch(() => {})
  }, [])

  async function answer(groupId: number, accept: boolean) {
    setBusy(true)
    try {
      await (accept ? acceptJoinRequest(groupId) : declineJoinRequest(groupId))
      toast.success(accept ? 'Joined group' : 'Invite declined')
      setInvites((prev) => prev.filter((invite) => invite.workGroupId !== groupId))
      if (accept) onJoined()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to answer the invite')
    } finally {
      setBusy(false)
    }
  }

  if (invites.length === 0) return null

  return (
    <ul className="mb-8 space-y-2 lg:hidden" aria-label="Invitations">
      {invites.map((invite) => (
        <li
          key={invite.workGroupId}
          className="flex items-center gap-2 rounded-xl border border-dashed border-border-hover bg-card/40 p-3"
          data-testid={`group-invite-card-${invite.workGroupId}`}
        >
          <p className="min-w-0 flex-1 text-sm text-muted-foreground">
            Invitation to <span className="font-medium text-foreground">{invite.workGroupName}</span>
          </p>
          <Button variant="ghost" disabled={busy} onClick={() => void answer(invite.workGroupId, false)} className="px-3 text-muted-foreground">
            Decline
          </Button>
          <Button disabled={busy} onClick={() => void answer(invite.workGroupId, true)} className="bg-primary px-4 text-primary-foreground">
            Join
          </Button>
        </li>
      ))}
    </ul>
  )
}
