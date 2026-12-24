import React, { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { TopBar } from '@components/shared/TopBar'
import { WorkingGroupSection } from '@components/homeManagement/workgroups/WorkingGroupSection'
import { GroupInvites } from '@components/homeManagement/workgroups/GroupInvites'
import { AccountSidebar } from '@components/account/accountSettings/AccountSidebar'
import { CreateProjectDialog } from '@components/homeManagement/projects/CreateProjectDialog'
import { CreateGroupDialog } from '@components/homeManagement/workgroups/CreateGroupDialog'
import { useAuth } from '@context/AuthContext'
import { getMyWorkGroups } from '@api/homeManagement/workGroupAPI'
import type { WorkGroup } from '@app-types/workgroup'
import { Button, buttonVariants } from '@components/shared/ui/button'
import { cn } from '@lib/utils'
import { CircleUser, Plus } from 'lucide-react'
import { toast } from 'sonner'
import { VerifyEmailBanner } from '@components/account/auth/EmailVerifyBanner'

import { getGroupRecency, getProjectRecency } from '@lib/recentActivity'

const HomePage: React.FC = () => {
  const { user } = useAuth()
  const navigate = useNavigate()
  const [groups, setGroups] = useState<WorkGroup[]>([])
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(true)
  const [createInGroup, setCreateInGroup] = useState<WorkGroup | null>(null)
  const [createGroupOpen, setCreateGroupOpen] = useState(false)


  async function refresh() {
    setLoading(true)
    setError(null)
    try {
      const data = await getMyWorkGroups()
      const username = user?.username ?? ''

      const sorted = data
        .map((g) => ({
          ...g,
          projects: [...g.projects].sort(
            (a, b) => getProjectRecency(username, b.id) - getProjectRecency(username, a.id)
          ),
        }))
        .sort((a, b) => getGroupRecency(username, b.id) - getGroupRecency(username, a.id))

      setGroups(sorted)
    } catch (err) {
const msg = err instanceof Error ? err.message : 'Failed to load groups'
      toast.error(msg)
      setError(msg)
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    refresh()
  }, [])

  if (error) {
    return (
      <div className="min-h-screen bg-background text-foreground flex flex-col items-center justify-center gap-4 text-center px-6">
        <p className="text-destructive font-semibold">{error}</p>
        <Button 
          onClick={() => navigate('/')} // Redirige a la Landing Page
          className="bg-primary text-primary-foreground hover:bg-primary/90"
        >
          Back to landing page
        </Button>
      </div>
    )
  }

  if (!user) return null

  const projectCount = groups.reduce((n, g) => n + g.projects.length, 0)

  return (
      <div className="relative min-h-screen bg-background text-foreground overflow-hidden">
      <div
        aria-hidden
        className="pointer-events-none absolute inset-0 opacity-[0.025]"
        style={{
          backgroundImage:
            'linear-gradient(to right, hsl(var(--foreground) / 0.5) 1px, transparent 1px), linear-gradient(to bottom, hsl(var(--foreground) / 0.5) 1px, transparent 1px)',
          backgroundSize: '80px 80px',
        }}
      />
     
      <TopBar />

      <div className="mx-auto flex max-w-[1600px] gap-8 px-6 py-10 max-md:px-4 max-md:py-6 md:px-10">
        <AccountSidebar groups={groups} refreshFunction={refresh} />

        <main className="flex-1 min-w-0">
          <div className="mb-8 flex flex-col items-start gap-4 sm:mb-10 sm:flex-row sm:items-end sm:justify-between">
            <div>
              <p className="text-[10px] font-semibold uppercase tracking-[0.2em] text-muted-foreground">Workspace</p>
              <h1 className="mt-2 font-heading text-3xl font-light tracking-tighter text-foreground sm:text-4xl md:text-5xl" data-testid="dashboard-title">
                Good to see you, <span className="font-medium">{user.username}</span>.
              </h1>
              <div className="my-4">
                <VerifyEmailBanner />
              </div>
              <p className="mt-2 text-sm text-muted-foreground">
                {groups.length} working group{groups.length === 1 ? '' : 's'} · {projectCount} projects
              </p>
            </div>
            <div className="flex flex-wrap gap-2 max-md:w-full max-md:[&>*]:h-11 max-md:[&>*]:flex-1">
              <Link
                to="/personal"
                title="Your tasks from every project"
                className={cn(buttonVariants({ variant: 'ghost' }), 'rounded-full border-border text-foreground-secondary hover:bg-accent hover:text-accent-foreground')}
                data-testid="home-personal-link"
              >
                <CircleUser className="mr-2 h-4 w-4" />
                Personal space
              </Link>
              <Button onClick={() => setCreateGroupOpen(true)} className="bg-primary text-primary-foreground hover:bg-primary/90 rounded-full" data-testid="new-group-btn">
                <Plus className="mr-2 h-4 w-4" />
                New group
              </Button>
            </div>
          </div>

          <GroupInvites onJoined={refresh} />

          {loading ? (
            <p className="text-muted-foreground">Loading...</p>
          ) : (
            <div className="space-y-14 max-md:space-y-8">
              {groups.length === 0 && (
                <div className="rounded-xl border border-border bg-card/40 p-12 text-center text-muted-foreground">
                  You're not in any working groups yet.
                </div>
              )}
              {groups.map((group, index) => (
                <WorkingGroupSection key={group.id} group={group} onChanged={refresh} onCreateProject={() => setCreateInGroup(group)} initiallyCollapsed={index !== 0} />
              ))}
            </div>
          )}
        </main>
      </div>

      <CreateProjectDialog group={createInGroup} onClose={() => setCreateInGroup(null)} onCreated={() => { setCreateInGroup(null); refresh() }} />
      <CreateGroupDialog open={createGroupOpen} onOpenChange={setCreateGroupOpen} onCreated={refresh} />
    </div>
  )
}

export default HomePage