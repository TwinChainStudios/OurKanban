import { forwardRef, type HTMLAttributes } from 'react'
import { Archive, User as UserIcon } from 'lucide-react'
import { getInitials } from '@lib/initials'
import { priorityStyle } from '@lib/priorityStyles'
import type { ProjectTag } from '@lib/projectTags'
import type { taskAppearance } from '@lib/taskSize'
import type { Task } from './KanbanView'

interface Props extends Omit<HTMLAttributes<HTMLDivElement>, 'onSelect'> {
  task: Task
  appearance: ReturnType<typeof taskAppearance>
  selected: boolean
  /** Assigned to the current user. */
  mine: boolean
  /** Someone else who is dragging this task right now. */
  movedBy?: string
  dragging: boolean
  onSelect: () => void
  /** The task's project, on boards that mix several. */
  project?: ProjectTag
  /** Name of the task's drawer, where it isn't obvious. */
  drawer?: string
}

/** A task on a board. The rest of the props, such as the ones of the drag library, go on its outer element. */
export const TaskCard = forwardRef<HTMLDivElement, Props>(function TaskCard(
  { task, appearance, selected, mine, movedBy, dragging, onSelect, project, drawer, ...outer },
  ref,
) {
  return (
    <div
      ref={ref}
      {...outer}
      data-task-item="true"
      data-holdable
      data-part="task"
      data-priority={task.priority}
      data-mine={mine || undefined}
      data-selected={selected || undefined}
      data-dragging={dragging || undefined}
      onClick={() => !movedBy && onSelect()}
      className={`group relative rounded-2xl border bg-background transition ${priorityStyle(task.priority).edge} ${
        movedBy
          ? 'opacity-70 cursor-not-allowed border-warning/50 ring-2 ring-warning/30'
          : `cursor-pointer hover:border-y-border-hover hover:border-r-border-hover ${taskRingClass(selected, mine)}`
      } ${dragging ? 'shadow-lg shadow-black/60' : ''}`}
    >
      {movedBy && (
        <span
          title={`Moviendo por ${movedBy}`}
          className="absolute -top-2.5 -right-2.5 z-20 flex h-6 w-6 items-center justify-center rounded-full bg-warning text-[10px] font-bold text-warning-foreground shadow-md ring-2 ring-background border border-warning"
        >
          {getInitials(movedBy)}
        </span>
      )}

      <div className="p-4" style={{ zoom: appearance.zoom }}>
        {project && (
          <p className="mb-1.5 flex items-center gap-1.5 text-[11px] font-medium text-muted-foreground" data-testid="task-project">
            <span className="h-2 w-2 shrink-0 rounded-full" style={{ background: project.color }} />
            <span className="truncate">{project.name}</span>
          </p>
        )}
        <p className="break-words font-semibold text-foreground-secondary" data-part="task-title">{task.title}</p>
        {appearance.showDescription && (
          <p className="mt-1 text-xs leading-5 text-muted-foreground line-clamp-2" data-part="task-description">
            {task.description || <span className="italic text-muted-foreground-subtle">No description</span>}
          </p>
        )}

        {drawer && (
          <p className="mt-2 flex items-center gap-1.5 text-[11px] font-medium text-muted-foreground" data-testid="task-drawer-name">
            <Archive className="h-3 w-3 shrink-0" />
            <span className="truncate">{drawer}</span>
          </p>
        )}

        {task.assignee && (
          <div className="mt-2.5 flex items-center gap-1.5 text-[11px] font-medium text-assignee-text bg-assignee/10 px-2 py-0.5 rounded-full w-max max-w-full border border-assignee/40" data-part="task-assignee">
            <UserIcon className="h-3 w-3 shrink-0 text-assignee-text" />
            <span className="truncate">{task.assignee.username}</span>
          </div>
        )}

        {appearance.showDates && (
          <div className="mt-3 flex items-center justify-between gap-2 text-[11px] text-muted-foreground border-t border-border pt-2" data-part="task-dates">
            <span>
              <span className="font-medium text-muted-foreground">Start:</span> {task.startDate || '-'}
            </span>
            <span>
              <span className="font-medium text-muted-foreground">End:</span> {task.endDate || '-'}
            </span>
          </div>
        )}
      </div>
    </div>
  )
})

// One ring per state so the classes never fight: Tailwind can't stack two ring-* utilities,
// which made a selected task that is assigned to you lose its indigo outline.
function taskRingClass(isSelected: boolean, isAssignedToMe: boolean): string {
  if (isSelected && isAssignedToMe) {
    return 'border-input ring-2 ring-assignee ring-offset-2 ring-offset-background shadow-lg shadow-assignee/30'
  }
  if (isSelected) return 'border-input ring-2 ring-ring/40 shadow-lg shadow-black/80'
  if (isAssignedToMe) return 'border-border ring-2 ring-assignee/80 shadow-md shadow-assignee/20'
  return 'border-border'
}
