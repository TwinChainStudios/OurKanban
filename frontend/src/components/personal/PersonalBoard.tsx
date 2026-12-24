import { useRef, useState } from 'react'
import { DragDropContext, Draggable, Droppable, type DragStart, type DropResult } from '@hello-pangea/dnd'
import { ArrowRight, Ban } from 'lucide-react'
import { BoardScrollbar } from '@components/board/BoardScrollbar'
import { AddLane } from '@components/personal/AddLane'
import { LaneName } from '@components/personal/LaneName'
import type { Task } from '@components/board/KanbanView'
import { TaskCard } from '@components/board/TaskCard'
import { dropColumn, laneTitle, type Lane } from '@lib/personalLanes'
import type { ProjectTags } from '@lib/projectTags'
import { taskAppearance } from '@lib/taskSize'

interface Props {
  lanes: Lane[]
  tasks: Task[]
  isTaskVisible: (task: Task) => boolean
  projects: ProjectTags
  /** Names of the drawers of every project. */
  drawerNames: Map<number, string>
  taskSize: number
  currentUser: { id: number; username: string }
  selectedTaskId: string | null
  onSelectTask: (taskId: string) => void
  onHoldTask: (task: Task) => void
  /** Also called when the task is let go where it was, with the column it already had. */
  onMoveTask: (task: Task, columnId: number) => void
  onRenameLane: (index: number, name: string) => void
  onAddLane: () => void
}

/** The tasks of every project on one board. A task only fits in lanes that have a column of its project. */
export function PersonalBoard({
  lanes,
  tasks,
  isTaskVisible,
  projects,
  drawerNames,
  taskSize,
  currentUser,
  selectedTaskId,
  onSelectTask,
  onHoldTask,
  onMoveTask,
  onRenameLane,
  onAddLane,
}: Props) {
  const scrollerRef = useRef<HTMLDivElement>(null)
  // Changes by others wait until the drag ends, because it needs lists that stay still.
  const [drag, setDrag] = useState<{ task: Task; lanes: Lane[]; tasks: Task[] } | null>(null)
  const shown = drag ?? { lanes, tasks }

  const projectOrder = [...projects.keys()]
  const appearance = taskAppearance(taskSize)
  const width = 294 * taskSize + 26

  function handleDragStart({ draggableId }: DragStart) {
    const task = tasks.find((t) => t.id === draggableId)
    if (!task) return
    setDrag({ task, lanes, tasks })
    onHoldTask(task)
  }

  function handleDragEnd({ destination }: DropResult) {
    if (!drag) return
    const target = destination && dropColumn(drag.lanes[Number(destination.droppableId)], drag.task)
    setDrag(null)
    onMoveTask(drag.task, target?.id ?? drag.task.columnId)
  }

  return (
    <div className="flex w-full min-w-0 flex-1 flex-col">
      <BoardScrollbar scrollerRef={scrollerRef} />
      <DragDropContext onDragStart={handleDragStart} onDragEnd={handleDragEnd}>
        <div
          ref={scrollerRef}
          className="scrollbar-none flex w-full flex-1 snap-x snap-mandatory gap-5 overflow-x-auto pb-4 sm:snap-none"
          data-testid="personal-board"
        >
          {shown.lanes.map((lane, index) => {
            const columnIds = new Set(lane.columns.map((column) => column.id))
            const all = shown.tasks.filter((task) => columnIds.has(task.columnId))
            const visible = all
              .filter(isTaskVisible)
              .sort(
                (a, b) =>
                  projectOrder.indexOf(a.projectId!) - projectOrder.indexOf(b.projectId!) ||
                  a.title.localeCompare(b.title, undefined, { sensitivity: 'base' }),
              )
            const target = drag ? dropColumn(lane, drag.task) : undefined
            const blocked = drag !== null && !target

            return (
              <section
                key={index}
                className={`flex max-w-[85vw] shrink-0 snap-center flex-col rounded-xl border bg-card/40 transition-opacity ${
                  blocked ? 'border-dashed border-border opacity-45' : 'border-border'
                }`}
                style={{ width }}
                aria-label={laneTitle(lane, index)}
                data-testid={`lane-${index}`}
              >
                <header className="shrink-0 border-b border-border px-4 py-3">
                  <div className="flex items-center justify-between gap-2">
                    <h2 className="-ml-2 flex min-w-0 flex-1">
                      <LaneName
                        title={laneTitle(lane, index)}
                        onRename={(name) => onRenameLane(index, name)}
                        className="uppercase tracking-[0.15em] focus:normal-case"
                      />
                    </h2>
                    <span className="text-xs tabular-nums text-muted-foreground">{visible.length}</span>
                  </div>
                  <p
                    className="mt-1 flex h-4 items-center gap-1 text-[11px] text-muted-foreground"
                    title={lane.columns.map((c) => `${projects.get(c.projectId)?.name}: ${c.name}`).join('\n')}
                    data-testid="lane-columns"
                  >
                    {drag &&
                      (target ? <ArrowRight className="h-3 w-3 shrink-0" /> : <Ban className="h-3 w-3 shrink-0" />)}
                    <span className={`truncate ${target ? 'font-semibold text-foreground' : ''}`}>
                      {drag
                        ? (target?.name ?? `No column of ${projects.get(drag.task.projectId!)?.name}`)
                        : [...new Set(lane.columns.map((column) => column.name))].join(' · ') || 'No columns'}
                    </span>
                  </p>
                </header>

                <Droppable droppableId={String(index)} isDropDisabled={blocked}>
                  {(provided, snapshot) => (
                    <div
                      ref={provided.innerRef}
                      {...provided.droppableProps}
                      className={`flex-1 space-y-3 p-3 transition-colors ${
                        snapshot.isDraggingOver ? 'rounded-b-xl bg-accent/60' : ''
                      }`}
                    >
                      {visible.map((task, taskIndex) => {
                        const movedBy = task.moverName !== currentUser.username ? task.moverName : undefined
                        return (
                          <Draggable key={task.id} draggableId={task.id} index={taskIndex} isDragDisabled={Boolean(movedBy)}>
                            {(taskProvided, taskSnapshot) => (
                              <TaskCard
                                ref={taskProvided.innerRef}
                                {...taskProvided.draggableProps}
                                {...taskProvided.dragHandleProps}
                                task={task}
                                project={projects.get(task.projectId!)}
                                drawer={drawerNames.get(task.drawerId ?? 0)}
                                appearance={appearance}
                                selected={task.id === selectedTaskId}
                                mine={task.assignee?.id === currentUser.id}
                                movedBy={movedBy}
                                dragging={taskSnapshot.isDragging}
                                onSelect={() => onSelectTask(task.id)}
                              />
                            )}
                          </Draggable>
                        )
                      })}
                      {provided.placeholder}
                      {visible.length === 0 && !snapshot.isDraggingOver && (
                        <div className="rounded-xl border border-dashed border-border bg-card/60 p-4 text-center text-xs text-muted-foreground">
                          {all.length > 0
                            ? `${all.length} ${all.length === 1 ? 'task' : 'tasks'} hidden by filters.`
                            : 'No tasks here.'}
                        </div>
                      )}
                    </div>
                  )}
                </Droppable>
              </section>
            )
          })}
          <AddLane count={shown.lanes.length} onAdd={onAddLane} />
        </div>
      </DragDropContext>
    </div>
  )
}
