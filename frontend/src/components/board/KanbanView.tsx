import { memberLabel } from '@lib/memberLabel'
import { priorityStyle } from '@lib/priorityStyles'
import { useEffect, useState, useRef, useCallback, type ReactNode } from 'react'
import {
  DragDropContext,
  Droppable,
  Draggable,
  type DropResult,
  type DragStart,
  type DroppableProvided,
  type DraggableProvided,
  type DroppableStateSnapshot,
  type DraggableStateSnapshot,
} from '@hello-pangea/dnd'
import { addColumn, deleteColumn } from '@api/board/columnAPI'
import type { Member, ProjectSummary } from '../../types/workgroup'
import type { BoardColumn } from '../../types/board'
import { Button } from '@components/shared/ui/button'
import { Input } from '@components/shared/ui/input'
import {
  Plus,
  Trash2,
  EllipsisVertical,
  Grip,
  GripVertical,
} from 'lucide-react'
import { toast } from 'sonner'
import { useMediaQuery } from '@hooks/useMediaQuery'
import { usePhone } from '@hooks/usePhone'
import { taskAppearance } from '@lib/taskSize'
import { getInitials } from '@lib/initials'
import { LAYOUT_LABELS, layoutTracks, loadLayouts, nextLayout, saveLayout, type ColumnLayout } from '@lib/columnLayout'
import { BoardScrollbar } from './BoardScrollbar'
import { TaskCard } from './TaskCard'
import { ColumnDots } from './ColumnDots'
import { ColumnMenu } from './ColumnMenu'
import { DropDock } from './DropDock'
import { useTaskDrop, type TaskTarget } from './useTaskDrop'
import { SHEET_ACTIONS, Sheet } from '@components/shared/ui/sheet'
import type { Drawer } from '@app-types/drawer'
import { NO_DRAWER, drawerOf, type DrawerFilter } from '@lib/taskFilters'

export type Priority = 'low' | 'medium' | 'high'

export interface Task {
  id: string
  projectId?: number
  columnId: number
  /** Null when it is in no drawer. */
  drawerId?: number | null
  title: string
  description: string
  startDate: string
  endDate: string
  priority: Priority
  author: Member
  assignee?: Member
  type?: 'task' | 'event'
  positionX?: number
  positionY?: number
  moverName?: string
}

interface Props {
  project: ProjectSummary
  columns: BoardColumn[]
  tasks: Task[]
  /** Which tasks to show. `tasks` must stay complete, because changes are applied to the whole list. */
  isTaskVisible?: (task: Task) => boolean
  /** The tasks this board is about. The empty columns only mention the hidden tasks among these. */
  isTaskInScope?: (task: Task) => boolean
  /** Given to show on each task the drawer it is in. */
  drawerNames?: Map<number, string>
  /** The project's drawers, next to the board or above it. Its elements with `data-drawer` take tasks. */
  renderDrawers?: (dropTarget: DrawerFilter | null) => ReactNode
  drawersAbove?: boolean
  /** On phones, the ones offered while a task is dragged. */
  drawers?: Drawer[]
  onPutInDrawer?: (taskId: string, drawerId: number | null) => void
  /** The columns for finished tasks. Until it is known, the last one. */
  doneColumnIds?: Set<number> | null
  /** Size of the tasks, where 1 is the normal one. */
  taskSize?: number
  currentUser: Member
  groupMembers: Member[]
  selectedTaskId: string | null
  onSelectTaskId: (taskId: string | null) => void
  onTasksChange: (tasks: Task[]) => void
  onColumnsChanged: () => void
  onReorderColumns: (columnIds: number[]) => void
  onCreateTask?: (columnId: number, taskData: Omit<Task, 'id' | 'columnId' | 'author'>) => void
  onMoveTask?: (taskId: string, newColumnId: number, positionX: number, positionY: number) => boolean | void
}

const defaultColumns: BoardColumn[] = [
  { id: 1, name: 'Undo', position: 10 },
  { id: 2, name: 'Doing', position: 20 },
  { id: 3, name: 'Done', position: 30 },
]

// The dots show how many tasks sit side by side.
const LAYOUT_ICONS = { single: EllipsisVertical, double: GripVertical, square: Grip }

export function KanbanView({
  project,
  columns,
  tasks,
  isTaskVisible = () => true,
  isTaskInScope = () => true,
  drawerNames,
  renderDrawers,
  drawersAbove = false,
  drawers,
  onPutInDrawer,
  doneColumnIds,
  taskSize = 1,
  currentUser,
  groupMembers = [],
  selectedTaskId,
  onSelectTaskId,
  onTasksChange,
  onColumnsChanged,
  onReorderColumns,
  onCreateTask,
  onMoveTask,
}: Props) {
  const [boardColumns, setBoardColumns] = useState<BoardColumn[]>(() =>
    columns.length > 0 ? columns : defaultColumns,
  )
  const [adding, setAdding] = useState(false)
  const [newColumnName, setNewColumnName] = useState('')
  const [busy, setBusy] = useState(false)

  const activeDraggingTaskIdRef = useRef<string | null>(null)
  const activeDraggingColumnIdRef = useRef<number | null>(null)
  const lastEmitTimeRef = useRef<number>(0)
  const boardRef = useRef<HTMLDivElement>(null)
  const scrollerRef = useRef<HTMLDivElement>(null)

  const phone = usePhone()
  const drop = useTaskDrop(phone, scrollerRef)
  const [draggedTask, setDraggedTask] = useState<Task | null>(null)

  // Changes by others wait until the drag ends, because it needs a list that stays still.
  const [dragging, setDragging] = useState(false)
  useEffect(() => {
    if (!dragging) setBoardColumns(columns.length > 0 ? columns : defaultColumns)
  }, [columns, dragging])

  const handlePointerMove = useCallback((e: PointerEvent) => {
    if (!activeDraggingTaskIdRef.current || !onMoveTask || !boardRef.current) return

    const now = Date.now()
    if (now - lastEmitTimeRef.current < 40) return

    const boardRect = boardRef.current.getBoundingClientRect()
    const relativeX = Math.round(e.clientX - boardRect.left + boardRef.current.scrollLeft)
    const relativeY = Math.round(e.clientY - boardRect.top + boardRef.current.scrollTop)

    lastEmitTimeRef.current = now
    onMoveTask(
      activeDraggingTaskIdRef.current,
      activeDraggingColumnIdRef.current || 0,
      relativeX,
      relativeY
    )
  }, [onMoveTask])

  useEffect(() => {
    window.addEventListener('pointermove', handlePointerMove)
    return () => window.removeEventListener('pointermove', handlePointerMove)
  }, [handlePointerMove])

  function onDragStart(start: DragStart) {
    setDragging(true)
    if (start.type === 'TASK') {
      if (renderDrawers || phone) drop.start()
      const task = tasks.find((t) => t.id === start.draggableId)
      setDraggedTask(task ?? null)
      activeDraggingTaskIdRef.current = start.draggableId
      activeDraggingColumnIdRef.current = task ? task.columnId : Number(start.source.droppableId)

      if (onMoveTask) {
        onMoveTask(
          start.draggableId,
          activeDraggingColumnIdRef.current,
          1,
          1
        )
      }
    }
  }

  function onDragEnd(result: DropResult) {
    setDragging(false)
    setDraggedTask(null)
    const draggingId = activeDraggingTaskIdRef.current
    activeDraggingTaskIdRef.current = null
    activeDraggingColumnIdRef.current = null

    const { destination, source, draggableId, type } = result

    const target = drop.end()
    const drawer = target.drawer
    const dragged = tasks.find((t) => t.id === draggingId)
    if (dragged && drawer !== null && result.reason === 'DROP') {
      onMoveTask?.(dragged.id, dragged.columnId, 0, 0)
      if (drawer !== drawerOf(dragged)) onPutInDrawer?.(dragged.id, drawer === NO_DRAWER ? null : drawer)
      return
    }

    // The library doesn't know which column it is once the board has moved.
    if (phone && dragged && type === 'TASK') {
      const columnId = result.reason === 'DROP' && target.column !== null ? Number(target.column) : dragged.columnId
      const sent = onMoveTask?.(dragged.id, columnId, 0, 0)
      if (sent === false) toast.error('There is no connection with the server. The task was not moved.')
      else if (columnId !== dragged.columnId) onTasksChange(tasks.map((t) => (t.id === dragged.id ? { ...t, columnId } : t)))
      return
    }

    if (!destination) {
      if (dragged && onMoveTask) {
        onMoveTask(dragged.id, dragged.columnId, 0, 0)
      }
      onTasksChange([...tasks])
      return
    }

    if (destination.droppableId === source.droppableId && destination.index === source.index) {
      if (draggingId && onMoveTask) {
        onMoveTask(draggingId, Number(destination.droppableId), 0, 0)
      }
      onTasksChange([...tasks])
      return
    }

    if (type === 'COLUMN') {
      const newCols = Array.from(boardColumns)
      const [reorderedCol] = newCols.splice(source.index, 1)
      newCols.splice(destination.index, 0, reorderedCol)

      setBoardColumns(
        newCols.map((col, idx) => ({ ...col, position: idx }))
      )
      if (columns.length > 0) onReorderColumns(newCols.map((col) => col.id))
      return
    }

    if (type === 'TASK') {
      const destColId = Number(destination.droppableId)

      const sentSuccessfully = onMoveTask ? onMoveTask(draggableId, destColId, 0, 0) : true

      if (sentSuccessfully === false) {
        toast.error('No se pudo mover la tarea. Error de conexión con el servidor.')
      }

      onTasksChange([...tasks])
    }
  }

  function handleShiftColumn(index: number, by: 1 | -1) {
    const ids = boardColumns.map((col) => col.id)
    ids.splice(index + by, 0, ...ids.splice(index, 1))
    onReorderColumns(ids)
  }

  async function handleAddColumn() {
    if (!newColumnName.trim()) return

    if (columns.length > 0) {
      setBusy(true)
      try {
        await addColumn(project.id, newColumnName.trim())
        setNewColumnName('')
        setAdding(false)
        onColumnsChanged()
      } catch (err) {
        toast.error(err instanceof Error ? err.message : 'Failed to add column')
      } finally {
        setBusy(false)
      }
      return
    }

    setBoardColumns((current) => [
      ...current,
      {
        id: Date.now(),
        name: newColumnName.trim(),
        position: current.length * 10 + 10,
      },
    ])
    setNewColumnName('')
    setAdding(false)
  }

  function handleRemoveColumn(columnId: number) {
    setBoardColumns((current) => current.filter((column) => column.id !== columnId))
    onTasksChange(tasks.filter((task) => task.columnId !== columnId))
    deleteColumn(project.id, columnId)
    //onColumnsChanged()
  }

  function handleCreateTask(columnId: number, taskData: Omit<Task, 'id' | 'columnId' | 'author'>) {
    if (onCreateTask) {
      onCreateTask(columnId, taskData)
    }
  }

  function handleDeleteTask(taskId: string) {
    if (selectedTaskId === taskId) onSelectTaskId(null)
  }

  const liveMovingTasks = tasks.filter(
    (t) =>
      isTaskVisible(t) &&
      Boolean(t.moverName && t.moverName !== currentUser.username) &&
      ((t.positionX ?? 0) > 1 || (t.positionY ?? 0) > 1)
  )

  return (
    <div className={`flex w-full min-w-0 flex-1 flex-col gap-4 max-md:min-h-0 max-md:gap-2 ${drawersAbove ? '' : 'md:flex-row'}`}>
    {renderDrawers?.(drop.over.drawer)}
    <div className="flex min-w-0 flex-1 flex-col max-md:min-h-0">
    {!phone && <BoardScrollbar scrollerRef={scrollerRef} />}
    <div className="relative flex h-full w-full flex-1 overflow-hidden max-md:-mx-4 max-md:min-h-0 max-md:w-auto" data-testid="kanban-view" data-part="kanban" ref={boardRef}>
      {/* On phones it would scroll the column on the way to the dock. */}
      <DragDropContext onDragStart={onDragStart} onDragEnd={onDragEnd} autoScrollerOptions={{ disabled: phone }}>
        <Droppable droppableId="board" direction="horizontal" type="COLUMN">
          {(provided: DroppableProvided) => (
            <div
              ref={(el) => {
                provided.innerRef(el)
                scrollerRef.current = el
              }}
              {...provided.droppableProps}
              className={`scrollbar-none flex h-full w-full flex-1 gap-5 overflow-x-auto pb-4 max-md:gap-3 max-md:px-4 max-md:pb-2 md:snap-none ${
                // Snapping would fight a task held at the edge.
                draggedTask ? '' : 'snap-x snap-mandatory'
              }`}
            >
              {boardColumns.map((column, index) => (
                <Draggable
                  key={column.id}
                  draggableId={`col-${column.id}`}
                  index={index}
                  isDragDisabled={!project.isLeader || phone}
                >
                  {(dragProvided: DraggableProvided) => (
                    <div
                      ref={dragProvided.innerRef}
                      {...dragProvided.draggableProps}
                      // Stretched to the tallest column, so a task can be dropped at any height.
                      className="flex snap-center"
                    >
                      <BoardColumnView
                        column={column}
                        done={doneColumnIds?.has(column.id) ?? index === boardColumns.length - 1}
                        //project={project}
                        currentUser={currentUser}
                        groupMembers={groupMembers}
                        tasks={tasks
                          .filter((task) => task.columnId === column.id && task.type !== 'event' && isTaskVisible(task))
                          .sort((a, b) => a.title.localeCompare(b.title, undefined, { sensitivity: 'base' }))}
                        taskSize={taskSize}
                        drawerNames={drawerNames}
                        hiddenCount={
                          tasks.filter((t) => t.columnId === column.id && t.type !== 'event' && isTaskInScope(t) && !isTaskVisible(t)).length
                        }
                        selectedTaskId={selectedTaskId}
                        onAddTask={handleCreateTask}
                        onDeleteTask={handleDeleteTask}
                        onSelectTask={(task) => onSelectTaskId(task.id)}
                        onRemoveColumn={project.isLeader ? handleRemoveColumn : undefined}
                        canRemoveColumn={project.isLeader && boardColumns.length > 1}
                        dragHandleProps={dragProvided.dragHandleProps}
                        dropTarget={phone ? drop.over : undefined}
                        onShift={
                          project.isLeader && columns.length > 0
                            ? {
                                left: index > 0 ? () => handleShiftColumn(index, -1) : undefined,
                                right: index < boardColumns.length - 1 ? () => handleShiftColumn(index, 1) : undefined,
                              }
                            : undefined
                        }
                      />
                    </div>
                  )}
                </Draggable>
              ))}
              {provided.placeholder}

              {project.isLeader && (
                <div className="flex w-80 shrink-0 snap-center flex-col max-md:w-[calc(100vw-4rem)]">
                  {adding ? (
                    <div className="rounded-xl border border-border bg-card/60 p-3">
                      <Input
                        value={newColumnName}
                        onChange={(e) => setNewColumnName(e.target.value)}
                        placeholder="Column name"
                        autoFocus
                        onKeyDown={(e) => e.key === 'Enter' && handleAddColumn()}
                        className="border-border bg-background text-foreground-secondary placeholder:text-muted-foreground-subtle focus-visible:ring-ring"
                        data-testid="new-column-input"
                      />
                      <div className="mt-2 flex items-center gap-2">
                        <Button
                          size="sm"
                          onClick={handleAddColumn}
                          disabled={busy || !newColumnName.trim()}
                          className="max-md:h-11 max-md:flex-1 bg-primary text-primary-foreground hover:bg-primary/90"
                          data-testid="new-column-confirm"
                        >
                          {busy ? 'Adding...' : 'Add'}
                        </Button>
                        <Button
                          size="sm"
                          variant="ghost"
                          onClick={() => setAdding(false)}
                          className="max-md:h-11 text-muted-foreground hover:bg-accent hover:text-accent-foreground"
                        >
                          Cancel
                        </Button>
                      </div>
                    </div>
                  ) : (
                    <button
                      onClick={() => setAdding(true)}
                      className="flex h-12 w-full items-center justify-center gap-2 rounded-xl border border-dashed border-border text-sm text-muted-foreground hover:border-border-hover hover:text-foreground-secondary"
                      data-testid="add-column-btn"
                      data-part="add-column"
                    >
                      <Plus className="h-4 w-4" />
                      Add column
                    </button>
                  )}
                </div>
              )}
            </div>
          )}
        </Droppable>
      </DragDropContext>

      {phone && draggedTask && (
        <DropDock
          task={draggedTask}
          columns={boardColumns.map((col) => ({ id: String(col.id), name: col.name, current: col.id === draggedTask.columnId }))}
          drawers={onPutInDrawer ? drawers : undefined}
          over={drop.over}
        />
      )}

      {liveMovingTasks.map((t) => (
        <div
          key={`live-${t.id}`}
          style={{
            position: 'absolute',
            left: `${t.positionX}px`,
            top: `${t.positionY}px`,
            transform: 'translate(-50%, -50%) rotate(2deg)',
            pointerEvents: 'none',
            zIndex: 1000,
            transition: 'top 0.05s linear, left 0.05s linear',
          }}
          className="w-64 rounded-2xl border border-warning bg-popover/95 p-4 shadow-2xl shadow-warning/20 ring-2 ring-warning/40"
        >
          <div className="flex items-center gap-2 mb-2">
            <span className="flex h-5 w-5 items-center justify-center rounded-full bg-warning text-[9px] font-bold text-warning-foreground">
              {getInitials(t.moverName)}
            </span>
            <span className="text-[11px] font-semibold text-warning-text truncate">
              {t.moverName} está moviendo
            </span>
          </div>
          <p className="font-semibold text-sm text-foreground-secondary truncate">{t.title}</p>
        </div>
      ))}
    </div>
    {phone && <ColumnDots scrollerRef={scrollerRef} names={boardColumns.map((col) => col.name)} />}
    </div>
    </div>
  )
}

function BoardColumnView({
  column,
  done,
 // project,
  currentUser,
  groupMembers = [],
  tasks,
  taskSize,
  drawerNames,
  hiddenCount,
  selectedTaskId,
  onAddTask,
  onSelectTask,
  onRemoveColumn,
  canRemoveColumn,
  dragHandleProps,
  dropTarget,
  onShift,
}: {
  column: BoardColumn
  /** For finished tasks. */
  done: boolean
 // project: ProjectSummary
  currentUser: Member
  groupMembers: Member[]
  tasks: Task[]
  taskSize: number
  drawerNames?: Map<number, string>
  /** Tasks in this column that the filters leave out. */
  hiddenCount: number
  selectedTaskId: string | null
  onAddTask: (columnId: number, task: Omit<Task, 'id' | 'columnId' | 'author'>) => void
  onDeleteTask: (taskId: string) => void
  onSelectTask: (task: Task) => void
  onRemoveColumn?: (columnId: number) => void
  canRemoveColumn: boolean
  dragHandleProps?: any
  /** Only on phones: where the task being dragged would go. */
  dropTarget?: TaskTarget
  /** Moves the column one place, for phones. */
  onShift?: { left?: () => void; right?: () => void }
}) {
  const [addingTask, setAddingTask] = useState(false)
  const [layout, setLayout] = useState<ColumnLayout>(() => loadLayouts()[column.id] ?? 'single')
  // Phones only have room for one task per row.
  const wide = useMediaQuery('(min-width: 640px)')
  const appearance = taskAppearance(taskSize)
  const cardWidth = 294 * taskSize
  const tracks = wide ? layoutTracks(layout, tasks.length, { width: cardWidth + 12, height: appearance.height }) : 1
  const phone = usePhone()
  const LayoutIcon = LAYOUT_ICONS[wide ? layout : 'double']

  function cycleLayout() {
    if (!wide) return
    const next = nextLayout(layout)
    setLayout(next)
    saveLayout(column.id, next)
  }

  const [title, setTitle] = useState('')
  const [description, setDescription] = useState('')
  const [startDate, setStartDate] = useState('')
  const [endDate, setEndDate] = useState('')
  const [priority, setPriority] = useState<Priority>('medium')
  const [assigneeId, setAssigneeId] = useState<number | undefined>(undefined)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  function resetTaskForm() {
    setTitle('')
    setDescription('')
    setStartDate('')
    setEndDate('')
    setPriority('medium')
    setAssigneeId(undefined)
    setError(null)
    setBusy(false)
  }

  function handleSaveTask() {
    if (!title.trim()) {
      setError('A task title is required.')
      return
    }

    const chosenAssignee = groupMembers.find((m) => m.id === (assigneeId ? assigneeId : undefined))

    setBusy(true)
    onAddTask(column.id, {
      title: title.trim(),
      description: description.trim(),
      startDate,
      endDate,
      priority,
      assignee: chosenAssignee,
    })
    resetTaskForm()
    setAddingTask(false)
  }

  function closeTaskForm() {
    resetTaskForm()
    setAddingTask(false)
  }

  const taskForm = (
    <div className="col-span-full w-full max-w-md md:rounded-3xl md:border md:border-border md:bg-background/80 md:p-4">
      <div className="space-y-3">
        <Input
          value={title}
          onChange={(e) => setTitle(e.target.value)}
          placeholder="Task title"
            autoFocus={phone}
          className="border-border bg-card text-foreground-secondary placeholder:text-muted-foreground-subtle focus-visible:ring-ring"
          data-testid="task-title-input"
        />
        <textarea
          value={description}
          onChange={(e) => setDescription(e.target.value)}
          placeholder="Description"
          className="min-h-[80px] w-full rounded-md border border-border bg-card px-3 py-2 text-xs text-foreground-secondary placeholder:text-muted-foreground-subtle focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
        />

        <div>
          <label className="text-[10px] font-semibold text-muted-foreground uppercase block mb-1">
            Priority
          </label>
          <div className="grid grid-cols-3 gap-1">
            <button
              type="button"
              onClick={() => setPriority('low')}
              className={`flex items-center justify-center gap-1 py-1 max-md:py-3 rounded text-[11px] max-md:text-xs font-medium transition ${
                priority === 'low'
                  ? `border ${priorityStyle('low').soft}`
                  : 'bg-card border border-border text-muted-foreground'
              }`}
            >
              <span className="h-1.5 w-1.5 rounded-full bg-priority-low" />
              Low
            </button>
            <button
              type="button"
              onClick={() => setPriority('medium')}
              className={`flex items-center justify-center gap-1 py-1 max-md:py-3 rounded text-[11px] max-md:text-xs font-medium transition ${
                priority === 'medium'
                  ? `border ${priorityStyle('medium').soft}`
                  : 'bg-card border border-border text-muted-foreground'
              }`}
            >
              <span className="h-1.5 w-1.5 rounded-full bg-priority-medium" />
              Med
            </button>
            <button
              type="button"
              onClick={() => setPriority('high')}
              className={`flex items-center justify-center gap-1 py-1 max-md:py-3 rounded text-[11px] max-md:text-xs font-medium transition ${
                priority === 'high'
                  ? `border ${priorityStyle('high').soft}`
                  : 'bg-card border border-border text-muted-foreground'
              }`}
            >
              <span className="h-1.5 w-1.5 rounded-full bg-priority-high" />
              High
            </button>
          </div>
        </div>

        <div>
          <label className="text-[10px] font-semibold text-muted-foreground uppercase block mb-1">
            Assignee
          </label>
          <select
            value={assigneeId || ''}
            onChange={(e) =>
              setAssigneeId(
                e.target.value? Number(e.target.value) : undefined
              )
            }
            className="w-full rounded-md border border-border bg-card p-1.5 text-xs text-foreground-secondary focus:outline-none"
          >
            <option key="unassigned" value="">
              Unassigned
            </option>
            {groupMembers.map((member) => (
              <option key={member.id} value={member.id}>
                {memberLabel(member, currentUser.id)}
              </option>
            ))}
          </select>
        </div>

        <div className="grid gap-2 max-md:grid-cols-2 sm:grid-cols-2">
          <div>
            <label className="text-[10px] font-semibold text-muted-foreground uppercase block mb-1">
              Start Date
            </label>
            <Input
              type="date"
              value={startDate}
              onChange={(e) => setStartDate(e.target.value)}
              className="border-border bg-card text-foreground-secondary"
            />
          </div>

          <div>
            <label className="text-[10px] font-semibold text-muted-foreground uppercase block mb-1">
              End Date
            </label>
            <Input
              type="date"
              value={endDate}
              onChange={(e) => setEndDate(e.target.value)}
              className="border-border bg-card text-foreground-secondary"
            />
          </div>
        </div>

        {error ? <p className="text-xs text-destructive">{error}</p> : null}
      </div>

      <div className={`mt-3 flex flex-wrap items-center gap-2 ${SHEET_ACTIONS}`}>
        <Button
          size="sm"
          onClick={handleSaveTask}
          disabled={busy}
          className="max-md:h-11 max-md:flex-1 bg-primary text-primary-foreground hover:bg-primary/90"
        >
          {busy ? 'Adding...' : 'Add task'}
        </Button>
        <Button
          size="sm"
          variant="ghost"
          onClick={closeTaskForm}
          className="max-md:h-11 text-muted-foreground hover:bg-accent hover:text-accent-foreground"
        >
          Cancel
        </Button>
      </div>
    </div>
  )

  return (
    <div
      className={`group/column flex w-[85vw] max-w-[320px] shrink-0 flex-col rounded-xl border bg-card/40 transition-colors max-md:w-[calc(100vw-4rem)] max-md:max-w-none ${
        dropTarget?.column === String(column.id) ? 'border-primary bg-accent/60' : 'border-border'
      }`}
      data-drop-column={column.id}
      // The cards, the 12px gaps between them, and the column's own padding and border.
      style={wide && !phone ? { width: tracks * cardWidth + (tracks - 1) * 12 + 26, maxWidth: 'none' } : undefined}
      data-testid={`column-${column.id}`}
      data-part="column"
      data-name={column.name}
      data-done={done || undefined}
    >
      <div data-part="column-header" className="flex items-center justify-between border-b border-border px-4 py-3 shrink-0 max-md:py-1 max-md:pr-1">
        {/* Click to change the layout, drag to move the column (leaders only). */}
        <div
          role="button"
          tabIndex={0}
          {...dragHandleProps}
          onClick={cycleLayout}
          onKeyDown={(e) => e.key === 'Enter' && cycleLayout()}
          title={
            wide
              ? `Layout: ${LAYOUT_LABELS[layout]}. Click to change${dragHandleProps ? ', drag to move' : ''}`
              : undefined
          }
          className={`flex min-w-0 flex-1 items-center gap-2 rounded-md outline-none focus-visible:ring-2 focus-visible:ring-ring ${
            dragHandleProps ? 'cursor-grab active:cursor-grabbing' : 'cursor-pointer'
          }`}
          data-testid={`column-handle-${column.id}`}
          data-layout={layout}
        >
          {(wide || dragHandleProps) && !phone && (
            <LayoutIcon className="h-4 w-4 shrink-0 text-muted-foreground opacity-0 transition group-focus-within/column:opacity-100 group-hover/column:opacity-100 [@media(hover:none)]:opacity-100" />
          )}
          <span className="truncate font-heading text-sm font-medium uppercase tracking-[0.15em] text-foreground-secondary" data-part="column-title">
            {column.name}
          </span>
          {phone && <span className="shrink-0 text-xs tabular-nums text-muted-foreground">{tasks.length}</span>}
        </div>

        {phone ? (
          <>
            <button
              type="button"
              onClick={() => setAddingTask(true)}
              aria-label={`Add task to ${column.name}`}
              className="flex h-11 w-11 shrink-0 items-center justify-center rounded-full text-muted-foreground"
            >
              <Plus className="h-5 w-5" />
            </button>
            {onShift && (
              <ColumnMenu
                name={column.name}
                onLeft={onShift.left}
                onRight={onShift.right}
                onRemove={canRemoveColumn && onRemoveColumn ? () => onRemoveColumn(column.id) : undefined}
              />
            )}
          </>
        ) : canRemoveColumn && onRemoveColumn ? (
          <button
            type="button"
            className="rounded-full p-2 text-muted-foreground opacity-0 transition hover:bg-accent hover:text-accent-foreground focus-visible:opacity-100 group-hover/column:opacity-100 [@media(hover:none)]:opacity-100"
            onClick={() => onRemoveColumn(column.id)}
            aria-label={`Remove ${column.name}`}
          >
            <Trash2 className="h-4 w-4" />
          </button>
        ) : null}
      </div>

      <Droppable droppableId={String(column.id)} type="TASK">
        {(provided: DroppableProvided, snapshot: DroppableStateSnapshot) => (
          <div
            ref={provided.innerRef}
            {...provided.droppableProps}
            data-part="column-body"
            style={tracks > 1 ? { gridTemplateColumns: `repeat(${tracks}, minmax(0, 1fr))` } : undefined}
            className={`flex-1 p-3 overflow-y-auto transition-colors max-md:min-h-0 max-md:overscroll-y-contain ${tracks > 1 ? 'grid content-start gap-3' : 'space-y-3'} ${
              snapshot.isDraggingOver && !phone ? 'rounded-b-xl bg-accent/60' : ''
            }`}
          >
            {tasks.length > 0 ? (
              tasks.map((task, index) => {
                const isBeingMovedByOther = Boolean(task.moverName && task.moverName !== currentUser.username)

                return (
                  <Draggable
                    key={task.id || index}
                    draggableId={task.id || `temp-${index}`}
                    index={index}
                    isDragDisabled={isBeingMovedByOther}
                  >
                    {(taskProvided: DraggableProvided, taskSnapshot: DraggableStateSnapshot) => (
                      <TaskCard
                        ref={taskProvided.innerRef}
                        {...taskProvided.draggableProps}
                        {...taskProvided.dragHandleProps}
                        // The drag library makes room vertically, which would overlap tasks placed
                        // side by side. Tasks are sorted by title, so no gap is needed.
                        style={
                          taskSnapshot.isDropAnimating && (dropTarget?.column || dropTarget?.drawer)
                            ? // Already where it was dropped, so it must not be seen flying back.
                              { ...taskProvided.draggableProps.style, opacity: 0, transitionDuration: '0.001s' }
                            :
                          tracks > 1 && !taskSnapshot.isDragging
                            ? { ...taskProvided.draggableProps.style, transform: 'none' }
                            : taskProvided.draggableProps.style
                        }
                        task={task}
                        appearance={appearance}
                        selected={task.id === selectedTaskId}
                        drawer={drawerNames?.get(task.drawerId ?? 0)}
                        mine={task.assignee?.id === currentUser.id}
                        movedBy={isBeingMovedByOther ? task.moverName : undefined}
                        dragging={taskSnapshot.isDragging}
                        onSelect={() => onSelectTask(task)}
                      />
                    )}
                  </Draggable>
                )
              })
            ) : (
              <div className="col-span-full rounded-xl border border-dashed border-border bg-card/60 p-4 text-center text-xs text-muted-foreground">
                {hiddenCount > 0
                  ? `${hiddenCount} ${hiddenCount === 1 ? 'task' : 'tasks'} hidden by filters.`
                  : 'No tasks yet. Add one to this column.'}
              </div>
            )}
            {provided.placeholder}

            {addingTask && !phone ? (
              taskForm
            ) : (
              <button
                type="button"
                className="col-span-full flex h-11 w-full items-center justify-center gap-2 rounded-xl border border-dashed border-border text-sm text-muted-foreground hover:border-border-hover hover:text-foreground-secondary opacity-0 transition focus-visible:opacity-100 group-hover/column:opacity-100 [@media(hover:none)]:opacity-100"
                onClick={() => setAddingTask(true)}
                data-testid={`add-task-${column.id}`}
                data-part="add-task"
              >
                <Plus className="h-4 w-4" />
                Add task
              </button>
            )}
          </div>
        )}
      </Droppable>

      {addingTask && phone && (
        <Sheet label={`New task in ${column.name}`} onClose={closeTaskForm}>
          <p className="mb-4 font-heading text-lg font-medium">New task in {column.name}</p>
          {taskForm}
        </Sheet>
      )}
    </div>
  )
}
