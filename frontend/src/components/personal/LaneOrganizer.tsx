import { useRef } from 'react'
import { DragDropContext, Draggable, Droppable, type DropResult } from '@hello-pangea/dnd'
import { EyeOff, GripVertical, Plus, Trash2 } from 'lucide-react'
import { BoardScrollbar } from '@components/board/BoardScrollbar'
import { AddLane } from '@components/personal/AddLane'
import { LaneName } from '@components/personal/LaneName'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from '@components/shared/ui/dropdown-menu'
import {
  addLane,
  laneTitle,
  moveLane,
  placeColumn,
  removeLane,
  renameLane,
  type LaneColumn,
  type LanePlace,
  type PersonalBoard,
} from '@lib/personalLanes'
import { usePhone } from '@hooks/usePhone'
import type { ProjectTags } from '@lib/projectTags'

interface Props {
  board: PersonalBoard
  /** With as many as this, none can be removed. */
  minLanes: number
  projects: ProjectTags
  onChange: (board: PersonalBoard) => void
}

const HIDDEN = 'hidden'

/** Chooses which columns of which projects go in each lane of the personal board. */
export function LaneOrganizer({ board, minLanes, projects, onChange }: Props) {
  const scrollerRef = useRef<HTMLDivElement>(null)
  const { lanes, hidden } = board
  // One under another on phones, where the page of lanes only scrolls down.
  const phone = usePhone()

  function handleDragEnd({ type, source, destination, draggableId }: DropResult) {
    if (!destination) return
    if (type === 'LANE') {
      if (destination.index !== source.index) onChange(moveLane(board, source.index, destination.index))
      return
    }
    if (destination.droppableId === source.droppableId && destination.index === source.index) return
    const to: LanePlace = destination.droppableId === HIDDEN ? HIDDEN : Number(destination.droppableId)
    onChange(placeColumn(board, Number(draggableId), to, destination.index))
  }

  return (
    <div className="flex w-full min-w-0 flex-1 flex-col max-md:min-h-0" data-testid="lane-organizer">
      <p className="mb-3 text-sm text-muted-foreground">
        Drag each project column to where you want to see its tasks. This only changes your board, not the projects.
      </p>
      {!phone && <BoardScrollbar scrollerRef={scrollerRef} />}
      <DragDropContext onDragEnd={handleDragEnd}>
        <Droppable droppableId="lanes" direction={phone ? 'vertical' : 'horizontal'} type="LANE">
          {(provided) => (
            <div
              ref={(element) => {
                provided.innerRef(element)
                scrollerRef.current = element
              }}
              {...provided.droppableProps}
              className="scrollbar-none flex w-full flex-1 items-start gap-5 overflow-x-auto pb-4 max-md:min-h-0 max-md:flex-col max-md:items-stretch max-md:gap-3 max-md:overflow-y-auto"
            >
              {lanes.map((lane, index) => (
                <Draggable key={index} draggableId={`lane-${index}`} index={index}>
                  {(laneProvided) => (
                    <section
                      ref={laneProvided.innerRef}
                      {...laneProvided.draggableProps}
                      className="flex w-72 shrink-0 flex-col rounded-xl border border-border bg-card max-md:w-full"
                      aria-label={laneTitle(lane, index)}
                      data-testid={`organize-lane-${index}`}
                    >
                      <header className="flex items-center gap-1 border-b border-border px-2 py-2">
                        <span
                          {...laneProvided.dragHandleProps}
                          aria-label={`Move ${laneTitle(lane, index)}`}
                          data-holdable
                          className="cursor-grab rounded p-1 max-md:p-3 text-muted-foreground hover:text-foreground active:cursor-grabbing"
                        >
                          <GripVertical className="h-4 w-4" />
                        </span>
                        <LaneName title={laneTitle(lane, index)} onRename={(name) => onChange(renameLane(board, index, name))} />
                        <button
                          type="button"
                          onClick={() => onChange(removeLane(board, index))}
                          disabled={lanes.length <= minLanes}
                          aria-label={`Remove ${laneTitle(lane, index)}`}
                          title={
                            lanes.length > minLanes
                              ? 'Remove. Its project columns go to Not on the board.'
                              : `One of your projects has ${minLanes} columns, so there can't be fewer here.`
                          }
                          className="rounded-full p-2 text-muted-foreground transition enabled:hover:bg-accent enabled:hover:text-accent-foreground disabled:opacity-30"
                        >
                          <Trash2 className="h-4 w-4" />
                        </button>
                      </header>
                      <ColumnList id={String(index)} columns={lane.columns} projects={projects} />
                      <AddColumn
                        board={board}
                        lane={index}
                        projects={projects}
                        onAdd={(id) => onChange(placeColumn(board, id, index))}
                      />
                    </section>
                  )}
                </Draggable>
              ))}
              {provided.placeholder}

              <AddLane count={lanes.length} onAdd={() => onChange(addLane(board))} />

              <section
                className="flex w-72 shrink-0 flex-col rounded-xl border border-dashed border-border max-md:w-full"
                aria-label="Not on the board"
                data-testid="organize-hidden"
              >
                <header className="flex h-[53px] items-center gap-2 border-b border-dashed border-border px-4 text-sm text-muted-foreground">
                  <EyeOff className="h-4 w-4" />
                  Not on the board
                </header>
                <ColumnList id={HIDDEN} columns={hidden} projects={projects} />
              </section>
            </div>
          )}
        </Droppable>
      </DragDropContext>
    </div>
  )
}

function ColumnList({ id, columns, projects }: { id: string; columns: LaneColumn[]; projects: ProjectTags }) {
  return (
    <Droppable droppableId={id} type="COLUMN">
      {(provided, snapshot) => (
        <div
          ref={provided.innerRef}
          {...provided.droppableProps}
          className={`min-h-[4.5rem] p-3 pb-1 transition-colors ${snapshot.isDraggingOver ? 'bg-accent' : ''}`}
        >
          {columns.map((column, index) => (
            <Draggable key={column.id} draggableId={String(column.id)} index={index}>
              {(chip, chipSnapshot) => (
                <div
                  ref={chip.innerRef}
                  {...chip.draggableProps}
                  {...chip.dragHandleProps}
                  data-holdable
                  className={`mb-2 flex cursor-grab items-center gap-2 rounded-lg border border-border bg-background px-3 py-2 outline-none focus-visible:ring-2 focus-visible:ring-ring active:cursor-grabbing ${
                    chipSnapshot.isDragging ? 'shadow-lg' : ''
                  }`}
                  data-testid={`organize-column-${column.id}`}
                >
                  <ColumnLabel column={column} projects={projects} />
                </div>
              )}
            </Draggable>
          ))}
          {provided.placeholder}
          {columns.length === 0 && !snapshot.isDraggingOver && (
            <p className="py-3 text-center text-xs text-muted-foreground">Drop project columns here</p>
          )}
        </div>
      )}
    </Droppable>
  )
}

function ColumnLabel({ column, projects }: { column: LaneColumn; projects: ProjectTags }) {
  const project = projects.get(column.projectId)
  return (
    <>
      <span className="h-2.5 w-2.5 shrink-0 rounded-full" style={{ background: project?.color }} />
      <span className="min-w-0 flex-1">
        <span className="block truncate text-sm font-medium text-foreground-secondary">{column.name}</span>
        <span className="block truncate text-[11px] text-muted-foreground">{project?.name}</span>
      </span>
    </>
  )
}

interface AddColumnProps {
  board: PersonalBoard
  lane: number
  projects: ProjectTags
  onAdd: (columnId: number) => void
}

/** The same as dragging a column here, for when it is far away. */
function AddColumn({ board, lane, projects, onAdd }: AddColumnProps) {
  const order = [...projects.keys()]
  const elsewhere = [...board.lanes.flatMap((l, i) => (i === lane ? [] : l.columns)), ...board.hidden].sort(
    (a, b) => order.indexOf(a.projectId) - order.indexOf(b.projectId),
  )
  if (elsewhere.length === 0) return null

  return (
    <DropdownMenu modal={false}>
      <DropdownMenuTrigger
        className="mx-3 mb-3 flex h-9 items-center justify-center gap-2 rounded-lg border border-dashed border-border text-xs text-muted-foreground transition hover:border-border-hover hover:text-foreground-secondary"
        data-testid={`organize-add-${lane}`}
      >
        <Plus className="h-3.5 w-3.5" />
        Bring a column here
      </DropdownMenuTrigger>
      <DropdownMenuContent className="max-h-80 w-64 overflow-y-auto">
        {elsewhere.map((column) => (
          <DropdownMenuItem key={column.id} onSelect={() => onAdd(column.id)} className="gap-2">
            <ColumnLabel column={column} projects={projects} />
          </DropdownMenuItem>
        ))}
      </DropdownMenuContent>
    </DropdownMenu>
  )
}
