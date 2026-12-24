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
import { exportProject } from '@api/homeManagement/transferAPI'
import { TemporaryNamesDialog } from '@components/homeManagement/projects/TemporaryNamesDialog'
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
  const [namesOpen, setNamesOpen] = useState(false)
  const { user } = useAuth()
  function handleOpen() {
    navigate(`/board/${project.id}`)
    if (user) {

      recordProjectOpened(user.username, project.id, project.workGroupId)
      recordGroupOpened(user.username, project.workGroupId)
    }
  }
  async function handleDelete() {
    // The dialog reports the result, so a failure must reach it.
    await deleteProject(project.id)
    onChanged()
  }

  async function handleExport() {
    const notice = toast.loading(`Exporting ${project.name}…`)
    try {
      const { file, omittedFiles } = await exportProject(project.id)
      const link = document.createElement('a')
      link.href = file.url
      link.download = file.name
      link.click()
      if (omittedFiles.length > 0) {
        toast.warning(`${project.name} exported without ${omittedFiles.length} of its files, which did not fit`, { id: notice, description: omittedFiles.slice(0, 10).join(', ') })
      } else {
        toast.success(`${project.name} exported`, { id: notice })
      }
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to export the project', { id: notice })
    }
  }

  return (
    <>
      <div
        className="group relative flex h-40 flex-col justify-between max-md:h-auto max-md:active:bg-accent rounded-xl border border-border bg-card/40 p-5 transition-transform transition-colors duration-200 ease-out md:hover:-translate-y-1 hover:border-border-hover"
        data-testid={`project-card-${project.id}`}
      >
        <div className="absolute right-3 top-3 opacity-70 max-md:inset-y-0 max-md:z-10 max-md:flex max-md:items-center transition-opacity group-hover:opacity-100" onClick={(e) => e.stopPropagation()}>
          <DropdownMenu>
            <DropdownMenuTrigger asChild>
              <button
                className="flex h-8 w-8 max-md:h-11 max-md:w-11 items-center justify-center rounded-md border border-border bg-background/70 text-muted-foreground hover:bg-accent hover:text-accent-foreground hover:text-foreground"
                data-testid={`project-menu-${project.id}`}
                aria-label="Project actions"
              >
                <MoreHorizontal className="h-4 w-4" />
              </button>
            </DropdownMenuTrigger>
            <DropdownMenuContent align="end" className="border-border bg-background text-foreground-secondary">
              <DropdownMenuItem onClick={() => void handleExport()} data-testid={`project-export-${project.id}`} className="focus:bg-accent focus:text-accent-foreground">
                Export
              </DropdownMenuItem>
              {canManage && (
                <>
                  {project.hasTemporaryNames && (
                    <DropdownMenuItem onClick={() => setNamesOpen(true)} data-testid={`project-names-${project.id}`} className="focus:bg-accent focus:text-accent-foreground">
                      Temporary names
                    </DropdownMenuItem>
                  )}
                  <DropdownMenuItem onClick={() => setRenameOpen(true)} data-testid={`project-rename-${project.id}`} className="focus:bg-accent focus:text-accent-foreground">
                    Rename
                  </DropdownMenuItem>
                  <DropdownMenuItem onClick={() => setDeleteOpen(true)} data-testid={`project-delete-${project.id}`} className="text-destructive focus:bg-destructive/10 focus:text-destructive">
                    Delete
                  </DropdownMenuItem>
                </>
              )}
            </DropdownMenuContent>
          </DropdownMenu>
        </div>

        <button type="button" onClick={() => handleOpen()} className="text-left max-md:pr-14 max-md:after:absolute max-md:after:inset-0" data-testid={`project-open-${project.id}`}>
          <p className="text-[10px] font-semibold uppercase tracking-[0.2em] text-muted-foreground">Project</p>
          <h3 className="mt-2 font-heading text-xl font-medium tracking-tight text-foreground">{project.name}</h3>
        </button>

        <button onClick={() => handleOpen()} className="flex items-center gap-1 self-end max-md:hidden text-xs text-muted-foreground hover:text-foreground" data-testid={`project-open-arrow-${project.id}`}>
          Open
          <ArrowUpRight className="h-3.5 w-3.5" />
        </button>
      </div>

      <RenameProjectDialog project={project} open={renameOpen} onOpenChange={setRenameOpen} onDone={onChanged} />
      {canManage && <TemporaryNamesDialog project={project} open={namesOpen} onOpenChange={setNamesOpen} onChanged={onChanged} />}
      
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