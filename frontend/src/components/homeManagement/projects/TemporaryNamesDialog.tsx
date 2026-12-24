import React, { useEffect, useState } from 'react'
import { toast } from 'sonner'
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@components/shared/ui/dialog'
import { Button } from '@components/shared/ui/button'
import { ConfirmActionDialog } from '@components/homeManagement/ConfirmActionDialog'
import { getProjectDetails } from '@api/homeManagement/projectAPI'
import { assignTemporaryName } from '@api/homeManagement/transferAPI'
import type { Member, ProjectSummary } from '@app-types/workgroup'

interface Props {
  project: ProjectSummary
  open: boolean
  onOpenChange: (open: boolean) => void
  onChanged: () => void
}

/** Where the leader gives the temporary names of an imported project to its members. */
export const TemporaryNamesDialog: React.FC<Props> = ({ project, open, onOpenChange, onChanged }) => {
  const [members, setMembers] = useState<Member[] | null>(null)
  const [chosen, setChosen] = useState<Record<number, number>>({})
  const [confirming, setConfirming] = useState<{ from: Member; to: Member } | null>(null)

  useEffect(() => {
    if (!open) return
    let current = true
    getProjectDetails(project.id)
      .then((details) => current && setMembers(details.members))
      .catch((err) => {
        if (!current) return
        toast.error(err instanceof Error ? err.message : 'Failed to load the members')
        onOpenChange(false)
      })
    return () => {
      current = false
    }
  }, [open, project.id, onOpenChange])

  const names = members?.filter((m) => m.placeholder) ?? []
  const accounts = members?.filter((m) => !m.placeholder) ?? []

  async function assign() {
    if (!confirming) return
    await assignTemporaryName(project.id, confirming.from.id, confirming.to.id)
    const left = members?.filter((m) => m.id !== confirming.from.id) ?? []
    setMembers(left)
    if (!left.some((m) => m.placeholder)) {
      onOpenChange(false)
      onChanged()
    }
  }

  return (
    <>
      <Dialog open={open} onOpenChange={onOpenChange}>
        <DialogContent className="border-border bg-background text-foreground sm:max-w-lg" data-testid="temporary-names-dialog">
          <DialogHeader>
            <DialogTitle className="font-heading text-2xl font-medium tracking-tight">Temporary names</DialogTitle>
            <DialogDescription className="text-muted-foreground">
              People from the imported project who aren’t members of {project.name}. Assign one to a member and all their tasks, comments and events
              become that member’s.
            </DialogDescription>
          </DialogHeader>
          {!members ? (
            <p className="text-sm text-muted-foreground">Loading...</p>
          ) : (
            <ul className="space-y-3">
              {names.map((from) => {
                const to = accounts.find((m) => m.id === chosen[from.id])
                return (
                  <li key={from.id} className="flex items-center gap-2">
                    <span className="min-w-0 flex-1 truncate text-sm text-foreground-secondary">{from.username}</span>
                    <select
                      value={chosen[from.id] ?? ''}
                      onChange={(e) => setChosen({ ...chosen, [from.id]: Number(e.target.value) })}
                      aria-label={`Member to assign ${from.username} to`}
                      className="w-2/5 rounded-md border border-border bg-card p-2 text-xs text-foreground-secondary focus:outline-none focus:ring-1 focus:ring-ring"
                    >
                      <option value="">Choose a member</option>
                      {accounts.map((m) => (
                        <option key={m.id} value={m.id}>
                          {m.username}
                        </option>
                      ))}
                    </select>
                    <Button
                      size="sm"
                      disabled={!to}
                      onClick={() => to && setConfirming({ from, to })}
                      className="bg-primary text-primary-foreground hover:bg-primary/90"
                      data-testid={`assign-name-${from.id}`}
                    >
                      Assign
                    </Button>
                  </li>
                )
              })}
            </ul>
          )}
        </DialogContent>
      </Dialog>

      <ConfirmActionDialog
        open={confirming !== null}
        onOpenChange={(next) => !next && setConfirming(null)}
        title="Assign temporary name"
        description={
          <>
            Everything of <span className="text-foreground-secondary">{confirming?.from.username}</span> will belong to{' '}
            <span className="text-foreground-secondary">{confirming?.to.username}</span>, and the temporary name will disappear. This cannot be undone.
          </>
        }
        confirmText="Assign"
        successMessage="Temporary name assigned"
        errorMessage="Failed to assign the temporary name"
        onConfirm={assign}
        testId="assign-name-dialog"
      />
    </>
  )
}
