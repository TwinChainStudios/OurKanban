import React, { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import type { ProjectSummary } from '@app-types/workgroup'
import { MoreHorizontal, ArrowUpRight } from 'lucide-react'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from '@components/shared/ui/dropdown-menu'
import { RenameProjectDialog } from '@components/homeManagement/projects/RenameProjectDialog'
import { recordGroupOpened, recordProjectOpened } from '@lib/recentActivity'
import { useAuth } from '@/context/AuthContext'
import { ConfirmActionDialog } from '../ConfirmActionDialog'
import { deleteProject } from '@/api/homeManagement/projectAPI'
import { toast } from 'sonner'
interface Props {
  project: ProjectSummary
  canManage: boolean
  onChanged: () => void
}

export const ProjectCard: React.FC<Props> = ({ project, canManage, onChanged }) => {
  const navigate = useNavigate()
  const [renameOpen, setRenameOpen] = useState(false)
  const [deleteOpen, setDeleteOpen] = useState(false)
  const { user } = useAuth()
  function handleOpen() {
    navigate(`/board/${project.id}`)
    if (user) {

      recordProjectOpened(user.username, project.id, project.workGroupId)
      recordGroupOpened(user.username, project.workGroupId)
    }
  }
  async function handleDelete() {
     try {
      await deleteProject(project.id)
      toast.success('Project deleted')
      onChanged()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to delete project')
    }
  }

  return (
    <>
      <div
        className="group relative flex h-40 flex-col justify-between rounded-xl border border-border bg-card/40 p-5 transition-transform transition-colors duration-200 ease-out hover:-translate-y-1 hover:border-border-hover"
        data-testid={`project-card-${project.id}`}
      >
        {canManage && (
          <div className="absolute right-3 top-3 opacity-70 transition-opacity group-hover:opacity-100" onClick={(e) => e.stopPropagation()}>
            <DropdownMenu>
              <DropdownMenuTrigger asChild>
                <button
                  className="flex h-8 w-8 items-center justify-center rounded-md border border-border bg-background/70 text-muted-foreground hover:bg-accent hover:text-accent-foreground hover:text-foreground"
                  data-testid={`project-menu-${project.id}`}
                  aria-label="Project actions"
                >
                  <MoreHorizontal className="h-4 w-4" />
                </button>
              </DropdownMenuTrigger>
              <DropdownMenuContent align="end" className="border-border bg-background text-foreground-secondary">
                <DropdownMenuItem onClick={() => setRenameOpen(true)} data-testid={`project-rename-${project.id}`} className="focus:bg-accent focus:text-accent-foreground">
                  Rename
                </DropdownMenuItem>
                <DropdownMenuItem onClick={() => setDeleteOpen(true)} data-testid={`project-delete-${project.id}`} className="text-destructive focus:bg-destructive/10 focus:text-destructive">
                  Delete
                </DropdownMenuItem>
              </DropdownMenuContent>
            </DropdownMenu>
          </div>
        )}

        <button type="button" onClick={() => handleOpen()} className="text-left" data-testid={`project-open-${project.id}`}>
          <p className="text-[10px] font-semibold uppercase tracking-[0.2em] text-muted-foreground">Project</p>
          <h3 className="mt-2 font-heading text-xl font-medium tracking-tight text-foreground">{project.name}</h3>
        </button>

        <button onClick={() => handleOpen()} className="flex items-center gap-1 self-end text-xs text-muted-foreground hover:text-foreground" data-testid={`project-open-arrow-${project.id}`}>
          Open
          <ArrowUpRight className="h-3.5 w-3.5" />
        </button>
      </div>

      <RenameProjectDialog project={project} open={renameOpen} onOpenChange={setRenameOpen} onDone={onChanged} />
      
      <ConfirmActionDialog
        open={deleteOpen}
        onOpenChange={setDeleteOpen}
        title="Delete project"
        description={
          <>
            Delete{' '}
            <span className="text-foreground-secondary">
              {project.name}
            </span>
            ? This cannot be undone.
          </>
        }
        confirmText="Delete"
        successMessage="Project deleted"
        errorMessage="Failed to delete project"
        onConfirm={handleDelete}
        testId="delete-project-dialog"
      />
    </>
  )
}