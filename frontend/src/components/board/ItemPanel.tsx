import { useEffect, useState, type ReactNode } from 'react'
import { Pencil, Trash2, X } from 'lucide-react'
import type { Member } from '@app-types/workgroup'
import { Button } from '@components/shared/ui/button'
import { Input } from '@components/shared/ui/input'
import { memberLabel } from '@lib/memberLabel'
import { priorityStyle } from '@lib/priorityStyles'
import { usePhone } from '@hooks/usePhone'
import { SHEET_ACTIONS } from '@components/shared/ui/sheet'
import { SidePanel } from './SidePanel'
import type { CalendarEvent } from './CalendarView'
import type { Task } from './KanbanView'

/** What the form holds. Events only use the title and the start date. */
export interface ItemChanges {
  title: string
  description: string
  startDate: string
  endDate: string
  priority: string
  assigneeId: number | undefined
}

interface Props {
  /** The selected item: one of these two. */
  task: Task | null
  event: CalendarEvent | null
  members: Member[]
  currentUserId: number
  canModify: boolean
  onSave: (changes: ItemChanges) => void
  onDelete: () => void
  onClose: () => void
  /** Shown above the item, for example the project it belongs to. */
  children?: ReactNode
  className?: string
}

/** Side panel with the details of the selected task or event, where it can be edited or deleted. */
export function ItemPanel({
  task,
  event,
  members,
  currentUserId,
  canModify,
  onSave,
  onDelete,
  onClose,
  children,
  className = '',
}: Props) {
  const phone = usePhone()
  const [isEditing, setIsEditing] = useState(false)
  const [editTitle, setEditTitle] = useState('')
  const [editDesc, setEditDesc] = useState('')
  const [editStart, setEditStart] = useState('')
  const [editEnd, setEditEnd] = useState('')
  const [editPriority, setEditPriority] = useState<string>('medium')
  const [editAssigneeId, setEditAssigneeId] = useState<number | undefined>(undefined)

  useEffect(() => {
    const item = task ?? event
    if (!item) return
    setEditTitle(item.title)
    setEditDesc(task?.description ?? '')
    setEditStart(item.startDate)
    setEditEnd(item.endDate)
    setEditPriority(task ? task.priority || 'medium' : 'low')
    setEditAssigneeId(task?.assignee?.id)
    setIsEditing(false)
  }, [task, event])

  function handleSave() {
    onSave({
      title: editTitle.trim(),
      description: editDesc.trim(),
      startDate: editStart,
      endDate: editEnd,
      priority: editPriority,
      assigneeId: editAssigneeId,
    })
    setIsEditing(false)
  }

  return (
    <SidePanel label={event ? 'Event Info' : 'Task Info'} onClose={onClose} className={`border-border ${className}`}>
      <div>
        <div className="flex items-center justify-between border-b border-border pb-3">
          <span className="text-xs font-semibold uppercase tracking-wider text-muted-foreground">
            {event ? 'Event Info' : 'Task Info'}
          </span>
          <div className="flex items-center gap-1">
            {canModify && !isEditing && (
              <button onClick={() => setIsEditing(true)} className="rounded-full p-1.5 text-muted-foreground hover:bg-accent hover:text-accent-foreground max-md:p-3" title="Edit Item" aria-label="Edit">
                <Pencil className="h-3.5 w-3.5" />
              </button>
            )}
            <button onClick={onClose} aria-label="Close" className="rounded-full p-1.5 text-muted-foreground hover:bg-accent hover:text-accent-foreground max-md:p-3">
              <X className="h-4 w-4" />
            </button>
          </div>
        </div>

        {!phone && children}

        {isEditing ? (
          <div className="mt-4 space-y-4 text-xs">
            <div>
              <label className="font-medium text-muted-foreground">Title</label>
              <Input value={editTitle} onChange={(e) => setEditTitle(e.target.value)} className="mt-1 border-border bg-card text-foreground-secondary" />
            </div>
            {task && (
              <div>
                <label className="font-medium text-muted-foreground">Description</label>
                <textarea value={editDesc} onChange={(e) => setEditDesc(e.target.value)} className="mt-1 min-h-[90px] w-full rounded-md border border-border bg-card p-2 text-xs text-foreground-secondary focus:outline-none focus:ring-1 focus:ring-ring" />
              </div>
            )}

            {task && (
              <div>
                <label className="font-medium text-muted-foreground block mb-1">Priority</label>
                <div className="grid grid-cols-3 gap-1.5">
                  <button
                    type="button"
                    onClick={() => setEditPriority('low')}
                    className={`flex items-center justify-center gap-1.5 py-1.5 max-md:py-3 rounded-md border text-xs font-medium transition ${
                      editPriority === 'low'
                        ? `border ${priorityStyle('low').soft}`
                        : 'bg-card border-border text-muted-foreground hover:bg-accent'
                    }`}
                  >
                    <span className="h-2 w-2 rounded-full bg-priority-low" /> Low
                  </button>
                  <button
                    type="button"
                    onClick={() => setEditPriority('medium')}
                    className={`flex items-center justify-center gap-1.5 py-1.5 max-md:py-3 rounded-md border text-xs font-medium transition ${
                      editPriority === 'medium'
                        ? `border ${priorityStyle('medium').soft}`
                        : 'bg-card border-border text-muted-foreground hover:bg-accent'
                    }`}
                  >
                    <span className="h-2 w-2 rounded-full bg-priority-medium" /> Medium
                  </button>
                  <button
                    type="button"
                    onClick={() => setEditPriority('high')}
                    className={`flex items-center justify-center gap-1.5 py-1.5 max-md:py-3 rounded-md border text-xs font-medium transition ${
                      editPriority === 'high'
                        ? `border ${priorityStyle('high').soft}`
                        : 'bg-card border-border text-muted-foreground hover:bg-accent'
                    }`}
                  >
                    <span className="h-2 w-2 rounded-full bg-priority-high" /> High
                  </button>
                </div>
              </div>
            )}

            {task && (
              <div>
                <label className="font-medium text-muted-foreground block mb-1">Assignee</label>
                <select
                  value={editAssigneeId || ''}
                  onChange={(e) => setEditAssigneeId(e.target.value ? Number(e.target.value) : undefined)}
                  className="w-full rounded-md border border-border bg-card p-2 text-xs text-foreground-secondary focus:outline-none focus:ring-1 focus:ring-ring"
                >
                  <option value="">Unassigned</option>
                  {members.map((m) => (
                    <option key={m.id} value={m.id}>
                      {memberLabel(m, currentUserId)}
                    </option>
                  ))}
                </select>
              </div>
            )}

            <div className="grid grid-cols-2 gap-2">
              <div>
                <label className="font-medium text-muted-foreground">Start Date</label>
                <Input
                  type="date"
                  value={editStart}
                  onChange={(e) => {
                    setEditStart(e.target.value)
                    if (event) setEditEnd(e.target.value)
                  }}
                  className="mt-1 border-border bg-card text-foreground-secondary"
                />
              </div>
              {task && (
                <div>
                  <label className="font-medium text-muted-foreground">End Date</label>
                  <Input type="date" value={editEnd} onChange={(e) => setEditEnd(e.target.value)} className="mt-1 border-border bg-card text-foreground-secondary" />
                </div>
              )}
            </div>

            <div className={`mt-4 flex gap-2 ${SHEET_ACTIONS}`}>
              <Button size="sm" onClick={handleSave} className="max-md:h-11 flex-1 bg-primary text-primary-foreground hover:bg-primary/90">Save</Button>
              <Button size="sm" variant="ghost" onClick={() => setIsEditing(false)} className="max-md:h-11 text-muted-foreground hover:bg-accent hover:text-accent-foreground">Cancel</Button>
            </div>
          </div>
        ) : (
          <div className="mt-4 space-y-4">
            {task && (
              <div>
                <div className="flex items-center gap-2 mb-1">
                  <span
                    className={`h-2.5 w-2.5 rounded-full ${priorityStyle(task.priority).dot}`}                            />
                  <span className="text-[10px] font-semibold uppercase tracking-wider text-muted-foreground">
                    {task.priority || 'medium'} priority
                  </span>
                </div>
                <h3 className="text-lg font-semibold text-foreground-secondary">{task.title}</h3>
                <p className="mt-2 text-xs leading-relaxed text-muted-foreground whitespace-pre-wrap max-md:text-sm">
                  {task.description || <span className="italic text-muted-foreground-subtle">No description provided.</span>}
                </p>
              </div>
            )}

            {event && (
              <div>
                <div className="flex items-center gap-2 mb-1">
                  <span className="h-2.5 w-2.5 rounded-full bg-event" />
                  <span className="text-[10px] font-semibold uppercase tracking-wider text-event-text">
                    Event
                  </span>
                </div>
                <h3 className="text-lg font-semibold text-foreground-secondary">{event.title}</h3>
              </div>
            )}

            <div className="space-y-2 rounded-xl border border-border bg-card/60 p-3 text-xs">
              <div>
                <span className="font-medium text-muted-foreground block">Author:</span>
                <span className="text-foreground-secondary">
                  {task?.author?.username || event?.author?.username || 'Unknown'}
                </span>
              </div>
              {task && (
                <div>
                  <span className="font-medium text-muted-foreground block">Assignee:</span>
                  <span className="text-foreground-secondary font-medium">{task.assignee?.username || 'Unassigned'}</span>
                </div>
              )}
              <div className="flex items-center justify-between pt-2 border-t border-border/60">
                <div>
                  <span className="font-medium text-muted-foreground block">Start:</span>
                  <span className="text-foreground-secondary">{task?.startDate || event?.startDate || '-'}</span>
                </div>
                {task && (
                  <div>
                    <span className="font-medium text-muted-foreground block">End:</span>
                    <span className="text-foreground-secondary">{task.endDate || '-'}</span>
                  </div>
                )}
              </div>
            </div>
          </div>
        )}
      </div>

      {/* The task itself comes first on phones. */}
      {phone && !isEditing && children}

      {!isEditing && canModify && (
        <div className="pt-4 border-t border-border mt-4">
          {task && (
            <Button variant="ghost" size="sm" onClick={onDelete} className="w-full max-md:h-11 text-destructive hover:bg-destructive/10 hover:text-destructive">
              <Trash2 className="mr-2 h-3.5 w-3.5" /> Delete Task
            </Button>
          )}
          {event && (
            <Button variant="ghost" size="sm" onClick={onDelete} className="w-full max-md:h-11 text-destructive hover:bg-destructive/10 hover:text-destructive">
              <Trash2 className="mr-2 h-3.5 w-3.5" /> Delete Event
            </Button>
          )}
        </div>
      )}
    </SidePanel>
  )
}
